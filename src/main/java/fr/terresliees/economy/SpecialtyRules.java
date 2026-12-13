package fr.terresliees.economy;

import java.util.ArrayList;
import java.util.EnumMap;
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
        List<SpecialtyTag> specialtyTags = readSpecialtyTags();
        Map<Specialty, Double> weights = readWeights();
        Map<Specialty, Double> scores = new EnumMap<>(Specialty.class);

        naturalResources.forEach((resource, abundance) -> {
            Holder<Item> item = BuiltInRegistries.ITEM.getHolder(resource).orElse(null);
            if (item == null) {
                return; // resource from a mod that has been removed
            }
            // A resource counts at most once per specialty, even if it is in several of its tags.
            specialtyTags.stream()
                    .filter(entry -> item.is(entry.itemTag()))
                    .map(SpecialtyTag::specialty)
                    .distinct()
                    .forEach(specialty -> scores.merge(specialty,
                            abundance * weights.getOrDefault(specialty, 1.0), Double::sum));
        });

        Specialty best = Specialty.NONE;
        double bestScore = 0;
        for (Map.Entry<Specialty, Double> entry : scores.entrySet()) {
            if (entry.getValue() > bestScore) {
                best = entry.getKey();
                bestScore = entry.getValue();
            }
        }
        return best;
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
