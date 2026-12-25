package fr.terresliees.governor;

import com.mojang.logging.LogUtils;
import fr.terresliees.Config;
import fr.terresliees.contract.Contract;
import fr.terresliees.economy.EconomyData;
import fr.terresliees.economy.VillageEconomy;
import fr.terresliees.economy.VillageId;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;

/**
 * The right hand of a player's colony (phase 3, step 8c): the governor record of a village that is not autonomous.
 * It makes the same computations as a governor but signs nothing: once per calendar day it adds at most one
 * recommendation to the colony's pending proposals, next to the offers other villages' governors make to the colony.
 * The player accepts or refuses them (commands for now); they expire after rightHand.proposalExpiryDays. With
 * delegation on, the colony decides alone like an autonomous village ({@link VillageEconomy#decidesAlone()}).
 */
public final class RightHand {
    private static final Logger LOGGER = LogUtils.getLogger();

    /** What accepting a proposal did. */
    public enum AcceptResult {
        SIGNED,
        PARTNER_REFUSED,
        NOT_SIGNED,
        NOT_FOUND
    }

    /** The result of accepting: the partner's answer and the signed contract (null if not signed). */
    public record Acceptance(AcceptResult result, GovernorDecisions.Answer answer, Contract contract) {
    }

    private RightHand() {
    }

    /**
     * Once per calendar day: drops expired proposals, then each player's colony whose right hand does not decide alone
     * gets at most one new recommendation.
     *
     * @return the new recommendations, for the messages
     */
    public static List<PendingProposal> runDay(EconomyData data, long today) {
        expire(data, today);
        List<PendingProposal> added = new ArrayList<>();
        for (VillageEconomy village : new ArrayList<>(data.getAll())) {
            if (!village.decidesAlone()) {
                PendingProposal recommendation = recommend(data, village);
                if (recommendation != null) {
                    added.add(recommendation);
                }
            }
        }
        return added;
    }

    /** Removes the proposals that have waited rightHand.proposalExpiryDays or more. */
    public static void expire(EconomyData data, long today) {
        for (PendingProposal pending : new ArrayList<>(data.getProposals())) {
            if (today - pending.day() >= Config.PROPOSAL_EXPIRY_DAYS.getAsInt()) {
                data.removeProposal(pending.id());
            }
        }
    }

    /** Days the proposal still waits (0 or less: it expires at the next calendar day). */
    public static long daysLeft(PendingProposal pending, long today) {
        return Config.PROPOSAL_EXPIRY_DAYS.getAsInt() - (today - pending.day());
    }

    /**
     * The right hand's recommendation of the day: the best deal a governor would propose (with governors that decide
     * alone), with advice depending on its traits; null if nothing to propose or the same deal is already waiting.
     */
    public static PendingProposal recommend(EconomyData data, VillageEconomy colony) {
        Proposal proposal = GovernorDecisions.bestProposal(data, colony, false);
        if (proposal == null || isWaiting(data, colony.getId(), proposal)) {
            return null;
        }
        PendingProposal pending = new PendingProposal(data.nextProposalId(), colony.getId(), proposal,
                data.getCalendarDay(), true, advice(data, colony, proposal));
        data.putProposal(pending);
        colony.setLastDecision("le bras droit recommande : " + GovernorDecisions.describe(data, proposal));
        LOGGER.info("Right hand of {}: recommends {}", colony.getName(), GovernorDecisions.describe(data, proposal));
        return pending;
    }

    /** An offer from another village's governor to a player's colony; null if the same deal is already waiting. */
    public static PendingProposal addOffer(EconomyData data, Proposal proposal) {
        VillageId colony = proposal.responder();
        if (isWaiting(data, colony, proposal)) {
            return null;
        }
        PendingProposal pending = new PendingProposal(data.nextProposalId(), colony, proposal, data.getCalendarDay(),
                false, "");
        data.putProposal(pending);
        return pending;
    }

    /** True if the same deal already waits for the player of this colony. */
    static boolean isWaiting(EconomyData data, VillageId colony, Proposal proposal) {
        for (PendingProposal pending : data.getProposals()) {
            if (pending.colony().equals(colony) && pending.proposal().sameDeal(proposal)) {
                return true;
            }
        }
        return false;
    }

    /**
     * The right hand's advice, from its traits: a cautious right hand, or one with the well-being priority, would
     * rather produce at home what is missing; an opportunist or a wealth right hand likes the deal.
     */
    static String advice(EconomyData data, VillageEconomy colony, Proposal proposal) {
        Governor rightHand = colony.getGovernor();
        Personality personality = rightHand == null ? Personality.LOYAL : GovernorRules.personality(rightHand);
        Priority priority = rightHand == null ? Priority.POWER : rightHand.priority();
        boolean buying = proposal.buyer().equals(colony.getId());
        String partner = data.get(buying ? proposal.seller() : proposal.buyer()).map(VillageEconomy::getName).orElse("?");
        if (!buying) {
            return partner + " manque de " + proposal.resource() + " et nous en avons de trop : vendons-le.";
        }
        if (personality == Personality.CAUTIOUS || priority == Priority.WELLBEING) {
            Project upgrade = null;
            for (NeedsRules.NeedCategory category : NeedsRules.categories()) {
                if (upgrade == null && category.matches(proposal.resource())) {
                    upgrade = AutonomyRules.projectFor(colony, category.key(), data.getCalendarDay());
                }
            }
            String what = upgrade != null ? "améliorez " + AutonomyRules.buildingName(upgrade.buildingType())
                    + " au niveau " + upgrade.targetLevel()
                    : NeedsRules.isFood(proposal.resource()) ? "un pêcheur de plus" : "un travailleur de plus qui le produise";
            return "Je conseille plutôt de produire nous-mêmes (" + what + ") ; si vous préférez importer, "
                    + partner + " est le meilleur partenaire.";
        }
        if (personality == Personality.OPPORTUNIST || priority == Priority.WEALTH) {
            return "Une bonne affaire : " + partner + " est le meilleur partenaire, importer coûte moins que produire.";
        }
        return partner + " est le meilleur partenaire pour combler ce manque.";
    }

    /**
     * The player accepts: the governor on the other side answers again with its own rules (stocks and money may
     * have changed), then the contract is signed through ContractRules. The proposal is gone either way.
     */
    public static Acceptance accept(EconomyData data, int proposalId) {
        PendingProposal pending = data.getProposal(proposalId).orElse(null);
        if (pending == null) {
            return new Acceptance(AcceptResult.NOT_FOUND, null, null);
        }
        data.removeProposal(proposalId);
        Proposal proposal = pending.proposal();
        VillageId otherId = proposal.seller().equals(pending.colony()) ? proposal.buyer() : proposal.seller();
        VillageEconomy other = data.get(otherId).orElse(null);
        if (other == null) {
            return new Acceptance(AcceptResult.PARTNER_REFUSED, GovernorDecisions.Answer.GONE, null);
        }
        GovernorDecisions.Answer answer = GovernorDecisions.answer(data, other, proposal);
        if (answer != GovernorDecisions.Answer.ACCEPTED) {
            return new Acceptance(AcceptResult.PARTNER_REFUSED, answer, null);
        }
        Contract contract = GovernorDecisions.sign(data, proposal); // a direct order may already be complete and closed
        return new Acceptance(contract != null ? AcceptResult.SIGNED : AcceptResult.NOT_SIGNED, answer, contract);
    }

    /** The player refuses: the proposal is dropped, with no other effect. */
    public static boolean refuse(EconomyData data, int proposalId) {
        if (data.getProposal(proposalId).isEmpty()) {
            return false;
        }
        data.removeProposal(proposalId);
        return true;
    }

    /** Pending proposals of one colony, oldest first. */
    public static List<PendingProposal> pendingOf(EconomyData data, VillageId colony) {
        List<PendingProposal> result = new ArrayList<>();
        for (PendingProposal pending : data.getProposals()) {
            if (pending.colony().equals(colony)) {
                result.add(pending);
            }
        }
        return result;
    }
}
