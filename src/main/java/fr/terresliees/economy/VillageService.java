package fr.terresliees.economy;

import net.minecraft.core.BlockPos;
import java.util.HashMap;
import com.minecolonies.api.colony.buildings.IBuilding;
import fr.terresliees.governor.BuildingInfo;
import fr.terresliees.governor.AutonomyRules;
import fr.terresliees.governor.PendingProposal;
import fr.terresliees.governor.GovernorDecisions;
import fr.terresliees.building.BuildingTradingPost;
import fr.terresliees.building.TradingPostRules;
import fr.terresliees.diplomacy.RelationRules;
import fr.terresliees.population.AgeGroup;
import fr.terresliees.population.AgeRules;
import fr.terresliees.population.OldAgeRules;
import fr.terresliees.population.Wellbeing;
import fr.terresliees.population.WellbeingRules;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.Map;

import com.minecolonies.api.IMinecoloniesAPI;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.jobs.IJob;
import com.minecolonies.api.entity.citizen.Skill;
import com.minecolonies.api.inventory.InventoryCitizen;
import com.minecolonies.api.util.MessageUtils;
import com.minecolonies.api.eventbus.events.colony.ColonyCreatedModEvent;
import com.minecolonies.api.eventbus.events.colony.ColonyDeletedModEvent;
import com.minecolonies.api.eventbus.events.colony.citizens.CitizenAddedModEvent;

import fr.terresliees.Config;
import fr.terresliees.TerresLiees;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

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
     * land analysed and specialty chosen (once), level matching the colony's size, productions matching its workers
     * (their number, tools and food).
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
        economy.setPopulation(colony.getCitizenManager().getCitizens().size()); // phase 3, step 8a
        economy.setCenter(colony.getCenter()); // distances for governors' decisions (step 8b)
        if (economy.getSiteBiome().isEmpty()) { // biome of the center, for the seasons; no chunk is loaded
            BlockPos center = colony.getCenter();
            fr.terresliees.virtual.VirtualVillageService.biomeAt(level, center.getX(), center.getY(), center.getZ()).unwrapKey()
                    .ifPresent(key -> economy.setSite(key.location().toString(), ""));
        }
        fr.terresliees.season.SeasonService.update(level.getServer(), economy);
        updateBuildings(colony, economy); // governors' projects (step 9b)
        updateRank(colony, economy); // limits of growth (step 11)
        if (!economy.areNeighborsDiscovered()) {
            discoverNeighbors(level, economy);
        }
        syncAges(colony, economy);
        updateProductions(colony, economy);
        updateTradingPost(colony, economy);
        return economy;
    }

    /**
     * Records the level of the colony's trading post (the highest if there are several, 0 if none) and how many
     * merchants it can host (step 11).
     */
    public static void updateTradingPost(IColony colony, VillageEconomy economy) {
        int level = 0;
        for (var building : colony.getServerBuildingManager().getBuildings().values()) {
            if (building instanceof BuildingTradingPost tradingPost) {
                level = Math.max(level, tradingPost.getBuildingLevel());
            }
        }
        economy.setTradingPost(level, TradingPostRules.merchantCapacity(level));
    }

    /** Recomputes the village's daily productions from the colony's current workers, their tools and food. */
    public static void updateProductions(IColony colony, VillageEconomy economy) {
        Map<Specialty, Long> unitsBySpecialty = new EnumMap<>(Specialty.class);
        for (WorkerOutput worker : workerOutputs(colony, economy)) {
            unitsBySpecialty.merge(worker.specialty(), worker.units(), Long::sum);
        }
        List<Production> productions = ProductionRules.computeProductions(economy.getNaturalResources(), unitsBySpecialty);
        if (!productions.equals(economy.getProductions())) {
            economy.setProductions(productions);
        }
    }

    /**
     * Gives every citizen of the colony an age on the mod's calendar (phase 3, step 3, see AgeRules.syncAges).
     * Run by getOrCreate: every day, on MineColonies' citizen-added event and before each debug command.
     */
    public static void syncAges(IColony colony, VillageEconomy economy) {
        List<AgeRules.CitizenStatus> citizens = new ArrayList<>();
        for (ICitizenData citizen : colony.getCitizenManager().getCitizens()) {
            citizens.add(new AgeRules.CitizenStatus(citizen.getId(), citizen.isChild()));
        }
        AgeRules.syncAges(economy, citizens, today(colony), colony.getWorld().getRandom());
    }

    /**
     * Death of old age (phase 3, step 4), run once per calendar day: draws who dies (OldAgeRules.drawDeaths), removes
     * each one from the colony, then returns its savings to the treasury and forgets its age (OldAgeRules.onDeath).
     * If the citizen's entity is loaded, it dies the normal MineColonies way (like MineColonies' own kill command:
     * work stopped, grave, death message); otherwise its data is removed from the colony (home, workplace and work
     * orders included). A citizen that cannot be removed is left alive and its village data unchanged.
     *
     * @return the number of citizens who died
     */
    public static int oldAgeDeaths(IColony colony, VillageEconomy economy, long today, RandomSource random) {
        List<AgeRules.CitizenStatus> statuses = new ArrayList<>();
        for (ICitizenData citizen : colony.getCitizenManager().getCitizens()) {
            statuses.add(new AgeRules.CitizenStatus(citizen.getId(), citizen.isChild()));
        }
        int deaths = 0;
        for (int citizenId : OldAgeRules.drawDeaths(economy, statuses, today, random)) {
            ICitizenData citizen = colony.getCitizenManager().getCivilian(citizenId);
            if (citizen == null) {
                continue;
            }
            String name = citizen.getName();
            Long birthDay = economy.getCitizenBirthDay(citizenId);
            int age = birthDay == null ? 0 : AgeRules.ageYears(birthDay, today);
            try {
                removeFromColony(colony, citizen);
            } catch (RuntimeException e) {
                TerresLiees.LOGGER.error("Village {}: could not remove {} who died of old age", economy.getName(), name, e);
                continue;
            }
            long savings = OldAgeRules.onDeath(economy, citizenId);
            deaths++;
            TerresLiees.LOGGER.info("Village {}: {} died of old age at {}, savings {} returned to the treasury",
                    economy.getName(), name, age, savings);
            MessageUtils.format(Component.literal("[Terres Liées] " + name + " est mort(e) de vieillesse à " + age
                    + " ans.")).sendTo(colony).forManagers();
        }
        return deaths;
    }

    private static void removeFromColony(IColony colony, ICitizenData citizen) {
        var entity = citizen.getEntity();
        if (entity.isPresent() && entity.get().isAlive() && colony.getWorld() instanceof ServerLevel level) {
            entity.get().die(level.damageSources().generic());
        }
        // die() normally removes the citizen's data; if the entity was not loaded (or did not), remove it here.
        if (colony.getCitizenManager().getCivilian(citizen.getId()) != null) {
            colony.getCitizenManager().removeCivilian(citizen);
            for (ICitizenData other : colony.getCitizenManager().getCitizens()) {
                other.onDeath(citizen.getId()); // forget it as a sibling, partner or child
            }
        }
    }

    /**
     * Raises the village's rank title when its population and buildings allow it (phase 3, step 11), and tells the
     * colony's managers. Never lowers it.
     */
    public static void updateRank(IColony colony, VillageEconomy economy) {
        fr.terresliees.population.Rank raised = fr.terresliees.population.GrowthRules.update(economy);
        if (raised != null) {
            TerresLiees.LOGGER.info("Village {} is now a {} ({} inhabitants)", economy.getName(), raised,
                    economy.getPopulation());
            MessageUtils.format(Component.literal("[Terres Liées] " + economy.getName() + " devient un(e) "
                    + raised.frenchName() + " !")).sendTo(colony).forManagers();
            if (colony.getWorld() instanceof ServerLevel level) { // journal and messengers (step 12)
                fr.terresliees.journal.JournalRules.announce(EconomyData.get(level.getServer()), economy,
                        fr.terresliees.journal.JournalEntry.Kind.RANK,
                        economy.getName() + " devient un(e) " + raised.frenchName() + " (" + economy.getPopulation()
                                + " habitants).",
                        "Nouvelles de " + economy.getName() + " : le village est devenu un(e) " + raised.frenchName() + ".");
            }
        }
    }

    /** Refreshes the village's view of its buildings and drops a project that is done (phase 3, step 9b). */
    public static void updateBuildings(IColony colony, VillageEconomy economy) {
        List<BuildingInfo> buildings = new ArrayList<>();
        for (IBuilding building : colony.getServerBuildingManager().getBuildings().values()) {
            if (building.getBuildingType() != null) {
                buildings.add(new BuildingInfo(building.getBuildingType().getRegistryName(), building.getPosition(),
                        building.getBuildingLevel(), building.getMaxBuildingLevel()));
            }
        }
        economy.setBuildings(buildings);
        if (AutonomyRules.checkProject(economy)) {
            economy.setLastDecision("projet terminé ou abandonné");
        }
    }

    /**
     * Tells the managers of a player's colony that a proposal waits for their decision (phase 3, step 8c). Nothing
     * for test villages or unloaded worlds.
     */
    public static void notifyProposal(net.minecraft.server.MinecraftServer server, EconomyData data, PendingProposal pending) {
        VillageId id = pending.colony();
        ServerLevel level = !id.hasColony() ? null : server.getLevel(id.dimension());
        IColony colony = level == null ? null : IColonyManager.getInstance().getColonyByWorld(id.colonyId(), level);
        if (colony == null) {
            return;
        }
        String from = pending.fromRightHand() ? "Votre bras droit recommande" : "Offre de "
                + data.get(pending.proposal().initiator()).map(VillageEconomy::getName).orElse("?");
        MessageUtils.format(Component.literal("[Terres Liées] " + from + " (n°" + pending.id() + ") : "
                + GovernorDecisions.describe(data, pending.proposal())
                + (pending.advice().isEmpty() ? "" : ". " + pending.advice())
                + " Voir : /terresliees village here proposals")).sendTo(colony).forManagers();
    }

    /**
     * The village gets to know its nearest neighbours, colonies and virtual villages (phase 3, step 6, and phase 4,
     * step 0a-3): see RelationRules.discoverNeighbors. Done once per village.
     */
    private static void discoverNeighbors(ServerLevel level, VillageEconomy economy) {
        Map<VillageId, BlockPos> centers = new HashMap<>();
        for (IColony colony : IColonyManager.getInstance().getAllColonies()) {
            centers.put(idOf(colony), colony.getCenter());
        }
        RelationRules.discoverNeighbors(EconomyData.get(level.getServer()), economy, centers);
    }

    /**
     * What the well-being of the colony is computed from (phase 3, step 5), read from MineColonies, with the
     * salaries actually paid on the village's last pay day.
     */
    public static WellbeingRules.Input wellbeingInput(IColony colony, VillageEconomy economy) {
        Set<ResourceLocation> guardJobs = new HashSet<>();
        for (String job : Config.GUARD_JOBS.get()) {
            ResourceLocation id = ResourceLocation.tryParse(job);
            if (id != null) {
                guardJobs.add(id);
            }
        }
        int citizens = 0, adults = 0, housed = 0, employed = 0, sick = 0, guards = 0;
        double saturation = 0;
        for (ICitizenData citizen : colony.getCitizenManager().getCitizens()) {
            citizens++;
            saturation += citizen.getSaturation();
            if (citizen.getHomeBuilding() != null) {
                housed++;
            }
            if (citizen.getCitizenDiseaseHandler() != null && citizen.getCitizenDiseaseHandler().isSick()) {
                sick++;
            }
            if (citizen.isChild()) {
                continue;
            }
            adults++;
            IJob<?> job = citizen.getJob();
            if (job != null) {
                employed++;
                if (guardJobs.contains(job.getJobRegistryEntry().getKey())) {
                    guards++;
                }
            }
        }
        // A village run by its governor lives on its virtual stock: a shortage lowers its food gauge (step 9a).
        // A player's colony eats for real: only its citizens' saturation counts, no false famine.
        return new WellbeingRules.Input(citizens, adults, housed, employed, saturation, sick, guards,
                economy.getLastDaySalariesPaid(), economy.isAutonomous()
                ? fr.terresliees.population.FoodVariety.gaugeLimit(economy) : 100);
    }

    /** Computes and stores the village's well-being (phase 3, step 5); run once a day, after the pay day. */
    public static Wellbeing updateWellbeing(IColony colony, VillageEconomy economy) {
        // Near the cap of its buildings, the village's infrastructure is saturated (step 11).
        int penalty = fr.terresliees.population.GrowthRules.saturationPenalty(
                colony.getCitizenManager().getCitizens().size(), fr.terresliees.population.GrowthRules.cap(economy));
        Wellbeing wellbeing = fr.terresliees.population.GrowthRules.applySaturation(
                WellbeingRules.compute(wellbeingInput(colony, economy)), penalty);
        economy.setWellbeing(wellbeing);
        return wellbeing;
    }

    /** Today on the mod's calendar (phase 3, step 2). */
    public static long today(IColony colony) {
        return EconomyData.get(colony.getWorld().getServer()).getCalendarDay();
    }

    /** Age group of a citizen (phase 3, step 3); an adult if its age is not known yet. */
    public static AgeGroup ageGroup(ICitizenData citizen, VillageEconomy economy, long today) {
        Long birthDay = economy.getCitizenBirthDay(citizen.getId());
        return AgeRules.group(citizen.isChild(), birthDay == null ? 0 : AgeRules.ageYears(birthDay, today));
    }

    /**
     * One entry per citizen whose job produces resources (config: production.jobSpecialties), with what
     * it produces per day given its tool, how well fed it is and its age (elders produce less).
     */
    /** The colony's craftsmen and the recipes each can make today (crafting jobs from config crafting.recipes). */
    public static List<CraftingRules.CrafterWork> crafterWorks(IColony colony, VillageEconomy economy) {
        long today = today(colony);
        java.util.Set<ResourceLocation> jobs = CraftingRules.craftingJobs();
        List<CraftingRules.CrafterWork> works = new ArrayList<>();
        for (ICitizenData citizen : colony.getCitizenManager().getCitizens()) {
            IJob<?> job = citizen.getJob();
            if (job == null || !jobs.contains(job.getJobRegistryEntry().getKey())) {
                continue;
            }
            double levelFactor = ProductionRules.levelFactor(
                    citizen.getWorkBuilding() == null ? 1 : citizen.getWorkBuilding().getBuildingLevel());
            long crafts = CraftingRules.craftsFor(ProductionRules.foodFactor(citizen.getSaturation()),
                    AgeRules.productionFactor(ageGroup(citizen, economy, today)), levelFactor);
            works.add(new CraftingRules.CrafterWork(citizen.getId(), citizen.getName(),
                    job.getJobRegistryEntry().getKey(), crafts));
        }
        return works;
    }

    public static List<WorkerOutput> workerOutputs(IColony colony, VillageEconomy economy) {
        long today = today(colony);
        Map<ResourceLocation, Specialty> jobSpecialties = ProductionRules.jobSpecialties();
        Map<ResourceLocation, TagKey<Item>> jobTools = ProductionRules.jobTools();
        List<WorkerOutput> workers = new ArrayList<>();
        for (ICitizenData citizen : colony.getCitizenManager().getCitizens()) {
            IJob<?> job = citizen.getJob();
            if (job == null) {
                continue;
            }
            ResourceLocation jobId = job.getJobRegistryEntry().getKey();
            Specialty specialty = jobSpecialties.get(jobId);
            if (specialty == null) {
                continue;
            }
            double toolFactor = ProductionRules.toolFactor(inventoryOf(citizen), jobTools.get(jobId));
            double foodFactor = ProductionRules.foodFactor(citizen.getSaturation());
            double ageFactor = AgeRules.productionFactor(ageGroup(citizen, economy, today));
            double levelFactor = ProductionRules.levelFactor(
                    citizen.getWorkBuilding() == null ? 1 : citizen.getWorkBuilding().getBuildingLevel());
            double seasonFactor = ProductionRules.seasonFactor(economy, specialty);
            workers.add(new WorkerOutput(citizen.getId(), citizen.getName(), jobId, specialty, toolFactor, foodFactor,
                    ageFactor, levelFactor, seasonFactor,
                    ProductionRules.workerUnits(toolFactor, foodFactor, ageFactor, levelFactor * seasonFactor)));
        }
        return workers;
    }

    /**
     * What the pay day needs to know about each citizen of the colony (phase 2, steps 8 and 9):
     * producers are paid for their production at the domestic price (at least the minimum producer income),
     * other workers get their job's salary.
     */
    public static List<SalaryRules.CitizenPay> citizenPays(IColony colony, VillageEconomy economy) {
        List<WorkerOutput> workers = workerOutputs(colony, economy);
        Map<Integer, Long> productionPay = ProductionRules.withMinimumIncome(
                ProductionRules.productionPay(workers, economy.getNaturalResources(), economy));
        return EconomyDay.withProductionPay(citizens(colony, workers), productionPay);
    }

    /**
     * Every citizen of the colony for the pay day: adults who are producing workers are marked {@code producer}
     * (salary 0 here: {@link EconomyDay} puts in their production pay), other adults get their job's salary,
     * children nothing.
     */
    public static List<SalaryRules.CitizenPay> citizens(IColony colony, List<WorkerOutput> workers) {
        Set<Integer> producerIds = new HashSet<>();
        workers.forEach(worker -> producerIds.add(worker.citizenId()));
        List<SalaryRules.CitizenPay> result = new ArrayList<>();
        for (ICitizenData citizen : colony.getCitizenManager().getCitizens()) {
            boolean adult = !citizen.isChild();
            IJob<?> job = citizen.getJob();
            ResourceLocation jobId = job == null ? null : job.getJobRegistryEntry().getKey();
            boolean producer = adult && producerIds.contains(citizen.getId());
            long salary = !adult || producer ? 0 : SalaryRules.salary(SalaryRules.baseSalary(jobId), bestSkillLevel(citizen));
            result.add(new SalaryRules.CitizenPay(citizen.getId(), citizen.getName(), jobId, salary, producer,
                    citizen.getHomeBuilding() != null, adult));
        }
        return result;
    }

    /** Level of the citizen's best MineColonies skill: the measure of experience for salaries. */
    private static int bestSkillLevel(ICitizenData citizen) {
        int best = 0;
        for (Skill skill : Skill.values()) {
            best = Math.max(best, citizen.getCitizenSkillHandler().getLevel(skill));
        }
        return best;
    }

    private static List<ItemStack> inventoryOf(ICitizenData citizen) {
        InventoryCitizen inventory = citizen.getInventory();
        List<ItemStack> stacks = new ArrayList<>(inventory.getSlots());
        for (int slot = 0; slot < inventory.getSlots(); slot++) {
            stacks.add(inventory.getStackInSlot(slot));
        }
        return stacks;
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
