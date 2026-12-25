package fr.terresliees.virtual;

import java.util.ArrayList;
import java.util.List;

import fr.terresliees.Config;
import fr.terresliees.TerresLiees;
import fr.terresliees.building.TradingPostRules;
import fr.terresliees.diplomacy.RelationRules;
import fr.terresliees.economy.EconomyData;
import fr.terresliees.economy.EconomyDay;
import fr.terresliees.economy.SalaryRules;
import fr.terresliees.economy.SpecialtyRules;
import fr.terresliees.economy.VillageEconomy;
import fr.terresliees.economy.VillageId;
import fr.terresliees.economy.WorkerOutput;
import fr.terresliees.journal.JournalEntry;
import fr.terresliees.population.GrowthRules;
import fr.terresliees.population.WellbeingRules;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;

/**
 * Creates virtual starting villages (phase 4, step 0a) and runs their economy days. The site is read from the world
 * generator (ground height and biomes), never from chunks, so nothing is loaded or generated.
 */
public final class VirtualVillageService {

    private VirtualVillageService() {
    }

    /** Ground height at a position, computed by the terrain generator (works with Tectonic), without loading chunks. */
    public static int surfaceY(ServerLevel level, int x, int z) {
        ChunkGenerator generator = level.getChunkSource().getGenerator();
        RandomState randomState = level.getChunkSource().randomState();
        return generator.getBaseHeight(x, z, Heightmap.Types.WORLD_SURFACE_WG, level, randomState);
    }

    /** Biome at a position, from the biome source, without loading chunks. */
    public static Holder<Biome> biomeAt(ServerLevel level, int x, int y, int z) {
        RandomState randomState = level.getChunkSource().randomState();
        return level.getChunkSource().getGenerator().getBiomeSource().getNoiseBiome(
                QuartPos.fromBlock(x), QuartPos.fromBlock(y), QuartPos.fromBlock(z), randomState.sampler());
    }

    /**
     * Creates a virtual village of the profile centred on (x, z): population and trading post drawn from the profile,
     * natural resources from the config and the site's biomes, productions, starting stocks and treasury, then it meets
     * its nearest neighbours.
     */
    public static VillageEconomy create(ServerLevel level, VirtualProfile profile, int x, int z, String name,
                                        RandomSource random) {
        return create(level, profile, new BlockPos(x, surfaceY(level, x, z), z), name, random);
    }

    /** Same, at a site whose ground height is already known (measuring it is slow with Tectonic). */
    public static VillageEconomy create(ServerLevel level, VirtualProfile profile, BlockPos center, String name,
                                        RandomSource random) {
        int x = center.getX();
        int y = center.getY();
        int z = center.getZ();
        EconomyData data = EconomyData.get(level.getServer());
        VillageEconomy village = data.createVirtualVillage(level.dimension());
        if (name != null && !name.isBlank()) {
            village.setName(name);
        }
        village.setCenter(center);
        int radius = Config.VIRTUAL_BIOME_SAMPLE_RADIUS.getAsInt();
        int step = Config.VIRTUAL_BIOME_SAMPLE_STEP.getAsInt();
        List<Holder<Biome>> samples = new ArrayList<>();
        for (int dx = -radius; dx <= radius; dx += step) {
            for (int dz = -radius; dz <= radius; dz += step) {
                samples.add(biomeAt(level, x + dx, y, z + dz));
            }
        }
        // The climate of the site (arid, cold...) decides the resources and adapts the jobs (step 0a-2).
        Holder<Biome> biome = biomeAt(level, x, y, z);
        VirtualClimate climate = VirtualClimate.of(biome).orElse(null);
        village.setSite(biome.unwrapKey().map(key -> key.location().toString()).orElse(""),
                climate == null ? "" : climate.name());
        setUp(data, village, climate == null ? profile : climate.adapt(profile), profile.drawPopulation(random),
                profile.drawTradingPostLevel(random),
                VirtualVillageRules.naturalResources(climate, samples, (long) step * step));
        TerresLiees.LOGGER.info("Virtual village {} ({}) created at {} {} {} in {}: {} inhabitants, specialty {}",
                village.getName(), profile.name(), x, y, z, village.getSiteBiome(), village.getPopulation(),
                village.getSpecialty());
        return village;
    }

    /**
     * Sets a virtual village up from its profile (no world access, so GameTests use it): workers, population, level
     * and rank, trading post, treasury, natural resources, productions and starting stocks; then it meets its
     * neighbours.
     */
    public static void setUp(EconomyData data, VillageEconomy village, VirtualProfile profile, int population,
                             int tradingPostLevel, java.util.Map<net.minecraft.resources.ResourceLocation, Long> resources) {
        village.setVirtualProfile(profile.name(), profile.jobs());
        village.setPopulation(Math.max(population, profile.workers()));
        village.setAutonomous(true);
        village.raiseLevelTo(SpecialtyRules.levelFor(village.getPopulation()));
        village.raiseRankTo(GrowthRules.populationRank(village.getPopulation()));
        village.setTradingPost(tradingPostLevel, TradingPostRules.merchantCapacity(tradingPostLevel));
        long treasury = village.getTreasury();
        if (profile.treasury() > treasury) {
            village.deposit(profile.treasury() - treasury);
        } else {
            village.withdraw(treasury - profile.treasury());
        }
        village.setNaturalResources(resources);
        village.setSpecialty(SpecialtyRules.chooseSpecialty(resources));
        List<WorkerOutput> workers = VirtualVillageRules.workerOutputs(village);
        village.setProducers(workers.size());
        village.setProductions(VirtualVillageRules.productions(village, workers));
        VirtualVillageRules.fillStartingStocks(village, Config.VIRTUAL_STARTING_STOCK_DAYS.getAsInt());
        discoverNeighbors(data, village);
        village.note(JournalEntry.Kind.RANK, "Fondation de " + village.getName() + " (" + village.getPopulation()
                + " habitants).");
    }

    /**
     * The virtual village meets its nearest villages of the same dimension (colonies and virtual villages with a
     * known center; not test villages), within relations.knownNeighborsRadius.
     */
    public static void discoverNeighbors(EconomyData data, VillageEconomy village) {
        BlockPos center = village.getCenter();
        if (center == null) {
            return;
        }
        List<RelationRules.Candidate> candidates = new ArrayList<>();
        for (VillageEconomy other : data.getAll()) {
            VillageId id = other.getId();
            if (other == village || id.isTest() || other.getCenter() == null
                    || !id.dimension().equals(village.getId().dimension())) {
                continue;
            }
            candidates.add(new RelationRules.Candidate(id, (long) center.distSqr(other.getCenter())));
        }
        for (VillageId neighbor : RelationRules.nearestNeighbors(candidates)) {
            data.get(neighbor).ifPresent(other -> RelationRules.meet(village, other));
        }
        village.markNeighborsDiscovered();
    }

    /**
     * Runs the economy days of a virtual village (production, pay day...: see EconomyDay, which also updates its
     * productions table), then its well-being.
     */
    public static List<EconomyDay.Result> runDays(VillageEconomy village, int days) {
        List<WorkerOutput> workers = VirtualVillageRules.workerOutputs(village);
        village.setProducers(workers.size());
        List<SalaryRules.CitizenPay> citizens = VirtualVillageRules.citizens(village, workers);
        List<EconomyDay.Result> results = EconomyDay.run(village, workers, citizens, days);
        village.setWellbeing(WellbeingRules.compute(VirtualVillageRules.wellbeingInput(village)));
        return results;
    }
}
