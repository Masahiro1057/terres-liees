package fr.terresliees.economy;

import fr.terresliees.Config;
import net.minecraft.resources.ResourceLocation;

/**
 * Rules of phase 2, step 9: domestic and export prices, from the base value of a resource (step 7).
 * The treasury buys its own producers' goods at the domestic price and sells them to other villages at
 * the export price; the difference is the treasury's margin. Supply and demand (step 10) will move them.
 */
public final class PriceRules {

    private PriceRules() {
    }

    /** Domestic price of one unit of a resource (see {@link #domesticValue}). */
    public static long domesticPrice(ResourceLocation resource) {
        return domesticValue(ValueRules.baseValue(resource));
    }

    /**
     * Applies the domestic price to an amount of base value: domesticPricePercent of it, rounded down, but never
     * below minDomesticPricePercent (rounded up) nor below 1 if the base value is positive.
     * Used for one unit, and for the total value of a day's production: applying it once to the total
     * avoids losing the rounding of every unit (16 logs at 1.6 each would give 16, not 25).
     */
    public static long domesticValue(long baseValue) {
        if (baseValue <= 0) {
            return 0;
        }
        long value = Math.multiplyExact(baseValue, (long) Config.DOMESTIC_PRICE_PERCENT.getAsInt()) / 100;
        long floor = Math.ceilDiv(Math.multiplyExact(baseValue, (long) Config.MIN_DOMESTIC_PRICE_PERCENT.getAsInt()), 100L);
        return Math.max(Math.max(value, floor), 1);
    }

    /** Price at which the village sells to other villages: exportPricePercent of the base value, never below the domestic price. */
    public static long exportPrice(ResourceLocation resource) {
        long price = Math.multiplyExact(ValueRules.baseValue(resource), (long) Config.EXPORT_PRICE_PERCENT.getAsInt()) / 100;
        return Math.max(price, domesticPrice(resource));
    }
}
