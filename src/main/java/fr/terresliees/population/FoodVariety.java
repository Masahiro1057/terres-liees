package fr.terresliees.population;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import fr.terresliees.Config;
import fr.terresliees.contract.ContractRules;
import fr.terresliees.economy.EconomyData;
import fr.terresliees.economy.VillageEconomy;
import fr.terresliees.governor.NeedsRules;
import fr.terresliees.virtual.VirtualSpecialization;
import net.minecraft.resources.ResourceLocation;

/**
 * Food variety (before phase 4, step 0b; config section foodVariety). Foods belong to families (cereals, vegetables
 * and fruit, meat and fish). A meal has the same number of units as before, but each family in stock gives at least
 * its share. A village that has eaten few families lately is not hungry: its food gauge is only capped. Governors
 * buy a little of the families they lack once the real needs are served.
 */
public final class FoodVariety {

    /** A family: its name (also its key in the save) and its items or #tags. */
    public record Family(String name, List<NeedsRules.NeedCategory> members) {

        /** Reads {@code name|item,#tag,...}, or returns null if the text is not a valid family. */
        public static Family parse(String text) {
            String[] parts = text.split("\\|", -1);
            if (parts.length != 2 || parts[0].isBlank()) {
                return null;
            }
            List<NeedsRules.NeedCategory> members = new ArrayList<>();
            for (String member : parts[1].split(",")) {
                String key = member.trim();
                if (key.isEmpty() || ResourceLocation.tryParse(key.startsWith("#") ? key.substring(1) : key) == null) {
                    return null;
                }
                members.add(new NeedsRules.NeedCategory(key, 0));
            }
            return new Family(parts[0].trim(), List.copyOf(members));
        }

        public boolean matches(ResourceLocation food) {
            return members.stream().anyMatch(member -> member.matches(food));
        }
    }

    /** A family the village lacks: the stock it wants and what is left to buy. */
    public record Want(Family family, long target, long toBuy) {
    }

    private FoodVariety() {
    }

    /** The configured families; none when the feature is off. */
    public static List<Family> families() {
        List<Family> families = new ArrayList<>();
        if (Config.VARIETY_ENABLED.getAsBoolean()) {
            for (String text : Config.FOOD_FAMILIES.get()) {
                Family family = Family.parse(text);
                if (family != null) {
                    families.add(family);
                }
            }
        }
        return families;
    }

    /** The first family of a food, or null: it feeds, but does not count for variety. */
    public static Family familyOf(ResourceLocation food) {
        return families().stream().filter(family -> family.matches(food)).findFirst().orElse(null);
    }

    // --- Meals ---

    /**
     * Takes a day of food: first each family's minimum share of what is due (at least 1 unit, as long as there is some
     * in stock), then the rest from the largest stocks. Records which families were eaten.
     *
     * @return units eaten, never more than due: the same as without variety
     */
    static long eat(VillageEconomy village, NeedsRules.NeedCategory food, long due) {
        List<Family> families = families();
        if (families.isEmpty() || due <= 0) {
            return ConsumptionRules.take(village, food, due);
        }
        Set<String> eaten = new HashSet<>();
        long share = Math.max(1, due * Config.VARIETY_MEAL_SHARE_PERCENT.getAsInt() / 100);
        long taken = 0;
        for (Family family : families) {
            long portion = ConsumptionRules.take(village, item -> food.matches(item) && family.equals(familyOf(item)),
                    Math.min(share, due - taken));
            if (portion > 0) {
                eaten.add(family.name());
            }
            taken += portion;
        }
        if (taken < due) {
            taken += ConsumptionRules.take(village, food, due - taken);
        }
        village.recordMeal(families.stream().map(Family::name).toList(), eaten, Config.VARIETY_WINDOW_DAYS.getAsInt());
        return taken;
    }

    /** Families eaten within the last foodVariety.windowDays days, in config order. */
    public static List<String> recentFamilies(VillageEconomy village) {
        return families().stream().map(Family::name).filter(village.getFoodFamilyDays()::containsKey).toList();
    }

    /** Highest food gauge the village's variety allows; 100 before its first recorded meal. */
    public static int cap(VillageEconomy village) {
        List<? extends Integer> caps = Config.VARIETY_GAUGE_CAPS.get();
        if (families().isEmpty() || caps.isEmpty() || !village.hasRecordedMeals()) {
            return 100;
        }
        int count = Math.max(1, recentFamilies(village).size());
        return count > caps.size() ? 100 : caps.get(count - 1);
    }

    /** What limits the food gauge of a village run by its governor: the food it had, and its variety. */
    public static int gaugeLimit(VillageEconomy village) {
        return Math.min(village.getFoodSupplyPercent(), cap(village));
    }

    // --- Trade ---

    /** Stock of a family a village keeps for itself: foodVariety.stockDays days of its share of the meals. */
    public static long target(VillageEconomy village) {
        List<ConsumptionRules.Rate> rates = ConsumptionRules.rates();
        if (rates.isEmpty() || rates.get(0).perProducer()) {
            return 0;
        }
        long milli = rates.get(0).milliPerHead() * village.getPopulation() * Config.VARIETY_MEAL_SHARE_PERCENT.getAsInt()
                * Config.VARIETY_STOCK_DAYS.getAsInt();
        return (milli + 99_999) / 100_000;
    }

    /** Variety is a comfort: a village only pays for it with the treasury above foodVariety.minTreasuryPerInhabitant. */
    public static long budget(VillageEconomy village) {
        return Math.max(0, village.getTreasury()
                - (long) village.getPopulation() * Config.VARIETY_MIN_TREASURY.getAsInt());
    }

    /**
     * Families worth buying: those the village has none of (nor on its way) and that are about to stop counting for
     * variety. So it buys a small batch from time to time and does not eat bought food every day.
     */
    public static List<Want> wants(EconomyData data, VillageEconomy village) {
        List<Want> wants = new ArrayList<>();
        long target = target(village);
        List<NeedsRules.NeedCategory> needs = NeedsRules.categories();
        if (target <= 0 || needs.isEmpty()) {
            return wants;
        }
        for (Family family : families()) {
            long held = stockOf(village, family) + NeedsRules.incomingOf(data, village,
                    item -> needs.get(0).matches(item) && family.equals(familyOf(item)));
            Integer days = village.getFoodFamilyDays().get(family.name());
            if (held == 0 && (days == null || days >= Config.VARIETY_WINDOW_DAYS.getAsInt() - 2)) {
                wants.add(new Want(family, target, target));
            }
        }
        return wants;
    }

    public static long stockOf(VillageEconomy village, Family family) {
        long stock = 0;
        for (Map.Entry<ResourceLocation, Long> entry : village.getStocks().entrySet()) {
            if (entry.getValue() > 0 && NeedsRules.isFood(entry.getKey()) && family.equals(familyOf(entry.getKey()))) {
                stock += entry.getValue();
            }
        }
        return stock;
    }

    /** What the village can sell of this food's family while keeping its own share; no limit for an unclassified food. */
    public static long spare(EconomyData data, VillageEconomy village, ResourceLocation food) {
        Family family = NeedsRules.isFood(food) ? familyOf(food) : null;
        if (family == null) {
            return Long.MAX_VALUE;
        }
        long reserved = 0;
        for (ResourceLocation resource : village.getStocks().keySet()) {
            if (family.equals(familyOf(resource))) {
                reserved += ContractRules.reservedStock(data, village.getId(), resource);
            }
        }
        return Math.max(0, stockOf(village, family) - reserved - target(village));
    }

    /** Units of the family the virtual village can make each day (an estimate, see VirtualSpecialization.dailySupply). */
    public static double dailySupply(VillageEconomy village, Family family, int farmingPercent) {
        return family.members().stream().mapToDouble(member -> VirtualSpecialization.dailySupply(member,
                village.getVirtualJobs(), village.getVirtualYields(), village.getNaturalResources(), farmingPercent)).sum();
    }

    /** Units of each family a varied village eats a day. */
    public static double dailyShare(VillageEconomy village) {
        List<NeedsRules.NeedCategory> needs = NeedsRules.categories();
        return needs.isEmpty() ? 0 : VirtualSpecialization.dailyConsumption(needs.get(0), village.getPopulation())
                * Config.VARIETY_MEAL_SHARE_PERCENT.getAsInt() / 100;
    }

    /** Whether a herder may work: only when the village holds all the food it aims at, winter reserve included. */
    public static boolean mayRaiseAnimals(VillageEconomy village) {
        List<NeedsRules.NeedCategory> needs = NeedsRules.categories();
        return needs.isEmpty() || NeedsRules.stockOf(village, needs.get(0)) >= NeedsRules.target(village, needs.get(0));
    }
}
