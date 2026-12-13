package fr.terresliees.building;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import fr.terresliees.Config;
import fr.terresliees.economy.PlayerTrade;
import fr.terresliees.economy.VillageEconomy;
import fr.terresliees.economy.VillageService;
import fr.terresliees.network.TradeRequestPayload;
import fr.terresliees.network.TradingPostSnapshotPayload;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.items.ItemHandlerHelper;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * Server side of the trading post screen (phase 2, step 11b): finds the trading post, checks the player may
 * trade there, sends what the screen shows, and carries out trades. The amounts come from {@link PlayerTrade};
 * this class only moves items and emeralds in the player's inventory.
 */
public final class TradingPostService {

    /** A trading post the player can use, with its village economy. */
    private record Target(IColony colony, VillageEconomy economy) {
    }

    private TradingPostService() {
    }

    /**
     * Sends the trade screen's data to the player.
     *
     * @param message result of the last trade, or null
     * @param open    true to open the screen, false to refresh it only if it is open
     */
    public static void sendSnapshot(ServerPlayer player, BlockPos pos, Component message, boolean open) {
        Target target = resolve(player, pos);
        if (target == null) {
            return;
        }
        VillageEconomy economy = target.economy();
        Inventory inventory = player.getInventory();

        // Resources the village sells (in stock), then what the player holds that the village buys.
        Set<ResourceLocation> resources = new TreeSet<>(Comparator.comparing(ResourceLocation::toString));
        economy.getStocks().forEach((resource, amount) -> {
            if (amount > 0 && PlayerTrade.itemOf(resource) != null) {
                resources.add(resource);
            }
        });
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (!stack.isEmpty()) {
                ResourceLocation resource = BuiltInRegistries.ITEM.getKey(stack.getItem());
                if (PlayerTrade.villageBuys(economy, resource)) {
                    resources.add(resource);
                }
            }
        }

        List<TradingPostSnapshotPayload.Row> rows = new ArrayList<>();
        for (ResourceLocation resource : resources) {
            Item item = PlayerTrade.itemOf(resource);
            long held = inventory.countItem(item);
            long maxBuy = PlayerTrade.maxPurchase(economy, player.getUUID(), resource);
            long maxSell = PlayerTrade.maxSale(economy, resource, held);
            rows.add(new TradingPostSnapshotPayload.Row(resource, economy.getStock(resource), held, maxBuy, maxSell,
                    PlayerTrade.purchaseUnitPrices(economy, resource, maxBuy),
                    PlayerTrade.saleUnitPrices(economy, resource, maxSell)));
        }
        PacketDistributor.sendToPlayer(player, new TradingPostSnapshotPayload(pos, economy.getName(),
                economy.getPlayerCredit(player.getUUID()), inventory.countItem(Items.EMERALD),
                Config.EMERALD_VALUE.getAsInt(), Config.LOT_SIZE.getAsInt(), rows,
                message == null ? Component.empty() : message, open));
    }

    /** Carries out a purchase or a sale, then sends the updated screen with the result. */
    public static void trade(ServerPlayer player, TradeRequestPayload request) {
        Target target = resolve(player, request.pos());
        if (target == null) {
            return;
        }
        VillageEconomy economy = target.economy();
        Item item = PlayerTrade.itemOf(request.resource());
        Inventory inventory = player.getInventory();
        Component message;
        if (item == null) {
            message = Component.translatable("terresliees.trade.not_tradeable");
        } else if (request.buy()) {
            PlayerTrade.Outcome outcome = PlayerTrade.buy(economy, player.getUUID(), request.resource(), request.units(),
                    request.expectedTotal(), inventory.countItem(Items.EMERALD));
            if (outcome.success()) {
                remove(player, Items.EMERALD, outcome.emeraldsTaken());
                give(player, item, outcome.units());
                message = Component.translatable("terresliees.trade.bought", outcome.units(), item.getDescription(),
                        outcome.total(), outcome.emeraldsTaken(), outcome.creditAfter());
            } else {
                message = failure(outcome.status());
            }
        } else {
            PlayerTrade.Outcome outcome = PlayerTrade.sell(economy, player.getUUID(), request.resource(), request.units(),
                    request.expectedTotal(), inventory.countItem(item));
            if (outcome.success()) {
                remove(player, item, outcome.units());
                give(player, Items.EMERALD, outcome.emeraldsGiven());
                message = Component.translatable("terresliees.trade.sold", outcome.units(), item.getDescription(),
                        outcome.total(), outcome.emeraldsGiven(), outcome.creditAfter());
            } else {
                message = failure(outcome.status());
            }
        }
        sendSnapshot(player, request.pos(), message, false);
    }

    private static Component failure(PlayerTrade.Status status) {
        return Component.translatable("terresliees.trade.failed." + status.name().toLowerCase());
    }

    /**
     * The trading post at {@code pos}, if it exists, is built (level 1 or more) and the player is close enough;
     * otherwise tells the player why and returns null.
     */
    private static Target resolve(ServerPlayer player, BlockPos pos) {
        ServerLevel level = player.serverLevel();
        int maxDistance = Config.MAX_TRADE_DISTANCE.getAsInt();
        if (player.distanceToSqr(Vec3.atCenterOf(pos)) > (double) maxDistance * maxDistance) {
            player.displayClientMessage(Component.translatable("terresliees.trade.too_far"), true);
            return null;
        }
        IColony colony = IColonyManager.getInstance().getColonyByPosFromWorld(level, pos);
        if (colony == null || !(colony.getServerBuildingManager().getBuilding(pos) instanceof BuildingTradingPost tradingPost)) {
            player.displayClientMessage(Component.translatable("terresliees.trade.no_trading_post"), true);
            return null;
        }
        if (tradingPost.getBuildingLevel() < 1) {
            player.displayClientMessage(Component.translatable("terresliees.trade.not_built"), true);
            return null;
        }
        return new Target(colony, VillageService.getOrCreate(level, colony));
    }

    private static void remove(ServerPlayer player, Item item, long count) {
        if (count > 0) {
            player.getInventory().clearOrCountMatchingItems(stack -> stack.is(item), (int) count,
                    player.inventoryMenu.getCraftSlots());
        }
    }

    /** Gives items to the player, stack by stack; what does not fit is dropped at their feet. */
    private static void give(ServerPlayer player, Item item, long count) {
        int maxStack = new ItemStack(item).getMaxStackSize();
        while (count > 0) {
            int amount = (int) Math.min(count, maxStack);
            ItemHandlerHelper.giveItemToPlayer(player, new ItemStack(item, amount));
            count -= amount;
        }
    }
}
