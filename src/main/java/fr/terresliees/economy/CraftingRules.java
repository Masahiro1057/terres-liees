package fr.terresliees.economy;

import fr.terresliees.Config;
import fr.terresliees.contract.ContractRules;
import fr.terresliees.governor.NeedsRules;
import fr.terresliees.population.FoodVariety;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Craftsmen (before phase 3, step 9c): each calendar day, every worker of a crafting job (blacksmith, cook, baker…)
 * makes up to crafts recipes of its job (config crafting.recipes), in turn, really taking the inputs from the virtual
 * stock and adding the output. A recipe is skipped when its inputs are missing (the stock a village must deliver for
 * its continuous contracts is never used) or when the village already holds its output cap. Craftsmen are paid a
 * salary like other non-producers; the value they add is not counted in the GDP for now.
 */
public final class CraftingRules {

    /** One input: an item or a #tag, and the units it takes. */
    public record Ingredient(NeedsRules.NeedCategory category, long count) {
    }

    /** A recipe of a job; cap: the output stock above which it is not made (Long.MAX_VALUE: no cap). */
    public record Recipe(ResourceLocation job, List<Ingredient> inputs, ResourceLocation output, long outputCount,
                         long cap) {
    }

    /** What one craftsman can do in a day: crafts = craftsPerWorkerPerDay x its factors, rounded down. */
    public record CrafterWork(int citizenId, String citizenName, ResourceLocation job, long crafts) {
    }

    private CraftingRules() {
    }

    /** Parses "job=input*n+input*n>output*n@cap"; null if malformed. */
    public static Recipe parse(String text) {
        try {
            int equals = text.indexOf('=');
            int arrow = text.indexOf('>');
            if (equals <= 0 || arrow <= equals + 1) {
                return null;
            }
            ResourceLocation job = ResourceLocation.tryParse(text.substring(0, equals).trim());
            List<Ingredient> inputs = new ArrayList<>();
            for (String input : text.substring(equals + 1, arrow).split("\\+")) {
                String[] parts = input.trim().split("\\*");
                String key = parts[0].trim();
                long count = parts.length > 1 ? Long.parseLong(parts[1].trim()) : 1;
                if (ResourceLocation.tryParse(key.startsWith("#") ? key.substring(1) : key) == null || count <= 0) {
                    return null;
                }
                inputs.add(new Ingredient(new NeedsRules.NeedCategory(key, 0), count));
            }
            String outputText = text.substring(arrow + 1).trim();
            long cap = Long.MAX_VALUE;
            int at = outputText.indexOf('@');
            if (at >= 0) {
                cap = Long.parseLong(outputText.substring(at + 1).trim());
                outputText = outputText.substring(0, at).trim();
            }
            String[] outputParts = outputText.split("\\*");
            ResourceLocation output = ResourceLocation.tryParse(outputParts[0].trim());
            long outputCount = outputParts.length > 1 ? Long.parseLong(outputParts[1].trim()) : 1;
            if (job == null || output == null || outputCount <= 0 || cap < 0 || inputs.isEmpty()) {
                return null;
            }
            return new Recipe(job, inputs, output, outputCount, cap);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** All configured recipes, in config order. */
    public static List<Recipe> recipes() {
        List<Recipe> recipes = new ArrayList<>();
        for (String entry : Config.CRAFTING_RECIPES.get()) {
            Recipe recipe = parse(entry);
            if (recipe != null) {
                recipes.add(recipe);
            }
        }
        return recipes;
    }

    /** Jobs that craft. */
    public static Set<ResourceLocation> craftingJobs() {
        Set<ResourceLocation> jobs = new LinkedHashSet<>();
        recipes().forEach(recipe -> jobs.add(recipe.job()));
        return jobs;
    }

    /** Recipes a craftsman makes in a day (food, age and workplace level factors as for producers). */
    public static long craftsFor(double foodFactor, double ageFactor, double levelFactor) {
        return (long) Math.floor(Config.CRAFTS_PER_WORKER_PER_DAY.getAsInt() * foodFactor * ageFactor * levelFactor + 1e-9);
    }

    /**
     * One day of crafting for the village: each craftsman goes through its job's recipes in turn, making one at a time
     * when the inputs are there and the output is below its cap.
     *
     * @return units made of each output
     */
    public static Map<ResourceLocation, Long> craftDay(EconomyData data, VillageEconomy village, List<CrafterWork> crafters) {
        List<Recipe> all = recipes();
        Map<ResourceLocation, Long> made = new LinkedHashMap<>();
        Set<String> herders = new HashSet<>(Config.HERDER_JOBS.get());
        for (CrafterWork crafter : crafters) {
            if (herders.contains(crafter.job().toString()) && !FoodVariety.mayRaiseAnimals(village)) {
                continue; // no animals while the village's own food or winter reserve is short
            }
            List<Recipe> recipes = all.stream().filter(recipe -> recipe.job().equals(crafter.job())).toList();
            int next = 0;
            int failedInARow = 0;
            for (long craft = 0; craft < crafter.crafts() && !recipes.isEmpty() && failedInARow < recipes.size(); ) {
                Recipe recipe = recipes.get(next);
                next = (next + 1) % recipes.size();
                if (make(data, village, recipe)) {
                    made.merge(recipe.output(), recipe.outputCount(), Long::sum);
                    craft++;
                    failedInARow = 0;
                } else {
                    failedInARow++;
                }
            }
        }
        village.setLastCrafted(made);
        return made;
    }

    /** Makes the recipe once if possible: all inputs taken, then the output added. */
    static boolean make(EconomyData data, VillageEconomy village, Recipe recipe) {
        if (village.getStock(recipe.output()) >= recipe.cap()) {
            return false;
        }
        for (Ingredient input : recipe.inputs()) {
            if (available(data, village, input.category()) < input.count()) {
                return false;
            }
        }
        for (Ingredient input : recipe.inputs()) {
            take(data, village, input.category(), input.count());
        }
        village.addStock(recipe.output(), recipe.outputCount());
        return true;
    }

    /** Units of the category the village may use: its stock minus a day of its continuous contracts. */
    static long available(EconomyData data, VillageEconomy village, NeedsRules.NeedCategory category) {
        long available = 0;
        for (Map.Entry<ResourceLocation, Long> stock : village.getStocks().entrySet()) {
            if (category.matches(stock.getKey())) {
                available += free(data, village, stock.getKey(), stock.getValue());
            }
        }
        return available;
    }

    private static long free(EconomyData data, VillageEconomy village, ResourceLocation resource, long stock) {
        return Math.max(0, stock - ContractRules.reservedStock(data, village.getId(), resource));
    }

    /** Takes amount units of the category, from the largest free stock first. */
    private static void take(EconomyData data, VillageEconomy village, NeedsRules.NeedCategory category, long amount) {
        long left = amount;
        while (left > 0) {
            ResourceLocation largest = null;
            long largestFree = 0;
            for (Map.Entry<ResourceLocation, Long> stock : village.getStocks().entrySet()) {
                long free = free(data, village, stock.getKey(), stock.getValue());
                if (free > largestFree && category.matches(stock.getKey())) {
                    largest = stock.getKey();
                    largestFree = free;
                }
            }
            if (largest == null) {
                return; // cannot happen: available() was checked first
            }
            long portion = Math.min(left, largestFree);
            village.removeStock(largest, portion);
            left -= portion;
        }
    }
}
