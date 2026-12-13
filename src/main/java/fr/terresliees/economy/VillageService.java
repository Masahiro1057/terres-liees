package fr.terresliees.economy;

import com.minecolonies.api.IMinecoloniesAPI;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.eventbus.events.colony.ColonyCreatedModEvent;
import com.minecolonies.api.eventbus.events.colony.ColonyDeletedModEvent;

import fr.terresliees.TerresLiees;
import net.minecraft.server.level.ServerLevel;

/**
 * The link between MineColonies colonies and village economies.
 * Use {@link #getOrCreate(ServerLevel, IColony)} rather than EconomyData directly: it also makes sure
 * the village's natural resources have been analysed.
 */
public final class VillageService {

    private VillageService() {
    }

    /** Listens to MineColonies: a village is created with each colony and forgotten when the colony is deleted. */
    public static void registerMineColoniesEvents() {
        var eventBus = IMinecoloniesAPI.getInstance().getEventBus();
        eventBus.subscribe(ColonyCreatedModEvent.class, event -> {
            IColony colony = event.getColony();
            if (colony.getWorld() instanceof ServerLevel level) {
                VillageEconomy economy = getOrCreate(level, colony);
                TerresLiees.LOGGER.info("Village {} created for colony {}", economy.getName(), economy.getId());
            }
        });
        eventBus.subscribe(ColonyDeletedModEvent.class, event -> {
            IColony colony = event.getColony();
            if (colony.getWorld() instanceof ServerLevel level) {
                EconomyData.get(level.getServer()).remove(idOf(colony));
            }
        });
    }

    public static VillageId idOf(IColony colony) {
        return new VillageId(colony.getDimension(), colony.getID());
    }

    /** Returns the village of a colony, creating it and analysing its land if needed. */
    public static VillageEconomy getOrCreate(ServerLevel level, IColony colony) {
        VillageEconomy economy = EconomyData.get(level.getServer()).getOrCreate(idOf(colony));
        if (!economy.areResourcesAnalyzed()) {
            analyzeResources(level, colony, economy);
        }
        return economy;
    }

    /**
     * Analyses the land around the colony and stores the result.
     * Returns false if nothing could be read because the chunks around the colony are not loaded:
     * the village then stays "not analysed" and is analysed again the next time it is used.
     */
    public static boolean analyzeResources(ServerLevel level, IColony colony, VillageEconomy economy) {
        ResourceAnalyzer.Result result = ResourceAnalyzer.analyze(level, colony.getCenter());
        if (result.columnsScanned() == 0) {
            TerresLiees.LOGGER.info("Resource analysis of {} postponed: chunks not loaded", economy.getName());
            return false;
        }
        economy.setNaturalResources(result.resources());
        TerresLiees.LOGGER.debug("Resource analysis of {}: {} columns, {}",
                economy.getName(), result.columnsScanned(), result.resources());
        return true;
    }
}
