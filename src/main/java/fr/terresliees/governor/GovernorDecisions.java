package fr.terresliees.governor;

import fr.terresliees.contract.ContractType;
import com.mojang.logging.LogUtils;
import fr.terresliees.Config;
import fr.terresliees.contract.Contract;
import fr.terresliees.contract.ContractRules;
import fr.terresliees.diplomacy.RelationRules;
import fr.terresliees.diplomacy.RelationState;
import fr.terresliees.economy.EconomyData;
import fr.terresliees.economy.PriceRules;
import fr.terresliees.economy.ValueRules;
import fr.terresliees.economy.VillageEconomy;
import fr.terresliees.economy.VillageId;
import fr.terresliees.population.FoodVariety;
import net.minecraft.resources.ResourceLocation;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Daily decisions of the governors of autonomous villages (phase 3, step 8b): scores, not a real AI. Each day each
 * autonomous village makes at most one proposal:
 * <ol>
 *   <li>its needs in order: food first for the well-being priority, the largest deficit first otherwise; a wealth
 *       governor first tries to sell one of its surpluses to a village that needs it;</li>
 *   <li>the best partner among the villages it knows (no embargo, conflict or tension; a cautious governor also
 *       refuses negative relations), by score: price, relation, distance, land that offers the resource, and the
 *       personality (opportunist: price x2; loyal: relation x2 and a bonus for current partners; cautious: a bonus
 *       for allies);</li>
 *   <li>the kind of contract: a mutual exchange when the needs cross (each has in surplus what the other lacks), a
 *       direct order for a small deficit or when there is no free merchant place, a continuous contract
 *       otherwise. Contracts last from contractDaysMax (prudence 0) to contractDaysMin (prudence 100); when a
 *       cautious governor is part of it and the villages are not allies, the shortest duration and
 *       cautiousNeutralPercent of the amount. When a trading post has at least 2 merchant places, governors leave 1
 *       free for the player;</li>
 *   <li>the price: the giver's domestic price plus its ambition's share of the gap to its export price;</li>
 *   <li>the partner answers with its own rules ({@link #answer}) and, if it agrees, the contract is signed through
 *       {@link ContractRules}.</li>
 * </ol>
 * Only autonomous partners answer here; offers to a player's colony go to its right hand (step 8c).
 */
public final class GovernorDecisions {
    private static final Logger LOGGER = LogUtils.getLogger();

    /** The partner's answer. */
    public enum Answer {
        ACCEPTED("acceptée"),
        PENDING("en attente de la décision du joueur"),
        RELATION("refusée : relation trop mauvaise"),
        PRICE("refusée : prix trop bas"),
        NO_SURPLUS("refusée : pas assez de surplus"),
        NO_NEED("refusée : plus de besoin"),
        NO_MONEY("refusée : trésor insuffisant"),
        NO_PLACE("refusée : pas de place de marchand"),
        GONE("refusée : partenaire introuvable");

        private final String label;

        Answer(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /**
     * What a governor did today: its proposal (null: nothing to propose), the partner's answer, the signed contract
     * and, for a player's colony, the new pending offer (null if the same offer was already waiting).
     */
    public record Decision(Proposal proposal, Answer answer, Contract contract, PendingProposal offer) {
    }

    private GovernorDecisions() {
    }

    /**
     * Runs the decisions of every village that decides alone (autonomous, or a delegated player's colony), once per
     * calendar day.
     *
     * @return the new offers waiting for a player's decision, for the messages
     */
    public static List<PendingProposal> runDay(EconomyData data) {
        List<PendingProposal> offers = new ArrayList<>();
        for (VillageEconomy village : new ArrayList<>(data.getAll())) {
            if (village.decidesAlone()) {
                Decision decision = decide(data, village);
                if (decision.offer() != null) {
                    offers.add(decision.offer());
                }
            }
        }
        return offers;
    }

    /**
     * The governor's decision of the day: proposes the best contract to a partner, which answers; a player's colony
     * gets it as a pending offer (step 8c).
     */
    public static Decision decide(EconomyData data, VillageEconomy village) {
        Proposal proposal = bestProposal(data, village, true);
        if (proposal == null) {
            return new Decision(null, null, null, null);
        }
        VillageEconomy partner = data.get(proposal.responder()).orElse(null);
        if (partner != null && !partner.decidesAlone() && RightHand.isWaiting(data, partner.getId(), proposal)) {
            // The player has not answered this offer yet: meanwhile, deal with the other villages (phase 4, step 0a-3).
            Proposal elsewhere = bestProposal(data, village, false);
            if (elsewhere == null) {
                return new Decision(proposal, Answer.PENDING, null, null);
            }
            proposal = elsewhere;
            partner = data.get(proposal.responder()).orElse(null);
        }
        if (partner != null && !partner.decidesAlone()) {
            PendingProposal offer = RightHand.addOffer(data, proposal);
            String text = describe(data, proposal) + " (" + Answer.PENDING.label() + ")";
            village.setLastDecision(text);
            LOGGER.info("Governor of {}: {}", village.getName(), text);
            return new Decision(proposal, Answer.PENDING, null, offer);
        }
        Answer answer = partner == null ? Answer.GONE : answer(data, partner, proposal);
        Contract contract = null;
        if (answer == Answer.ACCEPTED) {
            contract = sign(data, proposal);
            if (contract == null) {
                answer = Answer.NO_PLACE;
            }
        }
        String text = describe(data, proposal) + " (" + answer.label() + ")";
        village.setLastDecision(text);
        if (partner != null) {
            partner.setLastDecision("reçu de " + village.getName() + " : " + text);
        }
        LOGGER.info("Governor of {}: {}", village.getName(), text);
        return new Decision(proposal, answer, contract, null);
    }

    public static String describe(EconomyData data, Proposal proposal) {
        return proposal.describe(name(data, proposal.seller()), name(data, proposal.buyer()));
    }

    private static String name(EconomyData data, VillageId id) {
        return data.get(id).map(VillageEconomy::getName).orElse(String.valueOf(id.colonyId()));
    }

    // --- Planning ---

    /**
     * The best proposal the village's governor can make today, or null. includePlayers: whether a player's colony
     * whose right hand does not decide alone may be the partner (its player then decides, step 8c).
     */
    public static Proposal bestProposal(EconomyData data, VillageEconomy village, boolean includePlayers) {
        Governor governor = village.getGovernor();
        if (governor == null) {
            return null;
        }
        if (governor.priority() == Priority.WEALTH && !lacksSomething(data, village)) {
            Proposal variety = keenOnVariety(village) ? varietyPurchase(data, village, includePlayers) : null;
            if (variety != null) {
                return variety; // now and then; selling first every day, it would never happen
            }
            Proposal sale = bestSale(data, village, includePlayers);
            return sale != null ? sale : bestPurchase(data, village, includePlayers);
        }
        Proposal purchase = bestPurchase(data, village, includePlayers);
        return purchase != null ? purchase : bestSale(data, village, includePlayers);
    }

    /** Buys for the first need in priority order that some partner can serve. */
    private static Proposal bestPurchase(EconomyData data, VillageEconomy buyer, boolean includePlayers) {
        List<NeedsRules.Need> needs = new ArrayList<>(NeedsRules.needs(data, buyer));
        needs.removeIf(need -> need.toBuy() <= 0);
        // The most empty need first (share of the target still to buy), not the largest in units: with one purchase a
        // day, a village that always lacks a little food would otherwise never buy anything else.
        needs.sort(Comparator.comparingDouble(GovernorDecisions::missingShare).reversed());
        if (buyer.getGovernor().priority() == Priority.WELLBEING) {
            List<NeedsRules.NeedCategory> categories = NeedsRules.categories();
            NeedsRules.NeedCategory food = categories.isEmpty() ? null : categories.get(0);
            // stable: food first, once enough of it is missing
            needs.sort(Comparator.comparing(need -> !(need.category().equals(food)
                    && missingShare(need) * 100 >= Config.DECISION_FOOD_FIRST_PERCENT.getAsInt())));
        }
        // Food variety comes after the real needs; keen governors put it before the comfort materials of virtual villages
        // (stone, planks, coal), but never before food that really runs low.
        int varietyAt = needs.size();
        List<String> basics = NeedsRules.categories().stream().map(NeedsRules.NeedCategory::key).toList();
        if (keenOnVariety(buyer) && !basics.isEmpty()) {
            for (int i = needs.size() - 1; i >= 0; i--) {
                if (!basics.contains(needs.get(i).category().key())) {
                    varietyAt = i;
                }
            }
            for (int i = varietyAt; i < needs.size(); i++) {
                if (needs.get(i).category().key().equals(basics.get(0))
                        && missingShare(needs.get(i)) * 100 >= Config.DECISION_FOOD_FIRST_PERCENT.getAsInt()) {
                    varietyAt = i + 1;
                }
            }
        }
        for (int i = 0; i <= needs.size(); i++) {
            if (i == varietyAt) {
                Proposal variety = varietyPurchase(data, buyer, includePlayers);
                if (variety != null) {
                    return variety;
                }
            }
            if (i == needs.size()) {
                break;
            }
            NeedsRules.Need need = needs.get(i);
            Offer offer = bestOffer(data, buyer, need.category()::matches, includePlayers);
            VillageEconomy bestSeller = offer == null ? null : offer.seller();
            ResourceLocation bestResource = offer == null ? null : offer.resource();
            // Autonomy or trade (step 9b): a governor (never a player's colony) may rather produce at home; while its
            // project for this need runs, it only buys the gap with a direct order.
            boolean directOnly = false;
            if (buyer.isAutonomous() && !buyer.getId().isVirtual()) { // a virtual village has no buildings yet
                String key = need.category().key();
                if (buyer.getProject() == null) {
                    AutonomyRules.Arbitration arbitration = AutonomyRules.arbitrate(buyer, key, bestSeller != null,
                            data.getCalendarDay());
                    if (arbitration.choice() == AutonomyRules.Choice.PRODUCE) {
                        buyer.setProject(arbitration.project());
                        String text = "projet : améliorer " + AutonomyRules.buildingName(arbitration.project().buildingType())
                                + " au niveau " + arbitration.project().targetLevel() + " pour " + key
                                + " (produire " + arbitration.produceScore() + " contre importer " + arbitration.importScore() + ")";
                        buyer.setLastDecision(text);
                        LOGGER.info("Governor of {}: {}", buyer.getName(), text);
                    }
                }
                directOnly = buyer.getProject() != null && buyer.getProject().need().equals(key);
            }
            if (bestSeller != null) {
                Proposal proposal = plan(data, buyer, bestSeller, buyer, bestResource, need.toBuy(), directOnly);
                if (proposal != null) {
                    return proposal;
                }
            }
        }
        return null;
    }

    private record Offer(VillageEconomy seller, ResourceLocation resource) {
    }

    /** The partner with the best score among those that can spare a matching resource, or null. */
    private static Offer bestOffer(EconomyData data, VillageEconomy buyer, Predicate<ResourceLocation> wanted,
                                   boolean includePlayers) {
        Offer best = null;
        long bestScore = Long.MIN_VALUE;
        for (VillageEconomy seller : partners(data, buyer, includePlayers)) {
            ResourceLocation resource = largestSurplusIn(data, seller, wanted);
            if (resource == null) {
                continue;
            }
            long score = score(data, buyer, seller, resource, true);
            if (score > bestScore) {
                bestScore = score;
                best = new Offer(seller, resource);
            }
        }
        return best;
    }

    /** Well-being governors and developed villages (config foodVariety.keenPopulation) care more about varied meals. */
    static boolean keenOnVariety(VillageEconomy village) {
        return village.getGovernor().priority() == Priority.WELLBEING
                || village.getPopulation() >= Config.VARIETY_KEEN_POPULATION.getAsInt();
    }

    /** A small direct order for the first food family the village lacks and a partner can spare, or null. */
    private static Proposal varietyPurchase(EconomyData data, VillageEconomy buyer, boolean includePlayers) {
        long budget = FoodVariety.budget(buyer);
        for (FoodVariety.Want want : budget <= 0 ? List.<FoodVariety.Want>of() : FoodVariety.wants(data, buyer)) {
            Offer offer = bestOffer(data, buyer, item -> NeedsRules.isFood(item)
                    && want.family().equals(FoodVariety.familyOf(item)), includePlayers);
            if (offer != null) {
                long affordable = budget / Math.max(1, negotiatedPrice(offer.seller(), offer.resource()));
                Proposal proposal = plan(data, buyer, offer.seller(), buyer, offer.resource(),
                        Math.min(want.toBuy(), affordable), true);
                if (proposal != null) {
                    return proposal;
                }
            }
        }
        return null;
    }

    /** True if the village ran out of something yesterday, or its food runs low: even a wealth governor then buys first. */
    private static boolean lacksSomething(EconomyData data, VillageEconomy village) {
        if (village.getLastShortages().values().stream().anyMatch(missing -> missing > 0)) {
            return true;
        }
        List<NeedsRules.Need> needs = NeedsRules.needs(data, village);
        return !needs.isEmpty() && missingShare(needs.get(0)) * 100 >= Config.DECISION_FOOD_FIRST_PERCENT.getAsInt();
    }

    /** Share of the target (0 to 1) the village still has to buy. */
    private static double missingShare(NeedsRules.Need need) {
        return need.target() <= 0 ? 0 : (double) need.toBuy() / need.target();
    }

    /** Sells one of its surpluses to the partner that needs it most (a wealth governor's first choice). */
    private static Proposal bestSale(EconomyData data, VillageEconomy seller, boolean includePlayers) {
        VillageEconomy bestBuyer = null;
        ResourceLocation bestResource = null;
        long bestDeficit = 0;
        long bestScore = Long.MIN_VALUE;
        for (Map.Entry<ResourceLocation, Long> surplus : NeedsRules.surpluses(data, seller).entrySet()) {
            for (VillageEconomy buyer : partners(data, seller, includePlayers)) {
                long deficit = NeedsRules.deficitFor(data, buyer, surplus.getKey());
                if (deficit <= 0) {
                    continue;
                }
                long score = score(data, seller, buyer, surplus.getKey(), false);
                if (score > bestScore || (score == bestScore && deficit > bestDeficit)) {
                    bestScore = score;
                    bestBuyer = buyer;
                    bestResource = surplus.getKey();
                    bestDeficit = deficit;
                }
            }
        }
        return bestBuyer == null ? null : plan(data, seller, seller, bestBuyer, bestResource, bestDeficit, false);
    }

    /** A building site's material bought from a neighbour (phase 3, step 9c-2). */
    public record SiteOrder(VillageEconomy seller, long amount, long unitPrice) {
    }

    /**
     * Buys a material the builder lacks (phase 3, step 9c-2), by a direct order from the best autonomous neighbour
     * that holds it (beyond a day of its continuous contracts), at its negotiated price, as much as the buyer can pay.
     * Not twice for the same material while an earlier order is still running.
     *
     * @return the order placed, or null if no neighbour could sell
     */
    public static SiteOrder orderForSite(EconomyData data, VillageEconomy buyer, ResourceLocation resource, long amount) {
        if (amount <= 0) {
            return null;
        }
        for (Contract contract : data.getContracts()) {
            if (contract.type() == ContractType.DIRECT && contract.buyer().equals(buyer.getId())
                    && contract.resource().equals(resource)) {
                return null; // already ordered, still being delivered
            }
        }
        VillageEconomy best = null;
        long bestScore = Long.MIN_VALUE;
        for (VillageEconomy partner : partners(data, buyer, false)) {
            long available = partner.getStock(resource) - ContractRules.reservedStock(data, partner.getId(), resource);
            if (available <= 0) {
                continue;
            }
            long partnerScore = score(data, buyer, partner, resource, true);
            if (best == null || partnerScore > bestScore) {
                best = partner;
                bestScore = partnerScore;
            }
        }
        if (best == null) {
            return null;
        }
        long price = Math.max(1, negotiatedPrice(best, resource));
        long available = best.getStock(resource) - ContractRules.reservedStock(data, best.getId(), resource);
        long units = Math.min(Math.min(amount, available), buyer.getTreasury() / price);
        if (units <= 0) {
            return null;
        }
        ContractRules.SignResult result = ContractRules.placeOrder(data, best, buyer, resource, units, price);
        if (result.status() != ContractRules.SignStatus.OK) {
            return null;
        }
        buyer.setLastDecision("commande pour le chantier : " + units + " " + resource + " à " + best.getName());
        return new SiteOrder(best, units, price);
    }

    /** Known villages the village would deal with: no blocked trade, no tension, nothing negative if cautious. */
    private static List<VillageEconomy> partners(EconomyData data, VillageEconomy village, boolean includePlayers) {
        List<VillageEconomy> result = new ArrayList<>();
        for (VillageId id : village.getRelations().keySet()) {
            VillageEconomy other = data.get(id).orElse(null);
            if (other == null || (!other.decidesAlone() && !includePlayers) || !relationAllows(village, other)
                    || !relationAllows(other, village)) {
                continue;
            }
            result.add(other);
        }
        return result;
    }

    /** The village's governor would deal with the other: not tense or worse, not negative for a cautious one. */
    static boolean relationAllows(VillageEconomy village, VillageEconomy other) {
        RelationState state = RelationRules.state(village, other);
        if (state == RelationState.TENSE || state.blocksTrade()) {
            return false;
        }
        return !isCautious(village) || village.getRelation(other.getId()) >= 0;
    }

    private static ResourceLocation largestSurplusIn(EconomyData data, VillageEconomy village, Predicate<ResourceLocation> category) {
        ResourceLocation best = null;
        long bestSurplus = 0;
        for (Map.Entry<ResourceLocation, Long> surplus : NeedsRules.surpluses(data, village).entrySet()) {
            if (category.test(surplus.getKey()) && surplus.getValue() > bestSurplus) {
                best = surplus.getKey();
                bestSurplus = surplus.getValue();
            }
        }
        return best;
    }

    /**
     * The village's score for dealing with the partner about the resource. buying: the price term (the partner's
     * export price against the base value) only counts when the village buys.
     */
    static long score(EconomyData data, VillageEconomy village, VillageEconomy partner, ResourceLocation resource,
                      boolean buying) {
        Personality personality = village.getGovernor() == null ? Personality.LOYAL
                : GovernorRules.personality(village.getGovernor());
        long score = 0;
        if (buying) {
            long price = Math.max(1, PriceRules.exportPrice(partner, resource));
            long priceTerm = 100 * ValueRules.baseValue(resource) / price - 100;
            score += priceTerm * Config.DECISION_WEIGHT_PRICE.getAsInt() * (personality == Personality.OPPORTUNIST ? 2 : 1);
            if (partner.getNaturalResources().containsKey(resource)) {
                score += Config.DECISION_SPECIALTY_BONUS.getAsInt();
            }
        }
        score += (long) village.getRelation(partner.getId()) * Config.DECISION_WEIGHT_RELATION.getAsInt()
                * (personality == Personality.LOYAL ? 2 : 1);
        score -= distance(village, partner) * Config.DECISION_WEIGHT_DISTANCE.getAsInt() / 100;
        if (personality == Personality.LOYAL && haveContract(data, village.getId(), partner.getId())) {
            score += Config.DECISION_LOYAL_PARTNER_BONUS.getAsInt();
        }
        if (personality == Personality.CAUTIOUS && RelationRules.state(village, partner) == RelationState.ALLY) {
            score += Config.DECISION_CAUTIOUS_ALLY_BONUS.getAsInt();
        }
        return score;
    }

    /** Blocks between the two colonies' centers; 0 if either has none (test villages). */
    static long distance(VillageEconomy a, VillageEconomy b) {
        if (a.getCenter() == null || b.getCenter() == null) {
            return 0;
        }
        return (long) Math.sqrt(a.getCenter().distSqr(b.getCenter()));
    }

    private static boolean haveContract(EconomyData data, VillageId a, VillageId b) {
        for (Contract contract : data.getContracts()) {
            if (contract.involves(a) && contract.involves(b)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Builds the proposal for the seller to give the buyer the resource, for a deficit of the buyer: exchange if the
     * needs cross, direct order if the deficit is small or there is no merchant place, continuous contract otherwise.
     */
    static Proposal plan(EconomyData data, VillageEconomy initiator, VillageEconomy seller, VillageEconomy buyer,
                         ResourceLocation resource, long deficit, boolean directOnly) {
        long wanted = Math.min(deficit, NeedsRules.surplus(data, seller, resource));
        if (wanted <= 0) {
            return null;
        }
        long price = negotiatedPrice(seller, resource);
        boolean cautiousNeutral = (isCautious(seller) || isCautious(buyer))
                && RelationRules.state(seller, buyer) != RelationState.ALLY;
        int days = cautiousNeutral ? Config.DECISION_CONTRACT_DAYS_MIN.getAsInt() : contractDays(initiator);

        // Crossed needs: the buyer has in surplus something the seller lacks.
        if (!directOnly && placeFor(data, seller) && placeFor(data, buyer)) {
            ResourceLocation counter = null;
            long counterWanted = 0;
            for (Map.Entry<ResourceLocation, Long> surplus : NeedsRules.surpluses(data, buyer).entrySet()) {
                long sellerDeficit = NeedsRules.deficitFor(data, seller, surplus.getKey());
                long amount = Math.min(sellerDeficit, surplus.getValue());
                if (amount > counterWanted) {
                    counter = surplus.getKey();
                    counterWanted = amount;
                }
            }
            if (counter != null) {
                return new Proposal(Proposal.Kind.EXCHANGE, initiator.getId(), seller.getId(), buyer.getId(), resource,
                        perDay(wanted, days, cautiousNeutral), price, counter, perDay(counterWanted, days, cautiousNeutral),
                        negotiatedPrice(buyer, counter), days);
            }
        }
        if (directOnly || wanted <= Config.DECISION_SMALL_DEFICIT.getAsInt() || !placeFor(data, buyer)) {
            long affordable = price == 0 ? wanted : Math.min(wanted, buyer.getTreasury() / price);
            if (affordable <= 0) {
                return null;
            }
            return new Proposal(Proposal.Kind.DIRECT, initiator.getId(), seller.getId(), buyer.getId(), resource,
                    affordable, price, null, 0, 0, 0);
        }
        long perDay = perDay(wanted, days, cautiousNeutral);
        if (price > 0) {
            perDay = Math.min(perDay, buyer.getTreasury() / price); // the buyer must be able to pay a day
        }
        if (perDay <= 0) {
            return null;
        }
        return new Proposal(Proposal.Kind.CONTINUOUS, initiator.getId(), seller.getId(), buyer.getId(), resource,
                perDay, price, null, 0, 0, days);
    }

    private static long perDay(long total, int days, boolean cautiousNeutral) {
        long amount = Math.max(1, (total + days - 1) / days); // rounded up: the contract covers the whole need
        if (cautiousNeutral) {
            amount = Math.max(1, amount * Config.DECISION_CAUTIOUS_NEUTRAL_PERCENT.getAsInt() / 100);
        }
        return amount;
    }

    /** From contractDaysMax at prudence 0 to contractDaysMin at prudence 100. */
    static int contractDays(VillageEconomy village) {
        int min = Config.DECISION_CONTRACT_DAYS_MIN.getAsInt();
        int max = Math.max(min, Config.DECISION_CONTRACT_DAYS_MAX.getAsInt());
        int prudence = village.getGovernor() == null ? 50 : village.getGovernor().prudence();
        return max - (max - min) * prudence / 100;
    }

    /** The giver's domestic price plus its ambition's share of the gap to its export price. */
    static long negotiatedPrice(VillageEconomy giver, ResourceLocation resource) {
        long domestic = PriceRules.domesticPrice(giver, resource);
        long export = PriceRules.exportPrice(giver, resource);
        int ambition = giver.getGovernor() == null ? 50 : giver.getGovernor().ambition();
        return domestic + (export - domestic) * ambition / 100;
    }

    /**
     * A free merchant place for a governor's contract: when the trading post has at least 2 places, one stays free
     * for the player.
     */
    static boolean hasFreeAiPlace(EconomyData data, VillageEconomy village) {
        if (!ContractRules.hasFreePlace(data, village)) {
            return false;
        }
        if (!Config.CONTRACT_REQUIRE_MERCHANT_SLOT.getAsBoolean() || village.getId().isTest()) {
            return true;
        }
        int capacity = village.getMerchantCapacity();
        int allowed = capacity >= 2 ? capacity - 1 : capacity;
        return ContractRules.placesUsed(data, village.getId()) < allowed;
    }

    /** A free place for a new continuous contract: the governors' rule, or any free place for a player who decides. */
    private static boolean placeFor(EconomyData data, VillageEconomy village) {
        return village.decidesAlone() ? hasFreeAiPlace(data, village) : ContractRules.hasFreePlace(data, village);
    }

    private static boolean isCautious(VillageEconomy village) {
        return village.getGovernor() != null && GovernorRules.personality(village.getGovernor()) == Personality.CAUTIOUS;
    }

    // --- Answer and signing ---

    /**
     * A party's answer to a proposal, with its own rules (usually the responder; step 8c also asks a governor again
     * when the player accepts its offer).
     */
    public static Answer answer(EconomyData data, VillageEconomy responder, Proposal proposal) {
        boolean sells = responder.getId().equals(proposal.seller());
        VillageEconomy other = data.get(sells ? proposal.buyer() : proposal.seller()).orElse(null);
        if (other == null) {
            return Answer.GONE;
        }
        if (!relationAllows(responder, other)) {
            return Answer.RELATION;
        }
        // Same rule as ContractRules: a one-way contract takes a place at the buyer's only, an exchange at both.
        boolean takesPlace = proposal.kind() == Proposal.Kind.EXCHANGE
                || (proposal.kind() == Proposal.Kind.CONTINUOUS && !sells);
        if (takesPlace && !hasFreeAiPlace(data, responder)) {
            return Answer.NO_PLACE;
        }
        if (sells) {
            if (NeedsRules.surplus(data, responder, proposal.resource()) < proposal.amount()) {
                return Answer.NO_SURPLUS;
            }
            if (proposal.unitPrice() < PriceRules.domesticPrice(responder, proposal.resource())) {
                return Answer.PRICE;
            }
            if (proposal.kind() == Proposal.Kind.EXCHANGE
                    && NeedsRules.deficitFor(data, responder, proposal.counterResource()) <= 0) {
                return Answer.NO_NEED;
            }
            return Answer.ACCEPTED;
        }
        if (NeedsRules.deficitFor(data, responder, proposal.resource()) <= 0) {
            return Answer.NO_NEED;
        }
        if (proposal.kind() == Proposal.Kind.EXCHANGE) {
            if (proposal.counterPrice() < PriceRules.domesticPrice(responder, proposal.counterResource())) {
                return Answer.PRICE;
            }
            if (NeedsRules.surplus(data, responder, proposal.counterResource()) < proposal.counterAmount()) {
                return Answer.NO_SURPLUS;
            }
            return Answer.ACCEPTED;
        }
        if (proposal.unitPrice() > PriceRules.exportPrice(other, proposal.resource())) {
            return Answer.PRICE;
        }
        if (responder.getTreasury() / Math.max(1, proposal.unitPrice()) < proposal.amount()) {
            return Answer.NO_MONEY;
        }
        return Answer.ACCEPTED;
    }

    /** Signs the proposal through ContractRules; null if it could not be signed (a direct order may be closed already). */
    public static Contract sign(EconomyData data, Proposal proposal) {
        VillageEconomy seller = data.get(proposal.seller()).orElse(null);
        VillageEconomy buyer = data.get(proposal.buyer()).orElse(null);
        if (seller == null || buyer == null) {
            return null;
        }
        ContractRules.SignResult result = switch (proposal.kind()) {
            case CONTINUOUS -> ContractRules.signContinuous(data, seller, buyer, proposal.resource(), proposal.amount(),
                    proposal.unitPrice(), proposal.days());
            case EXCHANGE -> ContractRules.signExchange(data, seller, proposal.resource(), proposal.amount(),
                    proposal.unitPrice(), buyer, proposal.counterResource(), proposal.counterAmount(),
                    proposal.counterPrice(), proposal.days());
            case DIRECT -> ContractRules.placeOrder(data, seller, buyer, proposal.resource(), proposal.amount(),
                    proposal.unitPrice());
        };
        return result.status() == ContractRules.SignStatus.OK ? result.contract() : null;
    }
}
