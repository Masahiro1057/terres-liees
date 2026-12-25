package fr.terresliees.season;

import java.util.List;

import fr.terresliees.Config;
import fr.terresliees.economy.VillageEconomy;
import fr.terresliees.governor.NeedsRules;
import fr.terresliees.population.ConsumptionRules;
import fr.terresliees.virtual.VirtualSpecialization;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.biome.Biome;

/**
 * Seasons and farming (before phase 4, step 0b; config section seasons). Farmers' production is multiplied by a
 * percentage that depends on the season and on the village's climate, and villages run by a governor build a food
 * reserve during summer and autumn, eaten in winter. No access to the season mod here: the season is given, so
 * GameTests cover everything without it. The mod's own calendar (ages) has nothing to do with seasons.
 */
public final class SeasonRules {

    private SeasonRules() {
    }

    public static SeasonClimate climate(Holder<Biome> biome) {
        if (matches(biome, Config.SEASON_WARM_BIOMES.get())) {
            return SeasonClimate.WARM;
        }
        return matches(biome, Config.SEASON_COLD_BIOMES.get()) ? SeasonClimate.COLD : SeasonClimate.TEMPERATE;
    }

    private static boolean matches(Holder<Biome> biome, List<? extends String> tags) {
        return tags.stream().anyMatch(tag -> biome.is(TagKey.create(Registries.BIOME, ResourceLocation.parse(tag))));
    }

    /** Percentage of the farmers' normal production; 100 without seasons. */
    public static int farmingPercent(SeasonState state, SeasonClimate climate) {
        return state == null ? 100 : farmingPercent(state.season(), climate);
    }

    private static int farmingPercent(YearSeason season, SeasonClimate climate) {
        List<? extends Integer> percents = (switch (climate) {
            case TEMPERATE -> Config.SEASON_TEMPERATE;
            case COLD -> Config.SEASON_COLD;
            case WARM -> Config.SEASON_WARM;
        }).get();
        return season.ordinal() < percents.size() ? percents.get(season.ordinal()) : 100;
    }

    /** Harvest to count on when a new village plans its farms: the year's average, less the margin for hard winters. */
    public static int plannedFarmingPercent(SeasonClimate climate) {
        return yearlyFarmingPercent(climate) * 100 / Config.SEASON_FARM_MARGIN.getAsInt();
    }

    /** Average of the four seasons. */
    public static int yearlyFarmingPercent(SeasonClimate climate) {
        int sum = 0;
        for (YearSeason season : YearSeason.values()) {
            sum += farmingPercent(season, climate);
        }
        return sum / YearSeason.values().length;
    }

    /**
     * Share (0 to 1) of the full winter reserve to hold today: grows evenly from the first day of summer to the last
     * of autumn, then goes down with the winter days left.
     */
    public static double reserveShare(SeasonState state) {
        if (state == null) {
            return 0;
        }
        double length = state.daysLength();
        return switch (state.season()) {
            case SPRING -> 0;
            case SUMMER -> (state.day() + 1) / (2 * length);
            case AUTUMN -> (length + state.day() + 1) / (2 * length);
            case WINTER -> (length - state.day() - 1) / length;
        };
    }

    /**
     * Food the village wants in stock today for the winter, on top of its usual target: seasons.winterReserveDays of
     * what its winter production will not cover, times the day's share. None in a warm climate, nor for a player's
     * colony (the player decides).
     */
    public static long winterReserve(SeasonState state, SeasonClimate climate, VillageEconomy village) {
        double share = reserveShare(state);
        if (share <= 0 || climate == SeasonClimate.WARM || !village.isAutonomous()) {
            return 0;
        }
        List<ConsumptionRules.Rate> rates = ConsumptionRules.rates();
        if (rates.isEmpty() || rates.get(0).perProducer()) {
            return 0;
        }
        double eaten = rates.get(0).milliPerHead() * village.getPopulation() / 1000.0;
        // What a virtual village still makes in winter; unknown for a real colony, which then keeps the full reserve.
        double made = village.getId().isVirtual() ? VirtualSpecialization.dailySupply(rates.get(0).category(),
                village.getVirtualJobs(), village.getVirtualYields(), village.getNaturalResources(),
                farmingPercent(YearSeason.WINTER, climate)) : 0;
        return (long) Math.ceil(Math.max(0, eaten - made) * Config.SEASON_WINTER_RESERVE_DAYS.getAsInt() * share);
    }

    /** Applies the day's season to the village: its farming percentage and its winter reserve. */
    public static void apply(SeasonState state, SeasonClimate climate, VillageEconomy village) {
        village.setSeason(farmingPercent(state, climate), winterReserve(state, climate, village));
    }
}
