package fr.terresliees.virtual;

import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import fr.terresliees.Config;
import fr.terresliees.economy.CraftingRules;
import fr.terresliees.economy.Production;
import fr.terresliees.economy.ProductionRules;
import fr.terresliees.economy.Specialty;
import fr.terresliees.governor.NeedsRules;
import fr.terresliees.population.ConsumptionRules;
import net.minecraft.resources.ResourceLocation;

/**
 * Specialised virtual villages (before phase 4, step 0b): a village makes a lot of what its land is good for and too
 * little of something else, so that villages need each other. Two config lists, by specialty:
 * <ul>
 *   <li>{@code virtualVillages.specialization.autonomy}: a job only covers a share of the village's daily consumption
 *       of a need. Just enough of its workers are kept, at a reduced yield; the others take the surplus job;</li>
 *   <li>{@code virtualVillages.specialization.jobMoves}: a share of the workers of a job take another one.</li>
 * </ul>
 * The number of workers never changes. Applied once, when the village is created. No world access.
 */
public final class VirtualSpecialization {

    /** {@code SPECIALTY|job|need=percent|surplus job}. */
    public record Autonomy(Specialty specialty, ResourceLocation job, NeedsRules.NeedCategory need, int percent,
                           ResourceLocation surplusJob) {
        public static Autonomy parse(String text) {
            String[] parts = text.split("\\|");
            Specialty specialty = parts.length == 4 ? readSpecialty(parts[0]) : null;
            ResourceLocation job = specialty == null ? null : ResourceLocation.tryParse(parts[1].trim());
            ResourceLocation surplusJob = specialty == null ? null : ResourceLocation.tryParse(parts[3].trim());
            if (job == null || surplusJob == null) {
                return null;
            }
            List<NeedsRules.NeedCategory> need = NeedsRules.parse(List.of(parts[2]));
            if (need.isEmpty() || need.get(0).perInhabitant() < 0 || need.get(0).perInhabitant() > 1000) {
                return null;
            }
            return new Autonomy(specialty, job, need.get(0), (int) Math.round(need.get(0).perInhabitant()), surplusJob);
        }
    }

    /** {@code SPECIALTY|job>job=percent}; the number of workers is rounded to the nearest. */
    public record JobMove(Specialty specialty, ResourceLocation from, ResourceLocation to, int percent) {
        public static JobMove parse(String text) {
            String[] parts = text.split("[|>=]");
            Specialty specialty = parts.length == 4 ? readSpecialty(parts[0]) : null;
            ResourceLocation from = specialty == null ? null : ResourceLocation.tryParse(parts[1].trim());
            ResourceLocation to = specialty == null ? null : ResourceLocation.tryParse(parts[2].trim());
            if (from == null || to == null) {
                return null;
            }
            try {
                int percent = Integer.parseInt(parts[3].trim());
                return percent < 0 || percent > 100 ? null : new JobMove(specialty, from, to, percent);
            } catch (NumberFormatException e) {
                return null;
            }
        }
    }

    /** The profile with its specialised jobs, and the yield (percent) of the jobs whose land is poor. */
    public record Result(VirtualProfile profile, Map<ResourceLocation, Integer> yields) {
    }

    private VirtualSpecialization() {
    }

    private static Specialty readSpecialty(String name) {
        for (Specialty specialty : Specialty.values()) {
            if (specialty != Specialty.NONE && specialty.name().equals(name.trim())) {
                return specialty;
            }
        }
        return null;
    }

    /** The profile's workers for a village of this specialty, population and land. */
    public static Result apply(VirtualProfile profile, Specialty specialty, int population,
                               Map<ResourceLocation, Long> resources) {
        return apply(profile, specialty, population, resources, 100);
    }

    /**
     * Same, in a world with seasons: farmers make this percentage of their production on average over the year
     * (season.SeasonRules.plannedFarmingPercent), so more of them are kept to cover the same share of the food.
     */
    public static Result apply(VirtualProfile profile, Specialty specialty, int population,
                               Map<ResourceLocation, Long> resources, int farmingPercent) {
        Map<ResourceLocation, Integer> jobs = new LinkedHashMap<>(profile.jobs());
        Map<ResourceLocation, Integer> yields = new LinkedHashMap<>();
        if (Config.VIRTUAL_SPECIALIZED.getAsBoolean()) {
            for (String text : Config.VIRTUAL_JOB_MOVES.get()) {
                JobMove move = JobMove.parse(text);
                if (move != null && move.specialty() == specialty) {
                    int workers = jobs.getOrDefault(move.from(), 0);
                    moveWorkers(jobs, move.from(), move.to(), Math.round(workers * move.percent() / 100f));
                }
            }
            for (String text : Config.VIRTUAL_AUTONOMY.get()) {
                Autonomy autonomy = Autonomy.parse(text);
                if (autonomy != null && autonomy.specialty() == specialty) {
                    limit(autonomy, jobs, yields, population, resources, farmingPercent);
                }
            }
        }
        return new Result(new VirtualProfile(profile.name(), profile.minPopulation(), profile.maxPopulation(),
                profile.minTradingPost(), profile.maxTradingPost(), profile.treasury(), jobs), yields);
    }

    /** Keeps the fewest workers, at the lowest yield, that cover the wanted share; all of them if even that is too few. */
    private static void limit(Autonomy autonomy, Map<ResourceLocation, Integer> jobs, Map<ResourceLocation, Integer> yields,
                              int population, Map<ResourceLocation, Long> resources, int farmingPercent) {
        int workers = jobs.getOrDefault(autonomy.job(), 0);
        double wanted = dailyConsumption(autonomy.need(), population) * autonomy.percent() / 100;
        int kept = 0;
        while (kept < workers && supply(autonomy, jobs, kept, 100, resources, farmingPercent) < wanted) {
            kept++;
        }
        if (supply(autonomy, jobs, kept, 100, resources, farmingPercent) < wanted) {
            return; // the land gives too little anyway
        }
        int yield = 100;
        while (kept > 0 && yield > 1 && supply(autonomy, jobs, kept, yield - 1, resources, farmingPercent) >= wanted) {
            yield--;
        }
        moveWorkers(jobs, autonomy.job(), autonomy.surplusJob(), workers - kept);
        if (kept > 0 && yield < 100) {
            yields.put(autonomy.job(), yield);
        }
    }

    private static double supply(Autonomy autonomy, Map<ResourceLocation, Integer> jobs, int workers, int yield,
                                 Map<ResourceLocation, Long> resources, int farmingPercent) {
        Map<ResourceLocation, Integer> tried = new LinkedHashMap<>(jobs);
        tried.put(autonomy.job(), workers);
        return dailySupply(autonomy.need(), tried, Map.of(autonomy.job(), yield), resources, farmingPercent);
    }

    private static void moveWorkers(Map<ResourceLocation, Integer> jobs, ResourceLocation from, ResourceLocation to, int count) {
        if (count <= 0 || from.equals(to)) {
            return;
        }
        jobs.merge(to, count, Integer::sum);
        jobs.computeIfPresent(from, (job, workers) -> workers > count ? workers - count : null);
    }

    /** Units of the need the inhabitants use each day (config needs and virtualVillages.extraConsumption). */
    public static double dailyConsumption(NeedsRules.NeedCategory need, int population) {
        return ConsumptionRules.virtualRates().stream()
                .filter(rate -> !rate.perProducer() && rate.category().key().equals(need.key()))
                .mapToDouble(rate -> rate.milliPerHead() * population / 1000.0).sum();
    }

    /**
     * Units of the need well-fed workers make each day: the matching productions, plus what craftsmen can make of the
     * rest (an estimate: each recipe is counted as if its craftsmen made nothing else).
     */
    public static double dailySupply(NeedsRules.NeedCategory need, Map<ResourceLocation, Integer> jobs,
                                     Map<ResourceLocation, Integer> yields, Map<ResourceLocation, Long> resources) {
        return dailySupply(need, jobs, yields, resources, 100);
    }

    /** Same, with farmers at this percentage of their production (season). */
    public static double dailySupply(NeedsRules.NeedCategory need, Map<ResourceLocation, Integer> jobs,
                                     Map<ResourceLocation, Integer> yields, Map<ResourceLocation, Long> resources,
                                     int farmingPercent) {
        Map<ResourceLocation, Specialty> jobSpecialties = ProductionRules.jobSpecialties();
        Map<Specialty, Long> units = new EnumMap<>(Specialty.class);
        jobs.forEach((job, workers) -> {
            Specialty specialty = jobSpecialties.get(job);
            if (specialty != null) {
                units.merge(specialty, workers * units(1.0, yields.getOrDefault(job, 100),
                        specialty == Specialty.FARMING ? farmingPercent / 100.0 : 1.0), Long::sum);
            }
        });
        List<Production> productions = ProductionRules.computeProductions(resources, units);
        double supply = amount(productions, need);
        for (CraftingRules.Recipe recipe : CraftingRules.recipes()) {
            int craftsmen = jobs.getOrDefault(recipe.job(), 0);
            // Cooking what already counts (raw fish, potatoes) adds nothing.
            boolean counted = recipe.inputs().stream().anyMatch(input -> productions.stream()
                    .anyMatch(production -> input.category().matches(production.resource()) && need.matches(production.resource())));
            if (craftsmen == 0 || counted || !need.matches(recipe.output())) {
                continue;
            }
            double crafts = craftsmen * CraftingRules.craftsFor(1.0, 1.0, 1.0);
            for (CraftingRules.Ingredient input : recipe.inputs()) {
                crafts = Math.min(crafts, amount(productions, input.category()) / input.count());
            }
            supply += crafts * recipe.outputCount();
        }
        return supply;
    }

    private static double amount(List<Production> productions, NeedsRules.NeedCategory category) {
        return productions.stream().filter(production -> category.matches(production.resource()))
                .mapToLong(Production::amountPerDay).sum();
    }

    /** Units of one virtual worker a day, with its food factor, the yield (percent) of its job and the season's factor. */
    static long units(double foodFactor, int yield, double seasonFactor) {
        return ProductionRules.workerUnits(Config.VIRTUAL_TOOL_FACTOR.get(), foodFactor, 1.0, yield / 100.0 * seasonFactor);
    }

    /** True if the virtual village, with its farmers at this percentage, makes clearly more of the need than it uses. */
    public static boolean supplies(fr.terresliees.economy.VillageEconomy village, NeedsRules.NeedCategory need,
                                   int farmingPercent) {
        return dailySupply(need, village.getVirtualJobs(), village.getVirtualYields(), village.getNaturalResources(),
                farmingPercent) > dailyConsumption(need, village.getPopulation()) * Config.VIRTUAL_SUPPLIER_PERCENT.getAsInt() / 100;
    }
}
