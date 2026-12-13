package fr.terresliees.building;

import fr.terresliees.Config;

import java.util.List;

/** Rules of the trading post (phase 2, step 11) that do not need MineColonies, so GameTests can check them. */
public final class TradingPostRules {
    public static final int MAX_LEVEL = 5;

    private TradingPostRules() {
    }

    /**
     * Number of merchants a trading post of this level can host (config: tradingPost.merchantsPerLevel).
     * Level 0 (not built yet) hosts none; levels missing from the list use its last value.
     */
    public static int merchantCapacity(int level) {
        List<? extends Integer> perLevel = Config.MERCHANTS_PER_LEVEL.get();
        if (level <= 0 || perLevel.isEmpty()) {
            return 0;
        }
        return perLevel.get(Math.min(level, perLevel.size()) - 1);
    }
}
