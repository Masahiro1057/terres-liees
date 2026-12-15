package fr.terresliees.population;

import fr.terresliees.TerresLiees;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.Objects;

/**
 * GameTests of phase 3, step 5 (well-being). Default config: equal weights, full food at saturation 10, 10 guards per
 * 100 citizens, full salary gauge at 200% of rent 3 + food 4 = 14 per adult.
 */
@GameTestHolder(TerresLiees.MODID)
@PrefixGameTestTemplate(false)
public final class WellbeingGameTests {
    private static final String EMPTY = "empty";

    private WellbeingGameTests() {
    }

    @GameTest(template = EMPTY)
    public static void thrivingVillageIsAtHundred(GameTestHelper helper) {
        // 20 citizens (16 adults), all housed and employed, well fed, 2 guards, 14 paid per adult.
        Wellbeing wellbeing = WellbeingRules.compute(new WellbeingRules.Input(20, 16, 20, 16, 240, 0, 2, 16 * 14));
        check(helper, new Wellbeing(100, 100, 100, 100, 100, 100), wellbeing, "thriving village");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void eachGaugeMeasuresItsNeed(GameTestHelper helper) {
        // 10 citizens (8 adults): 5 housed, 6 employed, average saturation 5, 2 sick, no guard, 7 paid per adult.
        Wellbeing wellbeing = WellbeingRules.compute(new WellbeingRules.Input(10, 8, 5, 6, 50, 2, 0, 56));
        check(helper, 50, wellbeing.food(), "food: saturation 5 of 10");
        check(helper, 50, wellbeing.housing(), "housing: 5 of 10");
        check(helper, 40, wellbeing.safety(), "safety: (health 0.8 + protection 0) / 2");
        check(helper, 75, wellbeing.employment(), "employment: 6 of 8 adults");
        check(helper, 50, wellbeing.salary(), "salary: 7 of 14");
        check(helper, 53, wellbeing.score(), "score: (50 + 50 + 40 + 75 + 50) / 5");

        // Guards: 1 for 10 citizens is the target; more does not go above 100.
        check(helper, 100, WellbeingRules.compute(new WellbeingRules.Input(10, 8, 10, 8, 100, 0, 1, 112)).safety(),
                "one guard for ten citizens");
        check(helper, 100, WellbeingRules.compute(new WellbeingRules.Input(10, 8, 10, 8, 100, 0, 5, 112)).safety(),
                "more guards than needed");
        check(helper, 75, WellbeingRules.compute(new WellbeingRules.Input(20, 8, 10, 8, 100, 0, 1, 112)).safety(),
                "one guard for twenty citizens");

        // A village that was not paid yet has an empty salary gauge; rich adults do not go above 100.
        check(helper, 0, WellbeingRules.compute(new WellbeingRules.Input(10, 8, 10, 8, 100, 0, 1, 0)).salary(), "no pay");
        check(helper, 100, WellbeingRules.compute(new WellbeingRules.Input(10, 8, 10, 8, 100, 0, 1, 10_000)).salary(),
                "high pay");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void emptyVillageAndRounding(GameTestHelper helper) {
        check(helper, new Wellbeing(100, 100, 100, 100, 100, 100),
                WellbeingRules.compute(new WellbeingRules.Input(0, 0, 0, 0, 0, 0, 0, 0)), "no citizen");
        check(helper, 100, WellbeingRules.compute(new WellbeingRules.Input(3, 0, 3, 0, 30, 0, 0, 0)).employment(),
                "children only: nobody needs a job");
        check(helper, 33, WellbeingRules.share(1, 3), "1 of 3");
        check(helper, 66, WellbeingRules.share(2, 3), "2 of 3");
        check(helper, 100, WellbeingRules.share(3, 3), "3 of 3");
        helper.succeed();
    }

    private static void check(GameTestHelper helper, Object expected, Object actual, String what) {
        if (!Objects.equals(expected, actual)) {
            helper.fail(what + ": expected " + expected + ", got " + actual);
        }
    }
}
