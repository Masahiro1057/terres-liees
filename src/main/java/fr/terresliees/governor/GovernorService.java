package fr.terresliees.governor;

import fr.terresliees.TerresLiees;
import fr.terresliees.economy.EconomyData;
import fr.terresliees.economy.VillageEconomy;
import fr.terresliees.journal.JournalEntry;
import fr.terresliees.journal.JournalRules;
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
    public static Governor liveOneDay(EconomyData data, VillageEconomy village, long today, RandomSource random) {
        Governor governor = village.getGovernor();
        if (governor == null || !GovernorRules.diesToday(governor, today, random)) {
            return null;
        }
        return succeed(data, village, today, random, "died of old age", "décès");
    }

    /**
     * Replaces the governor by its successor now (also used by the debug command). The succession is written in the
     * village's journal and sent by messenger to the villages it knows (step 12).
     *
     * @param frenchReason what happened, for the journal ("décès", "retrait")
     */
    public static Governor succeed(EconomyData data, VillageEconomy village, long today, RandomSource random,
                                   String reason, String frenchReason) {
        Governor previous = village.getGovernor();
        Governor successor = GovernorRules.successor(previous, today, random);
        village.setGovernor(successor);
        String role = village.isAutonomous() ? "du gouverneur " : "du bras droit ";
        String text = frenchReason + " " + role + previous.name() + " (" + GovernorRules.ageYears(previous, today)
                + " ans) ; " + successor.name() + " lui succède.";
        JournalRules.announce(data, village, JournalEntry.Kind.GOVERNOR,
                Character.toUpperCase(text.charAt(0)) + text.substring(1),
                "Nouvelles de " + village.getName() + " : " + text);
        TerresLiees.LOGGER.info("Village {}: governor {} {} at {}; successor {} ({}, aged {})",
                village.getName(), previous.name(), reason, GovernorRules.ageYears(previous, today),
                successor.name(), GovernorRules.personality(successor).name(), GovernorRules.ageYears(successor, today));
        return successor;
    }
}
