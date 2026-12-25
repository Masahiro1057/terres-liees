package fr.terresliees.economy;

import fr.terresliees.governor.PendingProposal;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import fr.terresliees.Config;
import fr.terresliees.TerresLiees;
import fr.terresliees.contract.Contract;
import fr.terresliees.governor.GovernorRules;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * Holds the economy of every village, saved with the world in data/terresliees_economy.dat.
 * It is attached to the overworld, which is always loaded, so villages of every dimension live in one place.
 *
 * Usage (server side only): {@code EconomyData.get(server).getOrCreate(villageId)}.
 */
public class EconomyData extends SavedData {
    private static final String FILE_NAME = TerresLiees.MODID + "_economy";
    /** Version of the save format. Increase it, and convert old data in load(), when the format changes. */
    private static final int DATA_VERSION = 1;

    private static final SavedData.Factory<EconomyData> FACTORY =
            new SavedData.Factory<>(EconomyData::new, EconomyData::load, null);

    private final Map<VillageId, VillageEconomy> villages = new LinkedHashMap<>();
    private final RandomSource random = RandomSource.create();
    /** Last Minecraft day whose production was counted, or -1 before the first day. See DailyEconomy. */
    private long lastProcessedDay = -1;
    /**
     * The mod's calendar (phase 3, step 2): number of economy days run so far, one per Minecraft day and one per
     * /terresliees runday. Ages are counted on it (see GovernorRules.ageYears).
     */
    private long calendarDay;
    /** Supply contracts in force, by id (phase 3, step 7). Changed only through ContractRules. */
    private final Map<Integer, Contract> contracts = new LinkedHashMap<>();
    private int nextContractId = 1;
    /** Proposals waiting for a player's decision, by id (phase 3, step 8c). Changed only through RightHand. */
    private final Map<Integer, PendingProposal> proposals = new LinkedHashMap<>();
    private int nextProposalId = 1;
    /** True once the world's starting villages were generated (phase 4, step 0a-2): done once per world. */
    private boolean startingVillagesGenerated;

    public static EconomyData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, FILE_NAME);
    }

    public Optional<VillageEconomy> get(VillageId id) {
        return Optional.ofNullable(villages.get(id));
    }

    /** Returns the economy of the village, creating an empty one (with a random name) if it does not exist yet. */
    public VillageEconomy getOrCreate(VillageId id) {
        VillageEconomy economy = villages.get(id);
        if (economy == null) {
            economy = new VillageEconomy(id, VillageNames.pick(random, usedNames()), this::setDirty);
            economy.setCalendar(this::getCalendarDay);
            economy.deposit(Config.STARTING_TREASURY.get());
            economy.setGovernor(GovernorRules.generate(random, calendarDay));
            villages.put(id, economy);
            setDirty();
        }
        return economy;
    }

    /**
     * Creates a fictitious test village, with no MineColonies colony, to test trades (debug only).
     * It gets the next free negative id of the dimension (-1, -2...), the starting treasury and no resources.
     */
    public VillageEconomy createTestVillage(ResourceKey<Level> dimension, String name) {
        int lowestId = villages.keySet().stream()
                .filter(id -> id.dimension().equals(dimension) && id.isTest())
                .mapToInt(VillageId::colonyId)
                .min()
                .orElse(0);
        VillageEconomy economy = getOrCreate(new VillageId(dimension, lowestId - 1));
        economy.setNaturalResources(Map.of()); // nothing to analyse: no land of its own
        economy.setAutonomous(true); // run by its governor (phase 3, step 8)
        if (name != null && !name.isBlank()) {
            economy.setName(name);
        }
        return economy;
    }

    /**
     * Creates an empty virtual village (phase 4, step 0a), with no colony yet: it gets the next free virtual id of the
     * dimension (-1000, -1001...), is run by its governor and has no resources yet (see VirtualVillageService).
     */
    public VillageEconomy createVirtualVillage(ResourceKey<Level> dimension) {
        int lowestId = villages.keySet().stream()
                .filter(id -> id.dimension().equals(dimension) && id.isVirtual())
                .mapToInt(VillageId::colonyId)
                .min()
                .orElse(VillageId.VIRTUAL_ID_BASE + 1);
        VillageEconomy economy = getOrCreate(new VillageId(dimension, lowestId - 1));
        economy.setNaturalResources(Map.of());
        economy.setAutonomous(true);
        return economy;
    }

    /** Forgets a village, for example when its colony is deleted. */
    public void remove(VillageId id) {
        if (villages.remove(id) != null) {
            villages.values().forEach(other -> other.forgetVillage(id)); // relations (phase 3, step 6)
            contracts.values().removeIf(contract -> contract.involves(id)); // contracts (phase 3, step 7)
            proposals.values().removeIf(pending -> pending.proposal().seller().equals(id)
                    || pending.proposal().buyer().equals(id)); // pending proposals (step 8c)
            setDirty();
        }
    }

    /** Read-only view of all villages. */
    public Collection<VillageEconomy> getAll() {
        return Collections.unmodifiableCollection(villages.values());
    }

    public boolean areStartingVillagesGenerated() {
        return startingVillagesGenerated;
    }

    public void markStartingVillagesGenerated() {
        startingVillagesGenerated = true;
        setDirty();
    }

    public long getLastProcessedDay() {
        return lastProcessedDay;
    }

    public void setLastProcessedDay(long day) {
        lastProcessedDay = day;
        setDirty();
    }

    // --- Contracts (phase 3, step 7): use ContractRules to sign, run and end them ---

    public Collection<Contract> getContracts() {
        return Collections.unmodifiableCollection(contracts.values());
    }

    public Optional<Contract> getContract(int id) {
        return Optional.ofNullable(contracts.get(id));
    }

    /** A new, unused contract id. */
    public int nextContractId() {
        setDirty();
        return nextContractId++;
    }

    public void putContract(Contract contract) {
        contracts.put(contract.id(), contract);
        setDirty();
    }

    public void removeContract(int id) {
        if (contracts.remove(id) != null) {
            setDirty();
        }
    }

    // --- Pending proposals (phase 3, step 8c): use RightHand to add, accept, refuse and expire them ---

    public Collection<PendingProposal> getProposals() {
        return Collections.unmodifiableCollection(proposals.values());
    }

    public Optional<PendingProposal> getProposal(int id) {
        return Optional.ofNullable(proposals.get(id));
    }

    public int nextProposalId() {
        setDirty();
        return nextProposalId++;
    }

    public void putProposal(PendingProposal proposal) {
        proposals.put(proposal.id(), proposal);
        setDirty();
    }

    public void removeProposal(int id) {
        if (proposals.remove(id) != null) {
            setDirty();
        }
    }

    public long getCalendarDay() {
        return calendarDay;
    }

    /** Moves the calendar on by one day and returns the new day. */
    public long nextCalendarDay() {
        calendarDay++;
        setDirty();
        return calendarDay;
    }

    private Set<String> usedNames() {
        return villages.values().stream().map(VillageEconomy::getName).collect(Collectors.toSet());
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("dataVersion", DATA_VERSION);
        tag.putLong("lastProcessedDay", lastProcessedDay);
        tag.putLong("calendarDay", calendarDay);
        ListTag contractList = new ListTag();
        contracts.values().forEach(contract -> contractList.add(contract.save()));
        tag.put("contracts", contractList);
        tag.putInt("nextContractId", nextContractId);
        ListTag proposalList = new ListTag();
        proposals.values().forEach(pending -> proposalList.add(pending.save()));
        tag.put("proposals", proposalList);
        tag.putInt("nextProposalId", nextProposalId);
        tag.putBoolean("startingVillagesGenerated", startingVillagesGenerated);
        ListTag list = new ListTag();
        villages.values().forEach(economy -> list.add(economy.save()));
        tag.put("villages", list);
        return tag;
    }

    static EconomyData load(CompoundTag tag, HolderLookup.Provider registries) {
        EconomyData data = new EconomyData();
        if (tag.contains("lastProcessedDay")) {
            data.lastProcessedDay = tag.getLong("lastProcessedDay");
        }
        data.calendarDay = tag.getLong("calendarDay");
        for (Tag element : tag.getList("contracts", Tag.TAG_COMPOUND)) {
            Contract contract = Contract.load((CompoundTag) element);
            if (contract != null) {
                data.contracts.put(contract.id(), contract);
            }
        }
        data.nextContractId = Math.max(1, tag.getInt("nextContractId"));
        for (Tag element : tag.getList("proposals", Tag.TAG_COMPOUND)) {
            PendingProposal pending = PendingProposal.load((CompoundTag) element);
            if (pending != null) {
                data.proposals.put(pending.id(), pending);
            }
        }
        data.nextProposalId = Math.max(1, tag.getInt("nextProposalId"));
        data.startingVillagesGenerated = tag.getBoolean("startingVillagesGenerated");
        int version = tag.getInt("dataVersion");
        if (version > DATA_VERSION) {
            TerresLiees.LOGGER.warn("Economy data was saved by a newer version of the mod (format {}), "
                    + "some information may be lost", version);
        }
        for (Tag element : tag.getList("villages", Tag.TAG_COMPOUND)) {
            VillageEconomy economy = VillageEconomy.load((CompoundTag) element, data::setDirty);
            economy.setCalendar(data::getCalendarDay);
            data.villages.put(economy.getId(), economy);
        }
        // Villages saved before names existed get one now (setName marks the data to be saved).
        for (VillageEconomy economy : data.villages.values()) {
            if (economy.getName().isBlank()) {
                economy.setName(VillageNames.pick(data.random, data.usedNames()));
            }
            // Villages saved before governors existed (phase 3) get one now.
            if (economy.getGovernor() == null) {
                economy.setGovernor(GovernorRules.generate(data.random, data.calendarDay));
            } else if (!economy.getGovernor().isBirthDayKnown()) {
                // Governors saved before ages existed (step 2) get the age of a new governor.
                economy.setGovernor(economy.getGovernor().withBirthDay(
                        GovernorRules.newBirthDay(data.random, data.calendarDay)));
            }
        }
        return data;
    }
}
