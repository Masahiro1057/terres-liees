package fr.terresliees.virtual;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import fr.terresliees.Config;
import fr.terresliees.economy.CraftingRules;
import fr.terresliees.economy.Production;
import fr.terresliees.economy.ProductionRules;
import fr.terresliees.economy.ResourceAnalyzer;
import fr.terresliees.economy.SalaryRules;
import fr.terresliees.economy.Specialty;
import fr.terresliees.economy.SpecialtyRules;
import fr.terresliees.economy.VillageEconomy;
import fr.terresliees.economy.WorkerOutput;
import fr.terresliees.population.WellbeingRules;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.biome.Biome;

/**
 * Rules of a virtual starting village (phase 4, step 0a): a village with no MineColonies colony yet, whose workers
 * only exist in numbers ({@link VillageEconomy#getVirtualJobs}). They go through the same rules as real workers:
 * production (tool factor from config, food factor from the village's food supply), crafting, pay day, consumption
 * and well-being. Citizen ids are 1, 2... in the order of the jobs; inhabitants beyond the jobs are children.
 * No MineColonies access here, so GameTests cover it.
 */
public final class VirtualVillageRules {

    private VirtualVillageRules() {
    }

    /** Food factor of the virtual workers: the share of the last day's food that was in stock, at least the hungry minimum. */
    public static double foodFactor(VillageEconomy village) {
        return Math.max(Config.HUNGRY_MIN_FACTOR.get(), Math.min(1.0, village.getFoodSupplyPercent() / 100.0));
    }

    /** One output per virtual worker of a producing job (production.jobSpecialties). */
    public static List<WorkerOutput> workerOutputs(VillageEconomy village) {
        Map<ResourceLocation, Specialty> jobSpecialties = ProductionRules.jobSpecialties();
        double tool = Config.VIRTUAL_TOOL_FACTOR.get();
        double food = foodFactor(village);
        List<WorkerOutput> workers = new ArrayList<>();
        int citizenId = 0;
        for (Map.Entry<ResourceLocation, Integer> entry : village.getVirtualJobs().entrySet()) {
            Specialty specialty = jobSpecialties.get(entry.getKey());
            int yield = village.getVirtualYields().getOrDefault(entry.getKey(), 100); // poor land (specialised villages)
            double season = ProductionRules.seasonFactor(village, specialty);
            long units = VirtualSpecialization.units(food, yield, season);
            for (int i = 0; i < entry.getValue(); i++) {
                citizenId++;
                if (specialty != null) {
                    workers.add(new WorkerOutput(citizenId, workerName(entry.getKey(), citizenId), entry.getKey(),
                            specialty, tool, food, 1.0, yield / 100.0, season, units));
                }
            }
        }
        return workers;
    }

    /** The virtual craftsmen (jobs of crafting.recipes) and the recipes each makes in a day. */
    public static List<CraftingRules.CrafterWork> crafterWorks(VillageEconomy village) {
        Set<ResourceLocation> craftingJobs = CraftingRules.craftingJobs();
        long crafts = CraftingRules.craftsFor(foodFactor(village), 1.0, 1.0);
        List<CraftingRules.CrafterWork> works = new ArrayList<>();
        int citizenId = 0;
        for (Map.Entry<ResourceLocation, Integer> entry : village.getVirtualJobs().entrySet()) {
            for (int i = 0; i < entry.getValue(); i++) {
                citizenId++;
                if (craftingJobs.contains(entry.getKey())) {
                    works.add(new CraftingRules.CrafterWork(citizenId, workerName(entry.getKey(), citizenId),
                            entry.getKey(), crafts));
                }
            }
        }
        return works;
    }

    /**
     * Every inhabitant for the pay day: workers are housed adults (producers get their production pay from
     * EconomyDay, the others their job's base salary), the rest are children.
     */
    public static List<SalaryRules.CitizenPay> citizens(VillageEconomy village, List<WorkerOutput> workers) {
        Set<Integer> producerIds = new HashSet<>();
        workers.forEach(worker -> producerIds.add(worker.citizenId()));
        List<SalaryRules.CitizenPay> result = new ArrayList<>();
        int citizenId = 0;
        for (Map.Entry<ResourceLocation, Integer> entry : village.getVirtualJobs().entrySet()) {
            for (int i = 0; i < entry.getValue(); i++) {
                citizenId++;
                boolean producer = producerIds.contains(citizenId);
                long salary = producer ? 0 : SalaryRules.salary(SalaryRules.baseSalary(entry.getKey()), 0);
                result.add(new SalaryRules.CitizenPay(citizenId, workerName(entry.getKey(), citizenId), entry.getKey(),
                        salary, producer, true, true));
            }
        }
        while (citizenId < village.getPopulation()) {
            citizenId++;
            result.add(new SalaryRules.CitizenPay(citizenId, "Enfant " + citizenId, null, 0, false, true, false));
        }
        return result;
    }

    /**
     * Simplified well-being input: everybody housed and healthy, every adult employed, saturation full (the food
     * gauge is capped by the food supply, as for any village run by its governor), guards from config guardJobs.
     */
    public static WellbeingRules.Input wellbeingInput(VillageEconomy village) {
        Set<String> guardJobs = new HashSet<>(Config.GUARD_JOBS.get());
        int adults = 0;
        int guards = 0;
        for (Map.Entry<ResourceLocation, Integer> entry : village.getVirtualJobs().entrySet()) {
            adults += entry.getValue();
            if (guardJobs.contains(entry.getKey().toString())) {
                guards += entry.getValue();
            }
        }
        int citizens = Math.max(adults, village.getPopulation());
        return new WellbeingRules.Input(citizens, adults, citizens, adults, citizens * 20.0, 0, guards,
                village.getLastDaySalariesPaid(), fr.terresliees.population.FoodVariety.gaugeLimit(village));
    }

    /** Daily productions of the virtual workers, split over the village's natural resources. */
    public static List<Production> productions(VillageEconomy village, List<WorkerOutput> workers) {
        Map<Specialty, Long> unitsBySpecialty = new EnumMap<>(Specialty.class);
        workers.forEach(worker -> unitsBySpecialty.merge(worker.specialty(), worker.units(), Long::sum));
        return ProductionRules.computeProductions(village.getNaturalResources(), unitsBySpecialty);
    }

    /**
     * Natural resources of a virtual village: config virtualVillages.baseResources (what any land offers: wood, stone,
     * common ores), plus the resources of each sampled biome (config resourceAnalysis.biomeResources), each sample
     * counting for {@code weightPerSample} blocks. Resources below resourceAnalysis.minAbundance are dropped.
     */
    public static Map<ResourceLocation, Long> naturalResources(List<Holder<Biome>> biomeSamples, long weightPerSample) {
        return naturalResources(null, biomeSamples, weightPerSample);
    }

    /** Same, with the resources of a climate instead of baseResources (null: no special climate). */
    public static Map<ResourceLocation, Long> naturalResources(VirtualClimate climate, List<Holder<Biome>> biomeSamples,
                                                               long weightPerSample) {
        Map<ResourceLocation, Long> resources = new LinkedHashMap<>(climate == null ? baseResources() : climate.resources());
        resources.keySet().removeIf(item -> !BuiltInRegistries.ITEM.containsKey(item)); // items of absent mods
        for (Holder<Biome> biome : biomeSamples) {
            for (ResourceLocation item : ResourceAnalyzer.biomeItems(biome)) {
                // A climate has its own crops: those of the plain next to the desert do not grow there.
                if (climate == null || !SpecialtyRules.groupBySpecialty(Map.of(item, 1L)).containsKey(Specialty.FARMING)) {
                    resources.merge(item, weightPerSample, Long::sum);
                }
            }
        }
        long minAbundance = Config.MIN_ABUNDANCE.getAsInt();
        resources.values().removeIf(amount -> amount < minAbundance);
        return resources;
    }

    private static Map<ResourceLocation, Long> baseResources() {
        Map<ResourceLocation, Long> resources = new LinkedHashMap<>();
        for (String entry : Config.VIRTUAL_BASE_RESOURCES.get()) {
            String[] parts = entry.split("=");
            ResourceLocation item = ResourceLocation.tryParse(parts[0].trim());
            if (item != null) {
                resources.merge(item, Long.parseLong(parts[1].trim()), Long::sum);
            }
        }
        return resources;
    }

    /** Starting stocks: {@code days} days of the village's productions. */
    public static void fillStartingStocks(VillageEconomy village, int days) {
        for (Production production : village.getProductions()) {
            village.addStock(production.resource(), Math.multiplyExact(production.amountPerDay(), (long) days));
        }
    }

    private static String workerName(ResourceLocation job, int citizenId) {
        return job.getPath() + " " + citizenId;
    }
}
