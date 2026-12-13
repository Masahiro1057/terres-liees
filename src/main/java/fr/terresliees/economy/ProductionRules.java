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

    /** Units one worker produces in a day, rounded down to a whole number. */
    public static long workerUnits(double toolFactor, double foodFactor) {
        return (long) Math.floor(Config.UNITS_PER_WORKER_PER_DAY.getAsInt() * toolFactor * foodFactor);
    }

    /**
     * Computes the daily productions of a village.
     *
     * @param naturalResources the village's natural resources (resource -> abundance)
     * @param unitsBySpecialty units produced per day by all the workers of each specialty (see workerUnits)
     */
    public static List<Production> computeProductions(Map<ResourceLocation, Long> naturalResources,
                                                      Map<Specialty, Long> unitsBySpecialty) {
        Map<Specialty, Map<ResourceLocation, Long>> groups = SpecialtyRules.groupBySpecialty(naturalResources);

        Map<ResourceLocation, Long> amounts = new LinkedHashMap<>();
        unitsBySpecialty.forEach((specialty, units) -> {
            Map<ResourceLocation, Long> resources = groups.get(specialty);
            if (resources == null || resources.isEmpty()) {
                return; // no land resource for these workers: they produce nothing
            }
            split(units, resources).forEach((resource, amount) -> amounts.merge(resource, amount, Long::sum));
        });

        List<Production> productions = new ArrayList<>();
        amounts.forEach((resource, amount) -> {
            if (amount > 0) {
                productions.add(new Production(resource, amount));
            }
        });
        return productions;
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
