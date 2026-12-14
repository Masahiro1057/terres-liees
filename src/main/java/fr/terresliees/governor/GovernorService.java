package fr.terresliees.governor;

import fr.terresliees.TerresLiees;
import fr.terresliees.economy.VillageEconomy;
import net.minecraft.util.RandomSource;

/** What happens to a village's governor each economy day (phase 3, step 2). */
public final class GovernorService {

    private GovernorService() {
    }

    /**
     * One day of the governor's life: it may die of old age ({@link GovernorRules#diesToday}); then its successor
     * ({@link GovernorRules#successor}) takes its place, and the succession is written to the log.
     *
     * @return the successor, or null if the governor is still alive
     */
    public static Governor liveOneDay(VillageEconomy village, long today, RandomSource random) {
        Governor governor = village.getGovernor();
        if (governor == null || !GovernorRules.diesToday(governor, today, random)) {
            return null;
        }
        return succeed(village, today, random, "died of old age");
    }

    /** Replaces the governor by its successor now (also used by the debug command). */
    public static Governor succeed(VillageEconomy village, long today, RandomSource random, String reason) {
        Governor previous = village.getGovernor();
        Governor successor = GovernorRules.successor(previous, today, random);
        village.setGovernor(successor);
        TerresLiees.LOGGER.info("Village {}: governor {} {} at {}; successor {} ({}, aged {})",
                village.getName(), previous.name(), reason, GovernorRules.ageYears(previous, today),
                successor.name(), GovernorRules.personality(successor).name(), GovernorRules.ageYears(successor, today));
        return successor;
    }
}
