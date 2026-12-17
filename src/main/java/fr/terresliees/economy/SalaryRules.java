package fr.terresliees.economy;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import fr.terresliees.Config;
import net.minecraft.resources.ResourceLocation;

/**
 * Rules of phase 2, step 8: daily salaries, paid without any coins in inventories.
 *
 * The money goes round in a closed circuit: treasury -> salaries -> citizens' wallets -> rent, food and
 * spending -> treasury. What the citizens do not spend is saved in their wallet. During a pay day,
 * treasury + all wallets never changes: money is neither created nor destroyed.
 */
public final class SalaryRules {

    /**
     * What the pay day needs to know about one citizen (filled from MineColonies by VillageService,
     * or by hand in the tests).
     *
     * @param salary   daily pay: the job's salary, or for a producer the value of its production at the domestic
     *                 price (step 9). 0 for citizens without a job and children
     * @param producer whether the pay is for production (the treasury buying the goods) rather than a salary
     * @param hasHome  whether the citizen has a home, and so pays rent
     * @param adult    children earn nothing and pay nothing
     */
    public record CitizenPay(int citizenId, String name, ResourceLocation job, long salary, boolean producer,
                             boolean hasHome, boolean adult) {
    }

    /**
     * What happened on one pay day. {@code salariesPaid} includes {@code productionPurchases}, the part paid to
     * producers for their goods.
     */
    /**
     * What a pay day moved. {@code productionPayDue} is what producers earned for their production (paid or not:
     * if the treasury is short, the unpaid part is still their income), used by the GDP check (step 12);
     * {@code productionPurchases} is the part actually paid to them.
     */
    public record Day(long salariesDue, long salariesPaid, long productionPayDue, long productionPurchases, long rent,
                      long food, long spending, long inherited) {
        public long householdPayments() {
            return rent + food + spending;
        }
    }

    private SalaryRules() {
    }

    /** Base daily salary of a job (config: salaries.jobSalaries), or 0 for a citizen without a job. */
    public static long baseSalary(ResourceLocation job) {
        if (job == null) {
            return 0;
        }
        for (String entry : Config.JOB_SALARIES.get()) {
            String[] parts = entry.split("=");
            if (parts[0].trim().equals(job.toString())) {
                return Long.parseLong(parts[1].trim());
            }
        }
        return Config.DEFAULT_SALARY.get();
    }

    /** Salary with the experience bonus: base x (100 + bonus% x best skill level) / 100, rounded down. */
    public static long salary(long baseSalary, int bestSkillLevel) {
        long percent = 100L + (long) Config.EXPERIENCE_BONUS_PERCENT.getAsInt() * Math.max(0, bestSkillLevel);
        return Math.multiplyExact(baseSalary, percent) / 100;
    }

    /**
     * Runs one pay day for a village.
     *
     * @throws ArithmeticException if the amounts are too large to be represented
     */
    public static Day payDay(VillageEconomy village, List<CitizenPay> citizens) {
        // 1. The savings of citizens who are gone (dead, left) go back to the treasury.
        Set<Integer> present = new HashSet<>();
        citizens.forEach(citizen -> present.add(citizen.citizenId()));
        long inherited = 0;
        for (Integer citizenId : new ArrayList<>(village.getWallets().keySet())) {
            if (!present.contains(citizenId)) {
                inherited += village.takeFromWallet(citizenId, Long.MAX_VALUE);
            }
        }
        village.deposit(inherited);

        // 2. Salaries. If the treasury cannot pay everything, everyone gets the same share of their salary.
        long due = 0;
        long productionPayDue = 0;
        for (CitizenPay citizen : citizens) {
            due = Math.addExact(due, citizen.salary());
            if (citizen.producer()) {
                productionPayDue = Math.addExact(productionPayDue, citizen.salary());
            }
        }
        long available = Math.min(due, village.getTreasury());
        long[] pay = new long[citizens.size()];
        long paid = 0;
        for (int i = 0; i < citizens.size(); i++) {
            long salary = citizens.get(i).salary();
            pay[i] = available == due ? salary : Math.multiplyExact(salary, available) / due;
            paid += pay[i];
        }
        village.withdraw(paid); // paid <= available <= treasury, so this always succeeds
        long productionPurchases = 0;
        for (int i = 0; i < citizens.size(); i++) {
            village.addToWallet(citizens.get(i).citizenId(), pay[i]);
            if (citizens.get(i).producer()) {
                productionPurchases += pay[i];
            }
        }

        // 3. Each adult pays rent (if housed) and food, then spends part of what is left. All back to the treasury.
        long rent = 0;
        long food = 0;
        long spending = 0;
        long spendingPercent = Config.SPENDING_PERCENT.getAsInt();
        for (CitizenPay citizen : citizens) {
            if (!citizen.adult()) {
                continue;
            }
            int id = citizen.citizenId();
            if (citizen.hasHome()) {
                rent += village.takeFromWallet(id, Config.RENT_PER_DAY.get());
            }
            food += village.takeFromWallet(id, Config.FOOD_PER_DAY.get());
            spending += village.takeFromWallet(id, Math.multiplyExact(village.getWallet(id), spendingPercent) / 100);
        }
        village.deposit(rent + food + spending);

        Day day = new Day(due, paid, productionPayDue, productionPurchases, rent, food, spending, inherited);
        village.recordSalaries(paid, due - paid, day.householdPayments(), productionPurchases);
        return day;
    }

    /** Total money of a village: treasury plus all the citizens' savings. Constant during a pay day. */
    public static long totalMoney(VillageEconomy village) {
        long total = village.getTreasury();
        for (Map.Entry<Integer, Long> wallet : village.getWallets().entrySet()) {
            total = Math.addExact(total, wallet.getValue());
        }
        return total;
    }

    /**
     * A citizen died (phase 3, step 4): all its savings go back to the treasury now. The money only moves from the
     * wallet to the treasury, so treasury + wallets does not change.
     *
     * @return the amount returned
     */
    public static long returnSavings(VillageEconomy village, int citizenId) {
        long savings = village.takeFromWallet(citizenId, Long.MAX_VALUE);
        if (savings > 0) {
            village.deposit(savings);
        }
        return savings;
    }

    /**
     * Labour of the starter workshop (phase 3, step 9d): the treasury pays the amount into the workers' wallets,
     * shared evenly (the first ones get the remainder). Money only moves, so treasury + wallets does not change.
     * Nothing is paid without workers or if the treasury cannot pay it all.
     *
     * @return true if it was paid
     */
    public static boolean payWork(VillageEconomy village, long amount, List<Integer> workers) {
        if (amount <= 0) {
            return true;
        }
        if (workers.isEmpty() || !village.withdraw(amount)) {
            return false;
        }
        long share = amount / workers.size();
        long remainder = amount % workers.size();
        for (int i = 0; i < workers.size(); i++) {
            village.addToWallet(workers.get(i), share + (i < remainder ? 1 : 0));
        }
        return true;
    }
}
