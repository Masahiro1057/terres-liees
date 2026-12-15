package fr.terresliees.diplomacy;

import fr.terresliees.Config;
import fr.terresliees.economy.VillageEconomy;

import java.util.UUID;

/**
 * Reputation of each player with each village (phase 3, step 6), from -100 to +100, starting at 0. For now it goes
 * up with trades at the village's trading post: one point per reputation.emeraldsPerPoint emeralds of value.
 */
public final class ReputationRules {
    public static final int MIN = -100;
    public static final int MAX = 100;

    private ReputationRules() {
    }

    /** Points earned for a trade at the trading post worth this total (in village money). */
    public static int pointsForTrade(long total) {
        long perPoint = (long) Config.EMERALD_VALUE.getAsInt() * Config.REPUTATION_EMERALDS_PER_POINT.getAsInt();
        return perPoint <= 0 ? 0 : (int) Math.min(MAX - MIN, total / perPoint);
    }

    /** Moves the player's reputation with the village by delta (kept within -100..100). */
    public static void change(VillageEconomy village, UUID player, int delta) {
        set(village, player, (int) Math.max(MIN, Math.min(MAX, (long) village.getPlayerReputation(player) + delta)));
    }

    public static void set(VillageEconomy village, UUID player, int value) {
        village.setPlayerReputation(player, Math.max(MIN, Math.min(MAX, value)));
    }

    /** After a trade at the trading post worth this total. */
    public static void onPlayerTrade(VillageEconomy village, UUID player, long total) {
        int points = pointsForTrade(total);
        if (points > 0) {
            change(village, player, points);
        }
    }
}
