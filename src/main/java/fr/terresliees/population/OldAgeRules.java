package fr.terresliees.population;

import fr.terresliees.Config;
import fr.terresliees.economy.SalaryRules;
import fr.terresliees.economy.VillageEconomy;
import fr.terresliees.governor.GovernorRules;
import net.minecraft.util.RandomSource;

import java.util.ArrayList;
import java.util.List;

/**
 * Death of old age of villagers (phase 3, step 4), with the same chance as governors ({@link GovernorRules#deathChance},
 * config section aging). Only the rules and the village's own data are here: removing the citizen from its
 * MineColonies colony is {@code VillageService.oldAgeDeaths}.
 */
public final class OldAgeRules {

    private OldAgeRules() {
    }

    /**
     * Draws who dies of old age today among these citizens. Nobody if aging.villagersDieOfOldAge is false or
     * aging.immortality is true; never a child (for MineColonies) nor a citizen whose age is not known yet.
     *
     * @return the ids of the citizens who die today, in the order given
     */
    public static List<Integer> drawDeaths(VillageEconomy village, List<AgeRules.CitizenStatus> citizens, long today,
                                           RandomSource random) {
        List<Integer> deaths = new ArrayList<>();
        if (!Config.VILLAGERS_DIE_OF_OLD_AGE.getAsBoolean()) {
            return deaths;
        }
        for (AgeRules.CitizenStatus citizen : citizens) {
            Long birthDay = village.getCitizenBirthDay(citizen.citizenId());
            if (citizen.child() || birthDay == null) {
                continue;
            }
            int chance = GovernorRules.deathChance(AgeRules.ageYears(birthDay, today));
            if (chance > 0 && random.nextInt(10_000) < chance) {
                deaths.add(citizen.citizenId());
            }
        }
        return deaths;
    }

    /**
     * What the death changes in the village's own data: the citizen's savings go back to the treasury and its age
     * is forgotten.
     *
     * @return the savings returned to the treasury
     */
    public static long onDeath(VillageEconomy village, int citizenId) {
        long savings = SalaryRules.returnSavings(village, citizenId);
        village.forgetCitizenAge(citizenId);
        return savings;
    }
}
