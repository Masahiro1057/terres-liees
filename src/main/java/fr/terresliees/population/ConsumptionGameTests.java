package fr.terresliees.population;

import fr.terresliees.TerresLiees;
import fr.terresliees.economy.EconomyData;
import fr.terresliees.economy.VillageEconomy;
import fr.terresliees.economy.VillageId;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.Objects;

/**
 * GameTests of phase 3, step 9a (daily consumption). Default config: food (#c:foods) 1 and logs 0.2 per inhabitant,
 * tools 0.02 per producer and per day.
 */
@GameTestHolder(TerresLiees.MODID)
@PrefixGameTestTemplate(false)
public final class ConsumptionGameTests {
    private static final String EMPTY = "empty";
    private static final ResourceLocation BREAD = id(Items.BREAD);
    private static final ResourceLocation APPLE = id(Items.APPLE);
    private static final ResourceLocation OAK = id(Items.OAK_LOG);
    private static final ResourceLocation PICKAXE = id(Items.IRON_PICKAXE);

    private ConsumptionGameTests() {
    }

    private static ResourceLocation id(Item item) {
        return BuiltInRegistries.ITEM.getKey(item);
    }

    private static VillageEconomy village(EconomyData data, int population) {
        VillageEconomy village = data.createTestVillage(Level.OVERWORLD, "Village");
        village.setPopulation(population);
        return village;
    }

    @GameTest(template = EMPTY)
    public static void villagesEatEveryDay(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy village = village(data, 10);
        village.addStock(BREAD, 100);
        village.addStock(OAK, 50);
        ConsumptionRules.consumeDay(village);
        check(helper, 90L, village.getStock(BREAD), "1 food per inhabitant");
        check(helper, 48L, village.getStock(OAK), "0.2 log per inhabitant");
        check(helper, 100, village.getFoodSupplyPercent(), "everything was there");
        check(helper, true, village.getLastShortages().isEmpty(), "no shortage");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void fractionsAreCarriedToTheNextDay(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy village = village(data, 3);
        village.addStock(OAK, 100);
        ConsumptionRules.consumeDay(village);
        check(helper, 100L, village.getStock(OAK), "0.6 log: nothing yet");
        for (int day = 0; day < 4; day++) {
            ConsumptionRules.consumeDay(village);
        }
        check(helper, 97L, village.getStock(OAK), "5 days x 0.6 = exactly 3 logs");
        check(helper, 0L, village.getConsumptionCarry("#minecraft:logs"), "nothing left over");

        village.setProducers(50);
        village.addStock(PICKAXE, 10);
        ConsumptionRules.consumeDay(village);
        check(helper, 9L, village.getStock(PICKAXE), "50 producers x 0.02 = one tool a day");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void theLargestStockGoesFirst(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy village = village(data, 10);
        village.addStock(BREAD, 8);
        village.addStock(APPLE, 6);
        ConsumptionRules.consumeDay(village);
        check(helper, 0L, village.getStock(BREAD), "bread first (8)");
        check(helper, 4L, village.getStock(APPLE), "then 2 apples");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void shortagesAreRecordedAndLowerTheFoodGauge(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy village = village(data, 10);
        village.addStock(BREAD, 4);
        ConsumptionRules.consumeDay(village);
        check(helper, 40, village.getFoodSupplyPercent(), "4 of the 10 needed");
        check(helper, 6L, village.getLastShortages().get("#c:foods"), "6 missing");
        check(helper, 1, village.getShortageDays("#c:foods"), "first day");
        check(helper, 2L, village.getLastShortages().get("#minecraft:logs"), "no logs at all");
        ConsumptionRules.consumeDay(village);
        check(helper, 0, village.getFoodSupplyPercent(), "nothing left");
        check(helper, 2, village.getShortageDays("#c:foods"), "two days in a row");
        village.addStock(BREAD, 50);
        village.addStock(OAK, 50);
        ConsumptionRules.consumeDay(village);
        check(helper, 0, village.getShortageDays("#c:foods"), "over");
        check(helper, true, village.getLastShortages().isEmpty(), "no shortage left");

        // Well-fed citizens (saturation 20) of a village with 40% of its food: the gauge is 40.
        WellbeingRules.Input input = new WellbeingRules.Input(10, 8, 10, 8, 200, 0, 1, 112, 40);
        check(helper, 40, WellbeingRules.compute(input).food(), "limited by the food in stock");
        check(helper, 100, WellbeingRules.compute(new WellbeingRules.Input(10, 8, 10, 8, 200, 0, 1, 112)).food(),
                "a player's colony: saturation only");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void aPlayersColonyOnlyConsumesWhenInactive(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy colony = data.getOrCreate(new VillageId(Level.OVERWORLD, 1));
        check(helper, false, colony.isAutonomous(), "a player's colony");
        check(helper, false, ConsumptionRules.consumesToday(colony, true), "active: its citizens eat for real");
        check(helper, true, ConsumptionRules.consumesToday(colony, false), "inactive: simulated");
        colony.setAutonomous(true);
        check(helper, true, ConsumptionRules.consumesToday(colony, true), "run by its governor: always");
        check(helper, true, ConsumptionRules.consumesToday(village(data, 1), true), "test villages: always");
        helper.succeed();
    }

    private static void check(GameTestHelper helper, Object expected, Object actual, String what) {
        if (!Objects.equals(expected, actual)) {
            helper.fail(what + ": expected " + expected + ", got " + actual);
        }
    }
}
