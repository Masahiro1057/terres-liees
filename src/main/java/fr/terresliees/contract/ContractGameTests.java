package fr.terresliees.contract;

import fr.terresliees.TerresLiees;
import fr.terresliees.diplomacy.RelationRules;
import fr.terresliees.economy.EconomyData;
import fr.terresliees.economy.VillageEconomy;
import fr.terresliees.economy.VillageId;
import fr.terresliees.economy.VillageTrade;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.Objects;

/**
 * GameTests of phase 3, step 7 (supply contracts). Default config: penalty 25%, -5 per day of default, broken after 3
 * defaults in a row (-15), +5 on completion, +1 per trade with at most +2 a day per pair, direct orders closed after
 * 10 days.
 */
@GameTestHolder(TerresLiees.MODID)
@PrefixGameTestTemplate(false)
public final class ContractGameTests {
    private static final String EMPTY = "empty";
    private static final ResourceLocation OAK = BuiltInRegistries.ITEM.getKey(Items.OAK_LOG);
    private static final ResourceLocation IRON = BuiltInRegistries.ITEM.getKey(Items.IRON_INGOT);

    private ContractGameTests() {
    }

    /** Seller and buyer test villages that know each other, with exactly the given treasuries. */
    private static VillageEconomy[] pair(EconomyData data, long sellerMoney, long buyerMoney) {
        VillageEconomy seller = data.createTestVillage(Level.OVERWORLD, "Vendeur");
        VillageEconomy buyer = data.createTestVillage(Level.OVERWORLD, "Acheteur");
        seller.withdraw(seller.getTreasury());
        buyer.withdraw(buyer.getTreasury());
        seller.deposit(sellerMoney);
        buyer.deposit(buyerMoney);
        RelationRules.meet(seller, buyer);
        return new VillageEconomy[] {seller, buyer};
    }

    /** One calendar day, as DailyEconomy runs it: new daily relation cap, then the contracts. */
    private static long nextDay(EconomyData data) {
        long today = data.nextCalendarDay();
        data.getAll().forEach(VillageEconomy::resetTradeRelationGains);
        ContractRules.runDay(data, today);
        return today;
    }

    @GameTest(template = EMPTY)
    public static void signingNeedsKnownPartnersWithoutEmbargo(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy[] v = pair(data, 100, 100);
        VillageEconomy stranger = data.createTestVillage(Level.OVERWORLD, "Inconnu");
        check(helper, ContractRules.SignStatus.SAME_VILLAGE,
                ContractRules.signContinuous(data, v[0], v[0], OAK, 10, 2, 5).status(), "same village");
        check(helper, ContractRules.SignStatus.STRANGERS,
                ContractRules.signContinuous(data, v[0], stranger, OAK, 10, 2, 5).status(), "strangers");
        check(helper, ContractRules.SignStatus.INVALID,
                ContractRules.signContinuous(data, v[0], v[1], OAK, 10, 2, 0).status(), "no duration");
        check(helper, ContractRules.SignStatus.INVALID,
                ContractRules.placeOrder(data, v[0], v[1], OAK, 0, 2).status(), "nothing ordered");
        RelationRules.set(v[0], v[1], -60);
        check(helper, ContractRules.SignStatus.EMBARGO,
                ContractRules.signContinuous(data, v[0], v[1], OAK, 10, 2, 5).status(), "embargo");
        RelationRules.set(v[0], v[1], 0);
        check(helper, ContractRules.SignStatus.OK,
                ContractRules.signContinuous(data, v[0], v[1], OAK, 10, 2, 5).status(), "signed");
        check(helper, 1, data.getContracts().size(), "one contract");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void continuousContractDeliversEveryDay(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy[] v = pair(data, 100, 100);
        v[0].addStock(OAK, 100);
        Contract contract = ContractRules.signContinuous(data, v[0], v[1], OAK, 10, 2, 3).contract();
        nextDay(data);
        nextDay(data);
        check(helper, 20L, v[1].getStock(OAK), "two days delivered");
        check(helper, 140L, v[0].getTreasury(), "seller paid 20 a day");
        check(helper, 60L, v[1].getTreasury(), "buyer paid");
        check(helper, 2, contract.daysDone(), "days done");
        nextDay(data);
        check(helper, 30L, v[1].getStock(OAK), "three days delivered");
        check(helper, false, data.getContract(contract.id()).isPresent(), "completed and removed");
        check(helper, 8, v[0].getRelation(v[1].getId()), "+1 per day of trade, +5 at the end");
        check(helper, 200L, v[0].getTreasury() + v[1].getTreasury(), "no money created");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void sellerDefaultsThenBreaks(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy[] v = pair(data, 100, 1000);
        v[0].addStock(OAK, 25);
        Contract contract = ContractRules.signContinuous(data, v[0], v[1], OAK, 10, 4, 10).contract();
        nextDay(data);
        nextDay(data);
        check(helper, 0, contract.consecutiveDefaults(), "two full days");
        nextDay(data); // 5 delivered, 5 missing: penalty 25% of 20 = 5
        check(helper, 25L, v[1].getStock(OAK), "everything the seller had");
        check(helper, 1, contract.consecutiveDefaults(), "partial delivery is a default");
        check(helper, 100L + 100 - 5, v[0].getTreasury(), "paid 100 for 25 logs, penalty 5");
        int before = v[0].getRelation(v[1].getId());
        nextDay(data); // nothing to deliver: penalty 25% of 40 = 10
        check(helper, before - 5, v[0].getRelation(v[1].getId()), "-5 per day of default");
        check(helper, 185L, v[0].getTreasury(), "second penalty");
        ContractRules.DayResult last = ContractRules.runOneDay(data, contract, data.nextCalendarDay());
        check(helper, ContractRules.End.BROKEN, last.end(), "broken after 3 defaults in a row");
        check(helper, before - 5 - 5 - 15, v[0].getRelation(v[1].getId()), "-15 when broken");
        check(helper, false, data.getContract(contract.id()).isPresent(), "removed");
        check(helper, 1100L, v[0].getTreasury() + v[1].getTreasury(), "no money created");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void penaltiesNeverMakeATreasuryNegative(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy[] v = pair(data, 0, 30);
        v[0].addStock(OAK, 100);
        Contract contract = ContractRules.signContinuous(data, v[0], v[1], OAK, 10, 4, 10).contract();
        ContractRules.DayResult day = ContractRules.runOneDay(data, contract, data.nextCalendarDay());
        check(helper, ContractRules.Fault.BUYER, day.fault(), "buyer cannot pay 40");
        check(helper, 0L, day.delivered(), "nothing delivered");
        check(helper, 10L, day.penaltyPaid(), "25% of 40");
        check(helper, 20L, v[1].getTreasury(), "buyer after the penalty");
        check(helper, 100L, v[0].getStock(OAK), "goods stayed");

        v[1].withdraw(17); // 3 left
        day = ContractRules.runOneDay(data, contract, data.nextCalendarDay());
        check(helper, 3L, day.penaltyPaid(), "only what the treasury holds");
        check(helper, 0L, v[1].getTreasury(), "never below zero");

        // A seller with no stock and no money pays nothing.
        EconomyData other = new EconomyData();
        VillageEconomy[] w = pair(other, 0, 1000);
        Contract empty = ContractRules.signContinuous(other, w[0], w[1], OAK, 10, 4, 10).contract();
        day = ContractRules.runOneDay(other, empty, other.nextCalendarDay());
        check(helper, ContractRules.Fault.SELLER, day.fault(), "seller has nothing");
        check(helper, 0L, w[0].getTreasury(), "seller treasury stays at zero");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void mutualExchangeSettlesOnlyTheDifference(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy[] v = pair(data, 100, 100);
        v[0].addStock(OAK, 100);
        v[1].addStock(IRON, 5);
        // A gives 10 oak at 3 (30), B gives 5 iron at 4 (20): B pays the difference, 10.
        Contract contract = ContractRules.signExchange(data, v[0], OAK, 10, 3, v[1], IRON, 5, 4, 5).contract();
        ContractRules.DayResult day = ContractRules.runOneDay(data, contract, data.nextCalendarDay());
        check(helper, ContractRules.Fault.NONE, day.fault(), "first day");
        check(helper, 10L, v[1].getStock(OAK), "oak to B");
        check(helper, 5L, v[0].getStock(IRON), "iron to A");
        check(helper, 110L, v[0].getTreasury(), "A receives the difference");
        check(helper, 90L, v[1].getTreasury(), "B pays the difference");

        // B has no iron left: nothing moves, B pays 25% of its 20.
        day = ContractRules.runOneDay(data, contract, data.nextCalendarDay());
        check(helper, ContractRules.Fault.BUYER, day.fault(), "B in default");
        check(helper, 10L, v[1].getStock(OAK), "all or nothing: no oak");
        check(helper, 115L, v[0].getTreasury(), "penalty 5 to A");
        check(helper, 200L, v[0].getTreasury() + v[1].getTreasury(), "no money created");

        // Both have their goods but B cannot pay the difference: B is in default on the difference.
        v[1].addStock(IRON, 5);
        v[1].withdraw(v[1].getTreasury());
        v[1].deposit(4);
        day = ContractRules.runOneDay(data, contract, data.nextCalendarDay());
        check(helper, ContractRules.Fault.BUYER, day.fault(), "difference not paid");
        check(helper, 2L, day.penaltyPaid(), "25% of the difference 10, rounded down");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void merchantPlacesLimitContinuousContracts(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy seller = data.getOrCreate(new VillageId(Level.OVERWORLD, 1));
        VillageEconomy buyer = data.getOrCreate(new VillageId(Level.OVERWORLD, 2));
        RelationRules.meet(seller, buyer);
        buyer.setTradingPost(1, 1);
        check(helper, ContractRules.SignStatus.OK,
                ContractRules.signContinuous(data, seller, buyer, OAK, 1, 1, 5).status(), "first place");
        check(helper, ContractRules.SignStatus.NO_PLACE_BUYER,
                ContractRules.signContinuous(data, seller, buyer, OAK, 1, 1, 5).status(), "no place left");
        check(helper, ContractRules.SignStatus.OK,
                ContractRules.placeOrder(data, seller, buyer, OAK, 5, 1).status(), "a direct order takes no place");
        buyer.setTradingPost(2, 3);
        check(helper, ContractRules.SignStatus.NO_PLACE_SELLER,
                ContractRules.signExchange(data, seller, OAK, 1, 1, buyer, IRON, 1, 1, 5).status(),
                "an exchange needs a place at both trading posts");
        seller.setTradingPost(1, 1);
        check(helper, ContractRules.SignStatus.OK,
                ContractRules.signExchange(data, seller, OAK, 1, 1, buyer, IRON, 1, 1, 5).status(), "exchange signed");
        check(helper, 2, ContractRules.placesUsed(data, buyer.getId()), "buyer: contract + exchange");
        check(helper, 1, ContractRules.placesUsed(data, seller.getId()), "seller: the exchange");

        // Test villages are never limited.
        VillageEconomy[] v = pair(data, 100, 100);
        for (int i = 0; i < 5; i++) {
            check(helper, ContractRules.SignStatus.OK,
                    ContractRules.signContinuous(data, v[0], v[1], OAK, 1, 1, 5).status(), "test village " + i);
        }
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void directOrderKeepsContractStock(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy[] v = pair(data, 1000, 1000);
        v[0].addStock(OAK, 30);
        ContractRules.signContinuous(data, v[0], v[1], OAK, 10, 1, 100);
        Contract order = ContractRules.placeOrder(data, v[0], v[1], OAK, 50, 2).contract();
        check(helper, 20L, order.delivered(), "at once, all but the 10 reserved for the contract");
        check(helper, 10L, v[0].getStock(OAK), "the contract's 10 are left");

        v[0].addStock(OAK, 30); // 40: the contract takes 10, 10 stay reserved, 20 go to the order
        nextDay(data);
        check(helper, 40L, order.delivered(), "second delivery");
        v[0].addStock(OAK, 100);
        nextDay(data);
        check(helper, false, data.getContract(order.id()).isPresent(), "complete and closed");
        check(helper, 1, data.getContracts().size(), "the continuous contract goes on");

        // An order nobody can serve is closed after 10 days, without penalty.
        EconomyData other = new EconomyData();
        VillageEconomy[] w = pair(other, 100, 100);
        Contract stuck = ContractRules.placeOrder(other, w[0], w[1], OAK, 5, 2).contract();
        ContractRules.DayResult day = null;
        for (int i = 0; i < 10; i++) {
            day = ContractRules.runOneDay(other, stuck, other.nextCalendarDay());
        }
        check(helper, ContractRules.End.EXPIRED, day.end(), "expired");
        check(helper, 200L, w[0].getTreasury() + w[1].getTreasury(), "no money moved");
        check(helper, 100L, w[0].getTreasury(), "no penalty");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void relationGainFromTradesIsCappedPerDay(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy[] v = pair(data, 1000, 1000);
        v[0].addStock(OAK, 100);
        for (int i = 0; i < 5; i++) {
            VillageTrade.trade(v[0], v[1], OAK, 1, 1);
        }
        check(helper, 2, v[1].getRelation(v[0].getId()), "at most +2 a day");
        data.getAll().forEach(VillageEconomy::resetTradeRelationGains);
        VillageTrade.trade(v[1], v[0], OAK, 1, 1);
        check(helper, 3, v[0].getRelation(v[1].getId()), "a new day, both directions share the cap");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void cancellingCountsAsABreach(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy[] v = pair(data, 100, 100);
        VillageEconomy stranger = data.createTestVillage(Level.OVERWORLD, "Inconnu");
        Contract contract = ContractRules.signContinuous(data, v[0], v[1], OAK, 1, 1, 5).contract();
        check(helper, false, ContractRules.cancel(data, contract.id(), stranger.getId()), "not a party");
        check(helper, true, ContractRules.cancel(data, contract.id(), v[1].getId()), "cancelled by the buyer");
        check(helper, -15, v[0].getRelation(v[1].getId()), "-15");
        check(helper, false, data.getContract(contract.id()).isPresent(), "removed");

        Contract second = ContractRules.signContinuous(data, v[0], v[1], OAK, 1, 1, 5).contract();
        data.remove(v[1].getId());
        check(helper, false, data.getContract(second.id()).isPresent(), "a removed village takes its contracts");
        helper.succeed();
    }

    private static void check(GameTestHelper helper, Object expected, Object actual, String what) {
        if (!Objects.equals(expected, actual)) {
            helper.fail(what + ": expected " + expected + ", got " + actual);
        }
    }
}
