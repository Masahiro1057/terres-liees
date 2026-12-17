package fr.terresliees.construction;

import fr.terresliees.TerresLiees;
import fr.terresliees.diplomacy.RelationRules;
import fr.terresliees.economy.EconomyData;
import fr.terresliees.economy.SalaryRules;
import fr.terresliees.economy.VillageEconomy;
import fr.terresliees.governor.BuildingInfo;
import fr.terresliees.governor.GovernorDecisions;
import fr.terresliees.population.ConsumptionRules;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.Objects;

/**
 * GameTests of phase 3, steps 9c-2 and 9d: the starter workshop (inputs used up, cheapest recipe, labour paid from the
 * treasury into wallets with money conserved, stopped by craftsmen), site materials bought from a neighbour, and food
 * handed to workers counted in the day's consumption. Default config: labour 1 per craft.
 */
@GameTestHolder(TerresLiees.MODID)
@PrefixGameTestTemplate(false)
public final class WorkshopGameTests {
    private static final String EMPTY = "empty";
    private static final ResourceLocation MOSSY = id(Items.MOSSY_COBBLESTONE);
    private static final ResourceLocation MOSSY_STAIRS = id(Items.MOSSY_COBBLESTONE_STAIRS);
    private static final ResourceLocation PLANKS = id(Items.SPRUCE_PLANKS);
    private static final ResourceLocation BREAD = id(Items.BREAD);

    /** Crafting table: 6 mossy cobblestone make 4 stairs. */
    private static final WorkshopRules.Recipe TABLE = new WorkshopRules.Recipe(WorkshopRules.single(MOSSY, 6), 4);
    /** Stonecutter: 1 mossy cobblestone makes 1 stair. */
    private static final WorkshopRules.Recipe CUTTER = new WorkshopRules.Recipe(WorkshopRules.single(MOSSY, 1), 1);

    private WorkshopGameTests() {
    }

    private static ResourceLocation id(Item item) {
        return BuiltInRegistries.ITEM.getKey(item);
    }

    @GameTest(template = EMPTY)
    public static void theWorkshopUsesUpInputsAndPaysTheVillagers(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy village = data.createTestVillage(Level.OVERWORLD, "Atelier");
        village.addStock(MOSSY, 20);
        long before = SalaryRules.totalMoney(village);
        long treasury = village.getTreasury();
        WorkshopRules.Made made = WorkshopRules.make(data, village, List.of(TABLE), 7, 64, List.of(1, 2));
        check(helper, 2, made.crafts(), "7 stairs need 2 crafts of 4");
        check(helper, 8L, made.units(), "whole crafts: 8 made");
        check(helper, 8L, village.getStock(MOSSY), "12 mossy cobblestone used");
        check(helper, 0L, village.getStock(MOSSY_STAIRS), "the caller puts the output where it goes");
        check(helper, 2L, made.labor(), "1 per craft");
        check(helper, treasury - 2, village.getTreasury(), "the treasury pays the labour");
        check(helper, 1L, village.getWallet(1), "into the villagers' wallets");
        check(helper, before, SalaryRules.totalMoney(village), "money is only moved");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void theCheapestPossibleRecipeIsUsed(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy village = data.createTestVillage(Level.OVERWORLD, "Atelier");
        village.addStock(MOSSY, 10);
        WorkshopRules.Made made = WorkshopRules.make(data, village, List.of(TABLE, CUTTER), 4, 64, List.of(1));
        check(helper, 4L, made.units(), "4 stairs");
        check(helper, 6L, village.getStock(MOSSY), "the stonecutter needs 1 per stair, not 1.5");
        WorkshopRules.Made none = WorkshopRules.make(data, village,
                List.of(new WorkshopRules.Recipe(WorkshopRules.single(PLANKS, 1), 1)), 4, 64, List.of(1));
        check(helper, 0, none.crafts(), "no planks: nothing");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void theWorkshopNeedsWorkersMoneyAndNoCraftsmen(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy village = data.createTestVillage(Level.OVERWORLD, "Atelier");
        village.addStock(MOSSY, 100);
        check(helper, 0, WorkshopRules.make(data, village, List.of(CUTTER), 10, 64, List.of()).crafts(),
                "nobody to work");
        check(helper, 3, WorkshopRules.make(data, village, List.of(CUTTER), 10, 3, List.of(1)).crafts(),
                "at most maxCrafts");
        village.withdraw(village.getTreasury() - 2);
        check(helper, 2, WorkshopRules.make(data, village, List.of(CUTTER), 10, 64, List.of(1)).crafts(),
                "only what the treasury can pay");
        check(helper, true, WorkshopRules.enabled(village), "an autonomous village has the workshop");
        village.setBuildings(List.of(new BuildingInfo(ResourceLocation.parse("minecolonies:sawmill"), BlockPos.ZERO, 1, 5)));
        check(helper, false, WorkshopRules.enabled(village), "a sawmill: the colony has its own craftsmen");
        village.setBuildings(List.of());
        village.setAutonomous(false);
        check(helper, false, WorkshopRules.enabled(village), "never for a player's colony");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void missingMaterialsAreBoughtFromANeighbour(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy builder = data.createTestVillage(Level.OVERWORLD, "Chantier");
        VillageEconomy quarry = data.createTestVillage(Level.OVERWORLD, "Carrière");
        check(helper, null, GovernorDecisions.orderForSite(data, builder, MOSSY, 30), "strangers: no order");
        RelationRules.meet(builder, quarry);
        check(helper, null, GovernorDecisions.orderForSite(data, builder, MOSSY, 30), "nobody holds it");
        quarry.addStock(MOSSY, 20);
        long money = builder.getTreasury() + quarry.getTreasury();
        GovernorDecisions.SiteOrder order = GovernorDecisions.orderForSite(data, builder, MOSSY, 30);
        check(helper, true, order != null, "the quarry sells");
        check(helper, 20L, order.amount(), "all it has");
        check(helper, 20L, builder.getStock(MOSSY), "delivered at once");
        check(helper, money, builder.getTreasury() + quarry.getTreasury(), "money only moves");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void foodHandedToWorkersCountsInTheDay(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy village = data.createTestVillage(Level.OVERWORLD, "Village");
        village.setPopulation(10);
        village.addStock(BREAD, 100);
        village.removeStock(BREAD, 4); // 4 breads handed to a hungry worker
        village.addPhysicalFood(4);
        ConsumptionRules.consumeDay(village);
        check(helper, 90L, village.getStock(BREAD), "10 eaten in all, 4 of them already handed out");
        check(helper, 100, village.getFoodSupplyPercent(), "nobody went without");
        ConsumptionRules.consumeDay(village);
        check(helper, 80L, village.getStock(BREAD), "counted once only");
        helper.succeed();
    }

    private static void check(GameTestHelper helper, Object expected, Object actual, String what) {
        if (!Objects.equals(expected, actual)) {
            helper.fail(what + ": expected " + expected + ", got " + actual);
        }
    }
}
