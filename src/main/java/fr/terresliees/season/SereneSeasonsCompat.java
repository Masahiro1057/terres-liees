package fr.terresliees.season;

import net.minecraft.server.level.ServerLevel;
import sereneseasons.api.season.ISeasonState;
import sereneseasons.api.season.SeasonHelper;

/**
 * The only class that uses Serene Seasons' API. The mod is optional: this class must only be reached after checking
 * that it is loaded (see {@link SeasonService}), otherwise its classes do not exist.
 */
final class SereneSeasonsCompat {

    private SereneSeasonsCompat() {
    }

    /** The season Serene Seasons shows in this world; read only. */
    static SeasonState read(ServerLevel level) {
        ISeasonState state = SeasonHelper.getSeasonState(level);
        YearSeason season = switch (state.getSeason()) {
            case SPRING -> YearSeason.SPRING;
            case SUMMER -> YearSeason.SUMMER;
            case AUTUMN -> YearSeason.AUTUMN;
            case WINTER -> YearSeason.WINTER;
        };
        int dayTicks = Math.max(1, state.getDayDuration());
        int days = Math.max(1, state.getSeasonDuration() / dayTicks);
        return new SeasonState(season, (state.getSeasonCycleTicks() / dayTicks) % days, days);
    }
}
