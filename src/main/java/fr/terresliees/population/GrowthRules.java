package fr.terresliees.population;

import fr.terresliees.Config;
import fr.terresliees.economy.VillageEconomy;
import fr.terresliees.governor.BuildingInfo;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/**
 * Limits of growth (phase 3, step 11), plain rules so GameTests cover them (config section {@code growth}).
 * <ul>
 * <li>The <b>infrastructure rank</b> is the highest rank whose buildings (and those of every rank below) are built;
 * it alone gives the <b>saturation cap</b>: 30 for an outpost, 60 for a hamlet, 100 for a town, {@code cityCap} for a
 * city. A village of 28 with its level 2 town hall already has a cap of 60.</li>
 * <li>The <b>rank title</b> needs both the population and the buildings, and never goes down.</li>
 * <li>From {@code saturationStartPercent} of the cap, the housing gauge loses up to {@code saturationMaxPenalty}
 * points at the cap; at the cap, the village takes no migrant. MineColonies births are never blocked.</li>
 * </ul>
 * Test villages (no colony, so no buildings) have no cap.
 */
public final class GrowthRules {

    /** A building a rank needs: its type and lowest level. */
    public record Requirement(ResourceLocation type, int level) {
    }

    private GrowthRules() {
    }

    /** Population from which the rank can be reached (0 for an outpost). */
    public static int minPopulation(Rank rank) {
        return switch (rank) {
            case OUTPOST -> 0;
            case HAMLET -> Config.GROWTH_HAMLET_POPULATION.getAsInt();
            case TOWN -> Config.GROWTH_TOWN_POPULATION.getAsInt();
            case CITY -> Config.GROWTH_CITY_POPULATION.getAsInt();
        };
    }

    /** Saturation cap of a village whose buildings reach this rank: the next rank's threshold, or cityCap. */
    public static int cap(Rank infrastructure) {
        if (infrastructure == Rank.CITY) {
            int cityCap = Config.GROWTH_CITY_CAP.getAsInt();
            return cityCap <= 0 ? Integer.MAX_VALUE : cityCap;
        }
        return minPopulation(infrastructure.next());
    }

    /** The buildings the rank needs on top of those of the ranks below (none for an outpost). */
    public static List<Requirement> requirements(Rank rank) {
        List<? extends String> entries = switch (rank) {
            case OUTPOST -> List.of();
            case HAMLET -> Config.GROWTH_HAMLET_BUILDINGS.get();
            case TOWN -> Config.GROWTH_TOWN_BUILDINGS.get();
            case CITY -> Config.GROWTH_CITY_BUILDINGS.get();
        };
        List<Requirement> requirements = new ArrayList<>();
        for (String entry : entries) {
            Requirement requirement = parse(entry);
            if (requirement != null) {
                requirements.add(requirement);
            }
        }
        return requirements;
    }

    /** "namespace:building=level" (level 1 if left out), or null if it cannot be read. */
    static Requirement parse(String entry) {
        String[] parts = entry.trim().split("=", 2);
        ResourceLocation type = ResourceLocation.tryParse(parts[0].trim());
        if (type == null) {
            return null;
        }
        int level = 1;
        if (parts.length == 2) {
            try {
                level = Integer.parseInt(parts[1].trim());
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return new Requirement(type, Math.max(1, level));
    }

    /** The requirements of the rank that the buildings do not meet. */
    public static List<Requirement> missing(Rank rank, List<BuildingInfo> buildings) {
        List<Requirement> missing = new ArrayList<>();
        for (Requirement requirement : requirements(rank)) {
            boolean met = false;
            for (BuildingInfo building : buildings) {
                if (building.type().equals(requirement.type()) && building.level() >= requirement.level()) {
                    met = true;
                    break;
                }
            }
            if (!met) {
                missing.add(requirement);
            }
        }
        return missing;
    }

    /** The highest rank whose buildings, and those of every rank below, are built. */
    public static Rank infrastructureRank(List<BuildingInfo> buildings) {
        Rank rank = Rank.OUTPOST;
        for (Rank next = rank.next(); next != null && missing(next, buildings).isEmpty(); next = next.next()) {
            rank = next;
        }
        return rank;
    }

    /** The rank the population alone reaches. */
    public static Rank populationRank(int population) {
        Rank rank = Rank.OUTPOST;
        for (Rank next = rank.next(); next != null && population >= minPopulation(next); next = next.next()) {
            rank = next;
        }
        return rank;
    }

    /** The rank title the village deserves now: population and buildings both. */
    public static Rank earnedRank(int population, List<BuildingInfo> buildings) {
        Rank byPopulation = populationRank(population);
        Rank byBuildings = infrastructureRank(buildings);
        return byPopulation.ordinal() <= byBuildings.ordinal() ? byPopulation : byBuildings;
    }

    /** The village's saturation cap (no cap for test villages). */
    public static int cap(VillageEconomy village) {
        return !village.getId().hasColony() ? Integer.MAX_VALUE : cap(infrastructureRank(village.getBuildings()));
    }

    /** True if the village is at its cap and takes no more migrants. */
    public static boolean atCap(VillageEconomy village) {
        return village.getPopulation() >= cap(village);
    }

    /**
     * Housing points lost to saturation: 0 below {@code saturationStartPercent} of the cap, then rising in a straight
     * line to {@code saturationMaxPenalty} at the cap (and above).
     */
    public static int saturationPenalty(int population, int cap) {
        if (cap == Integer.MAX_VALUE || cap <= 0) {
            return 0;
        }
        int maxPenalty = Config.GROWTH_SATURATION_MAX_PENALTY.getAsInt();
        long start = (long) cap * Config.GROWTH_SATURATION_START_PERCENT.getAsInt() / 100;
        if (population >= cap) {
            return maxPenalty;
        }
        if (population <= start || cap <= start) {
            return 0;
        }
        return (int) (maxPenalty * (population - start) / (cap - start));
    }

    /** The well-being with the housing gauge lowered by the penalty (score recomputed). */
    public static Wellbeing applySaturation(Wellbeing wellbeing, int penalty) {
        if (penalty <= 0) {
            return wellbeing;
        }
        return WellbeingRules.of(wellbeing.food(), Math.max(0, wellbeing.housing() - penalty), wellbeing.safety(),
                wellbeing.employment(), wellbeing.salary());
    }

    /**
     * Raises the village's rank title to what it now deserves (never down).
     *
     * @return the new rank, or null if it did not change
     */
    public static Rank update(VillageEconomy village) {
        Rank earned = earnedRank(village.getPopulation(), village.getBuildings());
        return village.raiseRankTo(earned) ? earned : null;
    }
}
