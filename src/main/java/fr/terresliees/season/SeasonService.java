package fr.terresliees.season;

import fr.terresliees.Config;
import fr.terresliees.TerresLiees;
import fr.terresliees.economy.VillageEconomy;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

/**
 * Reads the overworld's season from Serene Seasons if it is installed, and applies it to the villages once a day.
 * Without the mod there is no season and nothing changes.
 */
@EventBusSubscriber(modid = TerresLiees.MODID)
public final class SeasonService {
    private static final String SERENE_SEASONS = "sereneseasons";

    /** Season forced by the debug command, or null; forgotten when the server stops. */
    private static SeasonState forced;
    /** True once reading the season failed (incompatible version): not tried again. */
    private static boolean broken;

    private SeasonService() {
    }

    @SubscribeEvent
    static void onServerStopped(ServerStoppedEvent event) {
        forced = null;
        broken = false;
    }

    public static void force(SeasonState state) {
        forced = state;
    }

    public static boolean isForced() {
        return forced != null;
    }

    public static boolean isModLoaded() {
        return ModList.get().isLoaded(SERENE_SEASONS);
    }

    /** Today's season in the overworld, or null if there are no seasons. */
    public static SeasonState current(MinecraftServer server) {
        if (!Config.SEASONS_ENABLED.getAsBoolean()) {
            return null;
        }
        if (forced != null) {
            return forced;
        }
        if (broken || !isModLoaded()) {
            return null;
        }
        try {
            return SereneSeasonsCompat.read(server.overworld());
        } catch (LinkageError | RuntimeException e) {
            broken = true;
            TerresLiees.LOGGER.error("Serene Seasons could not be read: villages go on without seasons", e);
            return null;
        }
    }

    /** Climate of the village's center (temperate if its biome is unknown). */
    public static SeasonClimate climate(MinecraftServer server, VillageEconomy village) {
        ResourceLocation id = ResourceLocation.tryParse(village.getSiteBiome());
        if (id == null || village.getSiteBiome().isEmpty()) {
            return SeasonClimate.TEMPERATE;
        }
        return server.registryAccess().registryOrThrow(Registries.BIOME)
                .getHolder(ResourceKey.create(Registries.BIOME, id)).map(SeasonRules::climate)
                .orElse(SeasonClimate.TEMPERATE);
    }

    /** The village's harvest on average over the year; 100 in a world without seasons. */
    public static int yearlyFarmingPercent(MinecraftServer server, VillageEconomy village) {
        return Level.OVERWORLD.equals(village.getId().dimension()) && current(server) != null
                ? SeasonRules.yearlyFarmingPercent(climate(server, village)) : 100;
    }

    /** Applies today's season to a village, before its economy day. Seasons only concern the overworld. */
    public static void update(MinecraftServer server, VillageEconomy village) {
        SeasonState state = Level.OVERWORLD.equals(village.getId().dimension()) ? current(server) : null;
        SeasonRules.apply(state, climate(server, village), village);
    }
}
