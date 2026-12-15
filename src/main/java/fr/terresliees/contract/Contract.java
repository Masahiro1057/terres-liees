package fr.terresliees.contract;

import fr.terresliees.economy.VillageId;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;

/**
 * A supply contract between two villages (phase 3, step 7), held by EconomyData.
 * <ul>
 *   <li>CONTINUOUS: the seller delivers {@code amount} of {@code resource} at {@code unitPrice} every day for
 *       {@code durationDays} days. If {@code counterResource} is set, it is a mutual exchange: the buyer also gives
 *       {@code counterAmount} of {@code counterResource} at {@code counterUnitPrice} every day, and only the difference
 *       of value is paid.</li>
 *   <li>DIRECT: the seller delivers {@code amount} in total, as soon as it can; {@code delivered} counts it.</li>
 * </ul>
 * Prices are fixed when the contract is signed. Only ContractRules changes a contract.
 */
public final class Contract {
    private final int id;
    private final ContractType type;
    private final VillageId seller;
    private final VillageId buyer;
    private final ResourceLocation resource;
    private final long amount;
    private final long unitPrice;
    private final ResourceLocation counterResource;
    private final long counterAmount;
    private final long counterUnitPrice;
    private final long startDay;
    private final int durationDays;
    int daysDone;
    long delivered;
    int consecutiveDefaults;
    int totalDefaults;

    Contract(int id, ContractType type, VillageId seller, VillageId buyer, ResourceLocation resource, long amount,
             long unitPrice, ResourceLocation counterResource, long counterAmount, long counterUnitPrice,
             long startDay, int durationDays) {
        this.id = id;
        this.type = type;
        this.seller = seller;
        this.buyer = buyer;
        this.resource = resource;
        this.amount = amount;
        this.unitPrice = unitPrice;
        this.counterResource = counterResource;
        this.counterAmount = counterAmount;
        this.counterUnitPrice = counterUnitPrice;
        this.startDay = startDay;
        this.durationDays = durationDays;
    }

    public int id() {
        return id;
    }

    public ContractType type() {
        return type;
    }

    public VillageId seller() {
        return seller;
    }

    public VillageId buyer() {
        return buyer;
    }

    public ResourceLocation resource() {
        return resource;
    }

    /** Per day for a continuous contract, in total for a direct order. */
    public long amount() {
        return amount;
    }

    public long unitPrice() {
        return unitPrice;
    }

    /** What the buyer gives back in a mutual exchange, or null. */
    public ResourceLocation counterResource() {
        return counterResource;
    }

    public long counterAmount() {
        return counterAmount;
    }

    public long counterUnitPrice() {
        return counterUnitPrice;
    }

    public boolean isMutual() {
        return counterResource != null;
    }

    public long startDay() {
        return startDay;
    }

    public int durationDays() {
        return durationDays;
    }

    public int daysDone() {
        return daysDone;
    }

    /** Units delivered so far (direct orders). */
    public long delivered() {
        return delivered;
    }

    public int consecutiveDefaults() {
        return consecutiveDefaults;
    }

    public int totalDefaults() {
        return totalDefaults;
    }

    public boolean involves(VillageId village) {
        return seller.equals(village) || buyer.equals(village);
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("id", id);
        tag.putString("type", type.name());
        tag.put("seller", seller.save());
        tag.put("buyer", buyer.save());
        tag.putString("resource", resource.toString());
        tag.putLong("amount", amount);
        tag.putLong("unitPrice", unitPrice);
        if (counterResource != null) {
            tag.putString("counterResource", counterResource.toString());
            tag.putLong("counterAmount", counterAmount);
            tag.putLong("counterUnitPrice", counterUnitPrice);
        }
        tag.putLong("startDay", startDay);
        tag.putInt("durationDays", durationDays);
        tag.putInt("daysDone", daysDone);
        tag.putLong("delivered", delivered);
        tag.putInt("consecutiveDefaults", consecutiveDefaults);
        tag.putInt("totalDefaults", totalDefaults);
        return tag;
    }

    /** Reads a saved contract, or returns null if it cannot be read (unknown type or resource). */
    public static Contract load(CompoundTag tag) {
        ContractType type;
        try {
            type = ContractType.valueOf(tag.getString("type"));
        } catch (IllegalArgumentException e) {
            return null;
        }
        ResourceLocation resource = ResourceLocation.tryParse(tag.getString("resource"));
        if (resource == null) {
            return null;
        }
        ResourceLocation counter = tag.contains("counterResource")
                ? ResourceLocation.tryParse(tag.getString("counterResource")) : null;
        Contract contract = new Contract(tag.getInt("id"), type, VillageId.load(tag.getCompound("seller")),
                VillageId.load(tag.getCompound("buyer")), resource, tag.getLong("amount"), tag.getLong("unitPrice"),
                counter, tag.getLong("counterAmount"), tag.getLong("counterUnitPrice"), tag.getLong("startDay"),
                tag.getInt("durationDays"));
        contract.daysDone = tag.getInt("daysDone");
        contract.delivered = tag.getLong("delivered");
        contract.consecutiveDefaults = tag.getInt("consecutiveDefaults");
        contract.totalDefaults = tag.getInt("totalDefaults");
        return contract;
    }
}
