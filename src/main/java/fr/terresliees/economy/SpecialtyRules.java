package fr.terresliees.economy;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import fr.terresliees.Config;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;

/**
 * Rules of phase 2, step 4: which specialty a village gets, and which level it has.
 * All the numbers come from the "specialties" section of the config.
 */
public final class SpecialtyRules {
    public static final int MIN_LEVEL = 1;
    public static final int MAX_LEVEL = 3;

    private record SpecialtyTag(Specialty specialty, TagKey<Item> itemTag) {
    }

    private SpecialtyRules() {
    }

    /**
     * Picks the specialty whose resources are the most abundant around the village, once multiplied by
     * the specialty's weight. Returns NONE if no natural resource belongs to any specialty.
     */
    public static Specialty chooseSpecialty(Map<ResourceLocation, Long> naturalResources) {
        Map<Specialty, Double> weights = readWeights();
        Specialty best = Specialty.NONE;
        double bestScore = 0;
        for (Map.Entry<Specialty, Map<ResourceLocation, Long>> group : groupBySpecialty(naturalResources).entrySet()) {
            long total = group.getValue().values().stream().mapToLong(Long::longValue).sum();
            double score = total * weights.getOrDefault(group.getKey(), 1.0);
            if (score > bestScore) {
                best = group.getKey();
                bestScore = score;
            }
        }
        return best;
    }

    /**
     * Sorts natural resources by specialty, using the item tags of the config (specialtyResources).
     * A resource can belong to several specialties; resources of no specialty are left out.
     * Within each specialty, the resources keep the order of the input map.
     */
    public static Map<Specialty, Map<ResourceLocation, Long>> groupBySpecialty(Map<ResourceLocation, Long> naturalResources) {
        List<SpecialtyTag> specialtyTags = readSpecialtyTags();
        Map<Specialty, Map<ResourceLocation, Long>> groups = new EnumMap<>(Specialty.class);
        naturalResources.forEach((resource, abundance) -> {
            Holder<Item> item = BuiltInRegistries.ITEM.getHolder(resource).orElse(null);
            if (item == null) {
                return; // resource from a mod that has been removed
            }
            specialtyTags.stream()
                    .filter(entry -> item.is(entry.itemTag()))
                    .map(SpecialtyTag::specialty)
                    .distinct()
                    .forEach(specialty -> groups.computeIfAbsent(specialty, key -> new LinkedHashMap<>())
                            .put(resource, abundance));
        });
        return groups;
    }

    /** The level a colony of this size deserves: 1, 2 or 3. */
    public static int levelFor(int citizenCount) {
        if (citizenCount >= Config.LEVEL_3_CITIZENS.getAsInt()) {
            return 3;
        }
        if (citizenCount >= Config.LEVEL_2_CITIZENS.getAsInt()) {
            return 2;
        }
        return 1;
    }

    private static List<SpecialtyTag> readSpecialtyTags() {
        List<SpecialtyTag> result = new ArrayList<>();
        for (String entry : Config.SPECIALTY_RESOURCES.get()) {
            String[] parts = entry.split("=");
            result.add(new SpecialtyTag(Specialty.fromName(parts[0].trim()),
                    TagKey.create(Registries.ITEM, ResourceLocation.parse(parts[1].trim()))));
        }
        return result;
    }

    private static Map<Specialty, Double> readWeights() {
        Map<Specialty, Double> result = new EnumMap<>(Specialty.class);
        for (String entry : Config.SPECIALTY_WEIGHTS.get()) {
            String[] parts = entry.split("=");
            result.put(Specialty.fromName(parts[0].trim()), Double.parseDouble(parts[1].trim()));
        }
        return result;
    }
}
