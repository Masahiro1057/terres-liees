package fr.terresliees.season;

/**
 * The world's season today. "No season" (no season mod, or switched off) is a null state everywhere.
 *
 * @param day        day within the season, from 0
 * @param daysLength days a season lasts, at least 1
 */
public record SeasonState(YearSeason season, int day, int daysLength) {
    public SeasonState {
        daysLength = Math.max(1, daysLength);
        day = Math.max(0, Math.min(daysLength - 1, day));
    }
}
