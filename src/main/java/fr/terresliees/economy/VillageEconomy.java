package fr.terresliees.economy;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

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
    /**
     * What the land around the village offers (not what it has in stock): resource id -> abundance,
     * an estimated number of blocks (or of blocks of area, for biome resources). Filled once by {@link ResourceAnalyzer}.
     */
    private final Map<ResourceLocation, Long> naturalResources = new LinkedHashMap<>();
    private boolean resourcesAnalyzed;
    /** GDP and taxes of the last processed day (phase 2, step 7). */
    private long lastDayGdp;
    private long lastDayTaxes;
    /** Virtual wallet of each citizen (MineColonies citizen id -> money). Empty wallets are not stored. */
    private final Map<Integer, Long> wallets = new LinkedHashMap<>();
    /** Salaries of the last processed day (phase 2, step 8). */
    private long lastDaySalariesPaid;
    private long lastDaySalariesUnpaid;
    /** Rent, food and spending paid back to the treasury by the citizens on the last processed day. */
    private long lastDayHouseholdPayments;
    /** Part of the salaries paid to producers for their goods, at the domestic price (step 9). */
    private long lastDayProductionPurchases;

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
        return tag;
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

        for (Tag element : tag.getList("naturalResources", Tag.TAG_COMPOUND)) {
            CompoundTag entry = (CompoundTag) element;
            economy.naturalResources.put(ResourceLocation.parse(entry.getString("resource")), entry.getLong("abundance"));
        }
        // Missing in data saved before step 3: false, so the village is analysed the next time it is used.
        economy.resourcesAnalyzed = tag.getBoolean("resourcesAnalyzed");
        economy.lastDayGdp = tag.getLong("lastDayGdp");
        economy.lastDayTaxes = tag.getLong("lastDayTaxes");

        for (Tag element : tag.getList("wallets", Tag.TAG_COMPOUND)) {
            CompoundTag entry = (CompoundTag) element;
            economy.wallets.put(entry.getInt("citizen"), entry.getLong("money"));
        }
        economy.lastDaySalariesPaid = tag.getLong("lastDaySalariesPaid");
        economy.lastDaySalariesUnpaid = tag.getLong("lastDaySalariesUnpaid");
        economy.lastDayHouseholdPayments = tag.getLong("lastDayHouseholdPayments");
        economy.lastDayProductionPurchases = tag.getLong("lastDayProductionPurchases");
        return economy;
    }

    private static void requireNotNegative(long amount) {
        if (amount < 0) {
            throw new IllegalArgumentException("Amount must not be negative: " + amount);
        }
    }
}
