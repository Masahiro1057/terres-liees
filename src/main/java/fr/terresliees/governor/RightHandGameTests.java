package fr.terresliees.governor;

import fr.terresliees.TerresLiees;
import fr.terresliees.diplomacy.RelationRules;
import fr.terresliees.economy.EconomyData;
import fr.terresliees.economy.VillageEconomy;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;

import static fr.terresliees.governor.NeedsGameTests.BREAD;
import static fr.terresliees.governor.NeedsGameTests.check;

/** GameTests of phase 3, step 8c (right hand). Default config: proposals expire after 3 days. */
@GameTestHolder(TerresLiees.MODID)
@PrefixGameTestTemplate(false)
public final class RightHandGameTests {
    private static final String EMPTY = "empty";

    private RightHandGameTests() {
    }

    private static VillageEconomy govern(VillageEconomy village, int ambition, int prudence, int generosity, Priority priority) {
        village.setGovernor(village.getGovernor().withTrait(Trait.AMBITION, ambition).withTrait(Trait.PRUDENCE, prudence)
                .withTrait(Trait.GENEROSITY, generosity).withPriority(priority));
        return village;
    }

    /** A player's colony (not autonomous) of 10 inhabitants with no food, and an autonomous granary it knows. */
    private static VillageEconomy[] colonyAndGranary(EconomyData data) {
        VillageEconomy colony = govern(NeedsGameTests.village(data, "Colonie", 10, 0), 50, 0, 50, Priority.POWER);
        colony.setAutonomous(false);
        VillageEconomy granary = govern(NeedsGameTests.village(data, "Grenier", 0, 0), 50, 0, 50, Priority.POWER);
        granary.addStock(BREAD, 200);
        RelationRules.meet(colony, granary);
        return new VillageEconomy[] {colony, granary};
    }

    @GameTest(template = EMPTY)
    public static void theRightHandRecommendsAndThePlayerDecides(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy[] v = colonyAndGranary(data);
        List<PendingProposal> added = RightHand.runDay(data, data.nextCalendarDay());
        check(helper, 1, added.size(), "one recommendation");
        PendingProposal pending = added.get(0);
        check(helper, true, pending.fromRightHand(), "from the right hand");
        check(helper, v[0].getId(), pending.proposal().buyer(), "the colony buys");
        check(helper, 0, data.getContracts().size(), "nothing signed alone");
        check(helper, null, RightHand.recommend(data, v[0]), "the same deal is not recommended twice");

        RightHand.Acceptance acceptance = RightHand.accept(data, pending.id());
        check(helper, RightHand.AcceptResult.SIGNED, acceptance.result(), "the player accepts");
        check(helper, 1, data.getContracts().size(), "signed");
        check(helper, true, data.getProposals().isEmpty(), "no longer waiting");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void governorsMakeOffersToThePlayer(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy[] v = colonyAndGranary(data);
        govern(v[1], 50, 0, 50, Priority.WEALTH); // it wants to sell
        List<PendingProposal> offers = GovernorDecisions.runDay(data);
        check(helper, 1, offers.size(), "an offer to the colony");
        check(helper, false, offers.get(0).fromRightHand(), "from the granary's governor");
        check(helper, v[1].getId(), offers.get(0).proposal().initiator(), "the granary proposes");
        check(helper, 0, data.getContracts().size(), "waiting for the player");
        check(helper, 0, GovernorDecisions.runDay(data).size(), "the same offer is not made twice");

        check(helper, true, RightHand.refuse(data, offers.get(0).id()), "the player refuses");
        check(helper, 0, data.getContracts().size(), "nothing signed");
        check(helper, 0, v[0].getRelation(v[1].getId()), "refusing costs nothing");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void proposalsExpireAndPartnersMayChangeTheirMind(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy[] v = colonyAndGranary(data);
        PendingProposal pending = RightHand.recommend(data, v[0]);
        long day = data.getCalendarDay();
        RightHand.expire(data, day + 2);
        check(helper, true, data.getProposal(pending.id()).isPresent(), "still waiting after 2 days");
        RightHand.expire(data, day + 3);
        check(helper, false, data.getProposal(pending.id()).isPresent(), "expired after 3 days");

        PendingProposal second = RightHand.recommend(data, v[0]);
        v[1].removeStock(BREAD, 200); // the granary sold everything meanwhile
        RightHand.Acceptance acceptance = RightHand.accept(data, second.id());
        check(helper, RightHand.AcceptResult.PARTNER_REFUSED, acceptance.result(), "the partner refuses now");
        check(helper, GovernorDecisions.Answer.NO_SURPLUS, acceptance.answer(), "no more surplus");
        check(helper, RightHand.AcceptResult.NOT_FOUND, RightHand.accept(data, second.id()).result(), "gone");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void aDelegatedRightHandDecidesAlone(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy[] v = colonyAndGranary(data);
        v[0].setDelegated(true);
        check(helper, 0, RightHand.runDay(data, data.nextCalendarDay()).size(), "no recommendation");
        GovernorDecisions.runDay(data);
        check(helper, 1, data.getContracts().size(), "it signs like a governor");
        check(helper, true, data.getProposals().isEmpty(), "nothing waits");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void theAdviceDependsOnTheRightHand(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy[] v = colonyAndGranary(data);
        govern(v[0], 0, 80, 50, Priority.POWER); // cautious
        String cautious = RightHand.recommend(data, v[0]).advice();
        check(helper, true, cautious.contains("produire nous-mêmes"), "cautious: produce at home (" + cautious + ")");

        EconomyData other = new EconomyData();
        VillageEconomy[] w = colonyAndGranary(other);
        govern(w[0], 80, 0, 0, Priority.POWER); // opportunist
        String opportunist = RightHand.recommend(other, w[0]).advice();
        check(helper, true, opportunist.contains("bonne affaire"), "opportunist: a good deal (" + opportunist + ")");
        helper.succeed();
    }
}
