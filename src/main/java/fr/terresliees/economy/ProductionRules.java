package fr.terresliees.economy;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import fr.terresliees.Config;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TieredItem;

/**
 * Rules of phase 2, step 5: what a village produces each day.
 * Each worker of a producing job (config: production.jobSpecialties) produces a daily amount that depends
 * on its tool (required, better tools produce more) and on how well fed it is. The amounts of all workers
 * of a specialty are spread over the village's natural resources of that specialty, in proportion to their abundance.
 * All amounts are whole numbers and nothing is lost to rounding: the total is always exact.
 */
public final class ProductionRules {

    private ProductionRules() {
    }

    /** Job id (e.g. minecolonies:lumberjack) -> the specialty whose resources this job produces. */
    public static Map<ResourceLocation, Specialty> jobSpecialties() {
        Map<ResourceLocation, Specialty> result = new HashMap<>();
        for (String entry : Config.JOB_SPECIALTIES.get()) {
            String[] parts = entry.split("=");
            result.put(ResourceLocation.parse(parts[0].trim()), Specialty.fromName(parts[1].trim()));
        }
        return result;
    }

    /** Job id -> the tool tag a worker of this job needs. Jobs that are not in the map need no tool. */
    public static Map<ResourceLocation, TagKey<Item>> jobTools() {
        Map<ResourceLocation, TagKey<Item>> result = new HashMap<>();
        for (String entry : Config.JOB_TOOLS.get()) {
            String[] parts = entry.split("=");
            result.put(ResourceLocation.parse(parts[0].trim()),
                    TagKey.create(Registries.ITEM, ResourceLocation.parse(parts[1].trim())));
        }
        return result;
    }

    /**
     * Production multiplier given by the best matching tool of the inventory, or 0 if there is none.
     * A null {@code requiredTool} means the job needs no tool: the multiplier is then 1.
     */
    public static double toolFactor(List<ItemStack> inventory, TagKey<Item> requiredTool) {
        if (requiredTool == null) {
            return 1.0;
        }
        Map<ResourceLocation, Double> tierMultipliers = readTierMultipliers();
        double best = 0;
        for (ItemStack stack : inventory) {
            if (!stack.isEmpty() && stack.is(requiredTool)) {
                best = Math.max(best, tierMultiplier(stack, tierMultipliers));
            }
        }
        return best;
    }

    /** Multiplier of a tool's quality, recognised by its tier's "incorrect for" block tag. 1 if it has no tier. */
    private static double tierMultiplier(ItemStack tool, Map<ResourceLocation, Double> tierMultipliers) {
        if (tool.getItem() instanceof TieredItem tiered) {
            ResourceLocation tierTag = tiered.getTier().getIncorrectBlocksForDrops().location();
            return tierMultipliers.getOrDefault(tierTag, 1.0);
        }
        return 1.0;
    }

    /**
     * Production factor from a worker's MineColonies saturation (0 to 20): 1 when well fed, lower when hungry
     * (proportional, but never under hungryMinFactor), 0 when starving.
     */
    public static double foodFactor(double saturation) {
        if (saturation <= 0) {
            return 0;
        }
        double factor = Math.min(1.0, saturation / Config.WELL_FED_SATURATION.get());
        return Math.max(factor, Config.HUNGRY_MIN_FACTOR.get());
    }

    /** Units one worker (not an elder) produces in a day, rounded down to a whole number. */
    public static long workerUnits(double toolFactor, double foodFactor) {
        return workerUnits(toolFactor, foodFactor, 1.0);
    }

    /** Units one worker produces in a day, rounded down; ageFactor is below 1 for elders (phase 3, step 3). */
    public static long workerUnits(double toolFactor, double foodFactor, double ageFactor) {
        return workerUnits(toolFactor, foodFactor, ageFactor, 1.0);
    }

    /** Same, with the level factor of the worker's workplace (phase 3, step 9b). */
    public static long workerUnits(double toolFactor, double foodFactor, double ageFactor, double levelFactor) {
        return (long) Math.floor(Config.UNITS_PER_WORKER_PER_DAY.getAsInt() * toolFactor * foodFactor * ageFactor
                * levelFactor + 1e-9);
    }

    /** What the season leaves of a worker's production in this village: only farmers feel it (season.SeasonRules). */
    public static double seasonFactor(VillageEconomy village, Specialty specialty) {
        return specialty == Specialty.FARMING ? village.getFarmingPercent() / 100.0 : 1.0;
    }

    /** 1 + production.levelBonusPercent / 100 for each level of the workplace above 1 (phase 3, step 9b). */
    public static double levelFactor(int buildingLevel) {
        return 1.0 + Config.LEVEL_BONUS_PERCENT.getAsInt() * Math.max(0, buildingLevel - 1) / 100.0;
    }

    /**
     * Computes the daily productions of a village.
     *
     * @param naturalResources the village's natural resources (resource -> abundance)
     * @param unitsBySpecialty units produced per day by all the workers of each specialty (see workerUnits)
     */
    public static List<Production> computeProductions(Map<ResourceLocation, Long> naturalResources,
                                                      Map<Specialty, Long> unitsBySpecialty) {
        Map<ResourceLocation, Long> amounts = new LinkedHashMap<>();
        productionsBySpecialty(naturalResources, unitsBySpecialty).values()
                .forEach(resources -> resources.forEach((resource, amount) -> amounts.merge(resource, amount, Long::sum)));

        List<Production> productions = new ArrayList<>();
        amounts.forEach((resource, amount) -> {
            if (amount > 0) {
                productions.add(new Production(resource, amount));
            }
        });
        return productions;
    }

    /**
     * Daily pay of each producing worker for its production (phase 2, step 9), before the minimum income.
     * <ol>
     *   <li>The base value of the whole day's production is added up, all specialties together.</li>
     *   <li>The domestic price is applied once to that total: this is what the treasury pays for the day.
     *       Applying it to the total rather than item by item avoids losing the rounding of every unit.</li>
     *   <li>That amount is split between the specialties in proportion to the base value they produced, then
     *       between each specialty's workers in proportion to the units each of them produced. Both splits use
     *       the largest remainder method, so exactly the whole amount is paid.</li>
     * </ol>
     * A worker who produced nothing (no tool, starving, no land resource) gets 0 here; see {@link #withMinimumIncome}.
     *
     * @return citizen id -> pay, with an entry (possibly 0) for every producing worker
     */
    public static Map<Integer, Long> productionPay(List<WorkerOutput> workers, Map<ResourceLocation, Long> naturalResources) {
        return productionPay(workers, naturalResources, null);
    }

    /**
     * Same, with the village's supply and demand (step 10): each resource is valued at its base value times the
     * village's price multiplier. The domestic floor is still computed on the base value. {@code village} may
     * be null for reference prices.
     */
    public static Map<Integer, Long> productionPay(List<WorkerOutput> workers, Map<ResourceLocation, Long> naturalResources,
                                                   VillageEconomy village) {
        Map<Integer, Long> pay = new LinkedHashMap<>();
        Map<Specialty, Long> unitsBySpecialty = new LinkedHashMap<>();
        for (WorkerOutput worker : workers) {
            pay.put(worker.citizenId(), 0L);
            unitsBySpecialty.merge(worker.specialty(), worker.units(), Long::sum);
        }

        // 1. Value produced by each specialty (with the market multiplier, in thousandths), and in total.
        Map<Specialty, Long> valueBySpecialty = new LinkedHashMap<>();
        long totalValueMilli = 0;
        long totalBaseValue = 0;
        for (var entry : productionsBySpecialty(naturalResources, unitsBySpecialty).entrySet()) {
            long valueMilli = 0;
            for (Map.Entry<ResourceLocation, Long> production : entry.getValue().entrySet()) {
                long baseValue = Math.multiplyExact(production.getValue(), ValueRules.baseValue(production.getKey()));
                long multiplier = village == null ? MarketRules.NORMAL : MarketRules.priceMultiplier(village, production.getKey());
                valueMilli = Math.addExact(valueMilli, Math.multiplyExact(baseValue, multiplier));
                totalBaseValue = Math.addExact(totalBaseValue, baseValue);
            }
            valueBySpecialty.put(entry.getKey(), valueMilli);
            totalValueMilli = Math.addExact(totalValueMilli, valueMilli);
        }

        // 2. The domestic price, applied once to the total.
        long dayPay = PriceRules.domesticValueMilli(totalValueMilli, totalBaseValue);

        // 3. Split between specialties, then between workers.
        split(dayPay, valueBySpecialty).forEach((specialty, specialtyPay) -> {
            Map<Integer, Long> unitsByWorker = new LinkedHashMap<>();
            for (WorkerOutput worker : workers) {
                if (worker.specialty() == specialty) {
                    unitsByWorker.merge(worker.citizenId(), worker.units(), Long::sum);
                }
            }
            split(specialtyPay, unitsByWorker).forEach((citizenId, amount) -> pay.merge(citizenId, amount, Long::sum));
        });
        return pay;
    }

    /**
     * Total aid paid by the treasury to raise producers to the minimum daily income: for each producer below it,
     * the difference. Recorded for the GDP check (step 12): it raises producers' income and lowers the treasury's
     * margin by the same amount.
     */
    public static long minimumIncomeTopUps(Map<Integer, Long> productionPay) {
        long minimum = Config.MIN_PRODUCER_INCOME.get();
        long total = 0;
        for (long pay : productionPay.values()) {
            if (pay < minimum) {
                total = Math.addExact(total, minimum - pay);
            }
        }
        return total;
    }

    /** Raises every producer's pay to at least the minimum daily income (config: salaries.minProducerIncome). */
    public static Map<Integer, Long> withMinimumIncome(Map<Integer, Long> productionPay) {
        long minimum = Config.MIN_PRODUCER_INCOME.get();
        Map<Integer, Long> result = new LinkedHashMap<>();
        productionPay.forEach((citizenId, pay) -> result.put(citizenId, Math.max(pay, minimum)));
        return result;
    }

    /**
     * What each specialty produces per day: its units split over the village's natural resources of that
     * specialty, in proportion to their abundance. Specialties without land resources produce nothing.
     */
    public static Map<Specialty, Map<ResourceLocation, Long>> productionsBySpecialty(
            Map<ResourceLocation, Long> naturalResources, Map<Specialty, Long> unitsBySpecialty) {
        Map<Specialty, Map<ResourceLocation, Long>> groups = SpecialtyRules.groupBySpecialty(naturalResources);
        Map<Specialty, Map<ResourceLocation, Long>> result = new LinkedHashMap<>();
        unitsBySpecialty.forEach((specialty, units) -> {
            Map<ResourceLocation, Long> resources = groups.get(specialty);
            if (resources != null && !resources.isEmpty()) {
                result.put(specialty, split(units, resources));
            }
        });
        return result;
    }

    private static Map<ResourceLocation, Double> readTierMultipliers() {
        Map<ResourceLocation, Double> result = new HashMap<>();
        for (String entry : Config.TOOL_TIER_MULTIPLIERS.get()) {
            String[] parts = entry.split("=");
            result.put(ResourceLocation.parse(parts[0].trim()), Double.parseDouble(parts[1].trim()));
        }
        return result;
    }

    /**
     * Splits {@code total} between the keys in proportion to their weight, in whole numbers, with the
     * "largest remainder" method: everyone first gets the rounded-down share, then the units left over go
     * one by one to the keys that lost the most in the rounding. The result always adds up to exactly
     * {@code total}. Used to split units between resources and money between workers.
     *
     * Example: 16 split between weights 1, 1, 1 gives 5, 5, 5 (15), then the last unit goes to the first: 6, 5, 5.
     *
     * @throws ArithmeticException if the amounts are too large to be represented
     */
    static <K> Map<K, Long> split(long total, Map<K, Long> weights) {
        long weightSum = weights.values().stream().mapToLong(Long::longValue).sum();
        Map<K, Long> result = new LinkedHashMap<>();
        if (weightSum <= 0 || total <= 0) {
            return result;
        }

        Map<K, Long> remainders = new LinkedHashMap<>();
        long given = 0;
        for (Map.Entry<K, Long> entry : weights.entrySet()) {
            long exact = Math.multiplyExact(total, entry.getValue()); // the share is exact / weightSum
            long share = exact / weightSum;
            result.put(entry.getKey(), share);
            remainders.put(entry.getKey(), exact % weightSum);
            given += share;
        }

        long leftOver = total - given; // always smaller than the number of keys
        List<K> byRemainder = new ArrayList<>(remainders.keySet());
        // Stable sort: on equal remainders, the input order wins.
        byRemainder.sort(Comparator.comparing(remainders::get, Comparator.reverseOrder()));
        for (int i = 0; i < leftOver; i++) {
            result.merge(byRemainder.get(i), 1L, Long::sum);
        }
        return result;
    }
}
