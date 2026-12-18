package fr.terresliees.governor;

import net.minecraft.world.level.Level;
import fr.terresliees.economy.VillageEconomy;
import fr.terresliees.economy.EconomyData;
import fr.terresliees.TerresLiees;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.RandomSource;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;

/** GameTests of phase 3, step 1 (governors). They assume the default config values. */
@GameTestHolder(TerresLiees.MODID)
@PrefixGameTestTemplate(false)
public final class GovernorGameTests {
    private static final String EMPTY = "empty";

    private GovernorGameTests() {
    }

    @GameTest(template = EMPTY)
    public static void generatedGovernorsAreValidAndVaried(GameTestHelper helper) {
        RandomSource random = RandomSource.create(42);
        Set<Personality> personalities = EnumSet.noneOf(Personality.class);
        Set<Priority> priorities = EnumSet.noneOf(Priority.class);
        for (int i = 0; i < 500; i++) {
            Governor governor = GovernorRules.generate(random, 0);
            for (Trait trait : Trait.values()) {
                int value = governor.trait(trait);
                if (value < 0 || value > 100) {
                    helper.fail(trait + " out of range: " + value);
                    return;
                }
            }
            if (governor.name().isBlank()) {
                helper.fail("governor without a name");
                return;
            }
            personalities.add(GovernorRules.personality(governor));
            priorities.add(governor.priority());
        }
        check(helper, EnumSet.allOf(Personality.class), personalities, "personalities drawn");
        check(helper, EnumSet.allOf(Priority.class), priorities, "priorities drawn");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void personalityFollowsTraits(GameTestHelper helper) {
        // Default thresholds: cautious if prudence >= 60 and >= ambition; else opportunist if ambition >= 60 and
        // generosity < 50; else loyal.
        check(helper, Personality.CAUTIOUS, personality(30, 60, 50, 50), "prudence 60, ambition 30");
        check(helper, Personality.CAUTIOUS, personality(80, 80, 10, 50), "prudence equal to ambition");
        check(helper, Personality.OPPORTUNIST, personality(81, 80, 10, 50), "ambition above high prudence");
        check(helper, Personality.OPPORTUNIST, personality(60, 59, 49, 50), "just at the opportunist thresholds");
        check(helper, Personality.LOYAL, personality(60, 59, 50, 50), "too generous to be an opportunist");
        check(helper, Personality.LOYAL, personality(59, 59, 0, 100), "not ambitious nor prudent enough");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void priorityFollowsTheStrongestTrait(GameTestHelper helper) {
        // With a lead of more than priorityRandomness (30), the matching priority always wins.
        for (int seed = 0; seed < 200; seed++) {
            RandomSource random = RandomSource.create(seed);
            check(helper, Priority.WEALTH, GovernorRules.choosePriority(90, 20, 20, 20, random), "ambitious");
            check(helper, Priority.KNOWLEDGE, GovernorRules.choosePriority(20, 90, 20, 20, random), "prudent");
            check(helper, Priority.WELLBEING, GovernorRules.choosePriority(20, 20, 90, 20, random), "generous");
            check(helper, Priority.POWER, GovernorRules.choosePriority(20, 20, 20, 90, random), "aggressive");
        }
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void governorEditsAndSaving(GameTestHelper helper) {
        Governor governor = new Governor("Aldric Fontaine", 10, 20, 30, 40, Priority.POWER, -300);
        Governor edited = governor.withTrait(Trait.GENEROSITY, 95).withPriority(Priority.WELLBEING).withName("Mahaut Vidal");
        check(helper, new Governor("Mahaut Vidal", 10, 20, 95, 40, Priority.WELLBEING, -300), edited, "edited copy");
        check(helper, 30, governor.generosity(), "the original does not change");
        check(helper, edited, Governor.load(edited.save()), "save and load");

        CompoundTag broken = edited.save();
        broken.putInt(Trait.AMBITION.name(), 250);
        broken.putString("priority", "NOTHING");
        check(helper, new Governor("Mahaut Vidal", 100, 20, 95, 40, Priority.WEALTH, -300), Governor.load(broken),
                "broken save repaired");

        CompoundTag old = edited.save();
        old.remove("birthDay");
        if (Governor.load(old).isBirthDayKnown()) {
            helper.fail("a save without birth day must give an unknown birth day");
            return;
        }

        try {
            governor.withTrait(Trait.PRUDENCE, 101);
            helper.fail("a trait above 100 was accepted");
            return;
        } catch (IllegalArgumentException expected) {
            // fine
        }
        helper.succeed();
    }

    // --- Age, death and succession (step 2) ---

    @GameTest(template = EMPTY)
    public static void newGovernorsAreAdults(GameTestHelper helper) {
        // Default: 25 to 45 years, 10 days per year.
        RandomSource random = RandomSource.create(7);
        int youngest = Integer.MAX_VALUE;
        int oldest = Integer.MIN_VALUE;
        for (int i = 0; i < 1000; i++) {
            Governor governor = GovernorRules.generate(random, 5000);
            int age = GovernorRules.ageYears(governor, 5000);
            youngest = Math.min(youngest, age);
            oldest = Math.max(oldest, age);
        }
        check(helper, 25, youngest, "youngest new governor");
        check(helper, 45, oldest, "oldest new governor");

        Governor governor = GovernorRules.generate(random, 0).withBirthDay(GovernorRules.birthDayForAge(59, 100));
        check(helper, 59, GovernorRules.ageYears(governor, 100), "age just set");
        check(helper, 59, GovernorRules.ageYears(governor, 109), "nine days later, same year");
        check(helper, 60, GovernorRules.ageYears(governor, 110), "ten days later, one year older");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void deathChanceGrowsWithAge(GameTestHelper helper) {
        // Default: 0.25% (25 ten-thousandths) at 60, plus 0.1% (10) per year.
        check(helper, 0, GovernorRules.deathChance(59), "before old age");
        check(helper, 25, GovernorRules.deathChance(60), "at 60");
        check(helper, 45, GovernorRules.deathChance(62), "at 62");
        check(helper, 125, GovernorRules.deathChance(70), "at 70");
        check(helper, 10_000, GovernorRules.deathChance(2000), "certain from 1058");
        check(helper, 0, GovernorRules.deathChance(90, true, 60, 100, 50), "immortality");
        check(helper, 300, GovernorRules.deathChance(50, false, 40, 100, 20), "other settings");

        RandomSource random = RandomSource.create(3);
        Governor young = new Governor("Jeune", 50, 50, 50, 50, Priority.WEALTH, GovernorRules.birthDayForAge(59, 0));
        Governor ancient = young.withBirthDay(GovernorRules.birthDayForAge(2000, 0));
        for (int i = 0; i < 1000; i++) {
            if (GovernorRules.diesToday(young, 0, random)) {
                helper.fail("a governor of 59 died of old age");
                return;
            }
            if (!GovernorRules.diesToday(ancient, 0, random)) {
                helper.fail("a governor of 2000 survived a certain death");
                return;
            }
        }

        // Average age at death of governors reaching 60: about 70 with the default values (the daily chance applies
        // 10 times a year).
        long totalAge = 0;
        int governors = 2000;
        for (int i = 0; i < governors; i++) {
            long day = 0;
            Governor old = young.withBirthDay(GovernorRules.birthDayForAge(60, 0));
            while (!GovernorRules.diesToday(old, day, random)) {
                day++;
            }
            totalAge += GovernorRules.ageYears(old, day);
        }
        long average = totalAge / governors;
        if (average < 68 || average > 72) {
            helper.fail("average age at death " + average + ", expected about 70");
            return;
        }
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void successorInheritsTraits(GameTestHelper helper) {
        RandomSource random = RandomSource.create(11);
        Governor previous = new Governor("Ancien", 100, 50, 0, 70, Priority.WEALTH, GovernorRules.birthDayForAge(80, 0));
        boolean changed = false;
        for (int i = 0; i < 500; i++) {
            Governor successor = GovernorRules.successor(previous, 0, random);
            for (Trait trait : Trait.values()) {
                int gap = Math.abs(successor.trait(trait) - previous.trait(trait));
                if (gap > 15) {
                    helper.fail(trait + " moved by " + gap + ", more than 15");
                    return;
                }
                changed |= gap > 0;
            }
            int age = GovernorRules.ageYears(successor, 0);
            if (age < 25 || age > 45) {
                helper.fail("successor aged " + age);
                return;
            }
        }
        if (!changed) {
            helper.fail("successors are exact copies");
            return;
        }
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void governorDiesAndIsReplacedInItsVillage(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy village = data.createTestVillage(Level.OVERWORLD, "Valbrume");
        RandomSource random = RandomSource.create(5);
        long today = data.nextCalendarDay();
        check(helper, 1L, today, "calendar after one day");

        village.setGovernor(village.getGovernor().withBirthDay(GovernorRules.birthDayForAge(30, today)));
        check(helper, null, GovernorService.liveOneDay(data, village, today, random), "a young governor lives on");

        Governor old = village.getGovernor().withBirthDay(GovernorRules.birthDayForAge(2000, today));
        village.setGovernor(old);
        Governor successor = GovernorService.liveOneDay(data, village, today, random);
        if (successor == null || village.getGovernor() != successor) {
            helper.fail("the old governor was not replaced");
            return;
        }
        int age = GovernorRules.ageYears(successor, today);
        if (age < 25 || age > 45) {
            helper.fail("successor aged " + age);
            return;
        }
        helper.succeed();
    }

    private static Personality personality(int ambition, int prudence, int generosity, int aggressiveness) {
        return GovernorRules.personality(new Governor("Test", ambition, prudence, generosity, aggressiveness, Priority.WEALTH, 0));
    }

    private static void check(GameTestHelper helper, Object expected, Object actual, String what) {
        if (!Objects.equals(expected, actual)) {
            helper.fail(what + ": expected " + expected + ", got " + actual);
        }
    }
}
