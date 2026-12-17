package fr.terresliees.economy;

import fr.terresliees.TerresLiees;
import fr.terresliees.contract.ContractRules;
import fr.terresliees.diplomacy.RelationRules;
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
import java.util.Map;
import java.util.Objects;

/**
 * GameTests of farming (A) and craftsmen (B), added before phase 3, step 9c. Default config: farmers produce the
 * FARMING resources (c:crops) of the land; blacksmiths turn iron ore and logs into iron tools (cap 8 each), cooks
 * and bakers make bread (3 wheat), cooked fish and baked potatoes (cap 64); 8 recipes a day per craftsman.
 */
@GameTestHolder(TerresLiees.MODID)
@PrefixGameTestTemplate(false)
public final class CraftingGameTests {
    private static final String EMPTY = "empty";
    private static final ResourceLocation WHEAT = id(Items.WHEAT);
    private static final ResourceLocation POTATO = id(Items.POTATO);
    private static final ResourceLocation BREAD = id(Items.BREAD);
    private static final ResourceLocation COD = id(Items.COD);
    private static final ResourceLocation COOKED_COD = id(Items.COOKED_COD);
    private static final ResourceLocation IRON_ORE = id(Items.IRON_ORE);
    private static final ResourceLocation OAK = id(Items.OAK_LOG);
    private static final ResourceLocation PICKAXE = id(Items.IRON_PICKAXE);
    private static final ResourceLocation AXE = id(Items.IRON_AXE);
    private static final ResourceLocation SHOVEL = id(Items.IRON_SHOVEL);
    private static final ResourceLocation HOE = id(Items.IRON_HOE);
    private static final ResourceLocation BLACKSMITH = ResourceLocation.parse("minecolonies:blacksmith");
    private static final ResourceLocation COOK = ResourceLocation.parse("minecolonies:cook");

    private CraftingGameTests() {
    }

    private static ResourceLocation id(Item item) {
        return BuiltInRegistries.ITEM.getKey(item);
    }

    private static List<CraftingRules.CrafterWork> crafter(ResourceLocation job, long crafts) {
        return List.of(new CraftingRules.CrafterWork(1, "Artisan", job, crafts));
    }

    @GameTest(template = EMPTY)
    public static void farmersGrowTheCropsOfTheLand(GameTestHelper helper) {
        check(helper, Specialty.FARMING, ProductionRules.jobSpecialties().get(ResourceLocation.parse("minecolonies:farmer")),
                "farmers farm");
        check(helper, Specialty.FARMING, SpecialtyRules.chooseSpecialty(Map.of(WHEAT, 20000L, OAK, 2000L)), "a plain");
        List<Production> productions = ProductionRules.computeProductions(Map.of(WHEAT, 300L, POTATO, 100L, OAK, 500L),
                Map.of(Specialty.FARMING, 16L));
        long wheat = productions.stream().filter(p -> p.resource().equals(WHEAT)).mapToLong(Production::amountPerDay).sum();
        long potato = productions.stream().filter(p -> p.resource().equals(POTATO)).mapToLong(Production::amountPerDay).sum();
        check(helper, 12L, wheat, "three quarters wheat");
        check(helper, 4L, potato, "one quarter potatoes");
        check(helper, false, productions.stream().anyMatch(p -> p.resource().equals(OAK)), "farmers cut no wood");
        check(helper, 1L, ValueRules.baseValue(WHEAT), "wheat is worth 1");
        check(helper, 2L, ValueRules.baseValue(POTATO), "other crops 2");
        check(helper, 4L, ValueRules.baseValue(BREAD), "bread 4: more than its 3 wheat");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void recipesAreReadFromTheConfig(GameTestHelper helper) {
        CraftingRules.Recipe recipe = CraftingRules.parse("minecolonies:cook=#c:crops/wheat*3+minecraft:egg>minecraft:cake*2@5");
        check(helper, 2, recipe.inputs().size(), "two inputs");
        check(helper, 3L, recipe.inputs().get(0).count(), "3 wheat");
        check(helper, 1L, recipe.inputs().get(1).count(), "1 egg by default");
        check(helper, 2L, recipe.outputCount(), "2 cakes");
        check(helper, 5L, recipe.cap(), "cap 5");
        check(helper, Long.MAX_VALUE, CraftingRules.parse("minecolonies:cook=minecraft:cod>minecraft:cooked_cod").cap(), "no cap");
        check(helper, null, CraftingRules.parse("minecolonies:cook=>minecraft:bread"), "no input");
        check(helper, null, CraftingRules.parse("minecolonies:cook=minecraft:cod*x>minecraft:bread"), "bad count");
        check(helper, true, CraftingRules.craftingJobs().containsAll(List.of(BLACKSMITH, COOK)), "default jobs");
        check(helper, 8L, CraftingRules.craftsFor(1, 1, 1), "8 a day");
        check(helper, 12L, CraftingRules.craftsFor(1, 1, 1.5), "level 3 workplace");
        check(helper, 4L, CraftingRules.craftsFor(0.5, 1, 1), "hungry");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void theBlacksmithTurnsOreIntoTools(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy village = data.createTestVillage(Level.OVERWORLD, "Forge");
        village.addStock(IRON_ORE, 10);
        village.addStock(OAK, 5);
        Map<ResourceLocation, Long> made = CraftingRules.craftDay(data, village, crafter(BLACKSMITH, 8));
        check(helper, 1L, made.get(PICKAXE), "a pickaxe (3 ore)");
        check(helper, 1L, made.get(AXE), "an axe (3 ore)");
        check(helper, 1L, made.get(HOE), "a hoe (2 ore)");
        check(helper, 2L, made.get(SHOVEL), "two shovels (1 ore each)");
        check(helper, 0L, village.getStock(IRON_ORE), "all the ore used");
        check(helper, 0L, village.getStock(OAK), "one log per tool");
        check(helper, made, village.getLastCrafted(), "recorded for the command");

        village.addStock(IRON_ORE, 30);
        village.addStock(OAK, 30);
        village.addStock(PICKAXE, 7); // 8 with the one made: at its cap
        Map<ResourceLocation, Long> second = CraftingRules.craftDay(data, village, crafter(BLACKSMITH, 4));
        check(helper, null, second.get(PICKAXE), "no pickaxe above its cap of 8");
        check(helper, 4L, second.values().stream().mapToLong(Long::longValue).sum(), "the other tools instead");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void theCookCooksAndKeepsContractStock(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy village = data.createTestVillage(Level.OVERWORLD, "Auberge");
        village.addStock(WHEAT, 10);
        village.addStock(COD, 5);
        VillageEconomy buyer = data.createTestVillage(Level.OVERWORLD, "Client");
        RelationRules.meet(village, buyer);
        ContractRules.signContinuous(data, village, buyer, COD, 4, 1, 5); // 4 cod a day promised
        Map<ResourceLocation, Long> made = CraftingRules.craftDay(data, village, crafter(COOK, 8));
        check(helper, 1L, made.get(COOKED_COD), "only the cod not promised");
        check(helper, 4L, village.getStock(COD), "the contract's cod is kept");
        check(helper, 3L, made.get(BREAD), "3 loaves from 9 wheat");
        check(helper, 1L, village.getStock(WHEAT), "1 wheat left");
        check(helper, null, made.get(id(Items.BAKED_POTATO)), "no potatoes");
        helper.succeed();
    }

    private static void check(GameTestHelper helper, Object expected, Object actual, String what) {
        if (!Objects.equals(expected, actual)) {
            helper.fail(what + ": expected " + expected + ", got " + actual);
        }
    }
}
