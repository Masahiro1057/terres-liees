package fr.terresliees.economy;

/**
 * GDP check of one village for one day (phase 2, step 12): GDP measured by production must equal GDP measured by
 * incomes, to the unit (everything is a whole number, so the tolerated gap is 0).
 *
 * <pre>
 * income GDP      = producers' income + treasury margin
 * producers' income = production pay due to producers (paid + unpaid), minimum income aid included
 * treasury margin = value of what entered the stocks - purchase price - minimum income aid
 * </pre>
 *
 * No term is computed as "the rest": the value entering the stocks is recorded as the goods are added, the purchase
 * price is the domestic price rule applied to those goods, and the producers' income is what the pay day recorded.
 * The two are only equal if the pay split exactly the purchase price (no rounding loss, same workers and quantities)
 * and if what entered the stocks is what the production GDP valued. Transfers are left out: taxes, salaries of
 * non-producers, households' rent, food and spending, and trades with players or other villages.
 *
 * @param productionGdp  value of the day's production at base value (step 7)
 * @param producerIncome production pay due to producers, recorded by the pay day
 * @param stockValueIn   base value of the units added to the stocks, recorded as they were added
 * @param purchasePrice  domestic price rule applied once to the goods that entered the stocks
 * @param subsidies      minimum income aid, recorded when granted
 */
public record GdpCheck(long productionGdp, long producerIncome, long stockValueIn, long purchasePrice, long subsidies) {

    public long treasuryMargin() {
        return Math.subtractExact(Math.subtractExact(stockValueIn, purchasePrice), subsidies);
    }

    public long incomeGdp() {
        return Math.addExact(producerIncome, treasuryMargin());
    }

    /** Production GDP minus income GDP: 0 when the accounts are right. */
    public long gap() {
        return Math.subtractExact(productionGdp, incomeGdp());
    }

    public boolean ok() {
        return gap() == 0;
    }
}
