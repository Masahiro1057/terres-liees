package fr.terresliees.virtual;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import fr.terresliees.Config;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.biome.Biome;

/**
 * A climate of virtual villages (phase 4, step 0a-2), from config {@code virtualVillages.climates}:
 * {@code name|biome_tag,biome_tag|item=abundance,...|job=job,...}. A village founded in one of its biomes has its
 * natural resources instead of the base ones, and its jobs adapted: in the desert there is no wood to cut, so the
 * lumberjacks are quarriers and the village buys its wood from others.
 */
public record VirtualClimate(String name, List<TagKey<Biome>> biomes, Map<ResourceLocation, Long> resources,
                             Map<ResourceLocation, ResourceLocation> jobs) {

    /** Reads a climate, or returns null if the text is not a valid one. */
    public static VirtualClimate parse(String text) {
        String[] parts = text.split("\\|", -1);
        if (parts.length != 4 || parts[0].isBlank()) {
            return null;
        }
        List<TagKey<Biome>> biomes = new ArrayList<>();
        for (String tag : parts[1].split(",")) {
            ResourceLocation id = tag.isBlank() ? null : ResourceLocation.tryParse(tag.trim());
            if (id == null) {
                return null;
            }
            biomes.add(TagKey.create(Registries.BIOME, id));
        }
        Map<ResourceLocation, Long> resources = new LinkedHashMap<>();
        Map<ResourceLocation, ResourceLocation> jobs = new LinkedHashMap<>();
        try {
            for (String[] pair : pairs(parts[2])) {
                long abundance = Long.parseLong(pair[1]);
                if (abundance < 0) {
                    return null;
                }
                resources.merge(ResourceLocation.parse(pair[0]), abundance, Long::sum);
            }
            for (String[] pair : pairs(parts[3])) {
                jobs.put(ResourceLocation.parse(pair[0]), ResourceLocation.parse(pair[1]));
            }
        } catch (RuntimeException e) { // not a number, not an id, or no "="
            return null;
        }
        return new VirtualClimate(parts[0].trim(), List.copyOf(biomes), Collections.unmodifiableMap(resources),
                Collections.unmodifiableMap(jobs));
    }

    private static List<String[]> pairs(String text) {
        List<String[]> pairs = new ArrayList<>();
        for (String entry : text.split(",")) {
            if (entry.isBlank()) {
                continue;
            }
            String[] pair = entry.split("=");
            if (pair.length != 2) {
                throw new IllegalArgumentException(entry);
            }
            pairs.add(new String[]{pair[0].trim(), pair[1].trim()});
        }
        return pairs;
    }

    /** The first climate of the config with this biome; empty for an ordinary (temperate) biome. */
    public static Optional<VirtualClimate> of(Holder<Biome> biome) {
        for (String text : Config.VIRTUAL_CLIMATES.get()) {
            VirtualClimate climate = parse(text);
            if (climate != null && climate.biomes().stream().anyMatch(biome::is)) {
                return Optional.of(climate);
            }
        }
        return Optional.empty();
    }

    /** True if logs are among the climate's resources. */
    public boolean hasWood() {
        return resources.keySet().stream().anyMatch(item -> BuiltInRegistries.ITEM.getHolder(item)
                .map(holder -> holder.is(ItemTags.LOGS)).orElse(false));
    }

    /** The profile with its jobs adapted to the climate (same number of workers). */
    public VirtualProfile adapt(VirtualProfile profile) {
        Map<ResourceLocation, Integer> adapted = new LinkedHashMap<>();
        profile.jobs().forEach((job, count) -> adapted.merge(jobs.getOrDefault(job, job), count, Integer::sum));
        return new VirtualProfile(profile.name(), profile.minPopulation(), profile.maxPopulation(),
                profile.minTradingPost(), profile.maxTradingPost(), profile.treasury(), adapted);
    }
}
