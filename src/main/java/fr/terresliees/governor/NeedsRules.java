package fr.terresliees.governor;

import fr.terresliees.Config;
import fr.terresliees.contract.Contract;
import fr.terresliees.contract.ContractRules;
import fr.terresliees.contract.ContractType;
import fr.terresliees.economy.EconomyData;
import fr.terresliees.economy.VillageEconomy;
import fr.terresliees.population.FoodVariety;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Needs and surpluses of a village (phase 3, step 8a), what governors decide from (step 8b). A need is a category of
 * items (an item or an item tag, config needs.basicNeeds) with a target stock per inhabitant. There is no consumption
 * yet (step 9): once the target is reached, the need is met.
 * <ul>
 *   <li>target = floor(population x amount per inhabitant); deficit = target - stock of the category, if positive;</li>
 *   <li>reserve = the governor's prudence share of needs.prudenceReserveMaxPercent: of the target for a need, of the
 *       stock for a resource that is no need;</li>
 *   <li>surplus of a resource = what is left after the stock its continuous contracts need each day
 *       (ContractRules.reservedStock), the targets and the reserves.</li>
 * </ul>
 */
public final class NeedsRules {

    /** A configured need: a category and how many units each inhabitant needs. */
    public record NeedCategory(String key, double perInhabitant) {
        public boolean matches(ResourceLocation resource) {
            if (!key.startsWith("#")) {
                return key.equals(resource.toString());
            }
            ResourceLocation tag = ResourceLocation.tryParse(key.substring(1));
            Holder<Item> item = BuiltInRegistries.ITEM.getHolder(resource).orElse(null);
            return tag != null && item != null && item.is(TagKey.create(Registries.ITEM, tag));
        }
    }

    /**
     * The state of one need of a village. incoming: what its current contracts still have to deliver to it; toBuy:
     * the deficit those deliveries do not cover, what governors still look for (step 8b).
     */
    public record Need(NeedCategory category, long target, long stock, long deficit, long surplus, long incoming,
                       long toBuy) {
    }

    private NeedsRules() {
    }

    /** The configured needs, in config order (the first one is food). */
    public static List<NeedCategory> categories() {
        return parse(Config.BASIC_NEEDS.get());
    }

    /** The needs of a village: virtual villages have more (config virtualVillages.extraNeeds). */
    public static List<NeedCategory> categories(VillageEconomy village) {
        List<NeedCategory> result = categories();
        if (village.getId().isVirtual()) {
            result.addAll(parse(Config.VIRTUAL_EXTRA_NEEDS.get()));
        }
        return result;
    }

    /** Parses "category=amount" config entries (needs, consumption). */
    public static List<NeedCategory> parse(List<? extends String> entries) {
        List<NeedCategory> result = new ArrayList<>();
        for (String entry : entries) {
            String[] parts = entry.split("=");
            if (parts.length == 2) {
                try {
                    result.add(new NeedCategory(parts[0].trim(), Double.parseDouble(parts[1].trim())));
                } catch (NumberFormatException e) {
                    // rejected by the config validator anyway
                }
            }
        }
        return result;
    }

    /** True if the resource belongs to the first configured need (food). */
    public static boolean isFood(ResourceLocation resource) {
        List<NeedCategory> categories = categories();
        return !categories.isEmpty() && categories.get(0).matches(resource);
    }

    /** Stock the village aims at: its amount per inhabitant, plus the winter reserve for food (season.SeasonRules). */
    public static long target(VillageEconomy village, NeedCategory category) {
        long winter = village.getWinterReserve();
        return usualTarget(village, category) + (winter > 0 && isFoodCategory(category) ? winter : 0);
    }

    private static long usualTarget(VillageEconomy village, NeedCategory category) {
        return (long) Math.floor(village.getPopulation() * category.perInhabitant() + 1e-9);
    }

    private static boolean isFoodCategory(NeedCategory category) {
        List<NeedCategory> categories = categories();
        return !categories.isEmpty() && categories.get(0).key().equals(category.key());
    }

    /** Safety reserve on top of an amount: prudence x needs.prudenceReserveMaxPercent / 100 of it. */
    public static long reserve(VillageEconomy village, long amount) {
        int prudence = village.getGovernor() == null ? 0 : village.getGovernor().prudence();
        return amount * prudence * Config.PRUDENCE_RESERVE_MAX_PERCENT.getAsInt() / 10_000;
    }

    /** Stock of all the village's resources in the category. */
    public static long stockOf(VillageEconomy village, NeedCategory category) {
        long stock = 0;
        for (Map.Entry<ResourceLocation, Long> entry : village.getStocks().entrySet()) {
            if (category.matches(entry.getKey())) {
                stock += entry.getValue();
            }
        }
        return stock;
    }

    /** Stock of the category that the village's continuous contracts need each day. */
    private static long reservedOf(EconomyData data, VillageEconomy village, NeedCategory category) {
        long reserved = 0;
        for (ResourceLocation resource : village.getStocks().keySet()) {
            if (category.matches(resource)) {
                reserved += ContractRules.reservedStock(data, village.getId(), resource);
            }
        }
        return reserved;
    }

    /** Every configured need of the village, with its target, stock, deficit and surplus. */
    public static List<Need> needs(EconomyData data, VillageEconomy village) {
        List<Need> result = new ArrayList<>();
        for (NeedCategory category : categories(village)) {
            long target = target(village, category);
            long stock = stockOf(village, category);
            long deficit = Math.max(0, target - stock);
            long surplus = Math.max(0, stock - reservedOf(data, village, category) - target
                    - reserve(village, usualTarget(village, category)));
            long incoming = incomingOf(data, village, category);
            result.add(new Need(category, target, stock, deficit, surplus, incoming, Math.max(0, deficit - incoming)));
        }
        return result;
    }

    /** Units of the resource the village can spare (see the class description). */
    public static long surplus(EconomyData data, VillageEconomy village, ResourceLocation resource) {
        long stock = village.getStock(resource);
        long free = stock - ContractRules.reservedStock(data, village.getId(), resource);
        boolean isNeed = false;
        for (NeedCategory category : categories(village)) {
            if (category.matches(resource)) {
                isNeed = true;
                long target = target(village, category);
                long categorySurplus = stockOf(village, category) - reservedOf(data, village, category) - target
                        - reserve(village, usualTarget(village, category)); // no prudence on top of the winter reserve
                free = Math.min(free, categorySurplus);
            }
        }
        if (!isNeed) {
            free -= reserve(village, stock);
        }
        free = Math.min(free, FoodVariety.spare(data, village, resource)); // a few days of each food family stay home
        return Math.max(0, free);
    }

    /**
     * Largest part of a deficit not covered by current contracts, among the needs the resource belongs to (0 if it
     * meets no need, or nothing is left to buy).
     */
    public static long deficitFor(EconomyData data, VillageEconomy village, ResourceLocation resource) {
        long deficit = 0;
        for (Need need : needs(data, village)) {
            if (need.category().matches(resource)) {
                deficit = Math.max(deficit, need.toBuy());
            }
        }
        return deficit;
    }

    /** Units of the category the village's current contracts still have to deliver to it. */
    private static long incomingOf(EconomyData data, VillageEconomy village, NeedCategory category) {
        return incomingOf(data, village, category::matches);
    }

    public static long incomingOf(EconomyData data, VillageEconomy village, Predicate<ResourceLocation> category) {
        long incoming = 0;
        for (Contract contract : data.getContracts()) {
            long remainingDays = contract.durationDays() - contract.daysDone();
            if (contract.buyer().equals(village.getId()) && category.test(contract.resource())) {
                incoming += contract.type() == ContractType.DIRECT ? contract.amount() - contract.delivered()
                        : contract.amount() * remainingDays;
            }
            if (contract.isMutual() && contract.seller().equals(village.getId())
                    && category.test(contract.counterResource())) {
                incoming += contract.counterAmount() * remainingDays;
            }
        }
        return incoming;
    }

    /** Every resource the village can spare, with the amount. */
    public static Map<ResourceLocation, Long> surpluses(EconomyData data, VillageEconomy village) {
        Map<ResourceLocation, Long> result = new LinkedHashMap<>();
        for (ResourceLocation resource : village.getStocks().keySet()) {
            long surplus = surplus(data, village, resource);
            if (surplus > 0) {
                result.put(resource, surplus);
            }
        }
        return result;
    }
}
