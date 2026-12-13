package fr.terresliees.economy;

import fr.terresliees.Config;
import net.minecraft.resources.ResourceLocation;

/**
 * Rules of phase 2, steps 9 and 10: domestic and export prices, from the base value of a resource (step 7)
 * and the village's supply and demand (step 10, {@link MarketRules}).
 *
 * The treasury buys its own producers' goods at the domestic price and sells them to other villages at the
 * export price; the difference is the treasury's margin. Without a village (null), prices are the
 * "reference" prices, with no market effect.
 */
public final class PriceRules {

    private PriceRules() {
    }

    /** Reference domestic price of one unit, with no market effect. */
    public static long domesticPrice(ResourceLocation resource) {
        return domesticPrice(null, resource);
    }

    /** Reference export price of one unit, with no market effect. */
    public static long exportPrice(ResourceLocation resource) {
        return exportPrice(null, resource);
    }

    /** Domestic price of one unit in this village (null: reference price). */
    public static long domesticPrice(VillageEconomy village, ResourceLocation resource) {
        return domesticPriceAt(village, resource, multiplier(village, resource));
    }

    /** Export price of one unit in this village (null: reference price). Never below the domestic price. */
    public static long exportPrice(VillageEconomy village, ResourceLocation resource) {
        return exportPriceAt(village, resource, multiplier(village, resource));
    }

    /** Domestic price of one unit if the village had this stock (step 11: player sales, lot by lot). */
    public static long domesticPrice(VillageEconomy village, ResourceLocation resource, long stock) {
        return domesticPriceAt(village, resource, MarketRules.priceMultiplier(village, resource, stock));
    }

    /** Export price of one unit if the village had this stock (step 11: player purchases, lot by lot). */
    public static long exportPrice(VillageEconomy village, ResourceLocation resource, long stock) {
        return exportPriceAt(village, resource, MarketRules.priceMultiplier(village, resource, stock));
    }

    private static long domesticPriceAt(VillageEconomy village, ResourceLocation resource, long multiplier) {
        long base = ValueRules.baseValue(resource);
        return domesticValueMilli(Math.multiplyExact(base, multiplier), base);
    }

    private static long exportPriceAt(VillageEconomy village, ResourceLocation resource, long multiplier) {
        long base = ValueRules.baseValue(resource);
        long price = Math.multiplyExact(Math.multiplyExact(base, multiplier), (long) Config.EXPORT_PRICE_PERCENT.getAsInt()) / 100_000;
        return Math.max(price, domesticPriceAt(village, resource, multiplier));
    }

    /** Applies the domestic price to an amount of base value, with no market effect (see {@link #domesticValueMilli}). */
    public static long domesticValue(long baseValue) {
        return domesticValueMilli(Math.multiplyExact(baseValue, MarketRules.NORMAL), baseValue);
    }

    /**
     * Applies the domestic price to an amount of value: domesticPricePercent of it, rounded down once at the end.
     * Used for one unit and for the total value of a day's production (applying it once to the total avoids
     * losing the rounding of every unit).
     *
     * @param adjustedValueMilli the value after supply and demand, in thousandths
     * @param baseValue          the same amount at base value, with no market effect: the floor
     *                           (minDomesticPricePercent, rounded up, at least 1) is computed on it, so a
     *                           falling market can never push the domestic price under the floor
     */
    public static long domesticValueMilli(long adjustedValueMilli, long baseValue) {
        if (baseValue <= 0) {
            return 0;
        }
        long value = Math.multiplyExact(adjustedValueMilli, (long) Config.DOMESTIC_PRICE_PERCENT.getAsInt()) / 100_000;
        long floor = Math.ceilDiv(Math.multiplyExact(baseValue, (long) Config.MIN_DOMESTIC_PRICE_PERCENT.getAsInt()), 100L);
        return Math.max(Math.max(value, floor), 1);
    }

    private static long multiplier(VillageEconomy village, ResourceLocation resource) {
        return village == null ? MarketRules.NORMAL : MarketRules.priceMultiplier(village, resource);
    }
}
