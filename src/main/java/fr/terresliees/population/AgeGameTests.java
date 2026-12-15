package fr.terresliees.population;

import fr.terresliees.Config;
import fr.terresliees.TerresLiees;
import fr.terresliees.economy.EconomyData;
import fr.terresliees.economy.ProductionRules;
import fr.terresliees.economy.VillageEconomy;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** GameTests of phase 3, step 3 (villagers' ages). They assume the default config values. */
@GameTestHolder(TerresLiees.MODID)
@PrefixGameTestTemplate(false)
public final class AgeGameTests {
    private static final String EMPTY = "empty";
    private static final long TODAY = 1000;

    private AgeGameTests() {
    }

    @GameTest(template = EMPTY)
    public static void citizensAlreadyThereGetCoherentAges(GameTestHelper helper) {
        VillageEconomy village = new EconomyData().createTestVillage(Level.OVERWORLD, "Valbrume");
        RandomSource random = RandomSource.create(1);
        List<AgeRules.CitizenStatus> citizens = new ArrayList<>();
        for (int id = 1; id <= 200; id++) {
            citizens.add(new AgeRules.CitizenStatus(id, id % 4 == 0)); // one in four is a child
        }
        AgeRules.syncAges(village, citizens, TODAY, random);
        check(helper, true, village.areCitizenAgesTracked(), "ages tracked");
        check(helper, 200, village.getCitizenBirthDays().size(), "every citizen has an age");
        int youngestChild = 1000, oldestChild = -1, youngestAdult = 1000, oldestAdult = -1;
        for (AgeRules.CitizenStatus citizen : citizens) {
            int age = AgeRules.ageYears(village.getCitizenBirthDay(citizen.citizenId()), TODAY);
            if (citizen.child()) {
                youngestChild = Math.min(youngestChild, age);
                oldestChild = Math.max(oldestChild, age);
            } else {
                youngestAdult = Math.min(youngestAdult, age);
                oldestAdult = Math.max(oldestAdult, age);
            }
        }
        check(helper, 0, youngestChild, "youngest child");
        check(helper, 17, oldestChild, "oldest child");
        check(helper, 18, youngestAdult, "youngest adult");
        check(helper, 40, oldestAdult, "oldest adult");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void agesFollowTheColony(GameTestHelper helper) {
        VillageEconomy village = new EconomyData().createTestVillage(Level.OVERWORLD, "Valbrume");
        RandomSource random = RandomSource.create(2);
        AgeRules.syncAges(village, List.of(new AgeRules.CitizenStatus(1, false), new AgeRules.CitizenStatus(2, true),
                new AgeRules.CitizenStatus(3, false)), TODAY, random);
        long adultBirthDay = village.getCitizenBirthDay(1);
        village.setCitizenBirthDay(2, AgeRules.birthDayForAge(5, TODAY));

        // Later: citizen 2 grew up (MineColonies), 3 left, 4 is born, 5 arrives as an adult.
        long later = TODAY + 3;
        AgeRules.syncAges(village, List.of(new AgeRules.CitizenStatus(1, false), new AgeRules.CitizenStatus(2, false),
                new AgeRules.CitizenStatus(4, true), new AgeRules.CitizenStatus(5, false)), later, random);
        check(helper, adultBirthDay, village.getCitizenBirthDay(1), "an adult keeps its birth day");
        check(helper, 18, AgeRules.ageYears(village.getCitizenBirthDay(2), later), "a child that grew up is 18");
        check(helper, null, village.getCitizenBirthDay(3), "a citizen who left is forgotten");
        check(helper, later, village.getCitizenBirthDay(4), "a new child is born today");
        int newcomer = AgeRules.ageYears(village.getCitizenBirthDay(5), later);
        if (newcomer < 18 || newcomer > 40) {
            helper.fail("adult newcomer aged " + newcomer);
            return;
        }

        // An adult already older than 18 is not changed when synced again.
        village.setCitizenBirthDay(2, AgeRules.birthDayForAge(30, later));
        AgeRules.syncAges(village, List.of(new AgeRules.CitizenStatus(2, false)), later, random);
        check(helper, 30, AgeRules.ageYears(village.getCitizenBirthDay(2), later), "adult of 30 untouched");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void eldersProduceLess(GameTestHelper helper) {
        check(helper, AgeGroup.CHILD, AgeRules.group(true, 70), "MineColonies child");
        check(helper, AgeGroup.ADULT, AgeRules.group(false, 59), "59 years");
        check(helper, AgeGroup.ELDER, AgeRules.group(false, 60), "60 years");
        check(helper, 1.0, AgeRules.productionFactor(AgeGroup.ADULT), "adult factor");
        check(helper, 0.7, AgeRules.productionFactor(AgeGroup.ELDER), "elder factor");
        long normal = Config.UNITS_PER_WORKER_PER_DAY.getAsInt();
        check(helper, normal, ProductionRules.workerUnits(1.0, 1.0, 1.0), "adult production");
        check(helper, (long) Math.floor(normal * 0.7), ProductionRules.workerUnits(1.0, 1.0, 0.7), "elder production");
        check(helper, (long) Math.floor(normal * 1.25 * 0.5 * 0.7), ProductionRules.workerUnits(1.25, 0.5, 0.7),
                "elder with a good tool, half fed");
        helper.succeed();
    }

    // --- Death of old age (step 4) ---

    @GameTest(template = EMPTY)
    public static void onlyOldAdultsDieOfOldAge(GameTestHelper helper) {
        VillageEconomy village = new EconomyData().createTestVillage(Level.OVERWORLD, "Valbrume");
        RandomSource random = RandomSource.create(4);
        village.setCitizenBirthDay(1, AgeRules.birthDayForAge(59, TODAY));   // adult of 59: no risk yet
        village.setCitizenBirthDay(2, AgeRules.birthDayForAge(2000, TODAY)); // child for MineColonies: never
        village.setCitizenBirthDay(3, AgeRules.birthDayForAge(2000, TODAY)); // certain death (10000 / 10000)
        List<AgeRules.CitizenStatus> citizens = List.of(new AgeRules.CitizenStatus(1, false),
                new AgeRules.CitizenStatus(2, true), new AgeRules.CitizenStatus(3, false),
                new AgeRules.CitizenStatus(4, false)); // 4: age unknown, never
        for (int i = 0; i < 1000; i++) {
            check(helper, List.of(3), OldAgeRules.drawDeaths(village, citizens, TODAY, random), "deaths of the day");
        }
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void villagersLiveAboutSeventyYears(GameTestHelper helper) {
        // Same settings as governors: 0.25% a day at 60, plus 0.1% per year, about 70 on average.
        VillageEconomy village = new EconomyData().createTestVillage(Level.OVERWORLD, "Valbrume");
        RandomSource random = RandomSource.create(9);
        int count = 2000;
        List<AgeRules.CitizenStatus> alive = new ArrayList<>();
        for (int id = 1; id <= count; id++) {
            village.setCitizenBirthDay(id, AgeRules.birthDayForAge(60, 0));
            alive.add(new AgeRules.CitizenStatus(id, false));
        }
        long totalAge = 0;
        for (long day = 0; !alive.isEmpty(); day++) {
            List<Integer> deaths = OldAgeRules.drawDeaths(village, alive, day, random);
            for (int id : deaths) {
                totalAge += AgeRules.ageYears(village.getCitizenBirthDay(id), day);
            }
            alive.removeIf(citizen -> deaths.contains(citizen.citizenId()));
        }
        long average = totalAge / count;
        if (average < 68 || average > 72) {
            helper.fail("average age at death " + average + ", expected about 70");
            return;
        }
        helper.succeed();
    }

    private static void check(GameTestHelper helper, Object expected, Object actual, String what) {
        if (!Objects.equals(expected, actual)) {
            helper.fail(what + ": expected " + expected + ", got " + actual);
        }
    }
}
