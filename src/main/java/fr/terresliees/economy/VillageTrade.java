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

    /**
     * Exchange of goods both ways (phase 3, step 7): village a gives amountA of resourceA (worth valueA) to b, b gives
     * amountB of resourceB (worth valueB) to a, and only the difference of value moves, from the side that receives
     * more value. Checks everything first (stocks, money, embargo, overflow), then applies everything, or nothing.
     */
    public static Result swap(VillageEconomy a, ResourceLocation resourceA, long amountA, long valueA,
                              VillageEconomy b, ResourceLocation resourceB, long amountB, long valueB) {
        if (a.getId().equals(b.getId())) {
            return Result.SAME_VILLAGE;
        }
        if (amountA <= 0 || amountB <= 0 || valueA < 0 || valueB < 0) {
            return Result.INVALID_AMOUNT;
        }
        if (RelationRules.tradeBlocked(a, b)) {
            return Result.EMBARGO;
        }
        VillageEconomy payer = valueA >= valueB ? b : a;
        VillageEconomy payee = valueA >= valueB ? a : b;
        long difference = Math.abs(valueA - valueB);
        try {
            Math.addExact(payee.getTreasury(), difference);
            Math.addExact(b.getStock(resourceA), amountA);
            Math.addExact(a.getStock(resourceB), amountB);
            Math.addExact(a.getSoldToday(resourceA), amountA);
            Math.addExact(b.getSoldToday(resourceB), amountB);
        } catch (ArithmeticException e) {
            return Result.TOO_LARGE;
        }
        if (a.getStock(resourceA) < amountA || b.getStock(resourceB) < amountB) {
            return Result.NOT_ENOUGH_STOCK;
        }
        if (payer.getTreasury() < difference) {
            return Result.NOT_ENOUGH_MONEY;
        }
        a.removeStock(resourceA, amountA);
        b.addStock(resourceA, amountA);
        b.removeStock(resourceB, amountB);
        a.addStock(resourceB, amountB);
        if (difference > 0) {
            payer.withdraw(difference);
            payee.deposit(difference);
        }
        a.recordSale(resourceA, amountA);
        b.recordSale(resourceB, amountB);
        RelationRules.onTrade(a, b);
        return Result.SUCCESS;
    }

    /**
     * Money only, from one village to another (phase 3, step 7: contract penalties), never more than the payer's
     * treasury holds, so no treasury goes below zero and no money is created.
     *
     * @return the amount actually paid
     */
    public static long payPenalty(VillageEconomy payer, VillageEconomy payee, long amount) {
        if (amount <= 0 || payer.getId().equals(payee.getId())) {
            return 0;
        }
        long paid = Math.min(amount, payer.getTreasury());
        try {
            Math.addExact(payee.getTreasury(), paid);
        } catch (ArithmeticException e) {
            return 0;
        }
        if (paid > 0) {
            payer.withdraw(paid);
            payee.deposit(paid);
        }
        return paid;
    }
}
