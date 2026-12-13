package fr.terresliees.economy;

import java.util.EnumMap;
import java.util.Map;

import com.minecolonies.api.IMinecoloniesAPI;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.jobs.IJob;
import com.minecolonies.api.eventbus.events.colony.ColonyCreatedModEvent;
import com.minecolonies.api.eventbus.events.colony.ColonyDeletedModEvent;
import com.minecolonies.api.eventbus.events.colony.citizens.CitizenAddedModEvent;

import fr.terresliees.TerresLiees;
import net.minecraft.resources.ResourceLocation;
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
        // A new citizen may raise the village's level.
        eventBus.subscribe(CitizenAddedModEvent.class, event -> {
            IColony colony = event.getColony();
            if (colony.getWorld() instanceof ServerLevel level) {
                getOrCreate(level, colony);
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

    /**
     * Returns the village of a colony, creating it if needed and bringing it up to date:
     * land analysed and specialty chosen (once), level matching the colony's size, productions matching its workers.
     */
    public static VillageEconomy getOrCreate(ServerLevel level, IColony colony) {
        VillageEconomy economy = EconomyData.get(level.getServer()).getOrCreate(idOf(colony));
        if (!economy.areResourcesAnalyzed()) {
            analyzeResources(level, colony, economy);
        } else if (economy.getSpecialty() == Specialty.NONE && !economy.getNaturalResources().isEmpty()) {
            // Village analysed before specialties existed (step 3).
            economy.setSpecialty(SpecialtyRules.chooseSpecialty(economy.getNaturalResources()));
        }
        updateLevel(colony, economy);
        updateProductions(colony, economy);
        return economy;
    }

    /** Recomputes the village's daily productions from the colony's current workers. */
    public static void updateProductions(IColony colony, VillageEconomy economy) {
        var productions = ProductionRules.computeProductions(economy.getNaturalResources(), countProducingWorkers(colony));
        if (!productions.equals(economy.getProductions())) {
            economy.setProductions(productions);
        }
    }

    /** Number of citizens per specialty whose job produces resources (config: production.jobSpecialties). */
    public static Map<Specialty, Integer> countProducingWorkers(IColony colony) {
        Map<ResourceLocation, Specialty> jobSpecialties = ProductionRules.jobSpecialties();
        Map<Specialty, Integer> workers = new EnumMap<>(Specialty.class);
        for (ICitizenData citizen : colony.getCitizenManager().getCitizens()) {
            IJob<?> job = citizen.getJob();
            if (job == null) {
                continue;
            }
            Specialty specialty = jobSpecialties.get(job.getJobRegistryEntry().getKey());
            if (specialty != null) {
                workers.merge(specialty, 1, Integer::sum);
            }
        }
        return workers;
    }

    /** Raises the village's level if the colony has grown enough (levels never go down). */
    public static void updateLevel(IColony colony, VillageEconomy economy) {
        int citizens = colony.getCitizenManager().getCurrentCitizenCount();
        if (economy.raiseLevelTo(SpecialtyRules.levelFor(citizens))) {
            TerresLiees.LOGGER.info("Village {} reached level {} ({} citizens)",
                    economy.getName(), economy.getSpecialtyLevel(), citizens);
        }
    }

    /**
     * Analyses the land around the colony, stores the result and chooses the specialty from it.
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
        economy.setSpecialty(SpecialtyRules.chooseSpecialty(economy.getNaturalResources()));
        TerresLiees.LOGGER.debug("Resource analysis of {}: {} columns, {}",
                economy.getName(), result.columnsScanned(), result.resources());
        return true;
    }
}
