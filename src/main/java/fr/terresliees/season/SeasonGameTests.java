package fr.terresliees.season;

import java.util.List;
import java.util.Map;
import java.util.Objects;

import fr.terresliees.TerresLiees;
import fr.terresliees.economy.EconomyData;
import fr.terresliees.economy.Production;
import fr.terresliees.economy.Specialty;
import fr.terresliees.economy.VillageEconomy;
import fr.terresliees.economy.VillageId;
import fr.terresliees.economy.WorkerOutput;
import fr.terresliees.governor.NeedsRules;
import fr.terresliees.virtual.VirtualProfile;
import fr.terresliees.virtual.VirtualSpecialization;
import fr.terresliees.virtual.VirtualVillageRules;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * GameTests of the seasons, with hand-made seasons: they do not need Serene Seasons. Default config: temperate
 * 100/120/75/30 %, cold 90/110/60/10 %, warm 100 % all year, 24 days of winter reserve.
 */
@GameTestHolder(TerresLiees.MODID)
@PrefixGameTestTemplate(false)
public final class SeasonGameTests {
    private static final String EMPTY = "empty";
    private static final ResourceLocation CARROT = ResourceLocation.parse("minecraft:carrot");
    private static final ResourceLocation LOG = ResourceLocation.parse("minecraft:oak_log");
    private static final ResourceLocation FARMER = ResourceLocation.parse("minecolonies:farmer");
    private static final ResourceLocation LUMBERJACK = ResourceLocation.parse("minecolonies:lumberjack");

    private SeasonGameTests() {
    }

    private static SeasonState day(YearSeason season, int day) {
        return new SeasonState(season, day, 24);
    }

    private static SeasonClimate climate(GameTestHelper helper, ResourceKey<Biome> biome) {
        return SeasonRules.climate(helper.getLevel().registryAccess().registryOrThrow(Registries.BIOME).getHolderOrThrow(biome));
    }

    /** 20 inhabitants, 2 farmers of carrots (32 a day) and a lumberjack. */
    private static VillageEconomy village(EconomyData data) {
        VillageEconomy village = data.createVirtualVillage(Level.OVERWORLD);
        village.setPopulation(20);
        village.setNaturalResources(Map.of(CARROT, 100L, LOG, 100L));
        village.setVirtualProfile("essai", Map.of(FARMER, 2, LUMBERJACK, 1));
        return village;
    }

    @GameTest(template = EMPTY)
    public static void biomesFeelTheSeasons(GameTestHelper helper) {
        check(helper, SeasonClimate.TEMPERATE, climate(helper, Biomes.PLAINS), "plains");
        check(helper, SeasonClimate.TEMPERATE, climate(helper, Biomes.TAIGA), "taiga");
        check(helper, SeasonClimate.COLD, climate(helper, Biomes.SNOWY_PLAINS), "snow");
        check(helper, SeasonClimate.COLD, climate(helper, Biomes.SNOWY_TAIGA), "snowy taiga");
        for (ResourceKey<Biome> biome : List.of(Biomes.DESERT, Biomes.BADLANDS, Biomes.SAVANNA)) {
            check(helper, SeasonClimate.WARM, climate(helper, biome), "warm: " + biome.location());
        }
        int[][] expected = {{100, 120, 75, 30}, {90, 110, 60, 10}, {100, 100, 100, 100}};
        for (SeasonClimate climate : SeasonClimate.values()) {
            for (YearSeason season : YearSeason.values()) {
                check(helper, expected[climate.ordinal()][season.ordinal()],
                        SeasonRules.farmingPercent(day(season, 0), climate), climate + " " + season);
            }
            check(helper, 100, SeasonRules.farmingPercent(null, climate), "no season mod: nothing changes");
        }
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void onlyFarmersFeelTheSeason(GameTestHelper helper) {
        VillageEconomy village = village(new EconomyData());
        check(helper, 32L, amount(village, CARROT), "2 farmers x 16");
        SeasonRules.apply(day(YearSeason.WINTER, 5), SeasonClimate.TEMPERATE, village);
        check(helper, 8L, amount(village, CARROT), "winter: 16 x 30 % = 4 each");
        check(helper, 16L, amount(village, LOG), "the lumberjack works as usual");
        for (WorkerOutput worker : VirtualVillageRules.workerOutputs(village)) {
            check(helper, worker.specialty() == Specialty.FARMING ? 0.3 : 1.0, worker.seasonFactor(), "season factor");
        }
        SeasonRules.apply(day(YearSeason.SUMMER, 5), SeasonClimate.TEMPERATE, village);
        check(helper, 38L, amount(village, CARROT), "summer: 16 x 120 % = 19 each");
        SeasonRules.apply(null, SeasonClimate.TEMPERATE, village);
        check(helper, 32L, amount(village, CARROT), "no season: as before");
        check(helper, 0L, village.getWinterReserve(), "no season: no reserve");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void theWinterReserveGrowsThenIsEaten(GameTestHelper helper) {
        check(helper, 0.0, SeasonRules.reserveShare(day(YearSeason.SPRING, 23)), "nothing in spring");
        check(helper, 0.5, SeasonRules.reserveShare(day(YearSeason.SUMMER, 23)), "half at the end of summer");
        check(helper, 1.0, SeasonRules.reserveShare(day(YearSeason.AUTUMN, 23)), "full at the end of autumn");
        check(helper, 0.5, SeasonRules.reserveShare(day(YearSeason.WINTER, 11)), "half at mid-winter");
        check(helper, 0.0, SeasonRules.reserveShare(day(YearSeason.WINTER, 23)), "nothing left on the last day");

        EconomyData data = new EconomyData();
        VillageEconomy village = village(data);
        SeasonState eve = day(YearSeason.AUTUMN, 23);
        // 20 eaten a day, 8 still grown in winter: 12 x 24 days.
        SeasonRules.apply(eve, SeasonClimate.TEMPERATE, village);
        check(helper, 288L, village.getWinterReserve(), "what winter production will not cover");
        NeedsRules.NeedCategory food = NeedsRules.categories().get(0);
        check(helper, 60L + 288L, NeedsRules.target(village, food), "added to the food target");
        check(helper, 40L, NeedsRules.target(village, NeedsRules.categories().get(1)), "not to the others");
        village.addStock(CARROT, 348);
        check(helper, 0L, NeedsRules.surplus(data, village, CARROT), "the reserve is not for sale");
        SeasonRules.apply(day(YearSeason.SPRING, 0), SeasonClimate.TEMPERATE, village);
        check(helper, true, NeedsRules.surplus(data, village, CARROT) > 0, "for sale again in spring");
        SeasonRules.apply(eve, SeasonClimate.WARM, village);
        check(helper, 0L, village.getWinterReserve(), "no winter in warm climates");
        VillageEconomy colony = data.getOrCreate(new VillageId(Level.OVERWORLD, 1));
        colony.setPopulation(20);
        SeasonRules.apply(eve, SeasonClimate.TEMPERATE, colony);
        check(helper, 0L, colony.getWinterReserve(), "a player's colony decides for itself");
        check(helper, 75, colony.getFarmingPercent(), "but its simulated farming follows the season");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void farmsArePlannedOverTheYear(GameTestHelper helper) {
        check(helper, 81, SeasonRules.yearlyFarmingPercent(SeasonClimate.TEMPERATE), "temperate year");
        check(helper, 67, SeasonRules.yearlyFarmingPercent(SeasonClimate.COLD), "cold year");
        check(helper, 100, SeasonRules.yearlyFarmingPercent(SeasonClimate.WARM), "warm year");
        check(helper, 70, SeasonRules.plannedFarmingPercent(SeasonClimate.TEMPERATE), "15 % of margin");
        // 20 inhabitants eat 20 a day; a wood village covers 75 % of it: 15.
        VirtualProfile profile = new VirtualProfile("essai", 20, 20, 1, 1, 1000, Map.of(FARMER, 5, LUMBERJACK, 1));
        Map<ResourceLocation, Long> land = Map.of(CARROT, 100L, LOG, 100L);
        NeedsRules.NeedCategory food = NeedsRules.categories().get(0);
        for (int percent : new int[]{100, 81, 67}) {
            VirtualSpecialization.Result result = VirtualSpecialization.apply(profile, Specialty.WOOD, 20, land, percent);
            double supply = VirtualSpecialization.dailySupply(food, result.profile().jobs(), result.yields(), land, percent);
            check(helper, true, supply >= 15 && supply <= 17, percent + " %: " + supply + " a day with " + result);
            check(helper, 6, result.profile().workers(), "same number of workers");
        }
        helper.succeed();
    }

    private static long amount(VillageEconomy village, ResourceLocation resource) {
        return VirtualVillageRules.productions(village, VirtualVillageRules.workerOutputs(village)).stream()
                .filter(production -> production.resource().equals(resource)).mapToLong(Production::amountPerDay).sum();
    }

    private static void check(GameTestHelper helper, Object expected, Object actual, String what) {
        if (!Objects.equals(expected, actual)) {
            helper.fail(what + ": expected " + expected + ", got " + actual);
        }
    }
}
