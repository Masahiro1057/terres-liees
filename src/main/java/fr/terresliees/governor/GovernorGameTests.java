package fr.terresliees.governor;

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
            Governor governor = GovernorRules.generate(random);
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
        Governor governor = new Governor("Aldric Fontaine", 10, 20, 30, 40, Priority.POWER);
        Governor edited = governor.withTrait(Trait.GENEROSITY, 95).withPriority(Priority.WELLBEING).withName("Mahaut Vidal");
        check(helper, new Governor("Mahaut Vidal", 10, 20, 95, 40, Priority.WELLBEING), edited, "edited copy");
        check(helper, 30, governor.generosity(), "the original does not change");
        check(helper, edited, Governor.load(edited.save()), "save and load");

        CompoundTag broken = edited.save();
        broken.putInt(Trait.AMBITION.name(), 250);
        broken.putString("priority", "NOTHING");
        check(helper, new Governor("Mahaut Vidal", 100, 20, 95, 40, Priority.WEALTH), Governor.load(broken),
                "broken save repaired");

        try {
            governor.withTrait(Trait.PRUDENCE, 101);
            helper.fail("a trait above 100 was accepted");
            return;
        } catch (IllegalArgumentException expected) {
            // fine
        }
        helper.succeed();
    }

    private static Personality personality(int ambition, int prudence, int generosity, int aggressiveness) {
        return GovernorRules.personality(new Governor("Test", ambition, prudence, generosity, aggressiveness, Priority.WEALTH));
    }

    private static void check(GameTestHelper helper, Object expected, Object actual, String what) {
        if (!Objects.equals(expected, actual)) {
            helper.fail(what + ": expected " + expected + ", got " + actual);
        }
    }
}
