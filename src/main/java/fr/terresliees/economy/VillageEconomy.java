package fr.terresliees.economy;

import fr.terresliees.governor.Project;
import fr.terresliees.governor.BuildingInfo;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import fr.terresliees.governor.Governor;
import fr.terresliees.population.Wellbeing;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;

/**
 * The economy of one village: treasury, resource stocks, productions and specialty.
 * Pure data, no entities: it lives in the world save through {@link EconomyData}.
 *
 * Every method that changes the data calls {@code onChange}, so the world knows it must be saved.
 * Amounts are whole numbers (long) on purpose: no rounding errors when totals are compared later.
 */
public class VillageEconomy {
    private final VillageId id;
    private final Runnable onChange;

    /** Display name, picked at creation by {@link VillageNames}. */
    private String name;
    /** Virtual money of the village (not real emeralds). */
    private long treasury;
    /** Quantity in stock for each resource id. A resource with 0 in stock is removed from the map. */
    private final Map<ResourceLocation, Long> stocks = new LinkedHashMap<>();
    private final List<Production> productions = new ArrayList<>();
    private Specialty specialty = Specialty.NONE;
    /** 1 to 3. Unlocks trade tiers (see {@link TradeTier}). Only goes up, see {@link #raiseLevelTo}. */
    private int specialtyLevel = SpecialtyRules.MIN_LEVEL;
    /** Rank title (phase 3, step 11): only goes up, see {@link #raiseRankTo}. */
    private fr.terresliees.population.Rank rank = fr.terresliees.population.Rank.OUTPOST;
    /**
     * What the land around the village offers (not what it has in stock): resource id -> abundance,
     * an estimated number of blocks (or of blocks of area, for biome resources). Filled once by {@link ResourceAnalyzer}.
     */
    private final Map<ResourceLocation, Long> naturalResources = new LinkedHashMap<>();
    private boolean resourcesAnalyzed;
    /** GDP and taxes of the last processed day (phase 2, step 7). */
    private long lastDayGdp;
    private long lastDayTaxes;
    /** GDP check of the last day (step 12): whether it ran, producers' income and the treasury's margin. */
    private boolean lastDayGdpChecked;
    private long lastDayProducerIncome;
    private long lastDayTreasuryMargin;
    /** Virtual wallet of each citizen (MineColonies citizen id -> money). Empty wallets are not stored. */
    private final Map<Integer, Long> wallets = new LinkedHashMap<>();
    /** Salaries of the last processed day (phase 2, step 8). */
    private long lastDaySalariesPaid;
    private long lastDaySalariesUnpaid;
    /** Rent, food and spending paid back to the treasury by the citizens on the last processed day. */
    private long lastDayHouseholdPayments;
    /** Part of the salaries paid to producers for their goods, at the domestic price (step 9). */
    private long lastDayProductionPurchases;
    /** Birth day of each citizen on the mod's calendar (phase 3, step 3), by MineColonies citizen id. */
    private final Map<Integer, Long> citizenBirthDays = new HashMap<>();
    /** False until the citizens' ages are first set (AgeRules.syncAges): then the citizens already there get ages. */
    private boolean citizenAgesTracked;
    /** Villages this one knows, with the relation gauge of the pair (phase 3, step 6). See RelationRules. */
    private final Map<VillageId, Integer> relations = new LinkedHashMap<>();
    /** Relation points gained today from trades, per partner (phase 3, step 7: daily cap). Not saved. */
    private final Map<VillageId, Integer> tradeRelationGainToday = new HashMap<>();
    /** True once the nearest neighbours were given (phase 3, step 6). */
    private boolean neighborsDiscovered;
    /** Reputation of each player with this village, -100 to +100 (phase 3, step 6). */
    private final Map<UUID, Integer> playerReputations = new LinkedHashMap<>();
    /** True for a village run by its governor; false for a player's colony, run by the player (phase 3, step 8). */
    private boolean autonomous;
    /** A player's colony whose right hand decides alone, like a governor (phase 3, step 8c). */
    private boolean delegated;
    /** Center of the colony, for distances (phase 3, step 8b); null for test villages. */
    private BlockPos center;
    /** What the governor (or right hand) decided last, for the debug command (phase 3, step 8). */
    private String lastDecision = "";
    /** The colony's MineColonies buildings, refreshed by VillageService (phase 3, step 9b); not saved. */
    private List<BuildingInfo> buildings = List.of();
    /** The governor's building project (phase 3, step 9b), or null. */
    private Project project;
    /** Units each output made by craftsmen on the last calendar day; not saved. */
    private Map<ResourceLocation, Long> lastCrafted = Map.of();
    /** Food put as real items into workplaces since the last consumption day (step 9c-2; not saved). */
    private long physicalFood;
    /** Producing workers of the last economy day (phase 3, step 9a: tool wear). */
    private int producers;
    /** Thousandths of a unit of each consumption category not consumed yet (phase 3, step 9a). */
    private final Map<String, Long> consumptionCarry = new HashMap<>();
    /** Units of each consumption category missing on the last day it consumed (phase 3, step 9a). */
    private final Map<String, Long> lastShortages = new LinkedHashMap<>();
    /** Latest migrations from or to the village, oldest first (phase 3, step 10). */
    private final List<fr.terresliees.population.Migration> migrations = new ArrayList<>();
    /** The village's journal, oldest first (phase 3, step 12). */
    private final List<fr.terresliees.journal.JournalEntry> journal = new ArrayList<>();
    /** News on its way to the village by messenger, not arrived yet (step 12). */
    private final List<fr.terresliees.journal.JournalEntry> pendingNews = new ArrayList<>();
    /** The mod calendar's day (set by EconomyData), to date journal entries. */
    private java.util.function.LongSupplier calendar = () -> 0L;
    /** Days in a row each consumption category has been short (phase 3, step 9a). */
    private final Map<String, Integer> shortageDays = new HashMap<>();
    /** Share of the last day's food consumption that was in stock, 0-100 (phase 3, step 9a). */
    private int foodSupplyPercent = 100;
    /** Food families eaten lately -> days since (0: last meal); population.FoodVariety. */
    private final Map<String, Integer> foodFamilyDays = new HashMap<>();
    private boolean mealsRecorded;
    /** Inhabitants (phase 3, step 8a): the colony's citizens, or set by command for a test village. */
    private int population;
    /**
     * Profile of a virtual village (phase 4, step 0a), empty for other villages, and its virtual workers: job -> number
     * of workers, in the profile's order. A virtual village's population is fixed until it is materialized (step 0b).
     */
    private String virtualProfile = "";
    private final Map<ResourceLocation, Integer> virtualJobs = new LinkedHashMap<>();
    /** Yield in percent of the virtual jobs whose land is poor (VirtualSpecialization); 100 for the others. */
    private final Map<ResourceLocation, Integer> virtualYields = new LinkedHashMap<>();
    /** Biome of a virtual village's site and its climate (config virtualVillages.climates), empty if none (step 0a-2). */
    private String siteBiome = "";
    private String siteClimate = "";
    /** Today's farming percentage and winter food reserve (season.SeasonRules); 100 and 0 without seasons. */
    private int farmingPercent = 100;
    private long winterReserve;
    /** Well-being of the last day (phase 3, step 5); null until the first day is computed. */
    private Wellbeing wellbeing;
    /** The village's governor (phase 3); null only until EconomyData gives it one. */
    private Governor governor;
    /** Level of the village's trading post (0: none), the highest if there are several (step 11). */
    private int tradingPostLevel;
    /** Number of merchants the trading post can host, from its level (step 11). */
    private int merchantCapacity;
    /** Credit of each player at this village's trading post: change smaller than one emerald (step 11). */
    private final Map<UUID, Long> playerCredits = new LinkedHashMap<>();
    /** Units of each resource each player bought at the trading post today (step 11). */
    private final Map<UUID, Map<ResourceLocation, Long>> playerPurchasesToday = new LinkedHashMap<>();
    /** Treasury at the start of the day (-1: not known yet), for the trading post's buying limit (step 11). */
    private long treasuryAtDayStart = -1;
    /** Units of each resource sold to others since the last daily update (step 10). */
    private final Map<ResourceLocation, Long> soldToday = new LinkedHashMap<>();
    /** Smoothed daily demand of each resource, in thousandths of a unit per day (step 10). */
    private final Map<ResourceLocation, Long> averageDemandMilli = new LinkedHashMap<>();

    VillageEconomy(VillageId id, String name, Runnable onChange) {
        this.id = id;
        this.name = name;
        this.onChange = onChange;
    }

    public VillageId getId() {
        return id;
    }

    // --- Name ---

    public String getName() {
        return name;
    }

    public void setName(String name) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Village name must not be empty");
        }
        this.name = name;
        onChange.run();
    }

    // --- Treasury ---

    public long getTreasury() {
        return treasury;
    }

    public void deposit(long amount) {
        requireNotNegative(amount);
        treasury = Math.addExact(treasury, amount); // throws instead of silently overflowing
        onChange.run();
    }

    /** Takes money from the treasury. Returns false, and changes nothing, if there is not enough. */
    public boolean withdraw(long amount) {
        requireNotNegative(amount);
        if (amount > treasury) {
            return false;
        }
        treasury -= amount;
        onChange.run();
        return true;
    }

    // --- Stocks ---

    public long getStock(ResourceLocation resource) {
        return stocks.getOrDefault(resource, 0L);
    }

    /** Read-only view of all stocks. */
    public Map<ResourceLocation, Long> getStocks() {
        return Collections.unmodifiableMap(stocks);
    }

    public void addStock(ResourceLocation resource, long amount) {
        requireNotNegative(amount);
        if (amount == 0) {
            return;
        }
        stocks.merge(resource, amount, Math::addExact); // throws instead of silently overflowing
        onChange.run();
    }

    /** Removes resources from the stock. Returns false, and changes nothing, if there are not enough. */
    public boolean removeStock(ResourceLocation resource, long amount) {
        requireNotNegative(amount);
        long current = getStock(resource);
        if (amount > current) {
            return false;
        }
        if (amount == current) {
            stocks.remove(resource);
        } else {
            stocks.put(resource, current - amount);
        }
        onChange.run();
        return true;
    }

    // --- Productions ---

    /** Read-only view of the productions. */
    public List<Production> getProductions() {
        return Collections.unmodifiableList(productions);
    }

    public void setProductions(List<Production> newProductions) {
        productions.clear();
        productions.addAll(newProductions);
        onChange.run();
    }

    /**
     * Adds what the village produced over the given number of days to its stocks (phase 2, step 5).
     * This is the only way stocks grow outside of debug commands: a village only has, and so can only
     * sell, what it really produced. Returns the total number of units produced.
     */
    public long applyProduction(int days) {
        long total = 0;
        for (Production production : productions) {
            long amount = production.amountPerDay() * days;
            addStock(production.resource(), amount);
            total += amount;
        }
        return total;
    }

    // --- GDP and taxes ---

    public long getLastDayGdp() {
        return lastDayGdp;
    }

    public long getLastDayTaxes() {
        return lastDayTaxes;
    }

    /** Remembers the GDP and taxes of the day that was just processed (the taxes are paid separately). */
    public void recordDay(long gdp, long taxes) {
        lastDayGdp = gdp;
        lastDayTaxes = taxes;
        onChange.run();
    }

    /** Remembers the income side of the last day's GDP check (step 12). */
    void recordGdpCheck(long producerIncome, long treasuryMargin) {
        lastDayGdpChecked = true;
        lastDayProducerIncome = producerIncome;
        lastDayTreasuryMargin = treasuryMargin;
        onChange.run();
    }

    /** False until a day ran with the GDP check (new village, test village, or a save from before step 12). */
    public boolean isLastDayGdpChecked() {
        return lastDayGdpChecked;
    }

    public long getLastDayProducerIncome() {
        return lastDayProducerIncome;
    }

    public long getLastDayTreasuryMargin() {
        return lastDayTreasuryMargin;
    }

    /** GDP of the last day measured by incomes: producers' income + treasury margin. */
    public long getLastDayIncomeGdp() {
        return Math.addExact(lastDayProducerIncome, lastDayTreasuryMargin);
    }

    // --- Wallets and salaries ---

    public long getWallet(int citizenId) {
        return wallets.getOrDefault(citizenId, 0L);
    }

    /** Read-only view of all wallets (citizen id -> money). */
    public Map<Integer, Long> getWallets() {
        return Collections.unmodifiableMap(wallets);
    }

    /** Total money held by the citizens. */
    public long getTotalSavings() {
        return wallets.values().stream().mapToLong(Long::longValue).sum();
    }

    /** Only for SalaryRules, which keeps treasury + wallets constant. */
    void addToWallet(int citizenId, long amount) {
        requireNotNegative(amount);
        if (amount == 0) {
            return;
        }
        wallets.merge(citizenId, amount, Math::addExact);
        onChange.run();
    }

    /** Only for SalaryRules. Takes at most what the wallet holds and returns the amount actually taken. */
    long takeFromWallet(int citizenId, long amount) {
        requireNotNegative(amount);
        long taken = Math.min(amount, getWallet(citizenId));
        if (taken == 0) {
            return 0;
        }
        long left = getWallet(citizenId) - taken;
        if (left == 0) {
            wallets.remove(citizenId);
        } else {
            wallets.put(citizenId, left);
        }
        onChange.run();
        return taken;
    }

    public long getLastDaySalariesPaid() {
        return lastDaySalariesPaid;
    }

    public long getLastDaySalariesUnpaid() {
        return lastDaySalariesUnpaid;
    }

    public long getLastDayHouseholdPayments() {
        return lastDayHouseholdPayments;
    }

    public long getLastDayProductionPurchases() {
        return lastDayProductionPurchases;
    }

    void recordSalaries(long paid, long unpaid, long householdPayments, long productionPurchases) {
        lastDaySalariesPaid = paid;
        lastDaySalariesUnpaid = unpaid;
        lastDayHouseholdPayments = householdPayments;
        lastDayProductionPurchases = productionPurchases;
        onChange.run();
    }

    // --- Citizens' ages (phase 3, step 3) ---

    /** Birth day of the citizen on the mod's calendar, or null if unknown. */
    public Long getCitizenBirthDay(int citizenId) {
        return citizenBirthDays.get(citizenId);
    }

    public Map<Integer, Long> getCitizenBirthDays() {
        return Collections.unmodifiableMap(citizenBirthDays);
    }

    public void setCitizenBirthDay(int citizenId, long birthDay) {
        citizenBirthDays.put(citizenId, birthDay);
        onChange.run();
    }

    /** Forgets the age of one citizen (died of old age). */
    public void forgetCitizenAge(int citizenId) {
        if (citizenBirthDays.remove(citizenId) != null) {
            onChange.run();
        }
    }

    /** Forgets the ages of citizens who are no longer in the village. */
    public void forgetCitizenAgesExcept(Set<Integer> citizenIds) {
        if (citizenBirthDays.keySet().retainAll(citizenIds)) {
            onChange.run();
        }
    }

    public boolean areCitizenAgesTracked() {
        return citizenAgesTracked;
    }

    public void markCitizenAgesTracked() {
        if (!citizenAgesTracked) {
            citizenAgesTracked = true;
            onChange.run();
        }
    }

    // --- Relations and reputation (phase 3, step 6) ---

    public Map<VillageId, Integer> getRelations() {
        return Collections.unmodifiableMap(relations);
    }

    public boolean knows(VillageId other) {
        return relations.containsKey(other);
    }

    /** The relation gauge with another village, 0 (neutral) if they do not know each other. */
    public int getRelation(VillageId other) {
        return relations.getOrDefault(other, 0);
    }

    /** Sets this village's side of a relation only: use RelationRules, which keeps both sides equal. */
    public void setRelationValue(VillageId other, int value) {
        Integer old = relations.put(other, value);
        if (old == null || old != value) {
            onChange.run();
        }
    }

    /** Forgets another village (this side only: use RelationRules.forget). */
    public void forgetVillage(VillageId other) {
        if (relations.remove(other) != null) {
            onChange.run();
        }
    }

    /** Relation points gained today from trades with this partner (this side only: use RelationRules). */
    public int getTradeRelationGainToday(VillageId other) {
        return tradeRelationGainToday.getOrDefault(other, 0);
    }

    public void setTradeRelationGainToday(VillageId other, int points) {
        tradeRelationGainToday.put(other, points);
    }

    /** A new day: the daily cap of relation gains from trades starts again. */
    public void resetTradeRelationGains() {
        tradeRelationGainToday.clear();
    }

    public boolean areNeighborsDiscovered() {
        return neighborsDiscovered;
    }

    public void markNeighborsDiscovered() {
        if (!neighborsDiscovered) {
            neighborsDiscovered = true;
            onChange.run();
        }
    }

    public int getPlayerReputation(UUID player) {
        return playerReputations.getOrDefault(player, 0);
    }

    public Map<UUID, Integer> getPlayerReputations() {
        return Collections.unmodifiableMap(playerReputations);
    }

    /** Sets a player's reputation (use ReputationRules, which keeps it within -100..100). */
    public void setPlayerReputation(UUID player, int value) {
        Integer old = playerReputations.put(player, value);
        if (old == null || old != value) {
            onChange.run();
        }
    }

    // --- Autonomy and decisions (phase 3, step 8) ---

    public boolean isAutonomous() {
        return autonomous;
    }

    public void setAutonomous(boolean autonomous) {
        if (autonomous != this.autonomous) {
            this.autonomous = autonomous;
            onChange.run();
        }
    }

    public boolean isDelegated() {
        return delegated;
    }

    public void setDelegated(boolean delegated) {
        if (delegated != this.delegated) {
            this.delegated = delegated;
            onChange.run();
        }
    }

    /** True if its governor (autonomous village) or its right hand (delegated colony) decides alone. */
    public boolean decidesAlone() {
        return autonomous || delegated;
    }

    public BlockPos getCenter() {
        return center;
    }

    public void setCenter(BlockPos center) {
        if (!java.util.Objects.equals(center, this.center)) {
            this.center = center;
            onChange.run();
        }
    }

    public String getLastDecision() {
        return lastDecision;
    }

    public void setLastDecision(String lastDecision) {
        this.lastDecision = lastDecision == null ? "" : lastDecision;
        onChange.run();
    }

    // --- Crafting ---

    /** Food just put as real items into a workplace (step 9c-2): it is part of the next day's food consumption. */
    public void addPhysicalFood(long units) {
        physicalFood = Math.addExact(physicalFood, Math.max(0, units));
    }

    /** Takes the food put into workplaces since the last call (the day's consumption counts it). */
    public long takePhysicalFood() {
        long units = physicalFood;
        physicalFood = 0;
        return units;
    }

    public Map<ResourceLocation, Long> getLastCrafted() {
        return lastCrafted;
    }

    public void setLastCrafted(Map<ResourceLocation, Long> crafted) {
        lastCrafted = Map.copyOf(crafted);
    }

    // --- Buildings and project (phase 3, step 9b) ---

    public List<BuildingInfo> getBuildings() {
        return buildings;
    }

    public void setBuildings(List<BuildingInfo> buildings) {
        this.buildings = List.copyOf(buildings);
    }

    public Project getProject() {
        return project;
    }

    public void setProject(Project project) {
        if (!java.util.Objects.equals(project, this.project)) {
            this.project = project;
            onChange.run();
        }
    }

    // --- Consumption (phase 3, step 9a): change through ConsumptionRules ---

    public int getProducers() {
        return producers;
    }

    public void setProducers(int producers) {
        if (producers != this.producers) {
            this.producers = Math.max(0, producers);
            onChange.run();
        }
    }

    public long getConsumptionCarry(String category) {
        return consumptionCarry.getOrDefault(category, 0L);
    }

    public Map<String, Long> getLastShortages() {
        return Collections.unmodifiableMap(lastShortages);
    }

    public int getShortageDays(String category) {
        return shortageDays.getOrDefault(category, 0);
    }

    public int getFoodSupplyPercent() {
        return foodSupplyPercent;
    }

    /** Records one day of consumption of a category: the carry left and what was missing. */
    public void recordConsumption(String category, long carry, long shortage) {
        consumptionCarry.put(category, carry);
        if (shortage > 0) {
            lastShortages.put(category, shortage);
            shortageDays.merge(category, 1, Integer::sum);
        } else {
            lastShortages.remove(category);
            shortageDays.remove(category);
        }
        onChange.run();
    }

    public void setFoodSupplyPercent(int percent) {
        foodSupplyPercent = Math.max(0, Math.min(100, percent));
        onChange.run();
    }

    /** Read-only view: food family -> days since it was last eaten, only those within the window. */
    public Map<String, Integer> getFoodFamilyDays() {
        return Collections.unmodifiableMap(foodFamilyDays);
    }

    public boolean hasRecordedMeals() {
        return mealsRecorded;
    }

    /** Records the families of a day's meals; those not eaten for windowDays days are forgotten. */
    public void recordMeal(java.util.Collection<String> families, Set<String> eaten, int windowDays) {
        mealsRecorded = true;
        foodFamilyDays.replaceAll((family, days) -> days + 1);
        eaten.forEach(family -> foodFamilyDays.put(family, 0));
        foodFamilyDays.entrySet().removeIf(entry -> entry.getValue() >= windowDays || !families.contains(entry.getKey()));
        onChange.run();
    }

    // --- Population (phase 3, step 8a) ---

    public int getPopulation() {
        return population;
    }

    public void setPopulation(int population) {
        if (population != this.population) {
            this.population = Math.max(0, population);
            onChange.run();
        }
    }

    // --- Virtual villages (phase 4, step 0a) ---

    public String getVirtualProfile() {
        return virtualProfile;
    }

    /** Read-only view of the virtual workers: job -> number of workers. */
    public Map<ResourceLocation, Integer> getVirtualJobs() {
        return Collections.unmodifiableMap(virtualJobs);
    }

    public Map<ResourceLocation, Integer> getVirtualYields() {
        return Collections.unmodifiableMap(virtualYields);
    }

    public void setVirtualYields(Map<ResourceLocation, Integer> yields) {
        virtualYields.clear();
        virtualYields.putAll(yields);
        onChange.run();
    }

    public void setVirtualProfile(String profile, Map<ResourceLocation, Integer> jobs) {
        virtualProfile = profile == null ? "" : profile;
        virtualJobs.clear();
        jobs.forEach((job, count) -> {
            if (count > 0) {
                virtualJobs.put(job, count);
            }
        });
        onChange.run();
    }

    public String getSiteBiome() {
        return siteBiome;
    }

    public int getFarmingPercent() {
        return farmingPercent;
    }

    public long getWinterReserve() {
        return winterReserve;
    }

    public void setSeason(int farmingPercent, long winterReserve) {
        if (this.farmingPercent != farmingPercent || this.winterReserve != winterReserve) {
            this.farmingPercent = farmingPercent;
            this.winterReserve = winterReserve;
            onChange.run();
        }
    }

    public String getSiteClimate() {
        return siteClimate;
    }

    public void setSite(String biome, String climate) {
        siteBiome = biome;
        siteClimate = climate;
        onChange.run();
    }

    // --- Well-being (phase 3, step 5) ---

    /** Well-being computed on the last day, or null if never computed (test villages, before the first day). */
    /** Latest migrations from or to the village, oldest first (phase 3, step 10). */
    public List<fr.terresliees.population.Migration> getMigrations() {
        return Collections.unmodifiableList(migrations);
    }

    /** Notes a migration, keeping only the last {@code migration.notesKept}. */
    public void addMigration(fr.terresliees.population.Migration migration) {
        migrations.add(migration);
        while (migrations.size() > Math.max(0, fr.terresliees.Config.MIGRATION_NOTES_KEPT.getAsInt())) {
            migrations.remove(0);
        }
        onChange.run();
    }

    // --- Journal (phase 3, step 12) ---

    /** Gives the village the mod calendar, to date its journal entries (EconomyData does it). */
    void setCalendar(java.util.function.LongSupplier calendar) {
        this.calendar = calendar;
    }

    /** Today on the mod calendar. */
    public long calendarDay() {
        return calendar.getAsLong();
    }

    /** The village's journal, oldest first. */
    public List<fr.terresliees.journal.JournalEntry> getJournal() {
        return Collections.unmodifiableList(journal);
    }

    /** News on its way by messenger, in the order it was sent. */
    public List<fr.terresliees.journal.JournalEntry> getPendingNews() {
        return Collections.unmodifiableList(pendingNews);
    }

    /** Writes one of the village's own events in its journal, today. */
    public void note(fr.terresliees.journal.JournalEntry.Kind kind, String text) {
        long today = calendarDay();
        addJournalEntry(new fr.terresliees.journal.JournalEntry(today, today, kind, text, null));
    }

    /** Adds an entry, keeping only the last {@code journal.entriesKept}. */
    public void addJournalEntry(fr.terresliees.journal.JournalEntry entry) {
        journal.add(entry);
        trim(journal);
        onChange.run();
    }

    /** News sent by messenger: it waits until its arrival day (see {@link #deliverNews}). */
    public void queueNews(fr.terresliees.journal.JournalEntry entry) {
        pendingNews.add(entry);
        trim(pendingNews);
        onChange.run();
    }

    /** Moves the news that has arrived by today into the journal, earliest arrival first. @return the news */
    public List<fr.terresliees.journal.JournalEntry> deliverNews(long today) {
        List<fr.terresliees.journal.JournalEntry> arrived = new ArrayList<>();
        for (fr.terresliees.journal.JournalEntry entry : pendingNews) {
            if (entry.arrivalDay() <= today) {
                arrived.add(entry);
            }
        }
        if (arrived.isEmpty()) {
            return arrived;
        }
        pendingNews.removeAll(arrived);
        arrived.sort(java.util.Comparator.comparingLong(fr.terresliees.journal.JournalEntry::arrivalDay));
        journal.addAll(arrived);
        trim(journal);
        onChange.run();
        return arrived;
    }

    private static void trim(List<fr.terresliees.journal.JournalEntry> entries) {
        int kept = fr.terresliees.Config.JOURNAL_ENTRIES_KEPT.getAsInt();
        while (entries.size() > kept) {
            entries.remove(0);
        }
    }

    public Wellbeing getWellbeing() {
        return wellbeing;
    }

    public void setWellbeing(Wellbeing wellbeing) {
        this.wellbeing = wellbeing;
        onChange.run();
    }

    // --- Governor (phase 3, step 1) ---

    public Governor getGovernor() {
        return governor;
    }

    /** Replaces the governor (a Governor is immutable: build a changed copy and set it). */
    public void setGovernor(Governor governor) {
        this.governor = governor;
        onChange.run();
    }

    // --- Trading post (step 11) ---

    public int getTradingPostLevel() {
        return tradingPostLevel;
    }

    public int getMerchantCapacity() {
        return merchantCapacity;
    }

    /** Records the trading post's level and merchant capacity (computed by VillageService from the colony). */
    public void setTradingPost(int level, int capacity) {
        if (level != tradingPostLevel || capacity != merchantCapacity) {
            tradingPostLevel = level;
            merchantCapacity = capacity;
            onChange.run();
        }
    }

    // --- Player trades at the trading post (step 11) ---

    /** Money the village owes this player: what was left after paying them in whole emeralds. */
    public long getPlayerCredit(UUID player) {
        return playerCredits.getOrDefault(player, 0L);
    }

    void setPlayerCredit(UUID player, long credit) {
        requireNotNegative(credit);
        if (credit == 0) {
            playerCredits.remove(player);
        } else {
            playerCredits.put(player, credit);
        }
        onChange.run();
    }

    /** Total credit of all players: money held for them outside the treasury. */
    public long getTotalPlayerCredit() {
        long total = 0;
        for (long credit : playerCredits.values()) {
            total = Math.addExact(total, credit);
        }
        return total;
    }

    public long getPurchasedToday(UUID player, ResourceLocation resource) {
        Map<ResourceLocation, Long> purchases = playerPurchasesToday.get(player);
        return purchases == null ? 0 : purchases.getOrDefault(resource, 0L);
    }

    void addPurchasedToday(UUID player, ResourceLocation resource, long amount) {
        playerPurchasesToday.computeIfAbsent(player, id -> new LinkedHashMap<>()).merge(resource, amount, Math::addExact);
        onChange.run();
    }

    /** Treasury at the start of the day; the current treasury if no day has started since the village was created. */
    public long getTreasuryAtDayStart() {
        return treasuryAtDayStart >= 0 ? treasuryAtDayStart : treasury;
    }

    /**
     * Notes the current treasury as the day's start if no day has started yet, so that the trading post's buying
     * limit does not shrink after each sale until the first day change.
     */
    void noteTreasuryAtDayStartIfUnknown() {
        if (treasuryAtDayStart < 0) {
            treasuryAtDayStart = treasury;
            onChange.run();
        }
    }

    /** Daily reset of the trading post limits: today's purchases are forgotten, the treasury is noted. */
    void startNewDay() {
        treasuryAtDayStart = treasury;
        playerPurchasesToday.clear();
        onChange.run();
    }

    // --- Market (step 10) ---

    /** Smoothed demand of a resource, in thousandths of a unit per day. */
    public long getAverageDemandMilli(ResourceLocation resource) {
        return averageDemandMilli.getOrDefault(resource, 0L);
    }

    /** Read-only view of the smoothed demands (resource -> thousandths of a unit per day). */
    public Map<ResourceLocation, Long> getAverageDemands() {
        return Collections.unmodifiableMap(averageDemandMilli);
    }

    public long getSoldToday(ResourceLocation resource) {
        return soldToday.getOrDefault(resource, 0L);
    }

    /** Records units sold to another village or a player. Called by VillageTrade after a successful trade. */
    void recordSale(ResourceLocation resource, long amount) {
        if (amount > 0) {
            soldToday.merge(resource, amount, Math::addExact);
            onChange.run();
        }
    }

    /**
     * Daily update of the demand: each average moves 1/smoothingDays of the way towards what was sold today,
     * then today's sales are reset. Averages that fall to almost nothing are reset to 0, which integer division
     * alone would never reach.
     */
    void updateDemand(int smoothingDays) {
        var resources = new LinkedHashSet<>(averageDemandMilli.keySet());
        resources.addAll(soldToday.keySet());
        for (ResourceLocation resource : resources) {
            long average = getAverageDemandMilli(resource);
            long target = Math.multiplyExact(soldToday.getOrDefault(resource, 0L), 1000L);
            long updated = average + (target - average) / smoothingDays;
            if (target == 0 && updated < smoothingDays) {
                updated = 0;
            }
            if (updated <= 0) {
                averageDemandMilli.remove(resource);
            } else {
                averageDemandMilli.put(resource, updated);
            }
        }
        soldToday.clear();
        onChange.run();
    }

    // --- Specialty ---

    public Specialty getSpecialty() {
        return specialty;
    }

    public void setSpecialty(Specialty specialty) {
        this.specialty = specialty;
        onChange.run();
    }

    public int getSpecialtyLevel() {
        return specialtyLevel;
    }

    /**
     * Raises the level if the new one is higher. A level never goes down on its own, so a village does not
     * lose its trades when a few citizens die or leave. Returns true if the level changed.
     */
    public fr.terresliees.population.Rank getRank() {
        return rank;
    }

    /** Raises the rank title; never lowers it. @return true if it changed */
    public boolean raiseRankTo(fr.terresliees.population.Rank newRank) {
        if (newRank.ordinal() <= rank.ordinal()) {
            return false;
        }
        rank = newRank;
        onChange.run();
        return true;
    }

    /** Forces the rank, up or down (debug only). */
    public void setRank(fr.terresliees.population.Rank newRank) {
        rank = newRank;
        onChange.run();
    }

    public boolean raiseLevelTo(int level) {
        int clamped = clampLevel(level);
        if (clamped <= specialtyLevel) {
            return false;
        }
        specialtyLevel = clamped;
        onChange.run();
        return true;
    }

    /** Forces the level, up or down (debug only). */
    public void setSpecialtyLevel(int level) {
        specialtyLevel = clampLevel(level);
        onChange.run();
    }

    public boolean isUnlocked(TradeTier tier) {
        return specialtyLevel >= tier.getRequiredLevel();
    }

    private static int clampLevel(int level) {
        return Math.clamp(level, SpecialtyRules.MIN_LEVEL, SpecialtyRules.MAX_LEVEL);
    }

    // --- Natural resources ---

    /** Read-only view of the natural resources, most abundant first. */
    public Map<ResourceLocation, Long> getNaturalResources() {
        return Collections.unmodifiableMap(naturalResources);
    }

    public boolean areResourcesAnalyzed() {
        return resourcesAnalyzed;
    }

    /** Stores the result of a resource analysis, sorted from the most to the least abundant. */
    public void setNaturalResources(Map<ResourceLocation, Long> resources) {
        naturalResources.clear();
        resources.entrySet().stream()
                .sorted(Map.Entry.<ResourceLocation, Long>comparingByValue().reversed())
                .forEach(entry -> naturalResources.put(entry.getKey(), entry.getValue()));
        resourcesAnalyzed = true;
        onChange.run();
    }

    // --- Saving and loading ---

    CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.put("id", id.save());
        tag.putString("name", name);
        tag.putLong("treasury", treasury);

        ListTag stockList = new ListTag();
        stocks.forEach((resource, amount) -> {
            CompoundTag entry = new CompoundTag();
            entry.putString("resource", resource.toString());
            entry.putLong("amount", amount);
            stockList.add(entry);
        });
        tag.put("stocks", stockList);

        ListTag productionList = new ListTag();
        productions.forEach(production -> productionList.add(production.save()));
        tag.put("productions", productionList);

        tag.putString("specialty", specialty.name());
        tag.putInt("specialtyLevel", specialtyLevel);
        tag.putString("rank", rank.name());

        ListTag naturalList = new ListTag();
        naturalResources.forEach((resource, abundance) -> {
            CompoundTag entry = new CompoundTag();
            entry.putString("resource", resource.toString());
            entry.putLong("abundance", abundance);
            naturalList.add(entry);
        });
        tag.put("naturalResources", naturalList);
        tag.putBoolean("resourcesAnalyzed", resourcesAnalyzed);
        tag.putLong("lastDayGdp", lastDayGdp);
        tag.putLong("lastDayTaxes", lastDayTaxes);
        tag.putBoolean("lastDayGdpChecked", lastDayGdpChecked);
        tag.putLong("lastDayProducerIncome", lastDayProducerIncome);
        tag.putLong("lastDayTreasuryMargin", lastDayTreasuryMargin);

        ListTag walletList = new ListTag();
        wallets.forEach((citizenId, money) -> {
            CompoundTag entry = new CompoundTag();
            entry.putInt("citizen", citizenId);
            entry.putLong("money", money);
            walletList.add(entry);
        });
        tag.put("wallets", walletList);
        tag.putLong("lastDaySalariesPaid", lastDaySalariesPaid);
        tag.putLong("lastDaySalariesUnpaid", lastDaySalariesUnpaid);
        tag.putLong("lastDayHouseholdPayments", lastDayHouseholdPayments);
        tag.putLong("lastDayProductionPurchases", lastDayProductionPurchases);
        if (governor != null) {
            tag.put("governor", governor.save());
        }
        CompoundTag birthDays = new CompoundTag();
        citizenBirthDays.forEach((id, day) -> birthDays.putLong(Integer.toString(id), day));
        tag.put("citizenBirthDays", birthDays);
        tag.putBoolean("citizenAgesTracked", citizenAgesTracked);
        if (wellbeing != null) {
            tag.put("wellbeing", wellbeing.save());
        }
        ListTag relationList = new ListTag();
        relations.forEach((other, value) -> {
            CompoundTag entry = new CompoundTag();
            entry.put("village", other.save());
            entry.putInt("value", value);
            relationList.add(entry);
        });
        tag.put("relations", relationList);
        tag.putBoolean("neighborsDiscovered", neighborsDiscovered);
        tag.putInt("population", population);
        if (!virtualProfile.isEmpty() || !virtualJobs.isEmpty()) {
            tag.putString("virtualProfile", virtualProfile);
            ListTag jobList = new ListTag(); // a list keeps the profile's order
            virtualJobs.forEach((job, count) -> {
                CompoundTag entry = new CompoundTag();
                entry.putString("job", job.toString());
                entry.putInt("count", count);
                entry.putInt("yield", virtualYields.getOrDefault(job, 100));
                jobList.add(entry);
            });
            tag.put("virtualJobs", jobList);
        }
        tag.putString("siteBiome", siteBiome);
        tag.putString("siteClimate", siteClimate);
        tag.putInt("farmingPercent", farmingPercent);
        tag.putLong("winterReserve", winterReserve);
        tag.putInt("producers", producers);
        if (project != null) {
            tag.put("project", project.save());
        }
        tag.putInt("foodSupplyPercent", foodSupplyPercent);
        if (mealsRecorded) {
            CompoundTag familiesTag = new CompoundTag();
            foodFamilyDays.forEach(familiesTag::putInt);
            tag.put("foodFamilyDays", familiesTag);
        }
        CompoundTag carryTag = new CompoundTag();
        consumptionCarry.forEach(carryTag::putLong);
        tag.put("consumptionCarry", carryTag);
        CompoundTag shortageTag = new CompoundTag();
        lastShortages.forEach(shortageTag::putLong);
        tag.put("lastShortages", shortageTag);
        ListTag migrationList = new ListTag();
        migrations.forEach(migration -> migrationList.add(migration.save()));
        tag.put("migrations", migrationList);
        ListTag journalList = new ListTag();
        journal.forEach(entry -> journalList.add(entry.save()));
        tag.put("journal", journalList);
        ListTag newsList = new ListTag();
        pendingNews.forEach(entry -> newsList.add(entry.save()));
        tag.put("pendingNews", newsList);
        CompoundTag shortageDaysTag = new CompoundTag();
        shortageDays.forEach(shortageDaysTag::putInt);
        tag.put("shortageDays", shortageDaysTag);
        tag.putBoolean("autonomous", autonomous);
        tag.putBoolean("delegated", delegated);
        if (center != null) {
            tag.putLong("center", center.asLong());
        }
        tag.putString("lastDecision", lastDecision);
        ListTag reputationList = new ListTag();
        playerReputations.forEach((player, value) -> {
            CompoundTag entry = new CompoundTag();
            entry.putUUID("player", player);
            entry.putInt("value", value);
            reputationList.add(entry);
        });
        tag.put("playerReputations", reputationList);
        tag.putInt("tradingPostLevel", tradingPostLevel);
        tag.putInt("merchantCapacity", merchantCapacity);
        ListTag credits = new ListTag();
        playerCredits.forEach((player, credit) -> {
            CompoundTag entry = new CompoundTag();
            entry.putUUID("player", player);
            entry.putLong("amount", credit);
            credits.add(entry);
        });
        tag.put("playerCredits", credits);
        ListTag purchases = new ListTag();
        playerPurchasesToday.forEach((player, amounts) -> amounts.forEach((resource, amount) -> {
            CompoundTag entry = new CompoundTag();
            entry.putUUID("player", player);
            entry.putString("resource", resource.toString());
            entry.putLong("amount", amount);
            purchases.add(entry);
        }));
        tag.put("playerPurchasesToday", purchases);
        tag.putLong("treasuryAtDayStart", treasuryAtDayStart);
        tag.put("soldToday", saveResourceAmounts(soldToday));
        tag.put("averageDemandMilli", saveResourceAmounts(averageDemandMilli));
        return tag;
    }

    private static void loadEntries(ListTag list, List<fr.terresliees.journal.JournalEntry> into) {
        for (int i = 0; i < list.size(); i++) {
            fr.terresliees.journal.JournalEntry entry = fr.terresliees.journal.JournalEntry.load(list.getCompound(i));
            if (entry != null) {
                into.add(entry);
            }
        }
    }

    static VillageEconomy load(CompoundTag tag, Runnable onChange) {
        // The name may be empty in data saved before names existed: EconomyData then picks one.
        VillageEconomy economy = new VillageEconomy(VillageId.load(tag.getCompound("id")), tag.getString("name"), onChange);
        economy.treasury = tag.getLong("treasury");

        for (Tag element : tag.getList("stocks", Tag.TAG_COMPOUND)) {
            CompoundTag entry = (CompoundTag) element;
            economy.stocks.put(ResourceLocation.parse(entry.getString("resource")), entry.getLong("amount"));
        }
        for (Tag element : tag.getList("productions", Tag.TAG_COMPOUND)) {
            economy.productions.add(Production.load((CompoundTag) element));
        }

        economy.specialty = Specialty.fromName(tag.getString("specialty"));
        // Missing (0) in data saved before step 4: clamped to level 1.
        economy.specialtyLevel = clampLevel(tag.getInt("specialtyLevel"));
        economy.rank = fr.terresliees.population.Rank.byName(tag.getString("rank"));

        for (Tag element : tag.getList("naturalResources", Tag.TAG_COMPOUND)) {
            CompoundTag entry = (CompoundTag) element;
            economy.naturalResources.put(ResourceLocation.parse(entry.getString("resource")), entry.getLong("abundance"));
        }
        // Missing in data saved before step 3: false, so the village is analysed the next time it is used.
        economy.resourcesAnalyzed = tag.getBoolean("resourcesAnalyzed");
        economy.lastDayGdp = tag.getLong("lastDayGdp");
        economy.lastDayTaxes = tag.getLong("lastDayTaxes");
        economy.lastDayGdpChecked = tag.getBoolean("lastDayGdpChecked");
        economy.lastDayProducerIncome = tag.getLong("lastDayProducerIncome");
        economy.lastDayTreasuryMargin = tag.getLong("lastDayTreasuryMargin");

        for (Tag element : tag.getList("wallets", Tag.TAG_COMPOUND)) {
            CompoundTag entry = (CompoundTag) element;
            economy.wallets.put(entry.getInt("citizen"), entry.getLong("money"));
        }
        economy.lastDaySalariesPaid = tag.getLong("lastDaySalariesPaid");
        economy.lastDaySalariesUnpaid = tag.getLong("lastDaySalariesUnpaid");
        economy.lastDayHouseholdPayments = tag.getLong("lastDayHouseholdPayments");
        economy.lastDayProductionPurchases = tag.getLong("lastDayProductionPurchases");
        if (tag.contains("governor")) {
            economy.governor = Governor.load(tag.getCompound("governor"));
        }
        CompoundTag birthDays = tag.getCompound("citizenBirthDays");
        for (String key : birthDays.getAllKeys()) {
            try {
                economy.citizenBirthDays.put(Integer.parseInt(key), birthDays.getLong(key));
            } catch (NumberFormatException e) {
                // not a citizen id: ignored
            }
        }
        economy.citizenAgesTracked = tag.getBoolean("citizenAgesTracked");
        if (tag.contains("wellbeing")) {
            economy.wellbeing = Wellbeing.load(tag.getCompound("wellbeing"));
        }
        for (Tag element : tag.getList("relations", Tag.TAG_COMPOUND)) {
            CompoundTag entry = (CompoundTag) element;
            economy.relations.put(VillageId.load(entry.getCompound("village")), entry.getInt("value"));
        }
        economy.neighborsDiscovered = tag.getBoolean("neighborsDiscovered");
        economy.population = tag.getInt("population");
        economy.virtualProfile = tag.getString("virtualProfile");
        economy.siteBiome = tag.getString("siteBiome");
        economy.siteClimate = tag.getString("siteClimate");
        economy.farmingPercent = tag.contains("farmingPercent") ? tag.getInt("farmingPercent") : 100;
        economy.winterReserve = tag.getLong("winterReserve");
        for (Tag element : tag.getList("virtualJobs", Tag.TAG_COMPOUND)) {
            CompoundTag entry = (CompoundTag) element;
            ResourceLocation job = ResourceLocation.tryParse(entry.getString("job"));
            if (job != null && entry.getInt("count") > 0) {
                economy.virtualJobs.put(job, entry.getInt("count"));
                if (entry.contains("yield") && entry.getInt("yield") != 100) { // absent from older saves
                    economy.virtualYields.put(job, entry.getInt("yield"));
                }
            }
        }
        economy.producers = tag.getInt("producers");
        economy.project = tag.contains("project") ? Project.load(tag.getCompound("project")) : null;
        economy.foodSupplyPercent = tag.contains("foodSupplyPercent") ? tag.getInt("foodSupplyPercent") : 100;
        economy.mealsRecorded = tag.contains("foodFamilyDays");
        CompoundTag familiesTag = tag.getCompound("foodFamilyDays");
        familiesTag.getAllKeys().forEach(key -> economy.foodFamilyDays.put(key, familiesTag.getInt(key)));
        CompoundTag carryTag = tag.getCompound("consumptionCarry");
        carryTag.getAllKeys().forEach(key -> economy.consumptionCarry.put(key, carryTag.getLong(key)));
        CompoundTag shortageTag = tag.getCompound("lastShortages");
        shortageTag.getAllKeys().forEach(key -> economy.lastShortages.put(key, shortageTag.getLong(key)));
        ListTag migrationList = tag.getList("migrations", Tag.TAG_COMPOUND);
        for (int i = 0; i < migrationList.size(); i++) {
            fr.terresliees.population.Migration migration = fr.terresliees.population.Migration.load(migrationList.getCompound(i));
            if (migration != null) {
                economy.migrations.add(migration);
            }
        }
        loadEntries(tag.getList("journal", Tag.TAG_COMPOUND), economy.journal);
        loadEntries(tag.getList("pendingNews", Tag.TAG_COMPOUND), economy.pendingNews);
        CompoundTag shortageDaysTag = tag.getCompound("shortageDays");
        shortageDaysTag.getAllKeys().forEach(key -> economy.shortageDays.put(key, shortageDaysTag.getInt(key)));
        // Saved before step 8: test villages are autonomous, colonies belong to players.
        economy.autonomous = tag.contains("autonomous") ? tag.getBoolean("autonomous") : !economy.getId().hasColony();
        economy.delegated = tag.getBoolean("delegated");
        if (tag.contains("center")) {
            economy.center = BlockPos.of(tag.getLong("center"));
        }
        economy.lastDecision = tag.getString("lastDecision");
        for (Tag element : tag.getList("playerReputations", Tag.TAG_COMPOUND)) {
            CompoundTag entry = (CompoundTag) element;
            economy.playerReputations.put(entry.getUUID("player"), entry.getInt("value"));
        }
        economy.tradingPostLevel = tag.getInt("tradingPostLevel");
        economy.merchantCapacity = tag.getInt("merchantCapacity");
        for (Tag element : tag.getList("playerCredits", Tag.TAG_COMPOUND)) {
            CompoundTag entry = (CompoundTag) element;
            economy.playerCredits.put(entry.getUUID("player"), entry.getLong("amount"));
        }
        for (Tag element : tag.getList("playerPurchasesToday", Tag.TAG_COMPOUND)) {
            CompoundTag entry = (CompoundTag) element;
            economy.playerPurchasesToday.computeIfAbsent(entry.getUUID("player"), id -> new LinkedHashMap<>())
                    .put(ResourceLocation.parse(entry.getString("resource")), entry.getLong("amount"));
        }
        economy.treasuryAtDayStart = tag.contains("treasuryAtDayStart") ? tag.getLong("treasuryAtDayStart") : -1;
        loadResourceAmounts(tag.getList("soldToday", Tag.TAG_COMPOUND), economy.soldToday);
        loadResourceAmounts(tag.getList("averageDemandMilli", Tag.TAG_COMPOUND), economy.averageDemandMilli);
        return economy;
    }

    private static ListTag saveResourceAmounts(Map<ResourceLocation, Long> amounts) {
        ListTag list = new ListTag();
        amounts.forEach((resource, amount) -> {
            CompoundTag entry = new CompoundTag();
            entry.putString("resource", resource.toString());
            entry.putLong("amount", amount);
            list.add(entry);
        });
        return list;
    }

    private static void loadResourceAmounts(ListTag list, Map<ResourceLocation, Long> into) {
        for (Tag element : list) {
            CompoundTag entry = (CompoundTag) element;
            into.put(ResourceLocation.parse(entry.getString("resource")), entry.getLong("amount"));
        }
    }

    private static void requireNotNegative(long amount) {
        if (amount < 0) {
            throw new IllegalArgumentException("Amount must not be negative: " + amount);
        }
    }
}
