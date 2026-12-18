package fr.terresliees.population;

import fr.terresliees.TerresLiees;
import fr.terresliees.diplomacy.RelationRules;
import fr.terresliees.economy.EconomyData;
import fr.terresliees.economy.VillageEconomy;
import fr.terresliees.economy.VillageId;
import fr.terresliees.governor.BuildingInfo;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.Objects;

/**
 * GameTests of phase 3, step 11 (limits of growth). Default config: hamlet 30 (town hall 2), town 60 (town hall 3,
 * trading post 2, tavern), city 100 (town hall 4, trading post 3, warehouse 4), city cap 150, saturation from 90% of
 * the cap up to -30 housing points.
 */
@GameTestHolder(TerresLiees.MODID)
@PrefixGameTestTemplate(false)
public final class GrowthGameTests {
    private static final String EMPTY = "empty";

    private GrowthGameTests() {
    }

    private static BuildingInfo building(String type, int level) {
        return new BuildingInfo(ResourceLocation.parse(type), BlockPos.ZERO, level, 5);
    }

    private static final List<BuildingInfo> HAMLET = List.of(building("minecolonies:townhall", 2));
    private static final List<BuildingInfo> TOWN = List.of(building("minecolonies:townhall", 3),
            building("terresliees:tradingpost", 2), building("minecolonies:tavern", 1));
    private static final List<BuildingInfo> CITY = List.of(building("minecolonies:townhall", 4),
            building("terresliees:tradingpost", 3), building("minecolonies:tavern", 1),
            building("minecolonies:warehouse", 4));

    @GameTest(template = EMPTY)
    public static void buildingsGiveTheCap(GameTestHelper helper) {
        check(helper, Rank.OUTPOST, GrowthRules.infrastructureRank(List.of()), "no building");
        check(helper, Rank.OUTPOST, GrowthRules.infrastructureRank(List.of(building("minecolonies:townhall", 1))),
                "town hall 1");
        check(helper, Rank.HAMLET, GrowthRules.infrastructureRank(HAMLET), "town hall 2");
        check(helper, Rank.TOWN, GrowthRules.infrastructureRank(TOWN), "town buildings");
        check(helper, Rank.CITY, GrowthRules.infrastructureRank(CITY), "city buildings");
        // A city's buildings without the tavern of a town are not enough: ranks build on each other.
        check(helper, Rank.HAMLET, GrowthRules.infrastructureRank(List.of(building("minecolonies:townhall", 4),
                building("terresliees:tradingpost", 3), building("minecolonies:warehouse", 4))), "tavern missing");
        check(helper, 30, GrowthRules.cap(Rank.OUTPOST), "outpost cap");
        check(helper, 60, GrowthRules.cap(Rank.HAMLET), "hamlet cap");
        check(helper, 100, GrowthRules.cap(Rank.TOWN), "town cap");
        check(helper, 150, GrowthRules.cap(Rank.CITY), "city cap");
        check(helper, new GrowthRules.Requirement(ResourceLocation.parse("minecolonies:tavern"), 1),
                GrowthRules.parse("minecolonies:tavern"), "level 1 when left out");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void titleNeedsPopulationAndBuildings(GameTestHelper helper) {
        check(helper, Rank.OUTPOST, GrowthRules.earnedRank(28, HAMLET), "28 inhabitants");
        check(helper, Rank.HAMLET, GrowthRules.earnedRank(30, HAMLET), "30 inhabitants and town hall 2");
        check(helper, Rank.OUTPOST, GrowthRules.earnedRank(45, List.of()), "45 inhabitants, no building");
        check(helper, Rank.HAMLET, GrowthRules.earnedRank(70, HAMLET), "70 inhabitants, hamlet buildings");
        check(helper, Rank.TOWN, GrowthRules.earnedRank(70, CITY), "70 inhabitants, city buildings");
        check(helper, Rank.CITY, GrowthRules.earnedRank(100, CITY), "100 inhabitants, city buildings");

        EconomyData data = new EconomyData();
        VillageEconomy village = data.getOrCreate(new VillageId(Level.OVERWORLD, 7));
        village.setPopulation(30);
        village.setBuildings(HAMLET);
        check(helper, Rank.HAMLET, GrowthRules.update(village), "becomes a hamlet");
        check(helper, null, GrowthRules.update(village), "already a hamlet");
        village.setPopulation(12);
        village.setBuildings(List.of());
        check(helper, null, GrowthRules.update(village), "never goes down");
        check(helper, Rank.HAMLET, village.getRank(), "still a hamlet");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void saturationLowersHousing(GameTestHelper helper) {
        check(helper, 0, GrowthRules.saturationPenalty(27, 30), "90% of 30");
        check(helper, 10, GrowthRules.saturationPenalty(28, 30), "28 of 30");
        check(helper, 20, GrowthRules.saturationPenalty(29, 30), "29 of 30");
        check(helper, 30, GrowthRules.saturationPenalty(30, 30), "at the cap");
        check(helper, 30, GrowthRules.saturationPenalty(40, 30), "above the cap");
        check(helper, 0, GrowthRules.saturationPenalty(28, 60), "28 with a town hall 2: no unfair penalty");
        check(helper, 15, GrowthRules.saturationPenalty(57, 60), "57 of 60");
        check(helper, 0, GrowthRules.saturationPenalty(1000, Integer.MAX_VALUE), "no cap");

        Wellbeing full = new Wellbeing(100, 100, 100, 100, 100, 100);
        check(helper, new Wellbeing(100, 70, 100, 100, 100, 94), GrowthRules.applySaturation(full, 30),
                "housing -30, score recomputed");
        check(helper, new Wellbeing(100, 0, 100, 100, 100, 80),
                GrowthRules.applySaturation(new Wellbeing(100, 10, 100, 100, 100, 82), 30), "never below 0");
        check(helper, full, GrowthRules.applySaturation(full, 0), "no penalty");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void villageAtItsCapTakesNoMigrant(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy origin = data.createTestVillage(Level.OVERWORLD, "Origine");
        origin.setWellbeing(new Wellbeing(40, 40, 40, 40, 40, 40));
        origin.setPopulation(30);
        VillageEconomy full = data.getOrCreate(new VillageId(Level.OVERWORLD, 8));
        full.setWellbeing(new Wellbeing(90, 90, 90, 90, 90, 90));
        full.setPopulation(30);
        RelationRules.meet(origin, full);
        check(helper, true, GrowthRules.atCap(full), "30 inhabitants with no town hall 2");
        check(helper, 0, MigrationRules.destinations(data, origin).size(), "full village refused");
        full.setBuildings(HAMLET);
        check(helper, false, GrowthRules.atCap(full), "town hall 2 raises the cap to 60");
        check(helper, 1, MigrationRules.destinations(data, origin).size(), "now it takes migrants");
        check(helper, false, GrowthRules.atCap(origin), "test villages have no cap");
        helper.succeed();
    }

    private static void check(GameTestHelper helper, Object expected, Object actual, String what) {
        if (!Objects.equals(expected, actual)) {
            helper.fail(what + ": expected " + expected + ", got " + actual);
        }
    }
}
