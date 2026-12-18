package fr.terresliees.population;

import fr.terresliees.TerresLiees;
import fr.terresliees.diplomacy.RelationRules;
import fr.terresliees.economy.EconomyData;
import fr.terresliees.economy.VillageEconomy;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.Objects;

/**
 * GameTests of phase 3, step 10a (migration decisions). Default config: hamlet of 30 inhabitants, chance 5 to 150
 * ten-thousandths, 1 departure a day, gain of 5 well-being points at least, weights 2 (well-being), 1 (relation),
 * 5 per hundred blocks (test villages have no center, so no distance).
 */
@GameTestHolder(TerresLiees.MODID)
@PrefixGameTestTemplate(false)
public final class MigrationGameTests {
    private static final String EMPTY = "empty";

    private MigrationGameTests() {
    }

    private static Wellbeing wellbeing(int score) {
        return new Wellbeing(score, score, score, score, score, score);
    }

    private static VillageEconomy village(EconomyData data, String name, int score) {
        VillageEconomy village = data.createTestVillage(Level.OVERWORLD, name);
        village.setWellbeing(wellbeing(score));
        village.setPopulation(30);
        return village;
    }

    @GameTest(template = EMPTY)
    public static void chanceFallsWithWellbeing(GameTestHelper helper) {
        check(helper, 5, MigrationRules.departureChance(100), "stable village");
        check(helper, 150, MigrationRules.departureChance(0), "miserable village");
        check(helper, 77, MigrationRules.departureChance(50), "halfway: 5 + 145 / 2");
        check(helper, 150, MigrationRules.departureChance(-20), "score below 0");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void bestDestinationWins(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy origin = village(data, "Origine", 40);
        VillageEconomy better = village(data, "Mieux", 80);       // gain 40 x 2 = 80
        VillageEconomy friend = village(data, "Amie", 70);        // gain 30 x 2 + relation 50 = 110
        VillageEconomy same = village(data, "Pareille", 42);      // gain 2: not enough
        VillageEconomy enemy = village(data, "Ennemie", 95);      // conflict: never
        village(data, "Inconnue", 100);                           // not known: never
        VillageEconomy small = village(data, "Petite", 100);      // not a hamlet: never
        small.setPopulation(29);
        RelationRules.meet(origin, better);
        RelationRules.meet(origin, friend);
        RelationRules.set(origin, friend, 50);
        RelationRules.meet(origin, same);
        RelationRules.meet(origin, enemy);
        RelationRules.meet(origin, small);
        RelationRules.set(origin, enemy, -100);

        List<MigrationRules.Destination> destinations = MigrationRules.destinations(data, origin);
        check(helper, 2, destinations.size(), "destinations");
        check(helper, friend, destinations.get(0).village(), "first destination");
        check(helper, 110L, destinations.get(0).score(), "friend's score");
        check(helper, better, destinations.get(1).village(), "second destination");
        check(helper, 80L, destinations.get(1).score(), "better's score");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void adultsLeaveOneADay(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy origin = village(data, "Origine", 40);
        VillageEconomy better = village(data, "Mieux", 80);
        RelationRules.meet(origin, better);
        List<MigrationRules.Resident> residents = List.of(new MigrationRules.Resident(1, "Enfant", true),
                new MigrationRules.Resident(2, "Anne", false), new MigrationRules.Resident(3, "Paul", false));

        List<Migration> migrations = MigrationRules.decideDay(data, origin, residents, 12, bound -> 0);
        check(helper, 1, migrations.size(), "one departure a day");
        check(helper, new Migration(12, 2, "Anne", origin.getId(), "Origine", better.getId(), "Mieux",
                Migration.Outcome.DECIDED), migrations.get(0), "the first adult, never the child");

        check(helper, 0, MigrationRules.decideDay(data, origin, residents, 12, bound -> 9_999).size(), "bad luck");
        check(helper, 0, MigrationRules.decideDay(data, origin, residents, 12, bound -> 92).size(),
                "chance 92 at well-being 40 (5 + 145 x 60 / 100): a roll of 92 stays");
        check(helper, 1, MigrationRules.decideDay(data, origin, residents, 12, bound -> 91).size(), "a roll of 91 leaves");

        origin.setPopulation(29);
        check(helper, 0, MigrationRules.decideDay(data, origin, residents, 12, bound -> 0).size(), "not a hamlet");
        origin.setPopulation(30);
        better.setWellbeing(wellbeing(44));
        check(helper, 0, MigrationRules.decideDay(data, origin, residents, 12, bound -> 0).size(), "nowhere better");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void onlyTheLastNotesAreKept(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy origin = village(data, "Origine", 40);
        VillageEconomy better = village(data, "Mieux", 80);
        for (int i = 0; i < 12; i++) {
            origin.addMigration(new Migration(i, i, "Citoyen " + i, origin.getId(), "Origine", better.getId(), "Mieux",
                    i == 11 ? Migration.Outcome.TOWN_HALL : Migration.Outcome.DECIDED));
        }
        check(helper, 10, origin.getMigrations().size(), "notes kept");
        check(helper, 2L, origin.getMigrations().get(0).day(), "oldest notes dropped");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void arrivalFallsBackToTheTownHall(GameTestHelper helper) {
        check(helper, Migration.Outcome.TAVERN, MigrationRules.arrival(1, 2, true, 10, 10), "tavern with room");
        check(helper, Migration.Outcome.TAVERN, MigrationRules.arrival(2, 5, false, 10, 10), "level 2: 6 places");
        check(helper, Migration.Outcome.TOWN_HALL, MigrationRules.arrival(1, 3, true, 9, 10), "full tavern");
        check(helper, Migration.Outcome.TOWN_HALL, MigrationRules.arrival(0, 0, true, 9, 10), "no tavern");
        check(helper, Migration.Outcome.STAYED, MigrationRules.arrival(0, 0, true, 10, 10), "no free bed");
        check(helper, Migration.Outcome.STAYED, MigrationRules.arrival(1, 3, false, 0, 10), "no town hall");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void migrantsCostLessAndKeepMoneyHome(GameTestHelper helper) {
        check(helper, 5, MigrationRules.recruitCount(10), "half the usual cost");
        check(helper, 1, MigrationRules.recruitCount(1), "at least 1");

        EconomyData data = new EconomyData();
        VillageEconomy origin = village(data, "Origine", 40);
        origin.setCitizenBirthDay(4, 0);
        fr.terresliees.economy.SalaryRules.payWork(origin, 30, List.of(4));
        long before = fr.terresliees.economy.SalaryRules.totalMoney(origin);
        check(helper, 30L, MigrationRules.onDeparture(origin, 4), "savings returned");
        check(helper, before, fr.terresliees.economy.SalaryRules.totalMoney(origin), "money conserved");
        check(helper, null, origin.getCitizenBirthDay(4), "age forgotten");
        helper.succeed();
    }

    private static void check(GameTestHelper helper, Object expected, Object actual, String what) {
        if (!Objects.equals(expected, actual)) {
            helper.fail(what + ": expected " + expected + ", got " + actual);
        }
    }
}
