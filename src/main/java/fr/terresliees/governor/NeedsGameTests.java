package fr.terresliees.governor;

import fr.terresliees.TerresLiees;
import fr.terresliees.contract.ContractRules;
import fr.terresliees.diplomacy.RelationRules;
import fr.terresliees.economy.EconomyData;
import fr.terresliees.economy.VillageEconomy;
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
 * GameTests of phase 3, step 8a (needs and surpluses). Default config: food (#c:foods) 3, logs 2, tools 0.2 per
 * inhabitant; reserve up to 50% at prudence 100.
 */
@GameTestHolder(TerresLiees.MODID)
@PrefixGameTestTemplate(false)
public final class NeedsGameTests {
    private static final String EMPTY = "empty";
    static final ResourceLocation BREAD = id(Items.BREAD);
    static final ResourceLocation OAK = id(Items.OAK_LOG);
    static final ResourceLocation BIRCH = id(Items.BIRCH_LOG);
    static final ResourceLocation IRON = id(Items.IRON_INGOT);

    private NeedsGameTests() {
    }

    static ResourceLocation id(Item item) {
        return BuiltInRegistries.ITEM.getKey(item);
    }

    /** A test village with the given population and a governor of the given prudence. */
    static VillageEconomy village(EconomyData data, String name, int population, int prudence) {
        VillageEconomy village = data.createTestVillage(Level.OVERWORLD, name);
        village.setPopulation(population);
        village.setGovernor(village.getGovernor().withTrait(Trait.PRUDENCE, prudence));
        return village;
    }

    @GameTest(template = EMPTY)
    public static void targetsFollowPopulation(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy village = village(data, "Valbrume", 10, 0);
        List<NeedsRules.Need> needs = NeedsRules.needs(data, village);
        check(helper, 3, needs.size(), "three needs");
        check(helper, 30L, needs.get(0).target(), "food: 3 x 10");
        check(helper, 20L, needs.get(1).target(), "logs: 2 x 10");
        check(helper, 2L, needs.get(2).target(), "tools: 0.2 x 10, rounded down");
        check(helper, 30L, needs.get(0).deficit(), "no food at all");
        check(helper, true, NeedsRules.isFood(BREAD), "bread is food");
        check(helper, false, NeedsRules.isFood(OAK), "a log is not food");

        village.setPopulation(0);
        check(helper, 0L, NeedsRules.needs(data, village).get(0).target(), "nobody, no need");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void deficitsAndSurplusesOfNeeds(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy village = village(data, "Valbrume", 10, 0);
        village.addStock(BREAD, 10);
        NeedsRules.Need food = NeedsRules.needs(data, village).get(0);
        check(helper, 20L, food.deficit(), "food: 10 of 30");
        check(helper, 0L, food.surplus(), "nothing to spare");
        check(helper, 0L, NeedsRules.surplus(data, village, BREAD), "bread kept");

        village.addStock(BREAD, 40);
        check(helper, 20L, NeedsRules.surplus(data, village, BREAD), "50 - 30 with prudence 0");
        village.setGovernor(village.getGovernor().withTrait(Trait.PRUDENCE, 100));
        check(helper, 5L, NeedsRules.surplus(data, village, BREAD), "50 - 30 - reserve 15 with prudence 100");

        // Two logs count for the same need: 25 logs for a target of 20.
        village.setGovernor(village.getGovernor().withTrait(Trait.PRUDENCE, 0));
        village.addStock(OAK, 15);
        village.addStock(BIRCH, 10);
        check(helper, 0L, NeedsRules.needs(data, village).get(1).deficit(), "logs met");
        check(helper, 5L, NeedsRules.surplus(data, village, OAK), "only the category's surplus");
        check(helper, 5L, NeedsRules.surplus(data, village, BIRCH), "same for the other log");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void otherResourcesKeepAReserveAndContractStock(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy village = village(data, "Valbrume", 10, 0);
        village.addStock(IRON, 100);
        check(helper, 100L, NeedsRules.surplus(data, village, IRON), "no need, prudence 0: everything");
        village.setGovernor(village.getGovernor().withTrait(Trait.PRUDENCE, 100));
        check(helper, 50L, NeedsRules.surplus(data, village, IRON), "prudence 100 keeps half");

        village.setGovernor(village.getGovernor().withTrait(Trait.PRUDENCE, 0));
        VillageEconomy buyer = village(data, "Acheteur", 0, 0);
        RelationRules.meet(village, buyer);
        ContractRules.signContinuous(data, village, buyer, IRON, 30, 1, 5);
        check(helper, 70L, NeedsRules.surplus(data, village, IRON), "a day of the contract is kept");
        check(helper, java.util.Map.of(IRON, 70L), NeedsRules.surpluses(data, village), "all surpluses");
        helper.succeed();
    }

    static void check(GameTestHelper helper, Object expected, Object actual, String what) {
        if (!Objects.equals(expected, actual)) {
            helper.fail(what + ": expected " + expected + ", got " + actual);
        }
    }
}
