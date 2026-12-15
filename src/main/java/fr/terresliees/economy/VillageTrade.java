package fr.terresliees.economy;

import fr.terresliees.diplomacy.RelationRules;
import net.minecraft.resources.ResourceLocation;

/**
 * Trade between two villages (phase 2, step 6). Between villages, money is only a number:
 * the seller's treasury goes up, the buyer's goes down, and the goods move the other way.
 *
 * A trade is all or nothing: everything is checked before anything changes, so a trade can never
 * stop half way (goods delivered but not paid, or the reverse). Money is never created nor destroyed:
 * the total money of all villages is the same before and after a trade.
 *
 * Real emeralds only appear in trades with the player (trading post, step 11).
 */
public final class VillageTrade {

    public enum Result {
        SUCCESS,
        SAME_VILLAGE,
        INVALID_AMOUNT,
        NOT_ENOUGH_STOCK,
        NOT_ENOUGH_MONEY,
        /** The amounts are too large to be represented (overflow). */
        TOO_LARGE,
        /** Embargo or conflict between the two villages (phase 3, step 6). */
        EMBARGO
    }

    private VillageTrade() {
    }

    /**
     * The seller sells {@code amount} units of {@code resource} to the buyer at {@code unitPrice} each.
     * Prices are chosen by the caller (they come in steps 9 and 10).
     */
    public static Result trade(VillageEconomy seller, VillageEconomy buyer, ResourceLocation resource,
                               long amount, long unitPrice) {
        if (seller.getId().equals(buyer.getId())) {
            return Result.SAME_VILLAGE;
        }
        if (amount <= 0 || unitPrice < 0) {
            return Result.INVALID_AMOUNT;
        }
        if (RelationRules.tradeBlocked(seller, buyer)) {
            return Result.EMBARGO;
        }

        // 1. Check everything first.
        long total;
        try {
            total = Math.multiplyExact(amount, unitPrice);
            Math.addExact(seller.getTreasury(), total);
            Math.addExact(buyer.getStock(resource), amount);
            Math.addExact(seller.getSoldToday(resource), amount);
        } catch (ArithmeticException e) {
            return Result.TOO_LARGE;
        }
        if (seller.getStock(resource) < amount) {
            return Result.NOT_ENOUGH_STOCK;
        }
        if (buyer.getTreasury() < total) {
            return Result.NOT_ENOUGH_MONEY;
        }

        // 2. Then move goods and money. None of these can fail any more.
        seller.removeStock(resource, amount);
        buyer.addStock(resource, amount);
        buyer.withdraw(total);
        seller.deposit(total);
        seller.recordSale(resource, amount); // demand for the seller's goods (step 10)
        RelationRules.onTrade(seller, buyer); // relations (phase 3, step 6)
        return Result.SUCCESS;
    }
}
