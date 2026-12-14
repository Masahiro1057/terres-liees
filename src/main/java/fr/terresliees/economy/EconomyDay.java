package fr.terresliees.economy;

import fr.terresliees.TerresLiees;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One economy day of one village, in order: production into the stocks (step 5), GDP and taxes (step 7), pay day
 * with production pay (steps 8 and 9), then the GDP check (step 12). It does not read MineColonies: the workers and
 * citizens are given, so GameTests can run several days on a test village. {@link DailyEconomy} builds them from
 * the colony and runs each missed day in full, one after the other.
 */
public final class EconomyDay {

    /** What one day did. */
    public record Result(long unitsProduced, long gdp, long taxes, SalaryRules.Day pay, GdpCheck check) {
    }

    private EconomyDay() {
    }

    /** Runs {@code days} days one after the other (catching up after the server was off). */
    public static List<Result> run(VillageEconomy village, List<WorkerOutput> workers,
                                   List<SalaryRules.CitizenPay> citizens, int days) {
        List<Result> results = new ArrayList<>();
        for (int day = 0; day < days; day++) {
            results.add(runOneDay(village, workers, citizens));
        }
        return results;
    }

    /**
     * Runs one day.
     *
     * @param workers  producing workers and what each produces per day
     * @param citizens every citizen; producers are marked {@code producer}, their salary is replaced by their
     *                 production pay
     * @throws ArithmeticException if amounts are too large (the day is then only partly applied)
     */
    public static Result runOneDay(VillageEconomy village, List<WorkerOutput> workers,
                                   List<SalaryRules.CitizenPay> citizens) {
        // 1. Production, from the workers, into the stocks. The value entering the stocks is recorded here,
        //    movement by movement, for the GDP check.
        Map<Specialty, Long> unitsBySpecialty = new EnumMap<>(Specialty.class);
        for (WorkerOutput worker : workers) {
            unitsBySpecialty.merge(worker.specialty(), worker.units(), Math::addExact);
        }
        List<Production> productions = ProductionRules.computeProductions(village.getNaturalResources(), unitsBySpecialty);
        if (!productions.equals(village.getProductions())) {
            village.setProductions(productions);
        }
        Map<ResourceLocation, Long> enteredStock = new LinkedHashMap<>();
        long unitsProduced = 0;
        long stockValueIn = 0;
        for (Production production : village.getProductions()) {
            village.addStock(production.resource(), production.amountPerDay());
            enteredStock.merge(production.resource(), production.amountPerDay(), Math::addExact);
            unitsProduced = Math.addExact(unitsProduced, production.amountPerDay());
            stockValueIn = Math.addExact(stockValueIn,
                    Math.multiplyExact(production.amountPerDay(), ValueRules.baseValue(production.resource())));
        }

        // 2. GDP by production, and taxes (money created for now: see docs/projet.md).
        long gdp = ValueRules.dailyGdp(village.getProductions());
        long taxes = ValueRules.dailyTaxes(gdp);
        village.deposit(taxes);
        village.recordDay(gdp, taxes);

        // 3. Production pay at today's market prices, raised to the minimum income; the aid is recorded.
        Map<Integer, Long> rawPay = ProductionRules.productionPay(workers, village.getNaturalResources(), village);
        long subsidies = ProductionRules.minimumIncomeTopUps(rawPay);
        Map<Integer, Long> pay = ProductionRules.withMinimumIncome(rawPay);
        // The purchase price by the rule, on what entered the stocks (same moment, so same market prices).
        long purchasePrice = purchasePrice(village, enteredStock);

        // 4. Pay day: salaries and production pay, then households pay back rent, food and spending.
        SalaryRules.Day payDay = SalaryRules.payDay(village, withProductionPay(citizens, pay));

        // 5. GDP check: production GDP must equal income GDP, to the unit.
        GdpCheck check = new GdpCheck(gdp, payDay.productionPayDue(), stockValueIn, purchasePrice, subsidies);
        village.recordGdpCheck(check.producerIncome(), check.treasuryMargin());
        if (!check.ok()) {
            TerresLiees.LOGGER.warn("GDP check failed for village {}: production GDP {}, income GDP {} (producers {}, "
                            + "treasury margin {} = stock value {} - purchase price {} - minimum income aid {}), gap {}",
                    village.getName(), check.productionGdp(), check.incomeGdp(), check.producerIncome(),
                    check.treasuryMargin(), check.stockValueIn(), check.purchasePrice(), check.subsidies(), check.gap());
        }
        return new Result(unitsProduced, gdp, taxes, payDay, check);
    }

    /**
     * Domestic price rule applied once to goods: their value with today's market multiplier, in thousandths, priced
     * at the domestic percentage with the floor on their base value (the same rule as the production pay, step 9).
     */
    static long purchasePrice(VillageEconomy village, Map<ResourceLocation, Long> goods) {
        long valueMilli = 0;
        long baseValue = 0;
        for (Map.Entry<ResourceLocation, Long> entry : goods.entrySet()) {
            long base = Math.multiplyExact(entry.getValue(), ValueRules.baseValue(entry.getKey()));
            valueMilli = Math.addExact(valueMilli, Math.multiplyExact(base, MarketRules.priceMultiplier(village, entry.getKey())));
            baseValue = Math.addExact(baseValue, base);
        }
        return PriceRules.domesticValueMilli(valueMilli, baseValue);
    }

    /** The citizens with each producer's salary replaced by their production pay (0 if they have none). */
    public static List<SalaryRules.CitizenPay> withProductionPay(List<SalaryRules.CitizenPay> citizens,
                                                                 Map<Integer, Long> productionPay) {
        List<SalaryRules.CitizenPay> result = new ArrayList<>();
        for (SalaryRules.CitizenPay citizen : citizens) {
            if (citizen.producer()) {
                result.add(new SalaryRules.CitizenPay(citizen.citizenId(), citizen.name(), citizen.job(),
                        productionPay.getOrDefault(citizen.citizenId(), 0L), true, citizen.hasHome(), citizen.adult()));
            } else {
                result.add(citizen);
            }
        }
        return result;
    }
}
