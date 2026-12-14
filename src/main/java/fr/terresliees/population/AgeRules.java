package fr.terresliees.population;

import fr.terresliees.Config;
import fr.terresliees.economy.VillageEconomy;
import net.minecraft.util.RandomSource;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Ages of villagers (phase 3, step 3). MineColonies has no years, so the addon keeps each citizen's birth day on the
 * mod's calendar (see {@code EconomyData.getCalendarDay}), in the village. MineColonies still decides when a child
 * grows up (it decides who can work): the age only follows. All values are in the config (section aging).
 */
public final class AgeRules {

    /** A citizen as MineColonies sees it: its id and whether it is still a child. */
    public record CitizenStatus(int citizenId, boolean child) {
    }

    private AgeRules() {
    }

    /** Age in whole years on this day of the calendar (aging.daysPerYear days per year). */
    public static int ageYears(long birthDay, long today) {
        return (int) Math.floorDiv(today - birthDay, (long) Config.DAYS_PER_YEAR.getAsInt());
    }

    /** Birth day that gives exactly this age today (first day of that year of age). */
    public static long birthDayForAge(int years, long today) {
        return today - (long) years * Config.DAYS_PER_YEAR.getAsInt();
    }

    /** Birth day of someone whose age is drawn uniformly between these ages (any day of those years). */
    public static long randomBirthDay(int minYears, int maxYears, long today, RandomSource random) {
        int min = Math.min(minYears, maxYears);
        int max = Math.max(minYears, maxYears);
        int daysPerYear = Config.DAYS_PER_YEAR.getAsInt();
        return today - ((long) min * daysPerYear + random.nextInt((max - min + 1) * daysPerYear));
    }

    /** Child if MineColonies says so; otherwise elder from aging.oldAgeStart, adult before. */
    public static AgeGroup group(boolean child, int ageYears) {
        if (child) {
            return AgeGroup.CHILD;
        }
        return ageYears >= Config.OLD_AGE_START.getAsInt() ? AgeGroup.ELDER : AgeGroup.ADULT;
    }

    /** Production multiplier of a worker of this age group: aging.elderProductionPercent for elders, else 1. */
    public static double productionFactor(AgeGroup group) {
        return group == AgeGroup.ELDER ? Config.ELDER_PRODUCTION_PERCENT.getAsInt() / 100.0 : 1.0;
    }

    /**
     * Brings the village's birth days in line with its citizens, once a day and whenever the village is read:
     * <ul>
     *   <li>the first time (citizens already there): children get an age from 0 to aging.adultAge - 1,
     *       adults from aging.newAdultAgeMin to newAdultAgeMax;</li>
     *   <li>later, a new child is born today, a new adult (recruited visitor, migrant...) gets an adult age;</li>
     *   <li>a child that MineColonies grew up and is younger than aging.adultAge gets exactly that age;</li>
     *   <li>citizens who are gone are forgotten.</li>
     * </ul>
     */
    public static void syncAges(VillageEconomy village, List<CitizenStatus> citizens, long today, RandomSource random) {
        boolean firstTime = !village.areCitizenAgesTracked();
        int adultAge = Config.ADULT_AGE.getAsInt();
        Set<Integer> present = new HashSet<>();
        for (CitizenStatus citizen : citizens) {
            present.add(citizen.citizenId());
            Long birthDay = village.getCitizenBirthDay(citizen.citizenId());
            if (birthDay == null) {
                long newBirthDay;
                if (citizen.child()) {
                    newBirthDay = firstTime ? randomBirthDay(0, adultAge - 1, today, random) : today;
                } else {
                    newBirthDay = randomBirthDay(Config.NEW_ADULT_AGE_MIN.getAsInt(), Config.NEW_ADULT_AGE_MAX.getAsInt(),
                            today, random);
                }
                village.setCitizenBirthDay(citizen.citizenId(), newBirthDay);
            } else if (!citizen.child() && ageYears(birthDay, today) < adultAge) {
                village.setCitizenBirthDay(citizen.citizenId(), birthDayForAge(adultAge, today)); // just grew up
            }
        }
        village.forgetCitizenAgesExcept(present);
        village.markCitizenAgesTracked();
    }
}
