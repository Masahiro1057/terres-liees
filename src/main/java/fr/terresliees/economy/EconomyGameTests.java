package fr.terresliees.economy;

import fr.terresliees.governor.Project;
import fr.terresliees.governor.PendingProposal;
import fr.terresliees.governor.Proposal;
import fr.terresliees.contract.Contract;
import fr.terresliees.contract.ContractRules;
import fr.terresliees.diplomacy.RelationRules;
import fr.terresliees.diplomacy.ReputationRules;
import fr.terresliees.population.OldAgeRules;
import fr.terresliees.population.Wellbeing;
import fr.terresliees.governor.GovernorRules;
import net.minecraft.nbt.Tag;
import fr.terresliees.governor.Priority;
import fr.terresliees.governor.Governor;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import fr.terresliees.Config;
import fr.terresliees.TerresLiees;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Automatic tests of the economy rules. Run them all with {@code ./gradlew runGameTestServer}.
 *
 * They use their own EconomyData in memory and test villages (no MineColonies colony), so they never touch
 * a real save. They expect the default config: the test server runs in its own folder (run-gametest/).
 * Anything that needs a real colony (land analysis, workers) still has to be tested in game.
 */
@GameTestHolder(TerresLiees.MODID)
@PrefixGameTestTemplate(false)
public final class EconomyGameTests {
    private static final String EMPTY = "empty";

    private static final ResourceLocation OAK_LOG = id(Items.OAK_LOG);
    private static final ResourceLocation BIRCH_LOG = id(Items.BIRCH_LOG);
    private static final ResourceLocation IRON_ORE = id(Items.IRON_ORE);
    private static final ResourceLocation COD = id(Items.COD);

    private EconomyGameTests() {
    }

    // --- Trades (step 6) ---

    @GameTest(template = EMPTY)
    public static void tradeMovesGoodsAndMoney(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy seller = data.createTestVillage(Level.OVERWORLD, "Vendeur");
        VillageEconomy buyer = data.createTestVillage(Level.OVERWORLD, "Acheteur");
        long start = Config.STARTING_TREASURY.get();
        seller.addStock(OAK_LOG, 50);

        check(helper, VillageTrade.Result.SUCCESS, VillageTrade.trade(seller, buyer, OAK_LOG, 10, 5), "trade result");
        check(helper, start + 50, seller.getTreasury(), "seller treasury");
        check(helper, start - 50, buyer.getTreasury(), "buyer treasury");
        check(helper, 40L, seller.getStock(OAK_LOG), "seller stock");
        check(helper, 10L, buyer.getStock(OAK_LOG), "buyer stock");
        check(helper, 2 * start, seller.getTreasury() + buyer.getTreasury(), "money is conserved");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void refusedTradeChangesNothing(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy seller = data.createTestVillage(Level.OVERWORLD, "Vendeur");
        VillageEconomy buyer = data.createTestVillage(Level.OVERWORLD, "Acheteur");
        long start = Config.STARTING_TREASURY.get();
        seller.addStock(OAK_LOG, 50);

        check(helper, VillageTrade.Result.NOT_ENOUGH_STOCK, VillageTrade.trade(seller, buyer, OAK_LOG, 51, 1), "too many goods");
        check(helper, VillageTrade.Result.NOT_ENOUGH_MONEY, VillageTrade.trade(seller, buyer, OAK_LOG, 10, start), "too expensive");
        check(helper, VillageTrade.Result.SAME_VILLAGE, VillageTrade.trade(seller, seller, OAK_LOG, 1, 1), "same village");
        check(helper, VillageTrade.Result.INVALID_AMOUNT, VillageTrade.trade(seller, buyer, OAK_LOG, 0, 1), "zero amount");
        check(helper, VillageTrade.Result.TOO_LARGE, VillageTrade.trade(seller, buyer, OAK_LOG, 2, Long.MAX_VALUE), "overflow");
        check(helper, start, seller.getTreasury(), "seller treasury unchanged");
        check(helper, start, buyer.getTreasury(), "buyer treasury unchanged");
        check(helper, 50L, seller.getStock(OAK_LOG), "seller stock unchanged");
        check(helper, 0L, buyer.getStock(OAK_LOG), "buyer stock unchanged");
        helper.succeed();
    }

    // --- Production (step 5) ---

    @GameTest(template = EMPTY)
    public static void splitIsExact(GameTestHelper helper) {
        Map<ResourceLocation, Long> equal = new LinkedHashMap<>();
        equal.put(OAK_LOG, 1L);
        equal.put(BIRCH_LOG, 1L);
        equal.put(IRON_ORE, 1L);
        check(helper, Map.of(OAK_LOG, 6L, BIRCH_LOG, 5L, IRON_ORE, 5L), ProductionRules.split(16, equal), "16 split in 3");

        Map<ResourceLocation, Long> uneven = new LinkedHashMap<>();
        uneven.put(OAK_LOG, 977L);
        uneven.put(BIRCH_LOG, 13L);
        uneven.put(IRON_ORE, 1L);
        long total = ProductionRules.split(1001, uneven).values().stream().mapToLong(Long::longValue).sum();
        check(helper, 1001L, total, "nothing is lost to rounding");

        check(helper, Map.of(), ProductionRules.split(16, Map.of()), "nothing to split into");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void productionUsesOnlyResourcesOfTheSpecialty(GameTestHelper helper) {
        Map<ResourceLocation, Long> natural = new LinkedHashMap<>();
        natural.put(OAK_LOG, 100L);
        natural.put(BIRCH_LOG, 50L);
        natural.put(IRON_ORE, 30L);
        // 16 wood units: oak 10.67 -> 10, birch 5.33 -> 5, the last unit goes to oak (largest remainder).
        List<Production> productions = ProductionRules.computeProductions(natural, Map.of(Specialty.WOOD, 16L));
        check(helper, List.of(new Production(OAK_LOG, 11), new Production(BIRCH_LOG, 5)), productions, "wood productions");

        check(helper, List.of(), ProductionRules.computeProductions(Map.of(IRON_ORE, 30L), Map.of(Specialty.WOOD, 16L)),
                "lumberjack without trees produces nothing");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void toolFactor(GameTestHelper helper) {
        check(helper, 1.25, ProductionRules.toolFactor(List.of(new ItemStack(Items.IRON_AXE)), ItemTags.AXES), "iron axe");
        check(helper, 1.5, ProductionRules.toolFactor(
                List.of(new ItemStack(Items.WOODEN_AXE), new ItemStack(Items.DIAMOND_AXE)), ItemTags.AXES), "best tool wins");
        check(helper, 0.75, ProductionRules.toolFactor(List.of(new ItemStack(Items.GOLDEN_AXE)), ItemTags.AXES), "gold axe");
        check(helper, 0.0, ProductionRules.toolFactor(List.of(new ItemStack(Items.IRON_PICKAXE)), ItemTags.AXES), "wrong tool");
        check(helper, 0.0, ProductionRules.toolFactor(List.of(), ItemTags.AXES), "no tool");
        check(helper, 1.0, ProductionRules.toolFactor(
                List.of(new ItemStack(Items.FISHING_ROD)), Tags.Items.TOOLS_FISHING_ROD), "fishing rod has no tier");
        check(helper, 1.0, ProductionRules.toolFactor(List.of(), null), "job without required tool");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void foodFactorAndWorkerUnits(GameTestHelper helper) {
        check(helper, 1.0, ProductionRules.foodFactor(20), "full");
        check(helper, 1.0, ProductionRules.foodFactor(10), "well fed");
        check(helper, 0.5, ProductionRules.foodFactor(5), "hungry");
        check(helper, 0.25, ProductionRules.foodFactor(1), "floor");
        check(helper, 0.0, ProductionRules.foodFactor(0), "starving");
        // 16 x 1.25 x 0.8 = 16
        check(helper, 16L, ProductionRules.workerUnits(1.25, ProductionRules.foodFactor(8)), "iron axe, saturation 8");
        check(helper, 0L, ProductionRules.workerUnits(0.0, 1.0), "no tool, no production");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void dailyProductionFillsStocks(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy village = data.createTestVillage(Level.OVERWORLD, "Producteur");
        village.setProductions(List.of(new Production(OAK_LOG, 11), new Production(BIRCH_LOG, 5)));
        check(helper, 48L, village.applyProduction(3), "units produced in 3 days");
        check(helper, 33L, village.getStock(OAK_LOG), "oak stock");
        check(helper, 15L, village.getStock(BIRCH_LOG), "birch stock");
        helper.succeed();
    }

    // --- Specialties and levels (step 4) ---

    @GameTest(template = EMPTY)
    public static void specialtyChoice(GameTestHelper helper) {
        // Default weights: WOOD x1, ORE x4, FISHING x0.25.
        check(helper, Specialty.WOOD, SpecialtyRules.chooseSpecialty(Map.of(OAK_LOG, 1000L, IRON_ORE, 100L)), "forest");
        check(helper, Specialty.ORE, SpecialtyRules.chooseSpecialty(Map.of(OAK_LOG, 100L, IRON_ORE, 100L)), "ore x4");
        check(helper, Specialty.FISHING, SpecialtyRules.chooseSpecialty(Map.of(COD, 10000L, OAK_LOG, 2000L)), "coast");
        check(helper, Specialty.NONE, SpecialtyRules.chooseSpecialty(Map.of()), "nothing around");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void levelsOnlyGoUp(GameTestHelper helper) {
        check(helper, 1, SpecialtyRules.levelFor(5), "5 citizens");
        check(helper, 2, SpecialtyRules.levelFor(10), "10 citizens");
        check(helper, 3, SpecialtyRules.levelFor(25), "25 citizens");

        VillageEconomy village = new EconomyData().createTestVillage(Level.OVERWORLD, "Village");
        village.raiseLevelTo(3);
        village.raiseLevelTo(1);
        check(helper, 3, village.getSpecialtyLevel(), "level never goes down");
        check(helper, true, village.isUnlocked(TradeTier.ADVANCED_ITEMS), "level 3 unlocks advanced items");
        helper.succeed();
    }

    // --- Values, GDP and taxes (step 7) ---

    @GameTest(template = EMPTY)
    public static void baseValues(GameTestHelper helper) {
        check(helper, 8L, ValueRules.baseValue(id(Items.DEEPSLATE_IRON_ORE)), "deepslate iron ore (#c:ores/iron)");
        check(helper, 50L, ValueRules.baseValue(id(Items.DIAMOND_ORE)), "diamond ore before #c:ores");
        check(helper, 2L, ValueRules.baseValue(OAK_LOG), "log");
        check(helper, 1L, ValueRules.baseValue(id(Items.STICK)), "default value");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void gdpAndTaxes(GameTestHelper helper) {
        long gdp = ValueRules.dailyGdp(List.of(new Production(OAK_LOG, 16), new Production(IRON_ORE, 4)));
        check(helper, 64L, gdp, "16 x 2 + 4 x 8");
        check(helper, 3L, ValueRules.dailyTaxes(gdp), "5% of 64 = 3.2, rounded down");
        check(helper, 0L, ValueRules.dailyTaxes(19), "5% of 19 = 0.95, rounded down");
        helper.succeed();
    }

    // --- Salaries (step 8) ---

    @GameTest(template = EMPTY)
    public static void salaryWithExperience(GameTestHelper helper) {
        check(helper, 14L, SalaryRules.baseSalary(ResourceLocation.parse("minecolonies:miner")), "miner base salary");
        check(helper, 10L, SalaryRules.baseSalary(ResourceLocation.parse("minecolonies:baker")), "default salary");
        check(helper, 0L, SalaryRules.baseSalary(null), "no job");
        check(helper, 16L, SalaryRules.salary(14, 20), "14 x 1.20 = 16.8, rounded down");
        check(helper, 14L, SalaryRules.salary(14, 0), "no experience");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void payDayClosedCircuit(GameTestHelper helper) {
        VillageEconomy village = new EconomyData().createTestVillage(Level.OVERWORLD, "Village");
        long before = SalaryRules.totalMoney(village);
        List<SalaryRules.CitizenPay> citizens = List.of(
                new SalaryRules.CitizenPay(1, "A", null, 10, false, true, true),
                new SalaryRules.CitizenPay(2, "B", null, 20, false, false, true),
                new SalaryRules.CitizenPay(3, "Enfant", null, 0, false, true, false));

        SalaryRules.Day day = SalaryRules.payDay(village, citizens);
        // A: 10 - rent 3 - food 4 = 3, spends 50% -> 1, saves 2. B (no home): 20 - food 4 = 16, spends 8, saves 8.
        check(helper, 30L, day.salariesPaid(), "salaries paid");
        check(helper, 3L, day.rent(), "rent");
        check(helper, 8L, day.food(), "food");
        check(helper, 9L, day.spending(), "spending");
        check(helper, 2L, village.getWallet(1), "A saves");
        check(helper, 8L, village.getWallet(2), "B saves");
        check(helper, 0L, village.getWallet(3), "child earns and pays nothing");
        check(helper, before - 30 + 20, village.getTreasury(), "treasury");
        check(helper, before, SalaryRules.totalMoney(village), "money is conserved");
        check(helper, 0L, village.getLastDaySalariesUnpaid(), "nothing unpaid");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void payDayPartialWhenTreasuryIsShort(GameTestHelper helper) {
        VillageEconomy village = new EconomyData().createTestVillage(Level.OVERWORLD, "Village pauvre");
        village.withdraw(village.getTreasury() - 15); // 15 left for 30 of salaries: everyone gets 50%
        List<SalaryRules.CitizenPay> citizens = List.of(
                new SalaryRules.CitizenPay(1, "A", null, 10, false, false, true),
                new SalaryRules.CitizenPay(2, "B", null, 20, false, false, true));
        long before = SalaryRules.totalMoney(village);

        SalaryRules.Day day = SalaryRules.payDay(village, citizens);
        check(helper, 15L, day.salariesPaid(), "half of the salaries");
        check(helper, 15L, village.getLastDaySalariesUnpaid(), "the rest is recorded as unpaid");
        // A: 5 - food 4 = 1, spends 0 (50% of 1 rounded down). B: 10 - food 4 = 6, spends 3.
        check(helper, 1L, village.getWallet(1), "A");
        check(helper, 3L, village.getWallet(2), "B");
        check(helper, before, SalaryRules.totalMoney(village), "money is conserved");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void savingsOfGoneCitizensReturnToTreasury(GameTestHelper helper) {
        VillageEconomy village = new EconomyData().createTestVillage(Level.OVERWORLD, "Village");
        village.withdraw(100);
        village.addToWallet(99, 100); // a citizen who has since left
        long before = SalaryRules.totalMoney(village);

        SalaryRules.Day day = SalaryRules.payDay(village, List.of());
        check(helper, 100L, day.inherited(), "savings inherited");
        check(helper, 0L, village.getWallet(99), "wallet emptied");
        check(helper, Config.STARTING_TREASURY.get(), village.getTreasury(), "back in the treasury");
        check(helper, before, SalaryRules.totalMoney(village), "money is conserved");
        helper.succeed();
    }

    // --- Prices and production pay (step 9) ---

    @GameTest(template = EMPTY)
    public static void domesticAndExportPrices(GameTestHelper helper) {
        // Defaults: domestic 80% (floor 50%, at least 1), export 120%.
        check(helper, 6L, PriceRules.domesticPrice(IRON_ORE), "iron: 80% of 8 = 6.4");
        check(helper, 9L, PriceRules.exportPrice(IRON_ORE), "iron: 120% of 8 = 9.6");
        check(helper, 40L, PriceRules.domesticPrice(id(Items.DIAMOND_ORE)), "diamond domestic");
        check(helper, 60L, PriceRules.exportPrice(id(Items.DIAMOND_ORE)), "diamond export");
        check(helper, 1L, PriceRules.domesticPrice(OAK_LOG), "log: 80% of 2 = 1.6");
        check(helper, 2L, PriceRules.exportPrice(OAK_LOG), "log: 120% of 2 = 2.4");
        check(helper, 1L, PriceRules.domesticPrice(id(Items.STICK)), "never below the floor (50% of 1, rounded up)");
        check(helper, 1L, PriceRules.exportPrice(id(Items.STICK)), "export never below domestic");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void producersArePaidForTheirProduction(GameTestHelper helper) {
        Map<ResourceLocation, Long> natural = new LinkedHashMap<>();
        natural.put(OAK_LOG, 100L);
        natural.put(BIRCH_LOG, 50L);
        natural.put(IRON_ORE, 30L);
        ResourceLocation lumberjack = ResourceLocation.parse("minecolonies:lumberjack");
        ResourceLocation miner = ResourceLocation.parse("minecolonies:miner");
        List<WorkerOutput> workers = List.of(
                new WorkerOutput(1, "A", lumberjack, Specialty.WOOD, 1.25, 1.0, 16),
                new WorkerOutput(2, "B", lumberjack, Specialty.WOOD, 1.0, 0.5, 8),
                new WorkerOutput(3, "C", miner, Specialty.ORE, 1.0, 1.0, 10),
                new WorkerOutput(4, "D", miner, Specialty.ORE, 0.0, 1.0, 0));

        Map<Integer, Long> pay = ProductionRules.productionPay(workers, natural);
        // Base value: wood 24 logs x 2 = 48, ore 10 iron ore x 8 = 80, total 128. Domestic price on the total:
        // 80% of 128 = 102 (item by item it would only be 24 + 60 = 84). Split 48:80 -> wood 38, ore 64,
        // then wood 16:8 -> A 25, B 13 (largest remainder). D has no tool: 0 before the minimum.
        check(helper, 25L, pay.get(1), "lumberjack A");
        check(helper, 13L, pay.get(2), "lumberjack B");
        check(helper, 64L, pay.get(3), "miner C");
        check(helper, 0L, pay.get(4), "miner D without tool");
        check(helper, 102L, pay.values().stream().mapToLong(Long::longValue).sum(), "nothing lost to rounding");
        check(helper, 8L, ProductionRules.withMinimumIncome(pay).get(4), "minimum income for D");
        check(helper, 64L, ProductionRules.withMinimumIncome(pay).get(3), "minimum does not lower C");

        VillageEconomy village = new EconomyData().createTestVillage(Level.OVERWORLD, "Village");
        long before = SalaryRules.totalMoney(village);
        SalaryRules.Day day = SalaryRules.payDay(village, List.of(
                new SalaryRules.CitizenPay(3, "C", miner, 60, true, false, true),
                new SalaryRules.CitizenPay(5, "Constructeur", null, 14, false, false, true)));
        check(helper, 74L, day.salariesPaid(), "pay and salary");
        check(helper, 60L, day.productionPurchases(), "production bought from the producer");
        check(helper, 60L, village.getLastDayProductionPurchases(), "recorded");
        check(helper, before, SalaryRules.totalMoney(village), "money is conserved");
        helper.succeed();
    }

    /**
     * Daily pay of typical producers with the default config, one producer per village, to check the balance.
     * The table is written to the log (search for "Producer pay").
     */
    @GameTest(template = EMPTY)
    public static void producerPayExamples(GameTestHelper helper) {
        ResourceLocation coal = id(Items.COAL_ORE);
        ResourceLocation copper = id(Items.COPPER_ORE);
        ResourceLocation sand = id(Items.SAND);
        Map<ResourceLocation, Long> forest = Map.of(OAK_LOG, 1000L);
        Map<ResourceLocation, Long> coast = Map.of(COD, 1000L);
        Map<ResourceLocation, Long> mountain = new LinkedHashMap<>();
        mountain.put(coal, 500L);
        mountain.put(IRON_ORE, 300L);
        mountain.put(copper, 200L);
        Map<ResourceLocation, Long> beach = Map.of(sand, 1000L);

        double iron = 1.25;
        double stone = 1.0;
        double rod = 1.0;
        double wellFed = 1.0;
        long rentAndFood = Config.RENT_PER_DAY.get() + Config.FOOD_PER_DAY.get();

        record Example(String name, Map<ResourceLocation, Long> land, Specialty specialty, double tool, double food,
                       long expectedPay) {
        }
        List<Example> examples = List.of(
                new Example("Bucheron, hache en fer, bien nourri", forest, Specialty.WOOD, iron, wellFed, 32),
                new Example("Bucheron, hache en pierre, bien nourri", forest, Specialty.WOOD, stone, wellFed, 25),
                new Example("Bucheron, hache en fer, affame a moitie", forest, Specialty.WOOD, iron, ProductionRules.foodFactor(5), 16),
                new Example("Pecheur, canne a peche, bien nourri", coast, Specialty.FISHING, rod, wellFed, 38),
                new Example("Mineur, pioche en fer, bien nourri", mountain, Specialty.ORE, iron, wellFed, 83),
                new Example("Mineur, pioche en pierre, bien nourri", mountain, Specialty.ORE, stone, wellFed, 67),
                new Example("Carrier, pioche en fer, bien nourri", beach, Specialty.CONSTRUCTION, iron, wellFed, 16),
                new Example("Producteur sans outil", forest, Specialty.WOOD, 0.0, wellFed, 8));

        StringBuilder table = new StringBuilder("Producer pay with the default config (rent + food = " + rentAndFood + "/day):");
        for (Example example : examples) {
            long units = ProductionRules.workerUnits(example.tool(), example.food());
            WorkerOutput worker = new WorkerOutput(1, example.name(), ResourceLocation.parse("minecolonies:test"),
                    example.specialty(), example.tool(), example.food(), units);
            long pay = ProductionRules.withMinimumIncome(ProductionRules.productionPay(List.of(worker), example.land())).get(1);
            table.append(String.format("%n  %-42s %3d unites/jour -> paie %3d, reste %3d apres loyer et nourriture",
                    example.name(), units, pay, pay - rentAndFood));
            check(helper, example.expectedPay(), pay, example.name());
        }
        TerresLiees.LOGGER.info(table.toString());
        helper.succeed();
    }

    // --- Supply and demand (step 10) ---

    @GameTest(template = EMPTY)
    public static void priceMultiplierFollowsStock(GameTestHelper helper) {
        // No demand: reference stock = 64. Empty -> x1.5, reference -> x1, 3x the reference -> x0.5.
        VillageEconomy village = new EconomyData().createTestVillage(Level.OVERWORLD, "Village");
        check(helper, 64L, MarketRules.referenceStock(village, OAK_LOG), "minimum reference stock");
        check(helper, 1500L, MarketRules.priceMultiplier(village, OAK_LOG), "empty stock");
        village.addStock(OAK_LOG, 32);
        check(helper, 1250L, MarketRules.priceMultiplier(village, OAK_LOG), "half the reference");
        village.addStock(OAK_LOG, 32);
        check(helper, 1000L, MarketRules.priceMultiplier(village, OAK_LOG), "at the reference");
        village.addStock(OAK_LOG, 64);
        check(helper, 750L, MarketRules.priceMultiplier(village, OAK_LOG), "twice the reference");
        village.addStock(OAK_LOG, 64);
        check(helper, 500L, MarketRules.priceMultiplier(village, OAK_LOG), "three times the reference");
        village.addStock(OAK_LOG, 10000);
        check(helper, 500L, MarketRules.priceMultiplier(village, OAK_LOG), "never below the minimum");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void demandIsSmoothedAndFades(GameTestHelper helper) {
        VillageEconomy village = new EconomyData().createTestVillage(Level.OVERWORLD, "Village");
        village.recordSale(OAK_LOG, 100);
        village.updateDemand(5);
        check(helper, 20_000L, village.getAverageDemandMilli(OAK_LOG), "1/5 of the way to 100/day");
        check(helper, 0L, village.getSoldToday(OAK_LOG), "today's sales reset");
        check(helper, 140L, MarketRules.referenceStock(village, OAK_LOG), "7 days of 20/day");
        village.updateDemand(5);
        check(helper, 16_000L, village.getAverageDemandMilli(OAK_LOG), "no sale: demand goes down");
        for (int day = 0; day < 200; day++) {
            village.updateDemand(5);
        }
        check(helper, 0L, village.getAverageDemandMilli(OAK_LOG), "demand fades to zero");
        check(helper, false, village.getAverageDemands().containsKey(OAK_LOG), "and is forgotten");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void tradeRecordsTheSale(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy seller = data.createTestVillage(Level.OVERWORLD, "Vendeur");
        VillageEconomy buyer = data.createTestVillage(Level.OVERWORLD, "Acheteur");
        seller.addStock(OAK_LOG, 50);
        VillageTrade.trade(seller, buyer, OAK_LOG, 10, 2);
        check(helper, 10L, seller.getSoldToday(OAK_LOG), "seller's sales");
        check(helper, 0L, buyer.getSoldToday(OAK_LOG), "the buyer sold nothing");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void marketPricesKeepTheFloor(GameTestHelper helper) {
        VillageEconomy village = new EconomyData().createTestVillage(Level.OVERWORLD, "Village");
        // Iron ore, base value 8. Empty stock (x1.5): domestic 9.6 -> 9, export 14.4 -> 14.
        check(helper, 9L, PriceRules.domesticPrice(village, IRON_ORE), "shortage: domestic");
        check(helper, 14L, PriceRules.exportPrice(village, IRON_ORE), "shortage: export");
        // At the reference stock: the reference prices.
        village.addStock(IRON_ORE, 64);
        check(helper, PriceRules.domesticPrice(IRON_ORE), PriceRules.domesticPrice(village, IRON_ORE), "normal: domestic");
        check(helper, PriceRules.exportPrice(IRON_ORE), PriceRules.exportPrice(village, IRON_ORE), "normal: export");
        // Glut (x0.5): domestic 3.2 is below the floor (50% of 8 = 4), export 4.8 -> 4, never below domestic.
        village.addStock(IRON_ORE, 1000);
        check(helper, 4L, PriceRules.domesticPrice(village, IRON_ORE), "glut: domestic stays at the floor");
        check(helper, 4L, PriceRules.exportPrice(village, IRON_ORE), "glut: export not below domestic");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void productionPayFollowsTheMarket(GameTestHelper helper) {
        // One lumberjack, 20 logs a day (base value 40). Reference prices: 80% of 40 = 32.
        List<WorkerOutput> workers = List.of(new WorkerOutput(1, "A", ResourceLocation.parse("minecolonies:lumberjack"),
                Specialty.WOOD, 1.25, 1.0, 20));
        Map<ResourceLocation, Long> forest = Map.of(OAK_LOG, 1000L);
        VillageEconomy village = new EconomyData().createTestVillage(Level.OVERWORLD, "Village");
        check(helper, 48L, ProductionRules.productionPay(workers, forest, village).get(1), "no logs in stock: x1.5");
        village.addStock(OAK_LOG, 64);
        check(helper, 32L, ProductionRules.productionPay(workers, forest, village).get(1), "reference stock: x1");
        village.addStock(OAK_LOG, 1000);
        // x0.5 gives 16, but the floor is 50% of the base value 40 = 20.
        check(helper, 20L, ProductionRules.productionPay(workers, forest, village).get(1), "glut: the floor");
        helper.succeed();
    }

    // --- Player trades at the trading post (step 11b) ---

    private static final ResourceLocation DIAMOND_ORE = id(Items.DIAMOND_ORE);
    private static final UUID PLAYER = new UUID(0, 1);
    private static final UUID OTHER_PLAYER = new UUID(0, 2);

    @GameTest(template = EMPTY)
    public static void playerPurchaseLimits(GameTestHelper helper) {
        VillageEconomy village = new EconomyData().createTestVillage(Level.OVERWORLD, "Village");
        village.addStock(IRON_ORE, 100);
        // Reserve: keep 10 of 100 -> 90 available. Daily limit: 25% of 100 = 25.
        check(helper, 25L, PlayerTrade.maxPurchase(village, PLAYER, IRON_ORE), "daily limit");
        // 12 units in lots of 5, 5, 2 at 8 each = 96. 10 emeralds (100) paid, 4 left as credit.
        PlayerTrade.Outcome outcome = PlayerTrade.buy(village, PLAYER, IRON_ORE, 12, 96, 10);
        check(helper, PlayerTrade.Status.SUCCESS, outcome.status(), "purchase");
        check(helper, 10L, outcome.emeraldsTaken(), "emeralds taken");
        check(helper, 4L, village.getPlayerCredit(PLAYER), "credit kept");
        check(helper, 88L, village.getStock(IRON_ORE), "stock");
        check(helper, 1096L, village.getTreasury(), "treasury");
        check(helper, 12L, village.getSoldToday(IRON_ORE), "a purchase is demand");
        // 25% of the stock before today's purchases (100) minus the 12 already bought.
        check(helper, 13L, PlayerTrade.maxPurchase(village, PLAYER, IRON_ORE), "what is left of the daily limit");
        check(helper, PlayerTrade.Status.OVER_LIMIT, PlayerTrade.buy(village, PLAYER, IRON_ORE, 14, -1, 100).status(), "over the limit");
        check(helper, 22L, PlayerTrade.maxPurchase(village, OTHER_PLAYER, IRON_ORE), "each player has their own limit");
        village.startNewDay();
        check(helper, 22L, PlayerTrade.maxPurchase(village, PLAYER, IRON_ORE), "new day: 25% of 88");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void playerLotPricesMove(GameTestHelper helper) {
        VillageEconomy village = new EconomyData().createTestVillage(Level.OVERWORLD, "Village");
        village.addStock(DIAMOND_ORE, 40);
        // Base value 50, low stock: each lot bought costs more (stock 40 then 35)...
        check(helper, List.of(355L, 365L), PlayerTrade.purchaseQuote(village, DIAMOND_ORE, 10).lots(), "purchase lots");
        // ...and each lot sold earns less (stock 40 then 45); the last lot is smaller.
        PlayerTrade.Quote sale = PlayerTrade.saleQuote(village, DIAMOND_ORE, 7);
        check(helper, List.of(235L, 90L), sale.lots(), "sale lots");
        check(helper, 325L, sale.total(), "sale total");
        // The screen gets the unit price of each lot and must find the same totals as the server.
        List<Long> buyPrices = PlayerTrade.purchaseUnitPrices(village, DIAMOND_ORE, 10);
        check(helper, List.of(71L, 73L), buyPrices, "purchase unit prices");
        check(helper, 720L, PlayerTrade.totalFor(buyPrices, 5, 10), "screen total, 10 units");
        check(helper, PlayerTrade.purchaseQuote(village, DIAMOND_ORE, 7).total(), PlayerTrade.totalFor(buyPrices, 5, 7), "screen total, 7 units");
        check(helper, 325L, PlayerTrade.totalFor(PlayerTrade.saleUnitPrices(village, DIAMOND_ORE, 7), 5, 7), "screen sale total");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void playerSaleAndCredit(GameTestHelper helper) {
        VillageEconomy village = new EconomyData().createTestVillage(Level.OVERWORLD, "Village");
        village.addStock(DIAMOND_ORE, 40);
        // Sells 7 for 325: 32 emeralds (320) and 5 of credit.
        PlayerTrade.Outcome sale = PlayerTrade.sell(village, PLAYER, DIAMOND_ORE, 7, 325, 7);
        check(helper, PlayerTrade.Status.SUCCESS, sale.status(), "sale");
        check(helper, 32L, sale.emeraldsGiven(), "emeralds given");
        check(helper, 5L, village.getPlayerCredit(PLAYER), "credit");
        check(helper, 675L, village.getTreasury(), "treasury");
        // The day's start was noted at the first sale: the budget is 675 - 500, not half of 675.
        check(helper, 175L, PlayerTrade.purchaseBudget(village), "budget after a first sale on the first day");
        check(helper, 47L, village.getStock(DIAMOND_ORE), "stock");
        check(helper, 1000L, village.getTreasury() + village.getTotalPlayerCredit() + 32 * 10, "no money created or lost");
        // Buys 5 back for 335: the credit 5 is used first, then 33 emeralds.
        PlayerTrade.Outcome purchase = PlayerTrade.buy(village, PLAYER, DIAMOND_ORE, 5, 335, 40);
        check(helper, PlayerTrade.Status.SUCCESS, purchase.status(), "purchase");
        check(helper, 33L, purchase.emeraldsTaken(), "emeralds taken");
        check(helper, 0L, village.getPlayerCredit(PLAYER), "credit used");
        check(helper, 1010L, village.getTreasury(), "treasury");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void playerTradesAreRefusedSafely(GameTestHelper helper) {
        VillageEconomy village = new EconomyData().createTestVillage(Level.OVERWORLD, "Village");
        village.addStock(DIAMOND_ORE, 40);
        // Treasury 1000 at the start of the day: the village keeps 500, so it can spend 500.
        // Lots at 47, 45, 44 each: 235 + 225 = 460, the third lot (220) does not fit.
        check(helper, 500L, PlayerTrade.purchaseBudget(village), "budget");
        check(helper, 10L, PlayerTrade.maxSale(village, DIAMOND_ORE, 20), "the village buys 10 at most");
        check(helper, PlayerTrade.Status.OVER_LIMIT, PlayerTrade.sell(village, PLAYER, DIAMOND_ORE, 11, -1, 20).status(), "over the budget");
        check(helper, PlayerTrade.Status.NOT_ENOUGH_ITEMS, PlayerTrade.sell(village, PLAYER, DIAMOND_ORE, 5, -1, 4).status(), "not enough items");
        check(helper, PlayerTrade.Status.PRICE_CHANGED, PlayerTrade.buy(village, PLAYER, DIAMOND_ORE, 5, 300, 100).status(), "price changed");
        check(helper, PlayerTrade.Status.NOT_ENOUGH_EMERALDS, PlayerTrade.buy(village, PLAYER, DIAMOND_ORE, 5, 355, 35).status(), "not enough emeralds");
        check(helper, 1000L, village.getTreasury(), "nothing changed: treasury");
        check(helper, 40L, village.getStock(DIAMOND_ORE), "nothing changed: stock");
        check(helper, 0L, village.getPlayerCredit(PLAYER), "nothing changed: credit");
        // What the village buys: its own resources and explicitly valued items, never emeralds.
        ResourceLocation dirt = id(Items.DIRT);
        check(helper, true, PlayerTrade.villageBuys(village, IRON_ORE), "iron ore has a value in the config");
        check(helper, false, PlayerTrade.villageBuys(village, dirt), "dirt only has the default value");
        check(helper, PlayerTrade.Status.NOT_WANTED, PlayerTrade.sell(village, PLAYER, dirt, 5, -1, 64).status(), "dirt refused");
        check(helper, false, PlayerTrade.villageBuys(village, id(Items.EMERALD)), "emeralds are the currency");
        village.addStock(dirt, 10);
        check(helper, true, PlayerTrade.villageBuys(village, dirt), "but dirt in stock is one of its resources");
        helper.succeed();
    }

    // --- GDP check (step 12) ---

    private static final ResourceLocation JOB = ResourceLocation.parse("minecolonies:test");

    /** A village with forest, coast and a mine, like the producer pay examples. */
    private static VillageEconomy gdpVillage() {
        VillageEconomy village = new EconomyData().createTestVillage(Level.OVERWORLD, "Village");
        Map<ResourceLocation, Long> land = new LinkedHashMap<>();
        land.put(OAK_LOG, 1000L);
        land.put(COD, 1000L);
        land.put(id(Items.COAL_ORE), 500L);
        land.put(IRON_ORE, 300L);
        land.put(id(Items.COPPER_ORE), 200L);
        village.setNaturalResources(land);
        return village;
    }

    /** Lumberjack (iron axe), fisherman, miner (iron pickaxe) and a producer with no tool. */
    private static List<WorkerOutput> gdpWorkers() {
        return List.of(
                new WorkerOutput(1, "Bucheron", JOB, Specialty.WOOD, 1.25, 1.0, 20),
                new WorkerOutput(2, "Pecheur", JOB, Specialty.FISHING, 1.0, 1.0, 16),
                new WorkerOutput(3, "Mineur", JOB, Specialty.ORE, 1.25, 1.0, 20),
                new WorkerOutput(4, "Sans outil", JOB, Specialty.WOOD, 0.0, 1.0, 0));
    }

    /** The four producers, a builder paid a salary (not production) and a child. */
    private static List<SalaryRules.CitizenPay> gdpCitizens() {
        return List.of(
                new SalaryRules.CitizenPay(1, "Bucheron", JOB, 0, true, true, true),
                new SalaryRules.CitizenPay(2, "Pecheur", JOB, 0, true, true, true),
                new SalaryRules.CitizenPay(3, "Mineur", JOB, 0, true, false, true),
                new SalaryRules.CitizenPay(4, "Sans outil", JOB, 0, true, true, true),
                new SalaryRules.CitizenPay(5, "Batisseur", JOB, 14, false, true, true),
                new SalaryRules.CitizenPay(6, "Enfant", null, 0, false, true, false));
    }

    @GameTest(template = EMPTY)
    public static void gdpCheckMixedVillageSeveralDays(GameTestHelper helper) {
        VillageEconomy village = gdpVillage();
        // 10 days: the stocks grow past the reference stock, so the market moves prices down to the floor.
        List<EconomyDay.Result> days = EconomyDay.run(village, gdpWorkers(), gdpCitizens(), 10);
        // Production GDP: logs 20 x 2 + cod 16 x 3 + ore (10 coal x 4 + 6 iron x 8 + 4 copper x 4) = 192.
        check(helper, 192L, days.get(0).gdp(), "production GDP");
        check(helper, 8L, days.get(0).check().subsidies(), "minimum income aid for the producer with no tool");
        for (int day = 0; day < days.size(); day++) {
            GdpCheck gdp = days.get(day).check();
            check(helper, 0L, gdp.gap(), "day " + (day + 1) + " GDP gap (" + gdp + ")");
            check(helper, gdp.productionGdp(), gdp.incomeGdp(), "day " + (day + 1) + " both GDPs");
        }
        check(helper, true, days.get(9).check().purchasePrice() < days.get(0).check().purchasePrice(),
                "prices fell with the stocks, and the check still holds");
        check(helper, 200L, village.getStock(OAK_LOG), "10 days of logs in stock");
        check(helper, true, village.isLastDayGdpChecked(), "check recorded on the village");
        check(helper, village.getLastDayGdp(), village.getLastDayIncomeGdp(), "recorded GDPs");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void gdpCheckWithPartialPay(GameTestHelper helper) {
        VillageEconomy village = gdpVillage();
        village.withdraw(village.getTreasury()); // only the day's taxes to pay everyone
        EconomyDay.Result day = EconomyDay.runOneDay(village, gdpWorkers(), gdpCitizens());
        check(helper, true, day.pay().salariesPaid() < day.pay().salariesDue(), "partial pay");
        check(helper, true, day.pay().productionPurchases() < day.check().producerIncome(), "producers not fully paid");
        // The unpaid part is still the producers' income: the check holds.
        check(helper, 0L, day.check().gap(), "GDP gap with partial pay (" + day.check() + ")");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void gdpCheckWhenCatchingUp(GameTestHelper helper) {
        VillageEconomy village = gdpVillage();
        List<EconomyDay.Result> days = EconomyDay.run(village, gdpWorkers(), gdpCitizens(), 7);
        check(helper, 7, days.size(), "7 missed days, run one by one");
        days.forEach(day -> check(helper, 0L, day.check().gap(), "GDP gap (" + day.check() + ")"));
        check(helper, 112L, village.getStock(COD), "7 days of cod");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void gdpCheckProducerLivingOnAid(GameTestHelper helper) {
        VillageEconomy village = gdpVillage();
        EconomyDay.Result day = EconomyDay.runOneDay(village,
                List.of(new WorkerOutput(4, "Sans outil", JOB, Specialty.WOOD, 0.0, 1.0, 0)),
                List.of(new SalaryRules.CitizenPay(4, "Sans outil", JOB, 0, true, true, true)));
        // No production: GDP 0. The producer earns 8 of aid, the treasury's margin is -8.
        check(helper, new GdpCheck(0, 8, 0, 0, 8), day.check(), "the aid is a transfer");
        check(helper, 0L, day.check().gap(), "GDP gap");
        helper.succeed();
    }

    /** Trap: the check must catch a mistake, not always say OK. */
    @GameTest(template = EMPTY)
    public static void gdpCheckCatchesMistakes(GameTestHelper helper) {
        // A miner whose production pay is forgotten (not marked as a producer): his income is missing.
        VillageEconomy village = gdpVillage();
        List<SalaryRules.CitizenPay> citizens = new java.util.ArrayList<>(gdpCitizens());
        citizens.set(2, new SalaryRules.CitizenPay(3, "Mineur", JOB, 0, false, false, true));
        EconomyDay.Result day = EconomyDay.runOneDay(village, gdpWorkers(), citizens);
        check(helper, false, day.check().ok(), "forgotten production pay detected (" + day.check() + ")");
        check(helper, true, day.check().gap() > 0, "income GDP too low");

        // Aid paid to a producer but not counted in its income: gap = the aid.
        check(helper, 8L, new GdpCheck(192, 150, 192, 150, 8).gap(), "uncounted aid detected");
        // Goods valued in the GDP that never entered the stocks: gap = their value.
        check(helper, 40L, new GdpCheck(192, 150, 152, 150, 0).gap(), "missing stock entry detected");
        helper.succeed();
    }

    // --- Death of old age (phase 3, step 4) ---

    @GameTest(template = EMPTY)
    public static void deadVillagerSavingsGoToTreasury(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy village = data.createTestVillage(Level.OVERWORLD, "Valbrume");
        village.addToWallet(7, 42);
        village.addToWallet(8, 10);
        village.setCitizenBirthDay(7, -800);
        village.setCitizenBirthDay(8, -300);
        long treasury = village.getTreasury();
        long total = SalaryRules.totalMoney(village);

        check(helper, 42L, OldAgeRules.onDeath(village, 7), "savings returned");
        check(helper, treasury + 42, village.getTreasury(), "treasury");
        check(helper, 0L, village.getWallet(7), "wallet emptied");
        check(helper, null, village.getCitizenBirthDay(7), "age forgotten");
        check(helper, total, SalaryRules.totalMoney(village), "no money created or destroyed");
        check(helper, 10L, village.getWallet(8), "other citizens untouched");
        check(helper, -300L, village.getCitizenBirthDay(8), "other ages untouched");
        check(helper, 0L, OldAgeRules.onDeath(village, 99), "unknown citizen: nothing to return");
        helper.succeed();
    }

    // --- Saving (step 2) ---

    @GameTest(template = EMPTY)
    public static void everyVillageHasAGovernor(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy village = data.createTestVillage(Level.OVERWORLD, "Valbrume");
        if (village.getGovernor() == null) {
            helper.fail("new village without a governor");
            return;
        }
        // A save from before phase 3 has no governor: the village gets one when loaded.
        var registries = helper.getLevel().registryAccess();
        CompoundTag saved = data.save(new CompoundTag(), registries);
        for (Tag element : saved.getList("villages", Tag.TAG_COMPOUND)) {
            ((CompoundTag) element).remove("governor");
        }
        EconomyData loaded = EconomyData.load(saved, registries);
        VillageEconomy copy = loaded.get(village.getId()).orElseThrow();
        if (copy.getGovernor() == null) {
            helper.fail("old village still without a governor after loading");
            return;
        }
        // A save from step 1 has a governor without a birth day: it gets the age of a new governor.
        saved = data.save(new CompoundTag(), registries);
        for (Tag element : saved.getList("villages", Tag.TAG_COMPOUND)) {
            ((CompoundTag) element).getCompound("governor").remove("birthDay");
        }
        Governor governor = EconomyData.load(saved, registries).get(village.getId()).orElseThrow().getGovernor();
        int age = GovernorRules.ageYears(governor, 0);
        if (!governor.isBirthDayKnown() || age < 25 || age > 45) {
            helper.fail("governor from step 1 not given an adult age: " + age);
            return;
        }
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void saveAndLoadKeepEverything(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy village = data.createTestVillage(Level.OVERWORLD, "Valbrume");
        village.deposit(234);
        village.addStock(OAK_LOG, 40);
        village.setProductions(List.of(new Production(OAK_LOG, 11)));
        village.setSpecialty(Specialty.WOOD);
        village.raiseLevelTo(2);
        village.setNaturalResources(Map.of(OAK_LOG, 500L));
        village.recordDay(32, 1);
        village.addToWallet(7, 42);
        village.recordSalaries(30, 5, 20, 12);
        village.recordSale(OAK_LOG, 9);
        village.recordSale(IRON_ORE, 100);
        village.updateDemand(5);
        village.recordSale(OAK_LOG, 3);
        village.setTradingPost(3, 4);
        village.recordGdpCheck(150, 42);
        village.setGovernor(new Governor("Aldric Fontaine", 70, 20, 40, 90, Priority.POWER, -250));
        village.setPlayerCredit(PLAYER, 7);
        village.addPurchasedToday(PLAYER, IRON_ORE, 12);
        data.setLastProcessedDay(12);
        village.setCitizenBirthDay(4, -150);
        village.setWellbeing(new Wellbeing(80, 60, 40, 100, 20, 60));
        VillageEconomy neighbor = data.createTestVillage(Level.OVERWORLD, "Voisin");
        RelationRules.set(village, neighbor, -35);
        village.markNeighborsDiscovered();
        village.setPopulation(27);
        village.setProducers(4);
        Project project = new Project(ResourceLocation.parse("minecolonies:fisherman"), new net.minecraft.core.BlockPos(1, 2, 3),
                2, "#c:foods", 5);
        village.setProject(project);
        village.recordConsumption("#c:foods", 350, 6);
        village.setFoodSupplyPercent(70);
        boolean autonomous = !village.isAutonomous();
        village.setAutonomous(autonomous);
        village.setCenter(new net.minecraft.core.BlockPos(120, 64, -340));
        ReputationRules.set(village, PLAYER, 12);
        neighbor.addStock(OAK_LOG, 5);
        Contract contract = ContractRules.signExchange(data, village, OAK_LOG, 3, 2, neighbor, IRON_ORE, 1, 5, 7).contract();
        ContractRules.placeOrder(data, neighbor, village, IRON_ORE, 50, 3); // the neighbour has no iron: pending
        PendingProposal pending = new PendingProposal(data.nextProposalId(), village.getId(),
                new Proposal(Proposal.Kind.EXCHANGE, neighbor.getId(), neighbor.getId(), village.getId(), OAK_LOG, 4, 2,
                        IRON_ORE, 1, 6, 9), 3, false, "conseil");
        data.putProposal(pending);
        village.setDelegated(true);
        village.markCitizenAgesTracked();
        data.nextCalendarDay();
        data.nextCalendarDay();

        var registries = helper.getLevel().registryAccess();
        EconomyData loaded = EconomyData.load(data.save(new CompoundTag(), registries), registries);
        VillageEconomy copy = loaded.get(village.getId()).orElse(null);
        if (copy == null) {
            helper.fail("village missing after reload");
            return;
        }
        check(helper, "Valbrume", copy.getName(), "name");
        check(helper, village.getGovernor(), copy.getGovernor(), "governor");
        check(helper, village.getTreasury(), copy.getTreasury(), "treasury");
        check(helper, village.getStocks(), copy.getStocks(), "stocks");
        check(helper, village.getProductions(), copy.getProductions(), "productions");
        check(helper, Specialty.WOOD, copy.getSpecialty(), "specialty");
        check(helper, 2, copy.getSpecialtyLevel(), "level");
        check(helper, village.getNaturalResources(), copy.getNaturalResources(), "natural resources");
        check(helper, true, copy.areResourcesAnalyzed(), "analysed flag");
        check(helper, 32L, copy.getLastDayGdp(), "GDP");
        check(helper, 1L, copy.getLastDayTaxes(), "taxes");
        check(helper, 12L, loaded.getLastProcessedDay(), "last processed day");
        check(helper, 2L, loaded.getCalendarDay(), "calendar");
        check(helper, village.getCitizenBirthDays(), copy.getCitizenBirthDays(), "citizens' birth days");
        check(helper, true, copy.areCitizenAgesTracked(), "ages tracked");
        check(helper, village.getWellbeing(), copy.getWellbeing(), "well-being");
        check(helper, village.getRelations(), copy.getRelations(), "relations");
        check(helper, village.getRelation(neighbor.getId()), loaded.get(neighbor.getId()).orElseThrow().getRelation(village.getId()), "other side");
        check(helper, true, copy.areNeighborsDiscovered(), "neighbours discovered");
        check(helper, 27, copy.getPopulation(), "population");
        check(helper, 4, copy.getProducers(), "producers");
        check(helper, project, copy.getProject(), "project");
        check(helper, 350L, copy.getConsumptionCarry("#c:foods"), "consumption carry");
        check(helper, village.getLastShortages(), copy.getLastShortages(), "shortages");
        check(helper, 1, copy.getShortageDays("#c:foods"), "shortage days");
        check(helper, 70, copy.getFoodSupplyPercent(), "food supply");
        check(helper, autonomous, copy.isAutonomous(), "autonomy");
        check(helper, new net.minecraft.core.BlockPos(120, 64, -340), copy.getCenter(), "colony center");
        check(helper, 12, copy.getPlayerReputation(PLAYER), "player reputation");
        check(helper, data.getContracts().size(), loaded.getContracts().size(), "contracts");
        Contract copyContract = loaded.getContract(contract.id()).orElseThrow();
        check(helper, contract.save(), copyContract.save(), "contract content");
        check(helper, data.nextContractId(), loaded.nextContractId(), "next contract id");
        check(helper, pending, loaded.getProposal(pending.id()).orElse(null), "pending proposal");
        check(helper, data.nextProposalId(), loaded.nextProposalId(), "next proposal id");
        check(helper, true, copy.isDelegated(), "delegation");
        check(helper, village.getWallets(), copy.getWallets(), "wallets");
        check(helper, 30L, copy.getLastDaySalariesPaid(), "salaries paid");
        check(helper, 5L, copy.getLastDaySalariesUnpaid(), "salaries unpaid");
        check(helper, 20L, copy.getLastDayHouseholdPayments(), "household payments");
        check(helper, 12L, copy.getLastDayProductionPurchases(), "production purchases");
        check(helper, village.getAverageDemands(), copy.getAverageDemands(), "demand");
        check(helper, 3L, copy.getSoldToday(OAK_LOG), "today's sales");
        check(helper, 3, copy.getTradingPostLevel(), "trading post level");
        check(helper, 4, copy.getMerchantCapacity(), "merchant capacity");
        check(helper, 7L, copy.getPlayerCredit(PLAYER), "player credit");
        check(helper, true, copy.isLastDayGdpChecked(), "GDP check done");
        check(helper, 150L, copy.getLastDayProducerIncome(), "producers' income");
        check(helper, 42L, copy.getLastDayTreasuryMargin(), "treasury margin");
        check(helper, 12L, copy.getPurchasedToday(PLAYER, IRON_ORE), "player purchases today");
        check(helper, village.getTreasuryAtDayStart(), copy.getTreasuryAtDayStart(), "treasury at day start");
        helper.succeed();
    }

    // --- Helpers ---

    private static ResourceLocation id(net.minecraft.world.item.Item item) {
        return BuiltInRegistries.ITEM.getKey(item);
    }

    /** Fails the test with a readable message if the two values differ. */
    @GameTest(template = EMPTY)
    public static void migrationNotesAreSaved(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy village = data.createTestVillage(Level.OVERWORLD, "Valbrume");
        VillageEconomy other = data.createTestVillage(Level.OVERWORLD, "Rochebrune");
        village.addMigration(new fr.terresliees.population.Migration(3, 7, "Anne", village.getId(), "Valbrume",
                other.getId(), "Rochebrune", fr.terresliees.population.Migration.Outcome.TAVERN));
        var registries = helper.getLevel().registryAccess();
        EconomyData loaded = EconomyData.load(data.save(new CompoundTag(), registries), registries);
        check(helper, village.getMigrations(), loaded.get(village.getId()).orElseThrow().getMigrations(), "migrations");
        check(helper, List.of(), loaded.get(other.getId()).orElseThrow().getMigrations(), "no migration");
        // Rank title (step 11): saved, and outpost for villages saved before.
        village.raiseRankTo(fr.terresliees.population.Rank.TOWN);
        loaded = EconomyData.load(data.save(new CompoundTag(), registries), registries);
        check(helper, fr.terresliees.population.Rank.TOWN, loaded.get(village.getId()).orElseThrow().getRank(), "rank");
        check(helper, fr.terresliees.population.Rank.OUTPOST, loaded.get(other.getId()).orElseThrow().getRank(),
                "default rank");
        // Journal and news on the way (step 12).
        data.nextCalendarDay();
        village.note(fr.terresliees.journal.JournalEntry.Kind.RANK, "Valbrume devient un bourg.");
        other.queueNews(new fr.terresliees.journal.JournalEntry(1, 3, fr.terresliees.journal.JournalEntry.Kind.RANK,
                "Nouvelles de Valbrume", village.getId()));
        loaded = EconomyData.load(data.save(new CompoundTag(), registries), registries);
        check(helper, village.getJournal(), loaded.get(village.getId()).orElseThrow().getJournal(), "journal");
        check(helper, other.getPendingNews(), loaded.get(other.getId()).orElseThrow().getPendingNews(), "news on the way");
        check(helper, List.of(), loaded.get(other.getId()).orElseThrow().getJournal(), "empty journal");
        // The loaded village still dates its entries with the calendar.
        VillageEconomy reloaded = loaded.get(village.getId()).orElseThrow();
        reloaded.note(fr.terresliees.journal.JournalEntry.Kind.RANK, "test");
        check(helper, 1L, reloaded.getJournal().get(1).day(), "calendar after loading");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void virtualVillagesAreSaved(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy virtual = data.createVirtualVillage(Level.OVERWORLD);
        Map<ResourceLocation, Integer> jobs = new java.util.LinkedHashMap<>();
        jobs.put(ResourceLocation.parse("minecolonies:quarrier"), 2);
        jobs.put(ResourceLocation.parse("minecolonies:farmer"), 3);
        jobs.put(ResourceLocation.parse("minecolonies:cook"), 1);
        virtual.setVirtualProfile("bourg", jobs);
        virtual.setSite("minecraft:desert", "aride");
        virtual.setSeason(30, 120);
        virtual.recordMeal(java.util.List.of("a", "b"), java.util.Set.of("a", "b"), 7);
        virtual.recordMeal(java.util.List.of("a", "b"), java.util.Set.of("b"), 7);
        virtual.setVirtualYields(Map.of(jobs.keySet().iterator().next(), 40));
        check(helper, false, data.areStartingVillagesGenerated(), "new world");
        data.markStartingVillagesGenerated();
        VillageEconomy test = data.createTestVillage(Level.OVERWORLD, "Essai");
        var registries = helper.getLevel().registryAccess();
        EconomyData loaded = EconomyData.load(data.save(new CompoundTag(), registries), registries);
        VillageEconomy reloaded = loaded.get(virtual.getId()).orElseThrow();
        check(helper, "bourg", reloaded.getVirtualProfile(), "profile");
        check(helper, List.copyOf(jobs.entrySet()), List.copyOf(reloaded.getVirtualJobs().entrySet()), "jobs, in order");
        check(helper, true, reloaded.isAutonomous(), "autonomous");
        check(helper, "minecraft:desert", reloaded.getSiteBiome(), "biome of the site");
        check(helper, "aride", reloaded.getSiteClimate(), "climate of the site");
        check(helper, 30, reloaded.getFarmingPercent(), "season");
        check(helper, Map.of("a", 1, "b", 0), reloaded.getFoodFamilyDays(), "food families eaten");
        check(helper, true, reloaded.hasRecordedMeals(), "meals recorded");
        check(helper, 120L, reloaded.getWinterReserve(), "winter reserve");
        check(helper, virtual.getVirtualYields(), reloaded.getVirtualYields(), "yields");
        check(helper, true, loaded.areStartingVillagesGenerated(), "starting villages: once per world");
        check(helper, "", loaded.get(test.getId()).orElseThrow().getVirtualProfile(), "no profile");
        // The next virtual village after loading takes the next free id.
        check(helper, -1001, loaded.createVirtualVillage(Level.OVERWORLD).getId().colonyId(), "next virtual id");
        helper.succeed();
    }

    private static void check(GameTestHelper helper, Object expected, Object actual, String what) {
        if (!Objects.equals(expected, actual)) {
            helper.fail(what + ": expected " + expected + ", got " + actual);
        }
    }
}
