package fr.terresliees.governor;

import fr.terresliees.TerresLiees;
import fr.terresliees.contract.ContractRules;
import fr.terresliees.diplomacy.RelationRules;
import fr.terresliees.economy.EconomyData;
import fr.terresliees.economy.PriceRules;
import fr.terresliees.economy.VillageEconomy;
import fr.terresliees.economy.VillageId;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static fr.terresliees.governor.NeedsGameTests.BREAD;
import static fr.terresliees.governor.NeedsGameTests.IRON;
import static fr.terresliees.governor.NeedsGameTests.OAK;
import static fr.terresliees.governor.NeedsGameTests.check;

/**
 * GameTests of phase 3, step 8b (governors' decisions). Default config: needs food 3, logs 2, tools 0.2 per
 * inhabitant; small deficit 16; contracts 20 days at prudence 0, 5 at prudence 100; cautious with neutrals: 5 days,
 * 50% of the amount.
 */
@GameTestHolder(TerresLiees.MODID)
@PrefixGameTestTemplate(false)
public final class DecisionGameTests {
    private static final String EMPTY = "empty";

    private DecisionGameTests() {
    }

    /** Sets the governor: loyal with (50, 0, 50), cautious with (0, 80, 50), opportunist with (80, 0, 0). */
    private static VillageEconomy govern(VillageEconomy village, int ambition, int prudence, int generosity, Priority priority) {
        village.setGovernor(village.getGovernor().withTrait(Trait.AMBITION, ambition).withTrait(Trait.PRUDENCE, prudence)
                .withTrait(Trait.GENEROSITY, generosity).withPriority(priority));
        return village;
    }

    /** An autonomous test village with a loyal, imprudent governor of the power priority. */
    private static VillageEconomy village(EconomyData data, String name, int population) {
        return govern(NeedsGameTests.village(data, name, population, 0), 50, 0, 50, Priority.POWER);
    }

    @GameTest(template = EMPTY)
    public static void aLargeNeedGivesAContinuousContract(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy buyer = village(data, "Affamé", 10);
        VillageEconomy seller = village(data, "Grenier", 0);
        seller.addStock(BREAD, 200);
        RelationRules.meet(buyer, seller);
        GovernorDecisions.Decision decision = GovernorDecisions.decide(data, buyer);
        Proposal proposal = decision.proposal();
        check(helper, Proposal.Kind.CONTINUOUS, proposal.kind(), "30 of food missing: continuous");
        check(helper, 20, proposal.days(), "20 days at prudence 0");
        check(helper, 2L, proposal.amount(), "30 / 20 a day, rounded up");
        check(helper, true, proposal.unitPrice() >= PriceRules.domesticPrice(seller, BREAD)
                && proposal.unitPrice() <= PriceRules.exportPrice(seller, BREAD), "between domestic and export prices");
        check(helper, GovernorDecisions.Answer.ACCEPTED, decision.answer(), "the seller agrees");
        check(helper, 1, data.getContracts().size(), "signed");
        check(helper, true, decision.contract().buyer().equals(buyer.getId()), "the hungry village buys");
        check(helper, false, buyer.getLastDecision().isEmpty(), "recorded for the info command");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void aSmallNeedGivesADirectOrder(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy buyer = village(data, "Hameau", 3);
        VillageEconomy seller = village(data, "Grenier", 0);
        seller.addStock(BREAD, 200);
        RelationRules.meet(buyer, seller);
        GovernorDecisions.Decision decision = GovernorDecisions.decide(data, buyer);
        check(helper, Proposal.Kind.DIRECT, decision.proposal().kind(), "9 of food missing: direct order");
        check(helper, GovernorDecisions.Answer.ACCEPTED, decision.answer(), "accepted");
        check(helper, 9L, buyer.getStock(BREAD), "delivered at once");
        check(helper, 0, data.getContracts().size(), "complete, nothing left");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void crossedNeedsGiveAMutualExchange(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy forest = village(data, "Forêt", 10);
        VillageEconomy farm = village(data, "Ferme", 10);
        forest.addStock(OAK, 100);  // logs: 80 beyond its 20
        farm.addStock(BREAD, 200);  // food: 170 beyond its 30; no logs
        RelationRules.meet(forest, farm);
        GovernorDecisions.Decision decision = GovernorDecisions.decide(data, forest);
        Proposal proposal = decision.proposal();
        check(helper, Proposal.Kind.EXCHANGE, proposal.kind(), "each has what the other lacks");
        check(helper, BREAD, proposal.resource(), "the farm gives bread");
        check(helper, OAK, proposal.counterResource(), "the forest gives logs");
        check(helper, GovernorDecisions.Answer.ACCEPTED, decision.answer(), "accepted");
        check(helper, true, decision.contract().isMutual(), "signed as an exchange");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void cautiousGovernorsAvoidBadRelationsAndSignShortContracts(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy buyer = govern(NeedsGameTests.village(data, "Prudent", 10, 0), 0, 80, 50, Priority.POWER);
        VillageEconomy seller = village(data, "Grenier", 0);
        seller.addStock(BREAD, 200);
        RelationRules.meet(buyer, seller);
        check(helper, Personality.CAUTIOUS, GovernorRules.personality(buyer.getGovernor()), "cautious");

        RelationRules.set(buyer, seller, -5);
        check(helper, null, GovernorDecisions.decide(data, buyer).proposal(), "no deal with a negative relation");

        RelationRules.set(buyer, seller, 0);
        Proposal neutral = GovernorDecisions.decide(data, buyer).proposal();
        check(helper, 5, neutral.days(), "shortest contract with a neutral");
        check(helper, 3L, neutral.amount(), "30 / 5 = 6, halved");

        // With an ally: the duration of its prudence (80: 20 - 15 x 80 / 100 = 8) and the full amount.
        ContractRules.cancel(data, data.getContracts().iterator().next().id(), buyer.getId());
        RelationRules.set(buyer, seller, 60);
        Proposal ally = GovernorDecisions.decide(data, buyer).proposal();
        check(helper, 8, ally.days(), "prudence 80");
        check(helper, 4L, ally.amount(), "30 / 8, rounded up");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void governorsChooseTheBestPartner(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy buyer = village(data, "Affamé", 10);
        VillageEconomy cold = village(data, "Froid", 0);
        VillageEconomy friend = village(data, "Ami", 0);
        VillageEconomy tense = village(data, "Tendu", 0);
        for (VillageEconomy seller : new VillageEconomy[] {cold, friend, tense}) {
            seller.addStock(BREAD, 200);
            RelationRules.meet(buyer, seller);
        }
        RelationRules.set(buyer, friend, 40);
        RelationRules.set(buyer, tense, -30);
        check(helper, friend.getId(), GovernorDecisions.decide(data, buyer).proposal().seller(), "the better relation");

        // A wealth governor sells first: the one in need is a buyer, not a seller.
        EconomyData other = new EconomyData();
        VillageEconomy rich = govern(NeedsGameTests.village(other, "Riche", 0, 0), 50, 0, 50, Priority.WEALTH);
        VillageEconomy hungry = village(other, "Affamé", 10);
        rich.addStock(IRON, 50);
        rich.addStock(BREAD, 100);
        RelationRules.meet(rich, hungry);
        Proposal sale = GovernorDecisions.decide(other, rich).proposal();
        check(helper, rich.getId(), sale.seller(), "the wealth governor sells");
        check(helper, BREAD, sale.resource(), "what the other needs");
        // Unless its own village ran out of something: then it buys first.
        rich.setPopulation(10);
        rich.removeStock(BREAD, 100);
        var log = net.minecraft.resources.ResourceLocation.parse("minecraft:oak_log");
        hungry.addStock(log, 200);
        Proposal purchase = GovernorDecisions.decide(other, rich).proposal();
        check(helper, rich.getId(), purchase.buyer(), "the wealth governor buys what it lacks");

        // One purchase a day goes to the emptiest need, not to the largest number of units: food at 90 %, no wood.
        EconomyData third = new EconomyData();
        VillageEconomy needy = govern(village(third, "Démuni", 100), 50, 0, 50, Priority.WELLBEING);
        VillageEconomy shop = village(third, "Marché", 0);
        needy.addStock(BREAD, 90 * 3);
        needy.addStock(log, 190);
        shop.addStock(BREAD, 500);
        shop.addStock(log, 500);
        RelationRules.meet(needy, shop);
        check(helper, BREAD, GovernorDecisions.bestProposal(third, needy, true).resource(), "food at 90 %, wood at 95 %");
        needy.removeStock(log, 180);
        check(helper, log, GovernorDecisions.bestProposal(third, needy, true).resource(), "wood at 5 %: wood first");
        needy.removeStock(BREAD, 100);
        check(helper, BREAD, GovernorDecisions.bestProposal(third, needy, true).resource(), "food at 57 %: urgent, so first");

        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void governorsLeaveAMerchantPlaceForThePlayer(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy buyer = data.getOrCreate(new VillageId(Level.OVERWORLD, 1));
        VillageEconomy seller = data.getOrCreate(new VillageId(Level.OVERWORLD, 2));
        govern(buyer, 50, 0, 50, Priority.POWER).setAutonomous(true);
        govern(seller, 50, 0, 50, Priority.POWER).setAutonomous(true);
        buyer.setPopulation(10);
        seller.addStock(BREAD, 500);
        seller.addStock(IRON, 5);
        RelationRules.meet(buyer, seller);

        buyer.setTradingPost(1, 1);
        check(helper, true, GovernorDecisions.hasFreeAiPlace(data, buyer), "1 place: governors may use it");
        buyer.setTradingPost(2, 2);
        ContractRules.signContinuous(data, seller, buyer, IRON, 1, 1, 50);
        check(helper, true, ContractRules.hasFreePlace(data, buyer), "1 of 2 places left...");
        check(helper, false, GovernorDecisions.hasFreeAiPlace(data, buyer), "...kept for the player");

        GovernorDecisions.Decision decision = GovernorDecisions.decide(data, buyer);
        check(helper, Proposal.Kind.DIRECT, decision.proposal().kind(), "no place: a direct order");
        check(helper, 30L, buyer.getStock(BREAD), "delivered at once");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void partnersAnswerWithTheirOwnRules(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy buyer = village(data, "Affamé", 10);
        VillageEconomy seller = village(data, "Grenier", 0);
        seller.addStock(BREAD, 200);
        RelationRules.meet(buyer, seller);
        Proposal cheap = new Proposal(Proposal.Kind.CONTINUOUS, buyer.getId(), seller.getId(), buyer.getId(), BREAD,
                1, 0, null, 0, 0, 5);
        check(helper, GovernorDecisions.Answer.PRICE, GovernorDecisions.answer(data, seller, cheap), "below its domestic price");
        Proposal greedy = new Proposal(Proposal.Kind.DIRECT, buyer.getId(), seller.getId(), buyer.getId(), BREAD,
                500, PriceRules.exportPrice(seller, BREAD), null, 0, 0, 0);
        check(helper, GovernorDecisions.Answer.NO_SURPLUS, GovernorDecisions.answer(data, seller, greedy), "more than its surplus");
        RelationRules.set(buyer, seller, -30);
        Proposal fair = new Proposal(Proposal.Kind.DIRECT, buyer.getId(), seller.getId(), buyer.getId(), BREAD,
                5, PriceRules.exportPrice(seller, BREAD), null, 0, 0, 0);
        check(helper, GovernorDecisions.Answer.RELATION, GovernorDecisions.answer(data, seller, fair), "tense relation");
        RelationRules.set(buyer, seller, 0);
        check(helper, GovernorDecisions.Answer.ACCEPTED, GovernorDecisions.answer(data, seller, fair), "fair offer");

        // A buyer with nothing to buy, or no money, refuses.
        Proposal offer = new Proposal(Proposal.Kind.DIRECT, seller.getId(), seller.getId(), buyer.getId(), BREAD,
                5, PriceRules.exportPrice(seller, BREAD), null, 0, 0, 0);
        buyer.withdraw(buyer.getTreasury());
        check(helper, GovernorDecisions.Answer.NO_MONEY, GovernorDecisions.answer(data, buyer, offer), "empty treasury");
        buyer.setPopulation(0);
        check(helper, GovernorDecisions.Answer.NO_NEED, GovernorDecisions.answer(data, buyer, offer), "no need");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void oneProposalPerVillageAndPerDay(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy buyer = village(data, "Affamé", 10);
        VillageEconomy seller = village(data, "Grenier", 0);
        seller.addStock(BREAD, 500);
        seller.addStock(OAK, 500);
        RelationRules.meet(buyer, seller);
        GovernorDecisions.Decision first = GovernorDecisions.decide(data, buyer);
        check(helper, BREAD, first.proposal().resource(), "food first (largest deficit, 30); the logs wait");
        GovernorDecisions.Decision second = GovernorDecisions.decide(data, buyer);
        check(helper, OAK, second.proposal().resource(), "the food contract covers the food: now the logs");
        GovernorDecisions.Decision third = GovernorDecisions.decide(data, buyer);
        check(helper, true, third.proposal() == null || !third.proposal().resource().equals(BREAD),
                "no second contract for the same food");

        // In a day every autonomous village makes one proposal: here the seller sells its other surplus.
        EconomyData other = new EconomyData();
        VillageEconomy a = village(other, "Affamé", 10);
        VillageEconomy b = village(other, "Grenier", 0);
        b.addStock(BREAD, 500);
        RelationRules.meet(a, b);
        GovernorDecisions.runDay(other);
        check(helper, 1, other.getContracts().size(), "the buyer's food contract; the seller has nothing more to sell");
        helper.succeed();
    }
}
