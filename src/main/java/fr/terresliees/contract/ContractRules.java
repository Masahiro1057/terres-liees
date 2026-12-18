package fr.terresliees.contract;

import fr.terresliees.Config;
import fr.terresliees.TerresLiees;
import fr.terresliees.diplomacy.RelationRules;
import fr.terresliees.economy.EconomyData;
import fr.terresliees.economy.VillageEconomy;
import fr.terresliees.economy.VillageId;
import fr.terresliees.economy.VillageTrade;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/**
 * Supply contracts between villages (phase 3, step 7). Goods and money only move through VillageTrade (trade, swap,
 * payPenalty), so no money is created and no treasury goes below zero. All values are in the config (section
 * contracts). Contracts are run once per calendar day by {@link #runDay}: continuous contracts first, then direct
 * orders.
 */
public final class ContractRules {

    /** Why a contract could not be signed. */
    public enum SignStatus {
        OK,
        SAME_VILLAGE,
        /** The two villages do not know each other. */
        STRANGERS,
        /** Embargo or conflict between them. */
        EMBARGO,
        INVALID,
        /** No free merchant place at the buyer's trading post. */
        NO_PLACE_BUYER,
        /** No free merchant place at the seller's trading post (mutual exchange). */
        NO_PLACE_SELLER
    }

    public record SignResult(SignStatus status, Contract contract) {
    }

    /** Who failed on a day of a contract. */
    public enum Fault {
        NONE,
        SELLER,
        BUYER,
        BOTH
    }

    /** How a contract ended, or STILL_RUNNING. */
    public enum End {
        STILL_RUNNING,
        COMPLETED,
        /** Too many days of default in a row. */
        BROKEN,
        /** Embargo or conflict between the parties: ended without penalty. */
        EMBARGO,
        /** A direct order not fully delivered in time: closed without penalty. */
        EXPIRED,
        /** One of the villages no longer exists. */
        GONE
    }

    /** What happened on one day of a contract. */
    public record DayResult(long delivered, Fault fault, long penaltyPaid, End end) {
    }

    private ContractRules() {
    }

    // --- Signing ---

    /** A one-way continuous contract: the seller delivers amountPerDay of resource every day for the given days. */
    public static SignResult signContinuous(EconomyData data, VillageEconomy seller, VillageEconomy buyer,
                                            ResourceLocation resource, long amountPerDay, long unitPrice, int days) {
        return sign(data, ContractType.CONTINUOUS, seller, buyer, resource, amountPerDay, unitPrice, null, 0, 0, days);
    }

    /**
     * A mutual exchange: every day for the given days, a gives amountA of resourceA (at priceA each) and b gives
     * amountB of resourceB (at priceB each); only the difference of value is paid. Takes a merchant place at each
     * trading post.
     */
    public static SignResult signExchange(EconomyData data, VillageEconomy a, ResourceLocation resourceA, long amountA,
                                          long priceA, VillageEconomy b, ResourceLocation resourceB, long amountB,
                                          long priceB, int days) {
        if (resourceB == null || amountB <= 0 || priceB < 0) {
            return new SignResult(SignStatus.INVALID, null);
        }
        return sign(data, ContractType.CONTINUOUS, a, b, resourceA, amountA, priceA, resourceB, amountB, priceB, days);
    }

    /**
     * A direct order of totalAmount units: delivered right now as far as possible, then every day until complete
     * (or until contracts.directOrderMaxDays have passed). Takes no merchant place.
     *
     * @return the result; the order is already gone from the contracts if it was completed at once
     */
    public static SignResult placeOrder(EconomyData data, VillageEconomy seller, VillageEconomy buyer,
                                        ResourceLocation resource, long totalAmount, long unitPrice) {
        SignResult result = sign(data, ContractType.DIRECT, seller, buyer, resource, totalAmount, unitPrice, null, 0, 0, 0);
        if (result.status() == SignStatus.OK) {
            DayResult day = runDirect(data, result.contract(), seller, buyer, data.getCalendarDay());
            data.setDirty();
            if (day.end() != End.STILL_RUNNING) {
                data.removeContract(result.contract().id());
                ContractJournal.ended(result.contract(), seller, buyer, day.end()); // step 12
            }
        }
        return result;
    }

    private static SignResult sign(EconomyData data, ContractType type, VillageEconomy seller, VillageEconomy buyer,
                                   ResourceLocation resource, long amount, long unitPrice, ResourceLocation counter,
                                   long counterAmount, long counterPrice, int days) {
        if (seller.getId().equals(buyer.getId())) {
            return new SignResult(SignStatus.SAME_VILLAGE, null);
        }
        if (resource == null || amount <= 0 || unitPrice < 0 || (type == ContractType.CONTINUOUS && days <= 0)) {
            return new SignResult(SignStatus.INVALID, null);
        }
        if (!seller.knows(buyer.getId())) {
            return new SignResult(SignStatus.STRANGERS, null);
        }
        if (RelationRules.tradeBlocked(seller, buyer)) {
            return new SignResult(SignStatus.EMBARGO, null);
        }
        if (type == ContractType.CONTINUOUS) {
            if (!hasFreePlace(data, buyer)) {
                return new SignResult(SignStatus.NO_PLACE_BUYER, null);
            }
            if (counter != null && !hasFreePlace(data, seller)) {
                return new SignResult(SignStatus.NO_PLACE_SELLER, null);
            }
        }
        Contract contract = new Contract(data.nextContractId(), type, seller.getId(), buyer.getId(), resource, amount,
                unitPrice, counter, counterAmount, counterPrice, data.getCalendarDay(), days);
        data.putContract(contract);
        if (type == ContractType.CONTINUOUS) {
            ContractJournal.signed(contract, seller, buyer); // step 12
        }
        return new SignResult(SignStatus.OK, contract);
    }

    // --- Merchant places and reserved stock ---

    /**
     * Merchant places the village's contracts take: one per one-way continuous contract where it buys, one per mutual
     * exchange it is part of. Direct orders take none.
     */
    public static int placesUsed(EconomyData data, VillageId village) {
        int used = 0;
        for (Contract contract : data.getContracts()) {
            if (contract.type() != ContractType.CONTINUOUS) {
                continue;
            }
            if (contract.buyer().equals(village) || (contract.isMutual() && contract.seller().equals(village))) {
                used++;
            }
        }
        return used;
    }

    /** True if the village can take one more continuous contract (always for test villages, or if not required). */
    public static boolean hasFreePlace(EconomyData data, VillageEconomy village) {
        if (!Config.CONTRACT_REQUIRE_MERCHANT_SLOT.getAsBoolean() || village.getId().isTest()) {
            return true;
        }
        return placesUsed(data, village.getId()) < village.getMerchantCapacity();
    }

    /** Units of the resource the village must deliver each day for its continuous contracts: direct orders keep it. */
    public static long reservedStock(EconomyData data, VillageId village, ResourceLocation resource) {
        long reserved = 0;
        for (Contract contract : data.getContracts()) {
            if (contract.type() != ContractType.CONTINUOUS) {
                continue;
            }
            if (contract.seller().equals(village) && contract.resource().equals(resource)) {
                reserved += contract.amount();
            }
            if (contract.isMutual() && contract.buyer().equals(village) && contract.counterResource().equals(resource)) {
                reserved += contract.counterAmount();
            }
        }
        return reserved;
    }

    // --- Running ---

    /** Runs one calendar day of every contract: continuous ones first, then direct orders. Ended contracts are removed. */
    public static void runDay(EconomyData data, long today) {
        List<Contract> continuous = new ArrayList<>();
        List<Contract> direct = new ArrayList<>();
        for (Contract contract : data.getContracts()) {
            (contract.type() == ContractType.CONTINUOUS ? continuous : direct).add(contract);
        }
        for (Contract contract : continuous) {
            runOneDay(data, contract, today);
        }
        for (Contract contract : direct) {
            runOneDay(data, contract, today);
        }
    }

    /** Runs one day of one contract, removes it if it ended, and returns what happened. */
    public static DayResult runOneDay(EconomyData data, Contract contract, long today) {
        VillageEconomy seller = data.get(contract.seller()).orElse(null);
        VillageEconomy buyer = data.get(contract.buyer()).orElse(null);
        DayResult result;
        if (seller == null || buyer == null) {
            result = new DayResult(0, Fault.NONE, 0, End.GONE);
        } else if (RelationRules.tradeBlocked(seller, buyer)) {
            result = new DayResult(0, Fault.NONE, 0, End.EMBARGO);
        } else if (contract.type() == ContractType.DIRECT) {
            result = runDirect(data, contract, seller, buyer, today);
        } else if (contract.isMutual()) {
            result = runExchange(contract, seller, buyer);
        } else {
            result = runContinuous(contract, seller, buyer);
        }
        if (result.fault() != Fault.NONE) {
            ContractJournal.defaulted(contract, seller, buyer, result); // step 12
        }
        if (result.end() != End.STILL_RUNNING) {
            ContractJournal.ended(contract, seller, buyer, result.end());
            data.removeContract(contract.id());
            TerresLiees.LOGGER.info("Contract {} ({} -> {}, {}) ended: {}", contract.id(),
                    seller == null ? contract.seller() : seller.getName(), buyer == null ? contract.buyer() : buyer.getName(),
                    contract.resource(), result.end());
        }
        data.setDirty();
        return result;
    }

    /**
     * One day of a one-way continuous contract. The seller delivers what it has, up to the daily amount. If the
     * buyer cannot pay for what can be delivered, nothing moves and the buyer is in default; if the seller delivers
     * less than the daily amount, it is in default for the missing part. The party in default pays a penalty
     * (contracts.penaltyPercent of the value missed, at most its treasury) and the relation loses points.
     */
    private static DayResult runContinuous(Contract contract, VillageEconomy seller, VillageEconomy buyer) {
        long price = contract.unitPrice();
        long deliverable = Math.min(contract.amount(), seller.getStock(contract.resource()));
        Fault fault;
        long delivered = 0;
        long penalty;
        if (deliverable > 0 && buyer.getTreasury() < multiply(deliverable, price)) {
            fault = Fault.BUYER;
            penalty = VillageTrade.payPenalty(buyer, seller, penalty(multiply(contract.amount(), price)));
        } else {
            if (deliverable > 0 && VillageTrade.trade(seller, buyer, contract.resource(), deliverable, price)
                    == VillageTrade.Result.SUCCESS) {
                delivered = deliverable;
            }
            if (delivered < contract.amount()) {
                fault = Fault.SELLER;
                penalty = VillageTrade.payPenalty(seller, buyer, penalty(multiply(contract.amount() - delivered, price)));
            } else {
                fault = Fault.NONE;
                penalty = 0;
            }
        }
        return endOfContinuousDay(contract, seller, buyer, delivered, fault, penalty);
    }

    /**
     * One day of a mutual exchange, all or nothing: both stocks and the payment of the difference must be there.
     * Otherwise nothing moves and each party at fault pays the penalty on what it failed to give (its goods, or
     * the difference it could not pay).
     */
    private static DayResult runExchange(Contract contract, VillageEconomy a, VillageEconomy b) {
        long valueA = multiply(contract.amount(), contract.unitPrice());
        long valueB = multiply(contract.counterAmount(), contract.counterUnitPrice());
        VillageTrade.Result result = VillageTrade.swap(a, contract.resource(), contract.amount(), valueA,
                b, contract.counterResource(), contract.counterAmount(), valueB);
        if (result == VillageTrade.Result.SUCCESS) {
            return endOfContinuousDay(contract, a, b, contract.amount(), Fault.NONE, 0);
        }
        boolean aShort = a.getStock(contract.resource()) < contract.amount();
        boolean bShort = b.getStock(contract.counterResource()) < contract.counterAmount();
        long difference = Math.abs(valueA - valueB);
        if (!aShort && !bShort) {
            // Only the payment of the difference is missing.
            if (valueA >= valueB) {
                bShort = true;
                valueB = difference;
            } else {
                aShort = true;
                valueA = difference;
            }
        }
        long penalty = 0;
        if (aShort) {
            penalty += VillageTrade.payPenalty(a, b, penalty(valueA));
        }
        if (bShort) {
            penalty += VillageTrade.payPenalty(b, a, penalty(valueB));
        }
        Fault fault = aShort && bShort ? Fault.BOTH : aShort ? Fault.SELLER : Fault.BUYER;
        return endOfContinuousDay(contract, a, b, 0, fault, penalty);
    }

    private static DayResult endOfContinuousDay(Contract contract, VillageEconomy seller, VillageEconomy buyer,
                                                long delivered, Fault fault, long penalty) {
        contract.daysDone++;
        contract.delivered += delivered;
        if (fault != Fault.NONE) {
            contract.consecutiveDefaults++;
            contract.totalDefaults++;
            RelationRules.change(seller, buyer, -Config.CONTRACT_DEFAULT_RELATION_LOSS.getAsInt());
        } else {
            contract.consecutiveDefaults = 0;
        }
        End end = End.STILL_RUNNING;
        if (contract.consecutiveDefaults >= Config.CONTRACT_MAX_CONSECUTIVE_DEFAULTS.getAsInt()) {
            RelationRules.change(seller, buyer, -Config.CONTRACT_BREACH_RELATION_LOSS.getAsInt());
            end = End.BROKEN;
        } else if (contract.daysDone >= contract.durationDays()) {
            RelationRules.change(seller, buyer, Config.CONTRACT_COMPLETION_RELATION_GAIN.getAsInt());
            end = End.COMPLETED;
        }
        return new DayResult(delivered, fault, penalty, end);
    }

    /**
     * One day of a direct order: delivers as much of the rest as the seller can spare (its stock minus what its
     * continuous contracts need each day) and the buyer can pay. Closed when complete, or without penalty when
     * contracts.directOrderMaxDays have passed.
     */
    private static DayResult runDirect(EconomyData data, Contract contract, VillageEconomy seller, VillageEconomy buyer,
                                       long today) {
        long remaining = contract.amount() - contract.delivered();
        long spare = Math.max(0, seller.getStock(contract.resource())
                - reservedStock(data, seller.getId(), contract.resource()));
        long affordable = contract.unitPrice() == 0 ? remaining : buyer.getTreasury() / contract.unitPrice();
        long units = Math.min(remaining, Math.min(spare, affordable));
        long delivered = 0;
        if (units > 0 && VillageTrade.trade(seller, buyer, contract.resource(), units, contract.unitPrice())
                == VillageTrade.Result.SUCCESS) {
            delivered = units;
            contract.delivered += units;
        }
        End end = End.STILL_RUNNING;
        if (contract.delivered() >= contract.amount()) {
            end = End.COMPLETED;
        } else if (today - contract.startDay() >= Config.DIRECT_ORDER_MAX_DAYS.getAsInt()) {
            end = End.EXPIRED;
        }
        return new DayResult(delivered, Fault.NONE, 0, end);
    }

    // --- Cancelling ---

    /**
     * One of the parties cancels a contract: it ends now, and it counts as a breach (the relation loses
     * contracts.breachRelationLoss points). Returns false if the contract does not exist or the village is not a party.
     */
    public static boolean cancel(EconomyData data, int contractId, VillageId by) {
        Contract contract = data.getContract(contractId).orElse(null);
        if (contract == null || !contract.involves(by)) {
            return false;
        }
        data.removeContract(contractId);
        VillageEconomy seller = data.get(contract.seller()).orElse(null);
        VillageEconomy buyer = data.get(contract.buyer()).orElse(null);
        ContractJournal.cancelled(contract, seller, buyer, data.get(by).orElse(null)); // step 12
        if (seller != null && buyer != null) {
            RelationRules.change(seller, buyer, -Config.CONTRACT_BREACH_RELATION_LOSS.getAsInt());
        }
        return true;
    }

    // --- Helpers ---

    /** contracts.penaltyPercent of a value, rounded down. */
    public static long penalty(long value) {
        return multiply(value, Config.CONTRACT_PENALTY_PERCENT.getAsInt()) / 100;
    }

    /** Multiplication that saturates instead of overflowing (amounts this large fail the checks anyway). */
    private static long multiply(long a, long b) {
        try {
            return Math.multiplyExact(a, b);
        } catch (ArithmeticException e) {
            return Long.MAX_VALUE;
        }
    }
}
