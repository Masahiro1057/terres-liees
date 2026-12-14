package fr.terresliees.governor;

import fr.terresliees.Config;
import net.minecraft.util.RandomSource;

/**
 * Rules of governors: how a governor is drawn and how its personality is deduced (phase 3, step 1); its age, death
 * of old age and successor (step 2). All values are in the config (sections governors and aging). Days are days of
 * the economy calendar ({@code EconomyData.getCalendarDay}), which moves on by one at each economy day.
 */
public final class GovernorRules {

    private GovernorRules() {
    }

    /**
     * A new governor: each trait drawn uniformly between governors.traitMin and traitMax, then a priority
     * ({@link #choosePriority}) and a name.
     */
    public static Governor generate(RandomSource random, long today) {
        int min = Math.min(Config.GOVERNOR_TRAIT_MIN.getAsInt(), Config.GOVERNOR_TRAIT_MAX.getAsInt());
        int max = Math.max(Config.GOVERNOR_TRAIT_MIN.getAsInt(), Config.GOVERNOR_TRAIT_MAX.getAsInt());
        int ambition = min + random.nextInt(max - min + 1);
        int prudence = min + random.nextInt(max - min + 1);
        int generosity = min + random.nextInt(max - min + 1);
        int aggressiveness = min + random.nextInt(max - min + 1);
        Priority priority = choosePriority(ambition, prudence, generosity, aggressiveness, random);
        return new Governor(GovernorNames.pick(random), ambition, prudence, generosity, aggressiveness, priority,
                newBirthDay(random, today));
    }

    // --- Age, death and succession (step 2) ---

    /**
     * Birth day of a new governor: an adult whose age is drawn uniformly between governors.startAgeMin and
     * startAgeMax years (any day of those years).
     */
    public static long newBirthDay(RandomSource random, long today) {
        int min = Math.min(Config.GOVERNOR_START_AGE_MIN.getAsInt(), Config.GOVERNOR_START_AGE_MAX.getAsInt());
        int max = Math.max(Config.GOVERNOR_START_AGE_MIN.getAsInt(), Config.GOVERNOR_START_AGE_MAX.getAsInt());
        int daysPerYear = Config.DAYS_PER_YEAR.getAsInt();
        long ageInDays = (long) min * daysPerYear + random.nextInt((max - min + 1) * daysPerYear);
        return today - ageInDays;
    }

    /** Birth day that gives exactly this age today (first day of that year of age). */
    public static long birthDayForAge(int years, long today) {
        return today - (long) years * Config.DAYS_PER_YEAR.getAsInt();
    }

    /** Age in whole years on this day of the calendar (aging.daysPerYear days per year). */
    public static int ageYears(Governor governor, long today) {
        return (int) Math.floorDiv(today - governor.birthDay(), (long) Config.DAYS_PER_YEAR.getAsInt());
    }

    /** Chance of dying of old age today, in ten-thousandths, with the config values. */
    public static int deathChance(int ageYears) {
        return deathChance(ageYears, Config.IMMORTALITY.getAsBoolean(), Config.OLD_AGE_START.getAsInt(),
                Config.DEATH_CHANCE_AT_OLD_AGE.getAsInt(), Config.DEATH_CHANCE_INCREASE_PER_YEAR.getAsInt());
    }

    /**
     * Chance of dying of old age today, in ten-thousandths (10000 = certain): none if immortal or younger than
     * oldAgeStart; otherwise chanceAtOldAge, plus increasePerYear for each full year past oldAgeStart (at most 10000).
     */
    public static int deathChance(int ageYears, boolean immortal, int oldAgeStart, int chanceAtOldAge, int increasePerYear) {
        if (immortal || ageYears < oldAgeStart) {
            return 0;
        }
        long chance = chanceAtOldAge + (long) increasePerYear * (ageYears - oldAgeStart);
        return (int) Math.min(10_000, chance);
    }

    /** Draws whether the governor dies of old age today. */
    public static boolean diesToday(Governor governor, long today, RandomSource random) {
        int chance = deathChance(ageYears(governor, today));
        return chance > 0 && random.nextInt(10_000) < chance;
    }

    /**
     * The successor of a governor: each trait inherited with a random change from -v to +v
     * (v = governors.successionTraitVariation, result kept within 0-100), the priority drawn again from those traits,
     * a new name and the age of a new governor.
     */
    public static Governor successor(Governor previous, long today, RandomSource random) {
        int variation = Config.GOVERNOR_SUCCESSION_TRAIT_VARIATION.getAsInt();
        int ambition = inherit(previous.ambition(), variation, random);
        int prudence = inherit(previous.prudence(), variation, random);
        int generosity = inherit(previous.generosity(), variation, random);
        int aggressiveness = inherit(previous.aggressiveness(), variation, random);
        Priority priority = choosePriority(ambition, prudence, generosity, aggressiveness, random);
        return new Governor(GovernorNames.pick(random), ambition, prudence, generosity, aggressiveness, priority,
                newBirthDay(random, today));
    }

    private static int inherit(int trait, int variation, RandomSource random) {
        return Governor.clamp(trait - variation + random.nextInt(2 * variation + 1));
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
