package fr.terresliees.virtual;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.core.MineColonies;

import fr.terresliees.Config;
import fr.terresliees.TerresLiees;
import fr.terresliees.diplomacy.RelationRules;
import fr.terresliees.economy.EconomyData;
import fr.terresliees.economy.VillageEconomy;
import fr.terresliees.economy.VillageId;
import fr.terresliees.economy.VillageService;
import fr.terresliees.governor.NeedsRules;
import fr.terresliees.population.FoodVariety;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Generates the starting villages once per world (phase 4, step 0a-2), around the first overworld colony owned by a
 * player: founded, or an abandoned one taken over (MineColonies has no event for that, hence the check every few
 * seconds until it is done). The search runs on its own thread, because one ground height can take tens of
 * milliseconds with Tectonic; the generator can be used from any thread, as Minecraft does for its chunks. Nothing of
 * the economy is touched there: the villages are all created at once on the server thread afterwards. A server stopped
 * during the search simply starts it again.
 */
@EventBusSubscriber(modid = TerresLiees.MODID)
public final class StartingVillages {
    private static final int CHECK_INTERVAL_TICKS = 100;
    /** Name MineColonies gives to the owner of an abandoned colony (Permissions.setOwnerAbandoned). */
    private static final String ABANDONED_OWNER = "[abandoned]";

    /** The search under way, or null. Only used on the server thread. */
    private static Search current;
    /** A search that crashed is not started again before the next server start. */
    private static boolean failed;

    /**
     * @param colony the first colony, or null for a search around a position (debug command)
     * @param result done when the search is over; cancelling it stops the search
     */
    private record Search(ServerLevel level, BlockPos center, VillageId colony, SiteSearch sites, long startedAt,
                          CompletableFuture<Void> result) {
    }

    private StartingVillages() {
    }

    @SubscribeEvent
    static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (current != null) {
            if (current.result().isDone()) {
                Search search = current;
                current = null;
                finish(server, search);
            }
            return;
        }
        if (failed || server.getTickCount() % CHECK_INTERVAL_TICKS != 0 || !anyRing()
                || EconomyData.get(server).areStartingVillagesGenerated()) {
            return;
        }
        IColony colony = firstPlayerColony(server);
        if (colony != null) {
            start(server.overworld(), colony.getCenter(), VillageService.idOf(colony));
        }
    }

    @SubscribeEvent
    static void onServerStopped(ServerStoppedEvent event) {
        if (current != null) {
            current.result().cancel(false);
        }
        current = null;
        failed = false;
    }

    public static boolean searching() {
        return current != null;
    }

    public static boolean anyRing() {
        return Config.NEAR_RING_ENABLED.getAsBoolean() || Config.FAR_RING_ENABLED.getAsBoolean();
    }

    /** The oldest overworld colony that belongs to a player, or null. */
    public static IColony firstPlayerColony(MinecraftServer server) {
        return IColonyManager.getInstance().getAllColonies().stream()
                .filter(colony -> Level.OVERWORLD.equals(colony.getDimension()) && colony.getCenter() != null)
                .filter(colony -> ownedByPlayer(colony.getPermissions().getOwnerName()))
                .min(Comparator.comparingInt(IColony::getID))
                .orElse(null);
    }

    static boolean ownedByPlayer(String ownerName) {
        return ownerName != null && !ownerName.isBlank() && !ABANDONED_OWNER.equals(ownerName);
    }

    /** Starts the search around a position; {@code colony} (may be null) will know the near villages. */
    public static void start(ServerLevel level, BlockPos center, VillageId colony) {
        RandomSource random = RandomSource.create(level.getSeed() ^ center.asLong());
        int spacing = spacing();
        List<SiteSearch.Slot> slots = slots(spacing, random);
        SiteSearch sites = new SiteSearch(terrain(level), center, occupied(level), spacing, slots, random);
        CompletableFuture<Void> result = new CompletableFuture<>();
        current = new Search(level, center, colony, sites, System.currentTimeMillis(), result);
        TerresLiees.LOGGER.info("Starting villages: looking for {} site(s) around {}", slots.size(), center.toShortString());
        Thread thread = new Thread(() -> {
            try {
                while (!sites.finished() && !result.isCancelled()) {
                    sites.step();
                }
                result.complete(null);
            } catch (Throwable e) {
                result.completeExceptionally(e);
            }
        }, "Terres Liees site search");
        thread.setDaemon(true); // never keeps the server from stopping
        thread.setPriority(Thread.MIN_PRIORITY);
        thread.start();
    }

    public static int spacing() {
        return SiteRules.minSpacing(MineColonies.getConfig().getServer().maxColonySize.get());
    }

    /** The villages of both rings, from the config; the near ring first. */
    static List<SiteSearch.Slot> slots(int spacing, RandomSource random) {
        List<SiteSearch.Slot> slots = new ArrayList<>();
        if (Config.NEAR_RING_ENABLED.getAsBoolean()) {
            int min = Math.max(Config.NEAR_RING_MIN_DISTANCE.getAsInt(), spacing);
            int max = Math.max(Config.NEAR_RING_MAX_DISTANCE.getAsInt(), min);
            for (String name : Config.NEAR_RING_VILLAGES.get()) {
                addSlot(slots, name, true, min, max);
            }
        }
        if (Config.FAR_RING_ENABLED.getAsBoolean()) {
            int min = Math.max(Config.FAR_RING_MIN_DISTANCE.getAsInt(),
                    Config.KNOWN_NEIGHBORS_RADIUS.getAsInt() + Config.FAR_RING_NEIGHBOR_MARGIN.getAsInt());
            int max = Math.max(Config.FAR_RING_MAX_DISTANCE.getAsInt(), min);
            int villages = draw(Config.FAR_RING_MIN_VILLAGES.getAsInt(), Config.FAR_RING_MAX_VILLAGES.getAsInt(), random);
            int towns = Math.min(villages,
                    draw(Config.FAR_RING_MIN_TOWNS.getAsInt(), Config.FAR_RING_MAX_TOWNS.getAsInt(), random));
            for (int i = 0; i < villages; i++) {
                addSlot(slots, i < towns ? Config.FAR_RING_TOWN_PROFILE.get() : Config.FAR_RING_VILLAGE_PROFILE.get(),
                        false, min, max);
            }
        }
        return slots;
    }

    private static int draw(int min, int max, RandomSource random) {
        return max <= min ? min : min + random.nextInt(max - min + 1);
    }

    private static void addSlot(List<SiteSearch.Slot> slots, String profileName, boolean near, int min, int max) {
        VirtualProfile.byName(profileName).ifPresentOrElse(
                profile -> slots.add(new SiteSearch.Slot(profile, near, min, max)),
                () -> TerresLiees.LOGGER.warn("Unknown virtual village profile {} in a ring, ignored", profileName));
    }

    /** Centers of every colony (abandoned ones included) and virtual village of the dimension. */
    public static List<BlockPos> occupied(ServerLevel level) {
        List<BlockPos> occupied = new ArrayList<>();
        for (IColony colony : IColonyManager.getInstance().getAllColonies()) {
            if (level.dimension().equals(colony.getDimension()) && colony.getCenter() != null) {
                occupied.add(colony.getCenter());
            }
        }
        for (VillageEconomy village : EconomyData.get(level.getServer()).getAll()) {
            if (village.getId().isVirtual() && village.getCenter() != null
                    && level.dimension().equals(village.getId().dimension())) {
                occupied.add(village.getCenter());
            }
        }
        return occupied;
    }

    /** The land computed by the world generator (works with Tectonic), without loading or generating chunks. */
    public static SiteRules.Terrain terrain(ServerLevel level) {
        ChunkGenerator generator = level.getChunkSource().getGenerator();
        RandomState randomState = level.getChunkSource().randomState();
        return new SiteRules.Terrain() {
            @Override
            public int groundHeight(int x, int z) {
                return generator.getBaseHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, level, randomState);
            }

            @Override
            public Holder<Biome> biome(int x, int y, int z) {
                return VirtualVillageService.biomeAt(level, x, y, z);
            }

            @Override
            public int seaLevel() {
                return generator.getSeaLevel();
            }

            @Override
            public boolean inWorld(int x, int z) {
                return level.getWorldBorder().isWithinBounds(x, z);
            }
        };
    }

    /** On the server thread, once the search is over: creates the villages. */
    private static void finish(MinecraftServer server, Search search) {
        if (search.result().isCompletedExceptionally()) {
            failed = true;
            TerresLiees.LOGGER.error("Starting villages: the search failed, it will be tried again at the next start",
                    search.result().exceptionNow());
            return;
        }
        // A colony founded during the search may now be too close to a site: search again.
        List<BlockPos> occupied = occupied(search.level());
        int spacing = spacing();
        if (search.sites().sites().stream().anyMatch(site ->
                !SiteRules.farEnough(site.check().x(), site.check().z(), occupied, spacing))) {
            start(search.level(), search.center(), search.colony());
            return;
        }
        EconomyData data = EconomyData.get(server);
        List<VillageEconomy> near = new ArrayList<>();
        List<VillageEconomy> far = new ArrayList<>();
        long start = System.nanoTime();
        for (SiteSearch.Site site : search.sites().sites()) {
            VillageEconomy village = VirtualVillageService.create(search.level(), site.slot().profile(),
                    site.center(), null, search.level().getRandom());
            (site.slot().near() ? near : far).add(village);
        }
        link(search.colony() == null ? null : data.get(search.colony()).orElse(null), near, far,
                village -> fr.terresliees.season.SeasonService.yearlyFarmingPercent(server, village));
        data.markStartingVillagesGenerated();
        int placed = near.size() + far.size();
        int missing = search.sites().wanted() - placed;
        TerresLiees.LOGGER.info("Starting villages: {} near, {} far, {} without a site; search {} ms, creation {} ms; "
                        + "positions tried: {}", near.size(), far.size(), missing,
                System.currentTimeMillis() - search.startedAt(),
                (System.nanoTime() - start) / 1_000_000, search.sites().verdicts());
        if (missing > 0) {
            TerresLiees.LOGGER.warn("Starting villages: no suitable land for {} village(s) (config virtualVillages.sites)",
                    missing);
        }
    }

    /**
     * Who knows whom from the start: the near villages know the colony and each other; each far village knows its
     * nearest far villages (farRing.links) and a supplier of what it lacks, whatever the distance.
     *
     * @param farmingPercent a village's harvest on average over the year (100 without seasons)
     */
    static void link(VillageEconomy colony, List<VillageEconomy> near, List<VillageEconomy> far,
                     java.util.function.ToIntFunction<VillageEconomy> farmingPercent) {
        for (int i = 0; i < near.size(); i++) {
            if (colony != null) {
                RelationRules.meet(colony, near.get(i));
            }
            for (int j = i + 1; j < near.size(); j++) {
                RelationRules.meet(near.get(i), near.get(j));
            }
        }
        for (VillageEconomy village : far) {
            far.stream().filter(other -> other != village)
                    .sorted(Comparator.comparingDouble(other -> other.getCenter().distSqr(village.getCenter())))
                    .limit(Config.FAR_RING_LINKS.getAsInt())
                    .forEach(other -> RelationRules.meet(village, other));
        }
        // Then the nearest far supplier of each need it does not cover, if it knows none. Only far villages are
        // concerned: the first colony learns of nobody here.
        List<NeedsRules.NeedCategory> needs = far.isEmpty() ? List.of() : NeedsRules.categories(far.get(0));
        for (VillageEconomy village : far) {
            for (NeedsRules.NeedCategory need : needs) {
                if (VirtualSpecialization.dailySupply(need, village.getVirtualJobs(), village.getVirtualYields(),
                        village.getNaturalResources(), farmingPercent.applyAsInt(village)) >= Math.max(1, VirtualSpecialization.dailyConsumption(need, village.getPopulation()))
                        || far.stream().anyMatch(other -> village.knows(other.getId())
                        && VirtualSpecialization.supplies(other, need, farmingPercent.applyAsInt(other)))) {
                    continue;
                }
                far.stream().filter(other -> other != village
                                && VirtualSpecialization.supplies(other, need, farmingPercent.applyAsInt(other)))
                        .min(Comparator.comparingDouble(other -> other.getCenter().distSqr(village.getCenter())))
                        .ifPresent(other -> RelationRules.meet(village, other));
            }
            // Same for the food families it does not make (population.FoodVariety).
            for (FoodVariety.Family family : FoodVariety.families()) {
                if (FoodVariety.dailyShare(village) <= 0 || !lacks(village, family, farmingPercent)
                        || far.stream().anyMatch(other -> village.knows(other.getId()) && sells(other, family, farmingPercent))) {
                    continue;
                }
                far.stream().filter(other -> other != village && sells(other, family, farmingPercent))
                        .min(Comparator.comparingDouble(other -> other.getCenter().distSqr(village.getCenter())))
                        .ifPresent(other -> RelationRules.meet(village, other));
            }
        }
    }

    private static boolean lacks(VillageEconomy village, FoodVariety.Family family,
                                 java.util.function.ToIntFunction<VillageEconomy> farmingPercent) {
        return FoodVariety.dailySupply(village, family, farmingPercent.applyAsInt(village)) < FoodVariety.dailyShare(village);
    }

    /** Makes clearly more of the family than its own share (virtualVillages.specialization.supplierPercent). */
    private static boolean sells(VillageEconomy village, FoodVariety.Family family,
                                 java.util.function.ToIntFunction<VillageEconomy> farmingPercent) {
        double share = FoodVariety.dailyShare(village);
        return share > 0 && FoodVariety.dailySupply(village, family, farmingPercent.applyAsInt(village)) 
                >= share * Config.VIRTUAL_SUPPLIER_PERCENT.getAsInt() / 100;
    }
}
