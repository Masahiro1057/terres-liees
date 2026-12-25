package fr.terresliees.virtual;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import fr.terresliees.Config;
import fr.terresliees.TerresLiees;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;

/**
 * A kind of virtual starting village (phase 4, step 0a), from config {@code virtualVillages.profiles}:
 * {@code name|population|tradingPostLevel|treasury|job*n,job*n}. Population and trading post level may be ranges
 * ({@code min-max}), drawn once when the village is created. Inhabitants beyond the jobs are children.
 */
public record VirtualProfile(String name, int minPopulation, int maxPopulation, int minTradingPost, int maxTradingPost,
                             long treasury, Map<ResourceLocation, Integer> jobs) {

    public VirtualProfile {
        jobs = Collections.unmodifiableMap(new LinkedHashMap<>(jobs));
    }

    /** Number of workers of the profile (adults). */
    public int workers() {
        return jobs.values().stream().mapToInt(Integer::intValue).sum();
    }

    /** Draws the population: within the range, never fewer than the workers. */
    public int drawPopulation(RandomSource random) {
        return Math.max(workers(), minPopulation + random.nextInt(maxPopulation - minPopulation + 1));
    }

    public int drawTradingPostLevel(RandomSource random) {
        return minTradingPost + random.nextInt(maxTradingPost - minTradingPost + 1);
    }

    /** Reads a profile, or returns null if the text is not a valid profile. */
    public static VirtualProfile parse(String text) {
        String[] parts = text.split("\\|");
        if (parts.length != 5 || parts[0].isBlank()) {
            return null;
        }
        try {
            int[] population = range(parts[1]);
            int[] tradingPost = range(parts[2]);
            long treasury = Long.parseLong(parts[3].trim());
            if (population == null || tradingPost == null || tradingPost[1] > 5 || treasury < 0) {
                return null;
            }
            Map<ResourceLocation, Integer> jobs = new LinkedHashMap<>();
            for (String entry : parts[4].split(",")) {
                String[] jobParts = entry.trim().split("\\*");
                ResourceLocation job = ResourceLocation.tryParse(jobParts[0].trim());
                int count = jobParts.length > 1 ? Integer.parseInt(jobParts[1].trim()) : 1;
                if (job == null || jobParts.length > 2 || count < 1) {
                    return null;
                }
                jobs.merge(job, count, Integer::sum);
            }
            return new VirtualProfile(parts[0].trim(), population[0], population[1], tradingPost[0], tradingPost[1],
                    treasury, jobs);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** "5" or "3-8" as {min, max}; null if invalid or negative. */
    private static int[] range(String text) {
        String[] bounds = text.trim().split("-");
        if (bounds.length > 2) {
            return null;
        }
        int min = Integer.parseInt(bounds[0].trim());
        int max = bounds.length == 2 ? Integer.parseInt(bounds[1].trim()) : min;
        return min < 0 || max < min ? null : new int[]{min, max};
    }

    /** Every valid profile of the config, in order. */
    public static List<VirtualProfile> all() {
        List<VirtualProfile> profiles = new ArrayList<>();
        for (String text : Config.VIRTUAL_PROFILES.get()) {
            VirtualProfile profile = parse(text);
            if (profile == null) {
                TerresLiees.LOGGER.warn("Invalid virtual village profile {}, ignored", text);
            } else {
                profiles.add(profile);
            }
        }
        return profiles;
    }

    public static Optional<VirtualProfile> byName(String name) {
        return all().stream().filter(profile -> profile.name().equalsIgnoreCase(name)).findFirst();
    }
}
