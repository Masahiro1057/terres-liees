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
        treasury += amount;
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
        stocks.merge(resource, amount, Long::sum);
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

    // --- Specialty ---

    public Specialty getSpecialty() {
        return specialty;
    }

    public void setSpecialty(Specialty specialty) {
        this.specialty = specialty;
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
        return economy;
    }

    private static void requireNotNegative(long amount) {
        if (amount < 0) {
            throw new IllegalArgumentException("Amount must not be negative: " + amount);
        }
    }
}
