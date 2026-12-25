package fr.terresliees.population;

import java.util.List;
import java.util.Map;
import java.util.Objects;

import fr.terresliees.TerresLiees;
import fr.terresliees.diplomacy.RelationRules;
import fr.terresliees.economy.CraftingRules;
import fr.terresliees.economy.EconomyData;
import fr.terresliees.economy.VillageEconomy;
import fr.terresliees.governor.Governor;
import fr.terresliees.governor.GovernorDecisions;
import fr.terresliees.governor.NeedsRules;
import fr.terresliees.governor.Priority;
import fr.terresliees.governor.Proposal;
import fr.terresliees.season.SeasonClimate;
import fr.terresliees.season.SeasonRules;
import fr.terresliees.season.SeasonState;
import fr.terresliees.season.YearSeason;
import fr.terresliees.virtual.VirtualVillageRules;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** GameTests of food variety. Default config: 15 % of a meal per family, 7 days, caps 78/90/100, 5 days of stock. */
@GameTestHolder(TerresLiees.MODID)
@PrefixGameTestTemplate(false)
public final class FoodVarietyGameTests {
    private static final String EMPTY = "empty";
    private static final ResourceLocation BREAD = id(Items.BREAD);
    private static final ResourceLocation CARROT = id(Items.CARROT);
    private static final ResourceLocation BEEF = id(Items.BEEF);
    private static final ResourceLocation COD = id(Items.COD);
    private static final ResourceLocation WHEAT = id(Items.WHEAT);
    private static final ResourceLocation LOG = id(Items.OAK_LOG);
    private static final ResourceLocation STONE = id(Items.COBBLESTONE);

    private FoodVarietyGameTests() {
    }

    private static ResourceLocation id(Item item) {
        return BuiltInRegistries.ITEM.getKey(item);
    }

    /** A governor who neither sells first nor puts food first. */
    private static VillageEconomy village(EconomyData data, int population, Priority priority) {
        VillageEconomy village = data.createVirtualVillage(Level.OVERWORLD);
        village.setPopulation(population);
        village.setAutonomous(true);
        village.setGovernor(new Governor("Test", 50, 0, 50, 50, priority, 0));
        village.withdraw(village.getTreasury());
        village.deposit(3000);
        return village;
    }

    private static long food(VillageEconomy village) {
        return NeedsRules.stockOf(village, NeedsRules.categories().get(0));
    }

    @GameTest(template = EMPTY)
    public static void foodsHaveFamilies(GameTestHelper helper) {
        List<FoodVariety.Family> families = FoodVariety.families();
        check(helper, 3, families.size(), "families");
        Map<Item, Integer> expected = Map.of(Items.BREAD, 0, Items.CARROT, 1, Items.MELON_SLICE, 1, Items.BAKED_POTATO, 1,
                Items.BEEF, 2, Items.COOKED_BEEF, 2, Items.COD, 2, Items.COOKED_SALMON, 2);
        expected.forEach((item, family) -> check(helper, families.get(family), FoodVariety.familyOf(id(item)), item.toString()));
        check(helper, null, FoodVariety.familyOf(id(Items.HONEY_BOTTLE)), "unclassified");
        check(helper, null, FoodVariety.Family.parse("sans membres"), "malformed");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void mealsAreSharedNotLarger(GameTestHelper helper) {
        VillageEconomy village = village(new EconomyData(), 20, Priority.POWER);
        village.addStock(CARROT, 200);
        village.addStock(BREAD, 50);
        village.addStock(BEEF, 2);
        ConsumptionRules.consumeDay(village);
        check(helper, 252L - 20, food(village), "20 units eaten, as before");
        check(helper, 47L, village.getStock(BREAD), "15 % of bread");
        check(helper, 0L, village.getStock(BEEF), "all the beef there was");
        check(helper, 185L, village.getStock(CARROT), "the rest from the largest stock");
        check(helper, 100, village.getFoodSupplyPercent(), "nobody is hungry");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void varietyCapsTheGauge(GameTestHelper helper) {
        VillageEconomy village = village(new EconomyData(), 20, Priority.POWER);
        check(helper, 100, FoodVariety.cap(village), "no meal yet");
        village.addStock(CARROT, 1000);
        ConsumptionRules.consumeDay(village);
        check(helper, 78, FoodVariety.gaugeLimit(village), "one family");
        check(helper, 78, WellbeingRules.compute(VirtualVillageRules.wellbeingInput(village)).food(), "food gauge");
        check(helper, 100, village.getFoodSupplyPercent(), "but fully fed: production is untouched");
        village.addStock(BREAD, 1000);
        ConsumptionRules.consumeDay(village);
        check(helper, 90, FoodVariety.gaugeLimit(village), "two families");
        village.addStock(COD, 1);
        ConsumptionRules.consumeDay(village);
        check(helper, 100, FoodVariety.gaugeLimit(village), "three families");
        for (int day = 1; day <= 6; day++) {
            ConsumptionRules.consumeDay(village);
        }
        check(helper, 100, FoodVariety.gaugeLimit(village), "fish 6 days ago still counts");
        ConsumptionRules.consumeDay(village);
        check(helper, 90, FoodVariety.gaugeLimit(village), "7 days ago no longer");
        village.removeStock(CARROT, village.getStock(CARROT));
        village.removeStock(BREAD, village.getStock(BREAD) - 10);
        ConsumptionRules.consumeDay(village);
        check(helper, 50, FoodVariety.gaugeLimit(village), "a real shortage counts as before");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void governorsBuyWhatTheyLack(GameTestHelper helper) {
        // 20 inhabitants: 5 days x 15 % x 20 = 15 units of each family.
        for (Priority priority : new Priority[]{Priority.POWER, Priority.WELLBEING}) {
            EconomyData data = new EconomyData();
            VillageEconomy buyer = village(data, 20, priority);
            VillageEconomy seller = village(data, 20, Priority.POWER);
            RelationRules.meet(buyer, seller);
            seller.addStock(BEEF, 300);
            seller.addStock(STONE, 300);
            buyer.addStock(CARROT, 200);
            buyer.addStock(BREAD, 100);
            buyer.addStock(LOG, 100);
            check(helper, 15L, FoodVariety.target(buyer), "target of a family");
            Proposal first = GovernorDecisions.bestProposal(data, buyer, false);
            check(helper, priority == Priority.WELLBEING ? BEEF : STONE, first.resource(), priority + ": first purchase");
            if (priority == Priority.WELLBEING) {
                check(helper, 15L, first.amount(), "a small batch");
                check(helper, Proposal.Kind.DIRECT, first.kind(), "one order");
            }
            buyer.addStock(STONE, 100);
            check(helper, BEEF, GovernorDecisions.bestProposal(data, buyer, false).resource(), "after the real needs");
            buyer.addStock(BEEF, 8);
            check(helper, true, FoodVariety.wants(data, buyer).isEmpty(), "enough for now");
            buyer.removeStock(BEEF, 8);
            List<String> names = FoodVariety.families().stream().map(FoodVariety.Family::name).toList();
            buyer.recordMeal(names, java.util.Set.copyOf(names), 7);
            check(helper, true, FoodVariety.wants(data, buyer).isEmpty(), "eaten today: no hurry");
            for (int day = 0; day < 5; day++) {
                buyer.recordMeal(names, java.util.Set.of(), 7);
            }
            check(helper, 1, FoodVariety.wants(data, buyer).size(), "about to stop counting");
            // 20 inhabitants x 60: below 1200 the money is for real needs.
            buyer.withdraw(1800);
            Proposal poor = GovernorDecisions.bestProposal(data, buyer, false);
            check(helper, true, poor == null || poor.seller().equals(buyer.getId()), "no comfort when poor (it may sell)");
            buyer.deposit(1800);
            buyer.addStock(BEEF, 8);
            // Really short of food: any food first, before variety.
            buyer.removeStock(BEEF, 8);
            buyer.removeStock(BREAD, 100);
            buyer.removeStock(CARROT, 180);
            check(helper, 40L, NeedsRules.needs(data, buyer).get(0).toBuy(), "food missing");
            Proposal urgent = GovernorDecisions.bestProposal(data, buyer, false);
            check(helper, true, urgent.kind() != Proposal.Kind.DIRECT || urgent.amount() > 15, "the food need, not a batch");
        }
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void aFewDaysOfEachFamilyStayHome(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy village = village(data, 20, Priority.POWER);
        village.addStock(CARROT, 500);
        village.addStock(BEEF, 20);
        check(helper, 5L, NeedsRules.surplus(data, village, BEEF), "15 beef kept");
        check(helper, 460L, NeedsRules.surplus(data, village, CARROT), "carrots: only the food target counts");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void herdersOnlyUseTheSurplus(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy village = village(data, 20, Priority.POWER);
        List<CraftingRules.CrafterWork> herder = List.of(new CraftingRules.CrafterWork(1, "Eleveur",
                ResourceLocation.parse("minecolonies:cowboy"), 8));
        village.addStock(WHEAT, 100);
        village.addStock(CARROT, 59);
        CraftingRules.craftDay(data, village, herder);
        check(helper, 0L, village.getStock(BEEF), "the village is short of food (60): no animals");
        village.addStock(CARROT, 1);
        CraftingRules.craftDay(data, village, herder);
        check(helper, 16L, village.getStock(BEEF), "2 beef each");
        check(helper, 68L, village.getStock(WHEAT), "4 wheat each");
        SeasonRules.apply(new SeasonState(YearSeason.AUTUMN, 23, 24), SeasonClimate.TEMPERATE, village);
        CraftingRules.craftDay(data, village, herder);
        check(helper, 16L, village.getStock(BEEF), "the winter reserve comes first");
        helper.succeed();
    }

    private static void check(GameTestHelper helper, Object expected, Object actual, String what) {
        if (!Objects.equals(expected, actual)) {
            helper.fail(what + ": expected " + expected + ", got " + actual);
        }
    }
}
