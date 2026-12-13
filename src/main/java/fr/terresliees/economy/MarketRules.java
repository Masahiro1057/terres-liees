package fr.terresliees.economy;

import fr.terresliees.Config;
import net.minecraft.resources.ResourceLocation;

/**
 * Rules of phase 2, step 10: supply and demand.
 *
 * Each village has its own price multiplier per resource, in thousandths (1000 = normal price), from its stock
 * compared with a reference stock (referenceStockDays days of smoothed demand, at least minReferenceStock):
 * <ul>
 *   <li>stock from 0 to the reference: from maxPricePercent (empty stock) down to 100%;</li>
 *   <li>stock above the reference: from 100% down to minPricePercent, reached at glutStockRatio x the reference;</li>
 *   <li>beyond that: minPricePercent.</li>
 * </ul>
 */
public final class MarketRules {
    public static final long NORMAL = 1000;

    private MarketRules() {
    }

    /** Stock at which prices are normal: referenceStockDays days of demand, at least minReferenceStock. */
    public static long referenceStock(VillageEconomy village, ResourceLocation resource) {
        long demandDays = Math.ceilDiv(
                Math.multiplyExact(village.getAverageDemandMilli(resource), (long) Config.REFERENCE_STOCK_DAYS.getAsInt()), 1000L);
        return Math.max(demandDays, Config.MIN_REFERENCE_STOCK.get());
    }

    /** Price multiplier of a resource in this village, in thousandths (1000 = normal price). */
    public static long priceMultiplier(VillageEconomy village, ResourceLocation resource) {
        return priceMultiplier(village, resource, village.getStock(resource));
    }

    /**
     * Price multiplier for a given stock instead of the current one: used to price a player trade lot by lot,
     * as the stock goes down (purchases) or up (sales) with each lot (step 11).
     */
    public static long priceMultiplier(VillageEconomy village, ResourceLocation resource, long stock) {
        long reference = referenceStock(village, resource);
        long max = Config.MAX_PRICE_PERCENT.getAsInt() * 10L;
        long min = Config.MIN_PRICE_PERCENT.getAsInt() * 10L;
        if (stock <= reference) {
            return max - Math.multiplyExact(max - NORMAL, stock) / reference;
        }
        long glutRange = Math.multiplyExact(reference, Config.GLUT_STOCK_RATIO.getAsInt() - 1L);
        long above = Math.min(stock - reference, glutRange);
        return NORMAL - Math.multiplyExact(NORMAL - min, above) / glutRange;
    }
}
