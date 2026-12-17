package fr.terresliees.construction;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.util.WorldUtil;
import fr.terresliees.Config;
import fr.terresliees.TerresLiees;
import fr.terresliees.economy.EconomyData;
import fr.terresliees.economy.VillageEconomy;
import fr.terresliees.economy.VillageService;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.List;

/**
 * Runs {@link SiteService#check} for every autonomous village whose colony is loaded (its center's chunk), once every
 * {@code construction.checkIntervalTicks} (phase 3, step 9c-2). A far-away colony waits: its sites go on when it is
 * loaded again (building without loaded chunks is for phase 4). One village's error never stops the others.
 */
@EventBusSubscriber(modid = TerresLiees.MODID)
public final class ConstructionTicker {

    private ConstructionTicker() {
    }

    @SubscribeEvent
    static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (server.getTickCount() % Config.CONSTRUCTION_CHECK_INTERVAL_TICKS.getAsInt() != 0) {
            return;
        }
        EconomyData data = EconomyData.get(server);
        for (IColony colony : IColonyManager.getInstance().getAllColonies()) {
            VillageEconomy economy = data.get(VillageService.idOf(colony)).orElse(null);
            ServerLevel level = server.getLevel(colony.getDimension());
            if (economy == null || !economy.isAutonomous() || level == null || colony.getCenter() == null
                    || !WorldUtil.isBlockLoaded(level, colony.getCenter())) {
                continue;
            }
            try {
                List<String> events = SiteService.check(level, colony, economy, data);
                for (String line : events) {
                    if (line.startsWith(SiteService.WAITING)) {
                        TerresLiees.LOGGER.debug("Village {} (site): {}", economy.getName(), line);
                    } else {
                        TerresLiees.LOGGER.info("Village {} (site): {}", economy.getName(), line);
                    }
                }
            } catch (RuntimeException e) {
                TerresLiees.LOGGER.error("Building site check failed for village {}", economy.getName(), e);
            }
        }
    }
}
