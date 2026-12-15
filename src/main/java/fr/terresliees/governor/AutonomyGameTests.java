package fr.terresliees.governor;

import fr.terresliees.TerresLiees;
import fr.terresliees.diplomacy.RelationRules;
import fr.terresliees.economy.EconomyData;
import fr.terresliees.economy.ProductionRules;
import fr.terresliees.economy.VillageEconomy;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;

import static fr.terresliees.governor.NeedsGameTests.BREAD;
import static fr.terresliees.governor.NeedsGameTests.check;

/**
 * GameTests of phase 3, step 9b (autonomy or trade). Default config: food made by fishermen, logs by lumberjacks;
 * produce = prudence + 10 per day of shortage (at most 10) + 20 with 500 in the treasury; import = ambition + 20 if a
 * partner sells; +25% production per workplace level above 1.
 */
@GameTestHolder(TerresLiees.MODID)
@PrefixGameTestTemplate(false)
public final class AutonomyGameTests {
    private static final String EMPTY = "empty";
    private static final ResourceLocation FISHERMAN = ResourceLocation.parse("minecolonies:fisherman");
    private static final ResourceLocation BUILDER = ResourceLocation.parse("minecolonies:builder");
    private static final BlockPos FISH_POS = new BlockPos(10, 64, 10);
    private static final BlockPos BUILDER_POS = new BlockPos(0, 64, 0);
    private static final String FOOD = "#c:foods";

    private AutonomyGameTests() {
    }

    private static VillageEconomy govern(VillageEconomy village, int ambition, int prudence, int generosity) {
        village.setGovernor(village.getGovernor().withTrait(Trait.AMBITION, ambition).withTrait(Trait.PRUDENCE, prudence)
                .withTrait(Trait.GENEROSITY, generosity).withPriority(Priority.POWER));
        return village;
    }

    /** An autonomous village of 10 with a fisherman's hut and a builder's hut of the given levels. */
    private static VillageEconomy village(EconomyData data, int fishLevel, int builderLevel) {
        VillageEconomy village = govern(NeedsGameTests.village(data, "Port", 10, 0), 50, 0, 50);
        village.setBuildings(List.of(new BuildingInfo(FISHERMAN, FISH_POS, fishLevel, 5),
                new BuildingInfo(BUILDER, BUILDER_POS, builderLevel, 5)));
        return village;
    }

    @GameTest(template = EMPTY)
    public static void theProjectUpgradesTheLowestBuildingWithinTheBuildersLevel(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        Project builderFirst = AutonomyRules.projectFor(village(data, 1, 1), FOOD, 0);
        check(helper, BUILDER, builderFirst.buildingType(), "level 2 is above the builder: its hut first");
        check(helper, 2, builderFirst.targetLevel(), "builder to level 2");

        Project fish = AutonomyRules.projectFor(village(data, 1, 2), FOOD, 0);
        check(helper, FISHERMAN, fish.buildingType(), "the builder can do it");
        check(helper, FISH_POS, fish.position(), "that hut");
        check(helper, 2, fish.targetLevel(), "one level up");

        VillageEconomy two = village(data, 1, 5);
        BlockPos lowPos = new BlockPos(20, 64, 20);
        two.setBuildings(List.of(new BuildingInfo(FISHERMAN, FISH_POS, 3, 5), new BuildingInfo(FISHERMAN, lowPos, 1, 5),
                new BuildingInfo(BUILDER, BUILDER_POS, 5, 5)));
        check(helper, lowPos, AutonomyRules.projectFor(two, FOOD, 0).position(), "the lowest hut");

        check(helper, null, AutonomyRules.projectFor(village(data, 5, 5), FOOD, 0), "already at its highest level");
        VillageEconomy noBuilder = village(data, 1, 1);
        noBuilder.setBuildings(List.of(new BuildingInfo(FISHERMAN, FISH_POS, 1, 5)));
        check(helper, null, AutonomyRules.projectFor(noBuilder, FOOD, 0), "no builder");
        check(helper, null, AutonomyRules.projectFor(village(data, 1, 2), "#c:tools", 0), "no building makes tools");
        check(helper, null, AutonomyRules.projectFor(NeedsGameTests.village(data, "Test", 10, 0), FOOD, 0),
                "no building at all: nothing new is placed before phase 4");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void governorsWeighAutonomyAgainstTrade(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy loyal = village(data, 1, 2);
        AutonomyRules.Arbitration first = AutonomyRules.arbitrate(loyal, FOOD, true, 0);
        check(helper, 20, first.produceScore(), "prudence 0, no shortage, treasury 1000");
        check(helper, 70, first.importScore(), "ambition 50 + partner");
        check(helper, AutonomyRules.Choice.IMPORT, first.choice(), "import");
        for (int day = 0; day < 6; day++) {
            loyal.recordConsumption(FOOD, 0, 3);
        }
        check(helper, AutonomyRules.Choice.PRODUCE, AutonomyRules.arbitrate(loyal, FOOD, true, 0).choice(),
                "after 6 days of shortage (80 against 70)");

        VillageEconomy cautious = govern(village(data, 1, 2), 0, 80, 50);
        check(helper, AutonomyRules.Choice.PRODUCE, AutonomyRules.arbitrate(cautious, FOOD, true, 0).choice(),
                "cautious: 100 against 20");
        VillageEconomy opportunist = govern(village(data, 1, 2), 80, 0, 0);
        check(helper, AutonomyRules.Choice.IMPORT, AutonomyRules.arbitrate(opportunist, FOOD, true, 0).choice(),
                "opportunist: 20 against 100");
        check(helper, AutonomyRules.Choice.PRODUCE, AutonomyRules.arbitrate(opportunist, FOOD, false, 0).choice(),
                "nobody sells: produce");
        check(helper, AutonomyRules.Choice.IMPORT,
                AutonomyRules.arbitrate(NeedsGameTests.village(data, "Test", 10, 0), FOOD, false, 0).choice(),
                "no project possible: nothing to produce");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void aGovernorThatProducesOnlyBuysTheGap(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy port = govern(village(data, 1, 2), 0, 80, 50); // cautious
        VillageEconomy granary = govern(NeedsGameTests.village(data, "Grenier", 0, 0), 50, 0, 50);
        granary.addStock(BREAD, 200);
        RelationRules.meet(port, granary);
        GovernorDecisions.Decision decision = GovernorDecisions.decide(data, port);
        check(helper, FISHERMAN, port.getProject().buildingType(), "project: the fisherman's hut");
        check(helper, Proposal.Kind.DIRECT, decision.proposal().kind(), "the 30 missing: a direct order, no contract");
        check(helper, GovernorDecisions.Answer.ACCEPTED, decision.answer(), "accepted");
        check(helper, 30L, port.getStock(BREAD), "delivered");

        // A player's colony never gets a project; its cautious right hand advises the upgrade.
        VillageEconomy colony = govern(village(data, 1, 2), 0, 80, 50);
        colony.setAutonomous(false);
        RelationRules.meet(colony, granary);
        PendingProposal pending = RightHand.recommend(data, colony);
        check(helper, null, colony.getProject(), "no project for the player");
        check(helper, true, pending.advice().contains("améliorez la cabane du pêcheur au niveau 2"),
                "advice: " + pending.advice());
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void projectsEndWhenTheBuildingIsUpgraded(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy port = village(data, 1, 2);
        port.setProject(new Project(FISHERMAN, FISH_POS, 2, FOOD, 0));
        check(helper, false, AutonomyRules.checkProject(port), "still level 1");
        port.setBuildings(List.of(new BuildingInfo(FISHERMAN, FISH_POS, 2, 5), new BuildingInfo(BUILDER, BUILDER_POS, 2, 5)));
        check(helper, true, AutonomyRules.checkProject(port), "level 2: done");
        check(helper, null, port.getProject(), "no project left");
        port.setProject(new Project(FISHERMAN, FISH_POS, 3, FOOD, 0));
        port.setBuildings(List.of(new BuildingInfo(BUILDER, BUILDER_POS, 2, 5)));
        check(helper, true, AutonomyRules.checkProject(port), "the hut is gone: dropped");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void workplaceLevelsRaiseProduction(GameTestHelper helper) {
        check(helper, 1.0, ProductionRules.levelFactor(1), "level 1");
        check(helper, 1.5, ProductionRules.levelFactor(3), "level 3: +50%");
        check(helper, 1.0, ProductionRules.levelFactor(0), "never below 1");
        check(helper, 24L, ProductionRules.workerUnits(1, 1, 1, 1.5), "16 x 1.5");
        check(helper, 20L, ProductionRules.workerUnits(1, 1, 1, 1.25), "16 x 1.25");
        helper.succeed();
    }
}
