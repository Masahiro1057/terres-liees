package fr.terresliees.economy;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import fr.terresliees.Config;
import net.minecraft.resources.ResourceLocation;

/**
 * Rules of phase 2, step 5: what a village produces each day.
 * Each worker of a producing job (config: production.jobSpecialties) produces a fixed amount per day,
 * spread over the village's natural resources of the job's specialty, in proportion to their abundance.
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

    /**
     * Computes the daily productions of a village.
     *
     * @param naturalResources the village's natural resources (resource -> abundance)
     * @param workers          number of producing workers per specialty
     */
    public static List<Production> computeProductions(Map<ResourceLocation, Long> naturalResources,
                                                      Map<Specialty, Integer> workers) {
        long unitsPerWorker = Config.UNITS_PER_WORKER_PER_DAY.getAsInt();
        Map<Specialty, Map<ResourceLocation, Long>> groups = SpecialtyRules.groupBySpecialty(naturalResources);

        Map<ResourceLocation, Long> amounts = new LinkedHashMap<>();
        workers.forEach((specialty, count) -> {
            Map<ResourceLocation, Long> resources = groups.get(specialty);
            if (resources == null || resources.isEmpty()) {
                return; // no land resource for these workers: they produce nothing
            }
            split(unitsPerWorker * count, resources).forEach((resource, amount) -> amounts.merge(resource, amount, Long::sum));
        });

        List<Production> productions = new ArrayList<>();
        amounts.forEach((resource, amount) -> {
            if (amount > 0) {
                productions.add(new Production(resource, amount));
            }
        });
        return productions;
    }

    /**
     * Splits {@code total} between the resources in proportion to their weight, in whole numbers,
     * with the "largest remainder" method: everyone first gets the rounded-down share, then the units
     * left over go one by one to the resources that lost the most in the rounding.
     * The result always adds up to exactly {@code total}.
     *
     * Example: 16 split between weights 1, 1, 1 gives 5, 5, 5 (15), then the last unit goes to the first: 6, 5, 5.
     */
    static Map<ResourceLocation, Long> split(long total, Map<ResourceLocation, Long> weights) {
        long weightSum = weights.values().stream().mapToLong(Long::longValue).sum();
        Map<ResourceLocation, Long> result = new LinkedHashMap<>();
        if (weightSum <= 0 || total <= 0) {
            return result;
        }

        Map<ResourceLocation, Long> remainders = new LinkedHashMap<>();
        long given = 0;
        for (Map.Entry<ResourceLocation, Long> entry : weights.entrySet()) {
            long exact = total * entry.getValue(); // the share is exact / weightSum
            long share = exact / weightSum;
            result.put(entry.getKey(), share);
            remainders.put(entry.getKey(), exact % weightSum);
            given += share;
        }

        long leftOver = total - given; // always smaller than the number of resources
        List<ResourceLocation> byRemainder = new ArrayList<>(remainders.keySet());
        // Stable sort: on equal remainders, the input order (most abundant first) wins.
        byRemainder.sort(Comparator.comparing(remainders::get, Comparator.reverseOrder()));
        for (int i = 0; i < leftOver; i++) {
            result.merge(byRemainder.get(i), 1L, Long::sum);
        }
        return result;
    }
}
