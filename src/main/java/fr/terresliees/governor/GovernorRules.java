package fr.terresliees.governor;

import fr.terresliees.Config;
import net.minecraft.util.RandomSource;

/**
 * Rules of phase 3, step 1: how a governor is drawn and how its personality is deduced. All thresholds are in the
 * config (section governors).
 */
public final class GovernorRules {

    private GovernorRules() {
    }

    /**
     * A new governor: each trait drawn uniformly between governors.traitMin and traitMax, then a priority
     * ({@link #choosePriority}) and a name.
     */
    public static Governor generate(RandomSource random) {
        int min = Math.min(Config.GOVERNOR_TRAIT_MIN.getAsInt(), Config.GOVERNOR_TRAIT_MAX.getAsInt());
        int max = Math.max(Config.GOVERNOR_TRAIT_MIN.getAsInt(), Config.GOVERNOR_TRAIT_MAX.getAsInt());
        int ambition = min + random.nextInt(max - min + 1);
        int prudence = min + random.nextInt(max - min + 1);
        int generosity = min + random.nextInt(max - min + 1);
        int aggressiveness = min + random.nextInt(max - min + 1);
        Priority priority = choosePriority(ambition, prudence, generosity, aggressiveness, random);
        return new Governor(GovernorNames.pick(random), ambition, prudence, generosity, aggressiveness, priority);
    }

    /**
     * The priority follows the character, with some chance: each priority scores its trait (wealth: ambition, power:
     * aggressiveness, knowledge: prudence, well-being: generosity) plus a random bonus from 0 to
     * governors.priorityRandomness; the highest score wins (ties: in the enum's order).
     */
    public static Priority choosePriority(int ambition, int prudence, int generosity, int aggressiveness, RandomSource random) {
        int randomness = Config.GOVERNOR_PRIORITY_RANDOMNESS.getAsInt();
        Priority best = null;
        int bestScore = Integer.MIN_VALUE;
        for (Priority priority : Priority.values()) {
            int trait = switch (priority) {
                case WEALTH -> ambition;
                case POWER -> aggressiveness;
                case KNOWLEDGE -> prudence;
                case WELLBEING -> generosity;
            };
            int score = trait + random.nextInt(randomness + 1);
            if (score > bestScore) {
                best = priority;
                bestScore = score;
            }
        }
        return best;
    }

    /**
     * Personality deduced from the traits:
     * <ul>
     *   <li>cautious: prudence at least governors.cautiousMinPrudence, and at least as high as ambition;</li>
     *   <li>otherwise opportunist: ambition at least governors.opportunistMinAmbition and generosity below
     *       governors.opportunistMaxGenerosity;</li>
     *   <li>otherwise loyal.</li>
     * </ul>
     */
    public static Personality personality(Governor governor) {
        if (governor.prudence() >= Config.GOVERNOR_CAUTIOUS_MIN_PRUDENCE.getAsInt() && governor.prudence() >= governor.ambition()) {
            return Personality.CAUTIOUS;
        }
        if (governor.ambition() >= Config.GOVERNOR_OPPORTUNIST_MIN_AMBITION.getAsInt()
                && governor.generosity() < Config.GOVERNOR_OPPORTUNIST_MAX_GENEROSITY.getAsInt()) {
            return Personality.OPPORTUNIST;
        }
        return Personality.LOYAL;
    }
}
