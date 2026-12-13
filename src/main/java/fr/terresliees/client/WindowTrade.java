package fr.terresliees.client;

import com.ldtteam.blockui.Pane;
import com.ldtteam.blockui.controls.Button;
import com.ldtteam.blockui.controls.ButtonHandler;
import com.ldtteam.blockui.controls.ItemIcon;
import com.ldtteam.blockui.controls.Text;
import com.ldtteam.blockui.views.BOWindow;
import com.ldtteam.blockui.views.ScrollingList;
import fr.terresliees.TerresLiees;
import fr.terresliees.economy.PlayerTrade;
import fr.terresliees.network.TradeRequestPayload;
import fr.terresliees.network.TradingPostSnapshotPayload;
import fr.terresliees.network.TradingPostSnapshotPayload.Row;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Trade screen of the trading post (phase 2, step 11b). Everything shown comes from the server
 * ({@link TradingPostSnapshotPayload}); the totals are computed with the same function as the server
 * ({@link PlayerTrade#totalFor}), and the server checks the total again when the player confirms. Client only.
 */
public class WindowTrade extends BOWindow implements ButtonHandler {
    private static final ResourceLocation LAYOUT =
            ResourceLocation.fromNamespaceAndPath(TerresLiees.MODID, "gui/windowtrade.xml");

    private TradingPostSnapshotPayload snapshot;
    private ResourceLocation selected;
    private long quantity;
    private final ScrollingList list;

    public WindowTrade(TradingPostSnapshotPayload snapshot) {
        super(LAYOUT);
        list = findPaneOfTypeByID("resources", ScrollingList.class);
        list.setDataProvider(() -> this.snapshot.rows().size(), this::updateRow);
        update(snapshot);
    }

    public BlockPos getPos() {
        return snapshot.pos();
    }

    /** New data from the server: after opening or after a trade. Keeps the selected resource if it is still listed. */
    public void update(TradingPostSnapshotPayload snapshot) {
        this.snapshot = snapshot;
        Row row = selectedRow();
        if (row == null) {
            selected = null;
            quantity = 0;
        } else {
            quantity = Math.min(quantity, maxQuantity(row));
        }
        if (!snapshot.message().getString().isEmpty()) {
            text("message").setText(snapshot.message());
        }
        list.refreshElementPanes();
        refresh();
    }

    private void updateRow(int index, Pane pane) {
        Row row = snapshot.rows().get(index);
        Item item = BuiltInRegistries.ITEM.get(row.resource());
        pane.findPaneOfTypeByID("icon", ItemIcon.class).setItem(new ItemStack(item));
        pane.findPaneOfTypeByID("name", Text.class).setText(item.getDescription());
        pane.findPaneOfTypeByID("info", Text.class).setText(Component.translatable("terresliees.gui.trade.row",
                row.stock(), price(row.buyUnitPrices()), price(row.sellUnitPrices()), row.held()));
    }

    /** Price of the next lot, or "-" if this way of trading is not possible. */
    private static String price(java.util.List<Long> unitPrices) {
        return unitPrices.isEmpty() ? "-" : unitPrices.get(0).toString();
    }

    private Row selectedRow() {
        if (selected == null) {
            return null;
        }
        return snapshot.rows().stream().filter(row -> row.resource().equals(selected)).findFirst().orElse(null);
    }

    private static long maxQuantity(Row row) {
        return Math.max(row.maxBuy(), row.maxSell());
    }

    /** Updates everything below the list: the selected resource, the quantity, the two totals and the buttons. */
    private void refresh() {
        int lot = snapshot.lotSize();
        long rate = snapshot.emeraldValue();
        long credit = snapshot.credit();
        text("title").setText(Component.translatable("terresliees.gui.trade.title", snapshot.villageName()));
        text("wallet").setText(Component.translatable("terresliees.gui.trade.wallet", snapshot.emeraldsHeld(), credit, rate));
        button("minusLot").setText(Component.literal("-" + lot));
        button("plusLot").setText(Component.literal("+" + lot));

        Row row = selectedRow();
        boolean canBuy = false;
        boolean canSell = false;
        if (row == null) {
            text("selected").setText(Component.translatable("terresliees.gui.trade.choose"));
            text("quantity").setText(Component.empty());
            text("buyInfo").setText(Component.empty());
            text("sellInfo").setText(Component.empty());
        } else {
            text("selected").setText(BuiltInRegistries.ITEM.get(row.resource()).getDescription());
            text("quantity").setText(Component.literal(Long.toString(quantity)));

            if (row.maxBuy() == 0) {
                text("buyInfo").setText(Component.translatable("terresliees.gui.trade.buy_none"));
            } else if (quantity > row.maxBuy()) {
                text("buyInfo").setText(Component.translatable("terresliees.gui.trade.buy_max", row.maxBuy()));
            } else if (quantity > 0) {
                long total = PlayerTrade.totalFor(row.buyUnitPrices(), lot, quantity);
                long emeralds = Math.ceilDiv(Math.max(0, total - credit), rate);
                long creditAfter = credit + emeralds * rate - total;
                if (emeralds > snapshot.emeraldsHeld()) {
                    text("buyInfo").setText(Component.translatable("terresliees.gui.trade.buy_too_expensive", total, emeralds));
                } else {
                    text("buyInfo").setText(Component.translatable("terresliees.gui.trade.buy_total", total, emeralds, creditAfter));
                    canBuy = true;
                }
            } else {
                text("buyInfo").setText(Component.empty());
            }

            if (row.maxSell() == 0) {
                text("sellInfo").setText(Component.translatable(row.held() == 0
                        ? "terresliees.gui.trade.sell_none_held" : "terresliees.gui.trade.sell_none"));
            } else if (quantity > row.maxSell()) {
                text("sellInfo").setText(Component.translatable("terresliees.gui.trade.sell_max", row.maxSell()));
            } else if (quantity > 0) {
                long total = PlayerTrade.totalFor(row.sellUnitPrices(), lot, quantity);
                long emeralds = (credit + total) / rate;
                long creditAfter = (credit + total) % rate;
                text("sellInfo").setText(Component.translatable("terresliees.gui.trade.sell_total", total, emeralds, creditAfter));
                canSell = true;
            } else {
                text("sellInfo").setText(Component.empty());
            }
        }
        button("buy").setEnabled(canBuy);
        button("sell").setEnabled(canSell);
        for (String id : new String[] {"minusLot", "minusOne", "plusOne", "plusLot"}) {
            button(id).setEnabled(row != null);
        }
    }

    @Override
    public void onButtonClicked(Button button) {
        Row row = selectedRow();
        switch (button.getID()) {
            case "select" -> {
                Row clicked = snapshot.rows().get(list.getListElementIndexByPane(button));
                selected = clicked.resource();
                quantity = Math.min(snapshot.lotSize(), maxQuantity(clicked));
            }
            case "minusLot" -> quantity = Math.max(0, quantity - snapshot.lotSize());
            case "minusOne" -> quantity = Math.max(0, quantity - 1);
            case "plusOne" -> quantity = row == null ? 0 : Math.min(maxQuantity(row), quantity + 1);
            case "plusLot" -> quantity = row == null ? 0 : Math.min(maxQuantity(row), quantity + snapshot.lotSize());
            case "buy" -> send(row, true);
            case "sell" -> send(row, false);
            case "close" -> close();
            default -> {
            }
        }
        refresh();
    }

    /** Asks the server to buy or sell, with the total shown, so it refuses if the price changed meanwhile. */
    private void send(Row row, boolean buy) {
        if (row == null || quantity <= 0) {
            return;
        }
        long total = PlayerTrade.totalFor(buy ? row.buyUnitPrices() : row.sellUnitPrices(), snapshot.lotSize(), quantity);
        PacketDistributor.sendToServer(new TradeRequestPayload(snapshot.pos(), row.resource(), buy, quantity, total));
    }

    private Text text(String id) {
        return findPaneOfTypeByID(id, Text.class);
    }

    private Button button(String id) {
        return findPaneOfTypeByID(id, Button.class);
    }
}
