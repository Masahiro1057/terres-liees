package fr.terresliees.virtual;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.IntBinaryOperator;

import fr.terresliees.TerresLiees;
import fr.terresliees.economy.CraftingRules;
import fr.terresliees.economy.EconomyData;
import fr.terresliees.economy.Production;
import fr.terresliees.economy.Specialty;
import fr.terresliees.economy.VillageEconomy;
import fr.terresliees.governor.NeedsRules;
import fr.terresliees.population.ConsumptionRules;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * GameTests of phase 4, step 0a-2 (sites of the starting villages, climates), on an invented land, so they do not
 * depend on the world generator nor on Tectonic. Default config: 9 points 40 blocks apart, 12 blocks of height
 * difference, 2 wet points, 800 blocks between villages; near ring 800-1200 (bourg, 2 villages, 2 with wood), far
 * ring 3500-6000 (4 to 6 villages, 1 or 2 towns), each far village linked to 2 others.
 */
@GameTestHolder(TerresLiees.MODID)
@PrefixGameTestTemplate(false)
public final class SiteGameTests {
    private static final String EMPTY = "empty";
    private static final int SEA = 63;
    private static final ResourceLocation SAND = ResourceLocation.parse("minecraft:sand");
    private static final ResourceLocation MELON = ResourceLocation.parse("minecraft:melon_slice");

    private SiteGameTests() {
    }

    @FunctionalInterface
    private interface BiomeMap {
        ResourceKey<Biome> at(int x, int z);
    }

    private static Holder<Biome> biome(GameTestHelper helper, ResourceKey<Biome> key) {
        return helper.getLevel().registryAccess().registryOrThrow(Registries.BIOME).getHolderOrThrow(key);
    }

    private static SiteRules.Terrain land(GameTestHelper helper, IntBinaryOperator height, BiomeMap biomes) {
        return new SiteRules.Terrain() {
            @Override
            public int groundHeight(int x, int z) {
                return height.applyAsInt(x, z);
            }

            @Override
            public Holder<Biome> biome(int x, int y, int z) {
                return SiteGameTests.biome(helper, biomes.at(x, z));
            }

            @Override
            public int seaLevel() {
                return SEA;
            }

            @Override
            public boolean inWorld(int x, int z) {
                return Math.abs(x) < 20_000 && Math.abs(z) < 20_000;
            }
        };
    }

    private static SiteRules.Verdict verdict(GameTestHelper helper, IntBinaryOperator height, ResourceKey<Biome> biome) {
        return SiteRules.check(land(helper, height, (x, z) -> biome), 0, 0, List.of(), 800).verdict();
    }

    private static SiteSearch search(SiteRules.Terrain land, List<BlockPos> occupied, long seed) {
        RandomSource random = RandomSource.create(seed);
        SiteSearch search = new SiteSearch(land, BlockPos.ZERO, occupied, 800, StartingVillages.slots(800, random), random);
        for (int i = 0; i < 100_000 && !search.finished(); i++) {
            search.step();
        }
        return search;
    }

    @GameTest(template = EMPTY)
    public static void sitesAreDryFlatAndFertile(GameTestHelper helper) {
        IntBinaryOperator flat = (x, z) -> 70;
        check(helper, SiteRules.Verdict.OK, verdict(helper, flat, Biomes.PLAINS), "a flat plain");
        check(helper, SiteRules.Verdict.OK, verdict(helper, flat, Biomes.DESERT), "a flat desert");
        check(helper, SiteRules.Verdict.OK, verdict(helper, flat, Biomes.BADLANDS), "flat badlands");
        check(helper, SiteRules.Verdict.OK, verdict(helper, flat, Biomes.SAVANNA), "a savanna");
        check(helper, SiteRules.Verdict.OK, verdict(helper, flat, Biomes.SNOWY_PLAINS), "a snowy plain");
        check(helper, SiteRules.Verdict.BIOME, verdict(helper, flat, Biomes.DEEP_OCEAN), "an ocean");
        check(helper, SiteRules.Verdict.BIOME, verdict(helper, flat, Biomes.RIVER), "a river");
        check(helper, SiteRules.Verdict.BIOME, verdict(helper, flat, Biomes.BEACH), "a beach");
        check(helper, SiteRules.Verdict.BIOME, verdict(helper, flat, Biomes.JAGGED_PEAKS), "a peak");
        check(helper, SiteRules.Verdict.NO_CROPS, verdict(helper, flat, Biomes.MANGROVE_SWAMP), "nothing grows");
        check(helper, SiteRules.Verdict.WATER, verdict(helper, (x, z) -> 62, Biomes.PLAINS), "a lake");
        // Height difference between the 9 points, 40 blocks apart: 12 blocks at most.
        check(helper, SiteRules.Verdict.OK, verdict(helper, (x, z) -> 80 + x * 6 / 40, Biomes.PLAINS), "a gentle slope: 12");
        check(helper, SiteRules.Verdict.STEEP, verdict(helper, (x, z) -> 80 + x * 7 / 40, Biomes.PLAINS), "a slope: 14");
        // Water at 1 corner is fine, along a whole side (3 points) it is not; its depth is no slope.
        check(helper, SiteRules.Verdict.OK, verdict(helper, (x, z) -> x > 0 && z > 0 ? 30 : 65, Biomes.PLAINS), "a pond");
        check(helper, SiteRules.Verdict.WATER, verdict(helper, (x, z) -> x > 0 ? 30 : 65, Biomes.PLAINS), "a shore");
        // Outside the world, and too close to another village.
        SiteRules.Terrain plain = land(helper, flat, (x, z) -> Biomes.PLAINS);
        check(helper, SiteRules.Verdict.OUTSIDE, SiteRules.check(plain, 30_000, 0, List.of(), 800).verdict(), "outside");
        List<BlockPos> other = List.of(new BlockPos(0, 200, 0));
        check(helper, SiteRules.Verdict.TOO_CLOSE, SiteRules.check(plain, 799, 0, other, 800).verdict(), "799 blocks");
        check(helper, SiteRules.Verdict.OK, SiteRules.check(plain, 800, 0, other, 800).verdict(),
                "800 blocks, whatever the height");
        // The spacing follows MineColonies' largest colony radius if it was raised.
        check(helper, 800, SiteRules.minSpacing(20), "MineColonies default: 20 chunks");
        check(helper, 1110, SiteRules.minSpacing(30), "30 chunks: 2 x 480 + 150");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void bothRingsArePlaced(GameTestHelper helper) {
        // Ocean stripes, so that some of the positions are refused.
        SiteRules.Terrain land = land(helper, (x, z) -> 70,
                (x, z) -> Math.floorMod(x, 1000) < 300 ? Biomes.OCEAN : Biomes.PLAINS);
        BlockPos abandoned = new BlockPos(900, 70, 0); // an abandoned colony in the near ring
        for (long seed = 1; seed <= 10; seed++) {
            SiteSearch search = search(land, List.of(BlockPos.ZERO, abandoned), seed);
            check(helper, true, search.finished(), "finished");
            List<SiteSearch.Site> sites = search.sites();
            check(helper, search.wanted(), sites.size(), "every village has a site, seed " + seed);
            long near = sites.stream().filter(site -> site.slot().near()).count();
            long towns = sites.stream().filter(site -> site.slot().profile().name().equals("grandbourg")).count();
            check(helper, 3L, near, "near ring");
            check(helper, true, sites.size() - near >= 4 && sites.size() - near <= 6, "4 to 6 far villages");
            check(helper, true, towns >= 1 && towns <= 2, "1 or 2 far towns");
            List<BlockPos> centers = new ArrayList<>(List.of(BlockPos.ZERO, abandoned));
            for (SiteSearch.Site site : sites) {
                double distance = Math.sqrt(horizontal(site.center(), BlockPos.ZERO));
                check(helper, true, site.slot().near() ? distance >= 800 && distance <= 1201
                        : distance >= 3499 && distance <= 6001, "distance in its ring: " + distance);
                for (BlockPos other : centers) {
                    check(helper, true, horizontal(site.center(), other) >= 800L * 800, "800 blocks apart, seed " + seed);
                }
                centers.add(site.center());
            }
        }
        // An island in the near ring's place: the near villages go a little further, up to 2000 blocks.
        SiteSearch island = search(land(helper, (x, z) -> 70,
                (x, z) -> (long) x * x + (long) z * z < 1300L * 1300 ? Biomes.OCEAN : Biomes.PLAINS), List.of(), 1);
        check(helper, island.wanted(), island.sites().size(), "villages beyond the water");
        check(helper, true, island.sites().stream().filter(site -> site.slot().near())
                .allMatch(site -> horizontal(site.center(), BlockPos.ZERO) <= 2001L * 2001), "still rather near");
        // Nothing but ocean: the search gives up instead of looping for ever.
        SiteSearch ocean = search(land(helper, (x, z) -> 40, (x, z) -> Biomes.OCEAN), List.of(), 1);
        check(helper, true, ocean.finished(), "the search ends");
        check(helper, 0, ocean.sites().size(), "no site in the ocean");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void theNearRingKeepsSomeWood(GameTestHelper helper) {
        // Mostly desert, with a band of plains.
        SiteRules.Terrain land = land(helper, (x, z) -> 70, (x, z) -> Math.abs(x) < 250 ? Biomes.PLAINS : Biomes.DESERT);
        for (long seed = 1; seed <= 10; seed++) {
            long wooded = search(land, List.of(BlockPos.ZERO), seed).sites().stream()
                    .filter(site -> site.slot().near() && SiteRules.hasWood(site.check().biome())).count();
            check(helper, true, wooded >= 2, "at least 2 near villages with wood, seed " + seed);
        }
        // At least one farming village to feed the others, even with forests nearly everywhere.
        SiteRules.Terrain forest = land(helper, (x, z) -> 70, (x, z) -> Math.abs(z) < 250 ? Biomes.PLAINS : Biomes.FOREST);
        for (long seed = 1; seed <= 10; seed++) {
            check(helper, true, search(forest, List.of(BlockPos.ZERO), seed).sites().stream()
                    .anyMatch(site -> site.slot().near() && SiteRules.isFarming(site.check().biome())),
                    "a near farming village, seed " + seed);
        }
        // Desert everywhere: the villages are placed all the same.
        SiteSearch desert = search(land(helper, (x, z) -> 70, (x, z) -> Biomes.DESERT), List.of(BlockPos.ZERO), 1);
        check(helper, desert.wanted(), desert.sites().size(), "all in the desert if there is nothing else");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void climatesAreRead(GameTestHelper helper) {
        VirtualClimate arid = VirtualClimate.of(biome(helper, Biomes.DESERT)).orElseThrow();
        check(helper, "aride", arid.name(), "desert");
        check(helper, false, arid.hasWood(), "no wood in the desert");
        check(helper, "aride", VirtualClimate.of(biome(helper, Biomes.WOODED_BADLANDS)).orElseThrow().name(), "badlands");
        VirtualClimate cold = VirtualClimate.of(biome(helper, Biomes.SNOWY_PLAINS)).orElseThrow();
        check(helper, "froid", cold.name(), "snow");
        check(helper, true, cold.hasWood(), "spruce in the cold");
        check(helper, true, VirtualClimate.of(biome(helper, Biomes.PLAINS)).isEmpty(), "plains: no special climate");
        check(helper, "taiga", VirtualClimate.of(biome(helper, Biomes.SNOWY_TAIGA)).orElseThrow().name(), "snowy taiga: wood first");
        check(helper, "foret", VirtualClimate.of(biome(helper, Biomes.DARK_FOREST)).orElseThrow().name(), "dark forest");
        VirtualProfile adapted = arid.adapt(VirtualProfile.byName("bourg").orElseThrow());
        check(helper, 17, adapted.workers(), "same number of workers");
        check(helper, null, adapted.jobs().get(ResourceLocation.parse("minecolonies:lumberjack")), "no lumberjack");
        check(helper, 5, adapted.jobs().get(ResourceLocation.parse("minecolonies:quarrier")), "2 + 3 quarriers");
        Map<ResourceLocation, Long> edge = VirtualVillageRules.naturalResources(arid,
                List.of(biome(helper, Biomes.PLAINS), biome(helper, Biomes.RIVER)), 144);
        check(helper, 250L, edge.get(ResourceLocation.parse("minecraft:wheat")), "the wheat of the oasis, not of the plain");
        check(helper, 144L, edge.get(ResourceLocation.parse("minecraft:salmon")), "but the fish of the river");
        check(helper, null, VirtualClimate.parse("x|c:is_desert|minecraft:sand=5"), "a part is missing");
        check(helper, null, VirtualClimate.parse("x||minecraft:sand=5|"), "no biome");
        check(helper, null, VirtualClimate.parse("x|c:is_desert|minecraft:sand|"), "no abundance");
        check(helper, null, VirtualClimate.parse("x|c:is_desert|minecraft:sand=-5|"), "negative abundance");
        helper.succeed();
    }

    /** Every profile lives on its own food in every climate; only the desert lacks wood, and the forests live on it. */
    @GameTest(template = EMPTY)
    public static void villagesFeedThemselvesInEveryClimate(GameTestHelper helper) {
        for (ResourceKey<Biome> key : List.of(Biomes.DESERT, Biomes.SNOWY_PLAINS, Biomes.SAVANNA, Biomes.PLAINS,
                Biomes.FOREST, Biomes.DARK_FOREST, Biomes.BIRCH_FOREST, Biomes.TAIGA, Biomes.SNOWY_TAIGA)) {
            Holder<Biome> biome = biome(helper, key);
            VirtualClimate climate = VirtualClimate.of(biome).orElse(null);
            Map<ResourceLocation, Long> resources = VirtualVillageRules.naturalResources(climate,
                    Collections.nCopies(81, biome), 144);
            for (VirtualProfile profile : VirtualProfile.all()) {
                EconomyData data = new EconomyData();
                VillageEconomy village = data.createVirtualVillage(Level.OVERWORLD);
                VirtualVillageService.setUp(data, village, climate == null ? profile : climate.adapt(profile),
                        profile.maxPopulation(), 2, resources);
                String what = profile.name() + " in " + key.location().getPath();
                for (int day = 1; day <= 30; day++) {
                    VirtualVillageService.runDays(village, 1);
                    CraftingRules.craftDay(data, village, VirtualVillageRules.crafterWorks(village));
                    ConsumptionRules.consumeDay(village);
                    check(helper, 100, village.getFoodSupplyPercent(), what + ": food on day " + day);
                }
                NeedsRules.Need logs = NeedsRules.needs(data, village).get(1);
                check(helper, key == Biomes.DESERT, logs.toBuy() > 0, what + ": wood to buy");
                if (biome.is(net.neoforged.neoforge.common.Tags.Biomes.IS_FOREST)
                        || biome.is(net.neoforged.neoforge.common.Tags.Biomes.IS_TAIGA)) {
                    check(helper, Specialty.WOOD, village.getSpecialty(), what + ": a wood village");
                }
                if (key == Biomes.PLAINS || key == Biomes.SAVANNA) {
                    check(helper, Specialty.FARMING, village.getSpecialty(), what + ": a farming village");
                }
                if (key == Biomes.DESERT) {
                    check(helper, Specialty.CONSTRUCTION, village.getSpecialty(), what + ": sells its sand and stone");
                    check(helper, true, amount(village, SAND) > 0 && amount(village, MELON) > 0, what + ": sand and melons");
                }
            }
        }
        helper.succeed();
    }

    /** Specialised villages: as many workers, a surplus of their specialty, and 60 to 75 % of another need covered. */
    @GameTest(template = EMPTY)
    public static void specialisedVillagesNeedTheOthers(GameTestHelper helper) {
        NeedsRules.NeedCategory food = new NeedsRules.NeedCategory("#c:foods", 0);
        NeedsRules.NeedCategory logs = new NeedsRules.NeedCategory("#minecraft:logs", 0);
        NeedsRules.NeedCategory planks = new NeedsRules.NeedCategory("#minecraft:planks", 0);
        NeedsRules.NeedCategory stone = new NeedsRules.NeedCategory("#c:cobblestones", 0);
        NeedsRules.NeedCategory coal = new NeedsRules.NeedCategory("#c:ores/coal", 0);
        for (ResourceKey<Biome> key : List.of(Biomes.FOREST, Biomes.TAIGA, Biomes.PLAINS, Biomes.SAVANNA, Biomes.SNOWY_PLAINS)) {
            Holder<Biome> biome = biome(helper, key);
            VirtualClimate climate = VirtualClimate.of(biome).orElse(null);
            Map<ResourceLocation, Long> resources = VirtualVillageRules.naturalResources(climate,
                    Collections.nCopies(81, biome), 144);
            Specialty specialty = fr.terresliees.economy.SpecialtyRules.chooseSpecialty(resources);
            for (VirtualProfile base : VirtualProfile.all()) {
                for (int population : new int[]{base.minPopulation(), base.maxPopulation()}) {
                    VirtualProfile profile = climate == null ? base : climate.adapt(base);
                    VirtualSpecialization.Result result = VirtualSpecialization.apply(profile, specialty, population, resources);
                    String what = base.name() + " " + population + " in " + key.location().getPath() + " " + result.profile().jobs();
                    check(helper, base.workers(), result.profile().workers(), what + ": same number of workers");
                    java.util.function.ToDoubleFunction<NeedsRules.NeedCategory> share = need -> 100
                            * VirtualSpecialization.dailySupply(need, result.profile().jobs(), result.yields(), resources)
                            / VirtualSpecialization.dailyConsumption(need, population);
                    NeedsRules.NeedCategory lacking = specialty == Specialty.FARMING ? logs : food;
                    double covered = share.applyAsDouble(lacking);
                    check(helper, true, covered >= 60 && covered <= 85, what + ": " + lacking.key() + " covered at " + covered);
                    List<NeedsRules.NeedCategory> sold = specialty == Specialty.WOOD ? List.of(logs, planks)
                            : specialty == Specialty.FARMING ? List.of(food) : List.of(stone, coal);
                    for (NeedsRules.NeedCategory need : sold) {
                        check(helper, true, share.applyAsDouble(need) >= 130, what + ": sells " + need.key() + " "
                                + share.applyAsDouble(need));
                    }
                    if (specialty != Specialty.ORE) {
                        check(helper, 0.0, share.applyAsDouble(stone), what + ": buys its stone");
                    }
                }
            }
        }
        check(helper, null, VirtualSpecialization.Autonomy.parse("WOOD|a:b|#c:foods|a:c"), "no percentage");
        check(helper, null, VirtualSpecialization.JobMove.parse("BOIS|a:b>a:c=50"), "unknown specialty");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void ringsKnowTheirOwn(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy colony = data.createTestVillage(Level.OVERWORLD, "Colonie");
        List<VillageEconomy> near = List.of(at(data, 1000, 0), at(data, -1000, 0), at(data, 0, 1000));
        List<VillageEconomy> far = List.of(at(data, 5000, 0), at(data, 0, 5000), at(data, -5000, 0), at(data, 0, -5000));
        StartingVillages.link(colony, near, far, village -> 100);
        for (VillageEconomy village : near) {
            check(helper, true, colony.knows(village.getId()), "the colony knows the near villages");
            check(helper, 3, village.getRelations().size(), "near villages know the colony and each other");
        }
        check(helper, 3, colony.getRelations().size(), "the colony knows no far village");
        for (VillageEconomy village : far) {
            check(helper, true, village.getRelations().size() >= 2, "far villages know each other");
        }
        // A far village that lacks food also knows the nearest far one that sells some, even if it is not its neighbour.
        EconomyData other = new EconomyData();
        ResourceLocation wheat = ResourceLocation.parse("minecraft:wheat");
        List<VillageEconomy> line = List.of(at(other, 4000, 0), at(other, 5000, 0), at(other, 6000, 0), at(other, 60_000, 0));
        line.forEach(village -> village.setPopulation(20));
        line.get(3).setNaturalResources(Map.of(wheat, 100L));
        line.get(3).setVirtualProfile("grenier", Map.of(ResourceLocation.parse("minecolonies:farmer"), 8,
                ResourceLocation.parse("minecolonies:cook"), 4));
        VillageEconomy player = other.createTestVillage(Level.OVERWORLD, "Colonie");
        StartingVillages.link(player, List.of(), line, village -> 100);
        check(helper, true, line.get(0).knows(line.get(3).getId()), "knows the seller of food");
        check(helper, 0, player.getRelations().size(), "the fog of war stays");
        // 2 farmers feed 20 inhabitants all year without seasons (32 a day), not with half the harvest: it needs a seller.
        for (int percent : new int[]{100, 50}) {
            EconomyData seasons = new EconomyData();
            List<VillageEconomy> row = List.of(at(seasons, 4000, 0), at(seasons, 5000, 0), at(seasons, 6000, 0), at(seasons, 60_000, 0));
            for (VillageEconomy village : row) {
                village.setPopulation(20);
                village.setNaturalResources(Map.of(wheat, 50L, ResourceLocation.parse("minecraft:carrot"), 100L));
                village.setVirtualProfile("essai", Map.of(ResourceLocation.parse("minecolonies:farmer"), village == row.get(3) ? 12 : 2));
            }
            StartingVillages.link(null, List.of(), row, village -> percent);
            check(helper, percent == 50, row.get(0).knows(row.get(3).getId()), "seller known with harvests at " + percent + " %");
        }
        // Villages that grow all their food but no meat know the far herders.
        EconomyData families = new EconomyData();
        List<VillageEconomy> herding = List.of(at(families, 4000, 0), at(families, 5000, 0), at(families, 6000, 0), at(families, 60_000, 0));
        for (VillageEconomy village : herding) {
            village.setPopulation(20);
            village.setNaturalResources(Map.of(wheat, 100L, ResourceLocation.parse("minecraft:carrot"), 100L));
            Map<ResourceLocation, Integer> jobs = new java.util.LinkedHashMap<>(Map.of(ResourceLocation.parse("minecolonies:farmer"), 5));
            if (village == herding.get(3)) {
                jobs.put(ResourceLocation.parse("minecolonies:cowboy"), 1);
            }
            village.setVirtualProfile("essai", jobs);
        }
        StartingVillages.link(null, List.of(), herding, village -> 100);
        check(helper, true, herding.get(0).knows(herding.get(3).getId()), "knows the herder");
        check(helper, true, StartingVillages.ownedByPlayer("Alex"), "a player's colony");
        check(helper, false, StartingVillages.ownedByPlayer("[abandoned]"), "an abandoned colony");
        helper.succeed();
    }

    private static VillageEconomy at(EconomyData data, int x, int z) {
        VillageEconomy village = data.createVirtualVillage(Level.OVERWORLD);
        village.setCenter(new BlockPos(x, 64, z));
        return village;
    }

    private static long horizontal(BlockPos a, BlockPos b) {
        long dx = a.getX() - b.getX();
        long dz = a.getZ() - b.getZ();
        return dx * dx + dz * dz;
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
