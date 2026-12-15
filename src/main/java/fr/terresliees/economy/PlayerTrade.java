package fr.terresliees.economy;

import fr.terresliees.diplomacy.ReputationRules;
import fr.terresliees.Config;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Rules of phase 2, step 11b: a player trades with a village at its trading post, paying and being paid in
 * real emeralds. This class only handles the village side and the amounts; the caller moves the items and
 * emeralds in the player's inventory, so everything here can be tested without a player.
 *
 * <ul>
 *   <li>The village sells at its export price and buys at its domestic price, with supply and demand (step 10).</li>
 *   <li>Prices are computed lot by lot (tradingPost.lotSize): each lot is priced with the stock left by the
 *       previous ones, so each lot bought costs a bit more and each lot sold earns a bit less.</li>
 *   <li>One emerald is worth tradingPost.emeraldValue treasury money. What does not make a whole emerald stays as
 *       the player's credit at this village, used first for the next purchase.</li>
 *   <li>The village keeps reservePercent of each stock, a player buys at most maxDailyPurchasePercent of a stock
 *       per day, and the village only buys while its treasury stays at minTreasuryPercent of the day's start.</li>
 * </ul>
 */
public final class PlayerTrade {

    public enum Status {
        SUCCESS,
        /** Not an item, or emeralds (the currency). */
        NOT_TRADEABLE,
        /** The village does not buy this resource: not one of its resources and no value in the config. */
        NOT_WANTED,
        INVALID_AMOUNT,
        /** More than the reserve, the daily limit or the treasury limit allow. */
        OVER_LIMIT,
        NOT_ENOUGH_EMERALDS,
        NOT_ENOUGH_ITEMS,
        /** The price shown to the player is no longer the price (the market moved): nothing was done. */
        PRICE_CHANGED,
        TOO_LARGE
    }

    /** Price of a number of units: the total and the price of each lot (the last one may be smaller). */
    public record Quote(long units, long total, List<Long> lots) {
    }

    /**
     * Result of a trade. On success, the caller takes {@code emeraldsTaken} emeralds from the player (purchase)
     * or gives them {@code emeraldsGiven} (sale), and moves the {@code units} items the other way.
     */
    public record Outcome(Status status, long units, long total, long emeraldsTaken, long emeraldsGiven, long creditAfter) {
        static Outcome failure(Status status) {
            return new Outcome(status, 0, 0, 0, 0, 0);
        }

        public boolean success() {
            return status == Status.SUCCESS;
        }
    }

    private PlayerTrade() {
    }

    // --- What can be traded ---

    /** The item of a resource, or null if it is not an item or is the currency (emeralds). */
    public static Item itemOf(ResourceLocation resource) {
        Item item = BuiltInRegistries.ITEM.getOptional(resource).orElse(Items.AIR);
        return item == Items.AIR || item == Items.EMERALD ? null : item;
    }

    /**
     * True if the village buys this resource from players: one of its own resources (in stock, produced or on
     * its land), or an item with an explicit value in the config. Items worth only the default value are refused.
     */
    public static boolean villageBuys(VillageEconomy village, ResourceLocation resource) {
        if (itemOf(resource) == null) {
            return false;
        }
        return village.getStock(resource) > 0
                || village.getNaturalResources().containsKey(resource)
                || village.getProductions().stream().anyMatch(production -> production.resource().equals(resource))
                || ValueRules.hasExplicitValue(resource);
    }

    // --- Limits ---

    /**
     * Units this player can buy now: the stock minus the reserve, and what is left of their daily limit
     * (at most maxUnitsPerTrade in one trade).
     */
    public static long maxPurchase(VillageEconomy village, UUID player, ResourceLocation resource) {
        if (itemOf(resource) == null) {
            return 0;
        }
        long stock = village.getStock(resource);
        long reserve = Math.ceilDiv(Math.multiplyExact(stock, (long) Config.RESERVE_PERCENT.getAsInt()), 100L);
        long boughtToday = village.getPurchasedToday(player, resource);
        // The daily limit is a share of the stock before this player's purchases of the day.
        long dailyLimit = Math.multiplyExact(Math.addExact(stock, boughtToday), (long) Config.MAX_DAILY_PURCHASE_PERCENT.getAsInt()) / 100;
        long max = Math.min(stock - reserve, dailyLimit - boughtToday);
        return Math.max(0, Math.min(max, Config.MAX_UNITS_PER_TRADE.getAsInt()));
    }

    /** Money the village can still spend on players' goods today: what is above minTreasuryPercent of the day's start. */
    public static long purchaseBudget(VillageEconomy village) {
        long floor = Math.ceilDiv(Math.multiplyExact(village.getTreasuryAtDayStart(), (long) Config.MIN_TREASURY_PERCENT.getAsInt()), 100L);
        return Math.max(0, village.getTreasury() - floor);
    }

    /** Units of this resource the village can buy from a player holding {@code unitsHeld}, within its budget. */
    public static long maxSale(VillageEconomy village, ResourceLocation resource, long unitsHeld) {
        if (!villageBuys(village, resource) || unitsHeld <= 0) {
            return 0;
        }
        unitsHeld = Math.min(unitsHeld, Config.MAX_UNITS_PER_TRADE.getAsInt());
        long budget = purchaseBudget(village);
        long stock = village.getStock(resource);
        long units = 0;
        int lotSize = Config.LOT_SIZE.getAsInt();
        while (units < unitsHeld) {
            long price = PriceRules.domesticPrice(village, resource, Math.addExact(stock, units));
            long lot = Math.min(lotSize, unitsHeld - units);
            long affordable = price == 0 ? lot : Math.min(lot, budget / price);
            units += affordable;
            budget -= affordable * price;
            if (affordable < lot) {
                break;
            }
        }
        return units;
    }

    // --- Prices ---

    /** Price for the player to buy {@code units}: export price, lot by lot, with the stock going down. */
    public static Quote purchaseQuote(VillageEconomy village, ResourceLocation resource, long units) {
        long stock = village.getStock(resource);
        return quote(units, sold -> PriceRules.exportPrice(village, resource, Math.max(0, stock - sold)));
    }

    /** What the player earns by selling {@code units}: domestic price, lot by lot, with the stock going up. */
    public static Quote saleQuote(VillageEconomy village, ResourceLocation resource, long units) {
        long stock = village.getStock(resource);
        return quote(units, sold -> PriceRules.domesticPrice(village, resource, Math.addExact(stock, sold)));
    }

    /** Unit price of each lot for a purchase of up to {@code units} (sent to the trading post screen). */
    public static List<Long> purchaseUnitPrices(VillageEconomy village, ResourceLocation resource, long units) {
        long stock = village.getStock(resource);
        return unitPrices(units, sold -> PriceRules.exportPrice(village, resource, Math.max(0, stock - sold)));
    }

    /** Unit price of each lot for a sale of up to {@code units} (sent to the trading post screen). */
    public static List<Long> saleUnitPrices(VillageEconomy village, ResourceLocation resource, long units) {
        long stock = village.getStock(resource);
        return unitPrices(units, sold -> PriceRules.domesticPrice(village, resource, Math.addExact(stock, sold)));
    }

    /**
     * Total price of {@code units} from the unit price of each lot: lot i holds lotSize units (the last one may
     * hold fewer) at unitPrices[i]. Used by both the server and the screen, so the screen shows the exact total.
     */
    public static long totalFor(List<Long> unitPrices, int lotSize, long units) {
        long total = 0;
        long done = 0;
        for (int lot = 0; done < units && lot < unitPrices.size(); lot++) {
            long count = Math.min(lotSize, units - done);
            total = Math.addExact(total, Math.multiplyExact(count, unitPrices.get(lot)));
            done += count;
        }
        return total;
    }

    private interface UnitPrice {
        long at(long unitsAlreadyTraded);
    }

    private static List<Long> unitPrices(long units, UnitPrice unitPrice) {
        List<Long> prices = new ArrayList<>();
        int lotSize = Config.LOT_SIZE.getAsInt();
        for (long done = 0; done < units; done += lotSize) {
            prices.add(unitPrice.at(done));
        }
        return List.copyOf(prices);
    }

    private static Quote quote(long units, UnitPrice unitPrice) {
        List<Long> lots = new ArrayList<>();
        long total = 0;
        long done = 0;
        int lotSize = Config.LOT_SIZE.getAsInt();
        while (done < units) {
            long lot = Math.min(lotSize, units - done);
            long lotPrice = Math.multiplyExact(lot, unitPrice.at(done));
            lots.add(lotPrice);
            total = Math.addExact(total, lotPrice);
            done += lot;
        }
        return new Quote(units, total, List.copyOf(lots));
    }

    // --- Trades ---

    /**
     * The player buys {@code units} from the village. Checks everything first, then applies all the changes.
     *
     * @param expectedTotal the total shown to the player (-1: do not check); if the price changed since, nothing is done
     * @param emeraldsHeld  emeralds in the player's inventory
     */
    public static Outcome buy(VillageEconomy village, UUID player, ResourceLocation resource, long units,
                              long expectedTotal, long emeraldsHeld) {
        try {
            if (itemOf(resource) == null) {
                return Outcome.failure(Status.NOT_TRADEABLE);
            }
            if (units <= 0) {
                return Outcome.failure(Status.INVALID_AMOUNT);
            }
            if (units > maxPurchase(village, player, resource)) {
                return Outcome.failure(Status.OVER_LIMIT);
            }
            long total = purchaseQuote(village, resource, units).total();
            if (expectedTotal >= 0 && total != expectedTotal) {
                return Outcome.failure(Status.PRICE_CHANGED);
            }
            long credit = village.getPlayerCredit(player);
            long rate = Config.EMERALD_VALUE.getAsInt();
            long missing = Math.max(0, total - credit);
            long emeralds = Math.ceilDiv(missing, rate);
            if (emeralds > emeraldsHeld) {
                return Outcome.failure(Status.NOT_ENOUGH_EMERALDS);
            }
            long creditAfter = Math.addExact(credit, Math.multiplyExact(emeralds, rate)) - total;
            Math.addExact(village.getTreasury(), total);
            Math.addExact(village.getSoldToday(resource), units);

            village.removeStock(resource, units);
            village.deposit(total);
            village.setPlayerCredit(player, creditAfter);
            village.addPurchasedToday(player, resource, units);
            village.recordSale(resource, units); // players' purchases are demand too (step 10)
            ReputationRules.onPlayerTrade(village, player, total); // phase 3, step 6
            return new Outcome(Status.SUCCESS, units, total, emeralds, 0, creditAfter);
        } catch (ArithmeticException e) {
            return Outcome.failure(Status.TOO_LARGE);
        }
    }

    /**
     * The player sells {@code units} to the village. Checks everything first, then applies all the changes.
     *
     * @param expectedTotal the total shown to the player (-1: do not check); if the price changed since, nothing is done
     * @param unitsHeld     units of this item in the player's inventory
     */
    public static Outcome sell(VillageEconomy village, UUID player, ResourceLocation resource, long units,
                               long expectedTotal, long unitsHeld) {
        village.noteTreasuryAtDayStartIfUnknown();
        try {
            if (itemOf(resource) == null) {
                return Outcome.failure(Status.NOT_TRADEABLE);
            }
            if (!villageBuys(village, resource)) {
                return Outcome.failure(Status.NOT_WANTED);
            }
            if (units <= 0) {
                return Outcome.failure(Status.INVALID_AMOUNT);
            }
            if (units > unitsHeld) {
                return Outcome.failure(Status.NOT_ENOUGH_ITEMS);
            }
            if (units > maxSale(village, resource, unitsHeld)) {
                return Outcome.failure(Status.OVER_LIMIT);
            }
            long total = saleQuote(village, resource, units).total();
            if (expectedTotal >= 0 && total != expectedTotal) {
                return Outcome.failure(Status.PRICE_CHANGED);
            }
            long rate = Config.EMERALD_VALUE.getAsInt();
            long credit = Math.addExact(village.getPlayerCredit(player), total);
            long emeralds = credit / rate;
            long creditAfter = credit % rate;
            Math.addExact(village.getStock(resource), units);

            village.withdraw(total); // within the budget, so always possible
            village.addStock(resource, units);
            village.setPlayerCredit(player, creditAfter);
            ReputationRules.onPlayerTrade(village, player, total); // phase 3, step 6
            return new Outcome(Status.SUCCESS, units, total, 0, emeralds, creditAfter);
        } catch (ArithmeticException e) {
            return Outcome.failure(Status.TOO_LARGE);
        }
    }
}
