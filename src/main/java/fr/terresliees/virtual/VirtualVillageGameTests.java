package fr.terresliees.virtual;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import fr.terresliees.TerresLiees;
import fr.terresliees.economy.EconomyData;
import fr.terresliees.economy.Production;
import fr.terresliees.economy.SalaryRules;
import fr.terresliees.economy.Specialty;
import fr.terresliees.economy.VillageEconomy;
import fr.terresliees.economy.VillageId;
import fr.terresliees.population.MigrationRules;
import fr.terresliees.population.Rank;
import fr.terresliees.population.WellbeingRules;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * GameTests of phase 4, step 0a-1 (virtual starting villages). Default config: profiles bourg (30-32 inhabitants,
 * trading post 2, treasury 3000, 17 workers of which 12 producers), 16 units per worker per day, tool factor 1.0,
 * 5 days of starting stock, base resources oak 400, birch 150, cobblestone 400, sand 120, gravel 120, coal 80, iron 40,
 * copper 40; known neighbours within 3000 blocks.
 */
@GameTestHolder(TerresLiees.MODID)
@PrefixGameTestTemplate(false)
public final class VirtualVillageGameTests {
    private static final String EMPTY = "empty";
    private static final ResourceLocation OAK = ResourceLocation.parse("minecraft:oak_log");
    private static final ResourceLocation BIRCH = ResourceLocation.parse("minecraft:birch_log");
    private static final ResourceLocation WHEAT = ResourceLocation.parse("minecraft:wheat");

    private VirtualVillageGameTests() {
    }

    private static VirtualProfile bourg() {
        return VirtualProfile.byName("bourg").orElseThrow();
    }

    /** A bourg of 30 inhabitants with a level 2 trading post, base resources only, at the given position. */
    private static VillageEconomy bourg(EconomyData data, int x, int z) {
        VillageEconomy village = data.createVirtualVillage(Level.OVERWORLD);
        village.setCenter(new BlockPos(x, 64, z));
        VirtualVillageService.setUp(data, village, bourg(), 30, 2, VirtualVillageRules.naturalResources(List.of(), 144));
        return village;
    }

    @GameTest(template = EMPTY)
    public static void profilesAreRead(GameTestHelper helper) {
        check(helper, 4, VirtualProfile.all().size(), "default profiles");
        VirtualProfile bourg = bourg();
        check(helper, 30, bourg.minPopulation(), "bourg min population");
        check(helper, 32, bourg.maxPopulation(), "bourg max population");
        check(helper, 17, bourg.workers(), "bourg workers");
        check(helper, 5, bourg.jobs().get(ResourceLocation.parse("minecolonies:farmer")), "bourg farmers");
        VirtualProfile big = VirtualProfile.byName("GRANDBOURG").orElseThrow();
        check(helper, 2, big.minTradingPost(), "range of trading post levels: min");
        check(helper, 3, big.maxTradingPost(), "range of trading post levels: max");
        VirtualProfile one = VirtualProfile.parse("hameau|5|0|10|minecolonies:farmer,minecolonies:farmer*2");
        check(helper, 3, one == null ? -1 : one.jobs().get(ResourceLocation.parse("minecolonies:farmer")),
                "a job without *n counts once, repeated jobs add up");
        check(helper, null, VirtualProfile.parse("x|5|0|10"), "missing jobs");
        check(helper, null, VirtualProfile.parse("x|9-5|0|10|minecolonies:farmer"), "min above max");
        check(helper, null, VirtualProfile.parse("x|5|6|10|minecolonies:farmer"), "trading post above 5");
        check(helper, null, VirtualProfile.parse("x|5|1|abc|minecolonies:farmer"), "treasury not a number");
        check(helper, null, VirtualProfile.parse("x|5|1|10|minecolonies:farmer*0"), "no worker");
        // Never fewer inhabitants than workers.
        VirtualProfile small = VirtualProfile.parse("x|1|1|10|minecolonies:farmer*4");
        check(helper, 4, small == null ? -1 : small.drawPopulation(net.minecraft.util.RandomSource.create(1)),
                "population raised to the workers");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void virtualVillagesHaveTheirOwnIds(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy test = data.createTestVillage(Level.OVERWORLD, "Essai");
        VillageEconomy first = data.createVirtualVillage(Level.OVERWORLD);
        VillageEconomy second = data.createVirtualVillage(Level.OVERWORLD);
        VillageEconomy otherTest = data.createTestVillage(Level.OVERWORLD, "Essai 2");
        check(helper, -1, test.getId().colonyId(), "first test village");
        check(helper, -2, otherTest.getId().colonyId(), "test ids do not count virtual villages");
        check(helper, -1000, first.getId().colonyId(), "first virtual village");
        check(helper, -1001, second.getId().colonyId(), "second virtual village");
        check(helper, true, first.getId().isVirtual() && !first.getId().isTest() && !first.getId().hasColony(),
                "a virtual village is neither a test village nor a colony");
        check(helper, true, test.getId().isTest() && !test.getId().isVirtual(), "a test village is not virtual");
        check(helper, true, new VillageId(Level.OVERWORLD, 3).hasColony(), "a colony");
        check(helper, true, first.isAutonomous(), "run by its governor");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void aVirtualVillageIsSetUpFromItsProfile(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy village = bourg(data, 0, 0);
        check(helper, 30, village.getPopulation(), "population");
        check(helper, Rank.HAMLET, village.getRank(), "rank from the population (30)");
        check(helper, 3, village.getSpecialtyLevel(), "level from the population");
        check(helper, 2, village.getTradingPostLevel(), "trading post");
        check(helper, 2, village.getMerchantCapacity(), "merchant places of a level 2 trading post");
        check(helper, 3000L, village.getTreasury(), "treasury of the profile");
        check(helper, 12, village.getProducers(), "producers: farmers, lumberjacks, quarriers, fisherman, miner");
        check(helper, 8, village.getNaturalResources().size(), "base resources");
        // 3 lumberjacks x 16 = 48 logs a day, split over oak (400) and birch (150).
        long wood = amount(village, OAK) + amount(village, BIRCH);
        check(helper, 48L, wood, "wood a day");
        check(helper, true, amount(village, OAK) > amount(village, BIRCH), "more oak than birch");
        check(helper, 0L, amount(village, WHEAT), "no field without a farming biome");
        for (Production production : village.getProductions()) {
            check(helper, production.amountPerDay() * 5, village.getStock(production.resource()),
                    "5 days of " + production.resource() + " in stock");
        }
        // Children beyond the 17 workers; only non-producers have a salary.
        List<SalaryRules.CitizenPay> citizens = VirtualVillageRules.citizens(village, VirtualVillageRules.workerOutputs(village));
        check(helper, 30, citizens.size(), "everybody on the pay day");
        check(helper, 13L, citizens.stream().filter(citizen -> !citizen.adult()).count(), "children");
        check(helper, 12L, citizens.stream().filter(SalaryRules.CitizenPay::producer).count(), "producers");
        check(helper, true, citizens.stream().filter(citizen -> citizen.adult() && !citizen.producer())
                .allMatch(citizen -> citizen.salary() > 0), "the others are salaried");
        // One craftsman (sawmill) and one cook, 8 recipes a day each.
        List<fr.terresliees.economy.CraftingRules.CrafterWork> crafters = VirtualVillageRules.crafterWorks(village);
        check(helper, 2, crafters.size(), "craftsmen");
        check(helper, 8L, crafters.get(0).crafts(), "recipes a day");
        check(helper, false, village.getJournal().isEmpty(), "foundation in the journal");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void aVirtualVillageLivesItsDays(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy village = bourg(data, 0, 0);
        long oak = village.getStock(OAK);
        long dailyOak = amount(village, OAK);
        long money = SalaryRules.totalMoney(village);
        VirtualVillageService.runDays(village, 2);
        check(helper, oak + 2 * dailyOak, village.getStock(OAK), "two days of oak");
        check(helper, true, village.getLastDayGdp() > 0, "GDP");
        // Money is only created by taxes (see EconomyDay); the pay day moves the rest between treasury and wallets.
        check(helper, true, SalaryRules.totalMoney(village) >= money, "no money lost");
        check(helper, true, village.getWellbeing() != null, "well-being computed");
        WellbeingRules.Input input = VirtualVillageRules.wellbeingInput(village);
        check(helper, 30, input.citizens(), "well-being: inhabitants");
        check(helper, 17, input.adults(), "well-being: adults");
        check(helper, 2, input.guards(), "well-being: two knights");
        // A shortage of food slows the workers down, but never to zero.
        village.setFoodSupplyPercent(0);
        check(helper, 0.25, VirtualVillageRules.foodFactor(village), "hungry minimum");
        check(helper, true, VirtualVillageRules.workerOutputs(village).get(0).units() > 0, "still producing");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void biomesGiveTheirResources(GameTestHelper helper) {
        Holder<Biome> plains = helper.getLevel().registryAccess().registryOrThrow(Registries.BIOME)
                .getHolderOrThrow(Biomes.PLAINS);
        Map<ResourceLocation, Long> resources = VirtualVillageRules.naturalResources(Collections.nCopies(4, plains), 144);
        check(helper, 576L, resources.get(WHEAT), "4 plains samples of 144 blocks");
        check(helper, 576L, resources.get(ResourceLocation.parse("minecraft:potato")), "potatoes");
        check(helper, 400L, resources.get(OAK), "base resources stay");
        EconomyData data = new EconomyData();
        VillageEconomy village = data.createVirtualVillage(Level.OVERWORLD);
        VirtualVillageService.setUp(data, village, bourg(), 30, 2, resources);
        check(helper, true, amount(village, WHEAT) > 0, "the farmers now have fields");
        check(helper, true, village.getSpecialty() != Specialty.NONE, "a specialty is chosen");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void virtualVillagesMeetTheirNeighbours(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy test = data.createTestVillage(Level.OVERWORLD, "Essai");
        test.setCenter(new BlockPos(100, 64, 0));
        VillageEconomy first = bourg(data, 0, 0);
        VillageEconomy near = bourg(data, 1000, 0);
        VillageEconomy far = bourg(data, 5000, 0);
        check(helper, true, first.knows(near.getId()) && near.knows(first.getId()), "1000 blocks: they know each other");
        check(helper, false, far.knows(first.getId()) || far.knows(near.getId()), "5000 blocks: too far");
        check(helper, false, first.knows(test.getId()), "test villages are left out");
        // No colony to arrive in before step 0b: a virtual village is never a migration destination.
        first.setWellbeing(WellbeingRules.of(10, 10, 10, 10, 10));
        near.setWellbeing(WellbeingRules.of(100, 100, 100, 100, 100));
        check(helper, 0, MigrationRules.destinations(data, first).size(), "no migration to a virtual village");
        helper.succeed();
    }

    private static long amount(VillageEconomy village, ResourceLocation resource) {
        return village.getProductions().stream().filter(production -> production.resource().equals(resource))
                .mapToLong(Production::amountPerDay).sum();
    }

    private static void check(GameTestHelper helper, Object expected, Object actual, String what) {
        if (!Objects.equals(expected, actual)) {
            helper.fail(what + ": expected " + expected + ", got " + actual);
        }
    }
}
