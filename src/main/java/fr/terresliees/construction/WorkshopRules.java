package fr.terresliees.construction;

import fr.terresliees.Config;
import fr.terresliees.contract.ContractRules;
import fr.terresliees.economy.EconomyData;
import fr.terresliees.economy.SalaryRules;
import fr.terresliees.economy.VillageEconomy;
import fr.terresliees.governor.BuildingInfo;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Starter workshop of autonomous villages (phase 3, step 9d), plain rules with no MineColonies so GameTests cover
 * them: it makes what the builder needs from the virtual stock, really using up the inputs (never a day of continuous
 * contracts), and the treasury pays the labour into the villagers' wallets (money conserved). It stops once the colony
 * has its own craftsmen (config {@code workshop.craftsmenBuildings}). Recipes come from {@code WorkshopRecipes}
 * (vanilla crafting and stonecutting, Domum Ornamentum's architect's cutter); tests pass hand-made ones.
 */
public final class WorkshopRules {

    /** One input of a recipe: any of the accepted items, count units per craft. */
    public record Input(List<ResourceLocation> accepted, int count) {
    }

    /** A recipe: its inputs per craft and the units one craft makes. */
    public record Recipe(List<Input> inputs, int outputCount) {
    }

    /** What the workshop did: crafts made, units made, inputs used (by item) and labour paid. */
    public record Made(int crafts, long units, Map<ResourceLocation, Long> used, long labor) {
        public static final Made NOTHING = new Made(0, 0, Map.of(), 0);
    }

    private WorkshopRules() {
    }

    /** The workshop works for the village: autonomous, switched on, and no craftsmen building in the colony. */
    public static boolean enabled(VillageEconomy village) {
        if (!Config.WORKSHOP_ENABLED.getAsBoolean() || !village.isAutonomous()) {
            return false;
        }
        List<? extends String> craftsmen = Config.WORKSHOP_CRAFTSMEN_BUILDINGS.get();
        for (BuildingInfo building : village.getBuildings()) {
            if (building.level() > 0 && craftsmen.contains(building.type().toString())) {
                return false;
            }
        }
        return true;
    }

    /**
     * Makes at least amount units if it can (whole crafts, so possibly a little more), with the recipe that needs the
     * fewest input units per unit made among those the stock allows, at most maxCrafts crafts and as many as the
     * treasury can pay. Inputs leave the stock; the units made are NOT added to it (the caller puts plain items in the
     * stock and hands special ones to the builder).
     */
    public static Made make(EconomyData data, VillageEconomy village, List<Recipe> recipes, long amount, int maxCrafts,
                            List<Integer> workers) {
        if (amount <= 0 || maxCrafts <= 0) {
            return Made.NOTHING;
        }
        Recipe best = null;
        int bestPossible = 0;
        for (Recipe recipe : recipes) {
            if (recipe.outputCount() <= 0 || recipe.inputs().isEmpty()) {
                continue;
            }
            int wanted = (int) Math.min(maxCrafts, (amount + recipe.outputCount() - 1) / recipe.outputCount());
            int possible = possibleCrafts(data, village, recipe, wanted);
            if (possible > 0 && (best == null || cost(recipe) < cost(best)
                    || (cost(recipe) == cost(best) && possible * (long) recipe.outputCount() > bestPossible * (long) best.outputCount()))) {
                best = recipe;
                bestPossible = possible;
            }
        }
        if (best == null) {
            return Made.NOTHING;
        }
        long laborPerCraft = Config.WORKSHOP_LABOR_PER_CRAFT.getAsInt();
        int crafts = bestPossible;
        if (laborPerCraft > 0) {
            if (workers.isEmpty()) {
                return Made.NOTHING; // nobody to do the work
            }
            crafts = (int) Math.min(crafts, village.getTreasury() / laborPerCraft);
        }
        if (crafts <= 0) {
            return Made.NOTHING;
        }
        long labor = Math.multiplyExact(laborPerCraft, crafts);
        if (!SalaryRules.payWork(village, labor, workers)) {
            return Made.NOTHING;
        }
        Map<ResourceLocation, Long> used = new LinkedHashMap<>();
        for (Input input : best.inputs()) {
            long left = Math.multiplyExact((long) input.count(), crafts);
            for (ResourceLocation item : input.accepted()) {
                long taken = Math.min(left, available(data, village, item));
                if (taken > 0 && village.removeStock(item, taken)) {
                    used.merge(item, taken, Long::sum);
                    left -= taken;
                }
                if (left == 0) {
                    break;
                }
            }
        }
        return new Made(crafts, (long) crafts * best.outputCount(), used, labor);
    }

    /** Input units needed per unit made: the lower, the cheaper the recipe. */
    private static double cost(Recipe recipe) {
        int units = 0;
        for (Input input : recipe.inputs()) {
            units += input.count();
        }
        return (double) units / recipe.outputCount();
    }

    /** Crafts (at most wanted) the stock allows, items shared between inputs counted once. */
    static int possibleCrafts(EconomyData data, VillageEconomy village, Recipe recipe, int wanted) {
        int low = 0;
        int high = wanted;
        while (low < high) {
            int middle = (low + high + 1) / 2;
            if (allows(data, village, recipe, middle)) {
                low = middle;
            } else {
                high = middle - 1;
            }
        }
        return low;
    }

    private static boolean allows(EconomyData data, VillageEconomy village, Recipe recipe, int crafts) {
        Map<ResourceLocation, Long> left = new HashMap<>();
        for (Input input : recipe.inputs()) {
            long need = (long) input.count() * crafts;
            for (ResourceLocation item : input.accepted()) {
                long free = left.computeIfAbsent(item, key -> available(data, village, key));
                long taken = Math.min(need, free);
                left.put(item, free - taken);
                need -= taken;
                if (need == 0) {
                    break;
                }
            }
            if (need > 0) {
                return false;
            }
        }
        return true;
    }

    /** Stock the workshop may use: never a day of the village's continuous contracts. */
    static long available(EconomyData data, VillageEconomy village, ResourceLocation item) {
        return Math.max(0, village.getStock(item) - ContractRules.reservedStock(data, village.getId(), item));
    }

    /** Builds a one-input list (helper for recipes made of single items). */
    public static List<Input> single(ResourceLocation item, int count) {
        List<Input> inputs = new ArrayList<>();
        inputs.add(new Input(List.of(item), count));
        return inputs;
    }
}
