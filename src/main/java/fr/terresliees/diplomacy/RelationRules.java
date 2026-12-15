package fr.terresliees.diplomacy;

import fr.terresliees.Config;
import fr.terresliees.economy.VillageEconomy;
import fr.terresliees.economy.VillageId;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Relations between villages (phase 3, step 6). Two villages know each other when they have a relation; it is one
 * gauge from -100 to +100 for the pair, stored on both villages with the same value. Always change it through these
 * methods, which keep both sides equal. Thresholds and amounts are in the config (section relations).
 */
public final class RelationRules {
    public static final int MIN = -100;
    public static final int MAX = 100;

    /** A village that could be a neighbour, with its squared distance (blocks) to the village. */
    public record Candidate(VillageId id, long distanceSquared) {
    }

    private RelationRules() {
    }

    /**
     * State of a gauge value: ally from relations.allyThreshold, conflict at conflictThreshold or below, embargo at
     * embargoThreshold or below, tense at tenseThreshold or below, neutral otherwise.
     */
    public static RelationState state(int value) {
        if (value >= Config.RELATION_ALLY_THRESHOLD.getAsInt()) {
            return RelationState.ALLY;
        }
        if (value <= Config.RELATION_CONFLICT_THRESHOLD.getAsInt()) {
            return RelationState.CONFLICT;
        }
        if (value <= Config.RELATION_EMBARGO_THRESHOLD.getAsInt()) {
            return RelationState.EMBARGO;
        }
        if (value <= Config.RELATION_TENSE_THRESHOLD.getAsInt()) {
            return RelationState.TENSE;
        }
        return RelationState.NEUTRAL;
    }

    /** State of the relation between two villages; neutral if they do not know each other. */
    public static RelationState state(VillageEconomy a, VillageEconomy b) {
        return state(a.getRelation(b.getId()));
    }

    /** The two villages get to know each other (gauge 0, neutral), if they did not already. */
    public static void meet(VillageEconomy a, VillageEconomy b) {
        if (a.getId().equals(b.getId())) {
            return;
        }
        if (!a.knows(b.getId()) || !b.knows(a.getId())) {
            set(a, b, 0);
        }
    }

    /** Sets the gauge of the pair (kept within -100..100); they get to know each other if needed. */
    public static void set(VillageEconomy a, VillageEconomy b, int value) {
        if (a.getId().equals(b.getId())) {
            return;
        }
        int clamped = Math.max(MIN, Math.min(MAX, value));
        a.setRelationValue(b.getId(), clamped);
        b.setRelationValue(a.getId(), clamped);
    }

    /** Moves the gauge of the pair by delta (kept within -100..100). */
    public static void change(VillageEconomy a, VillageEconomy b, int delta) {
        set(a, b, (int) Math.max(MIN, Math.min(MAX, (long) a.getRelation(b.getId()) + delta)));
    }

    /** The two villages no longer know each other. */
    public static void forget(VillageEconomy a, VillageEconomy b) {
        a.forgetVillage(b.getId());
        b.forgetVillage(a.getId());
    }

    /**
     * Once a day: every gauge of the village moves back towards 0 (neutral) by relations.decayPerDay. Both villages
     * of a pair apply the same rule to the same value, so they stay equal.
     */
    public static void decay(VillageEconomy village) {
        int step = Config.RELATION_DECAY_PER_DAY.getAsInt();
        if (step == 0) {
            return;
        }
        for (Map.Entry<VillageId, Integer> relation : List.copyOf(village.getRelations().entrySet())) {
            int value = relation.getValue();
            int decayed = value > 0 ? Math.max(0, value - step) : Math.min(0, value + step);
            if (decayed != value) {
                village.setRelationValue(relation.getKey(), decayed);
            }
        }
    }

    /** True if the relation between seller and buyer forbids trading (embargo or conflict). */
    public static boolean tradeBlocked(VillageEconomy seller, VillageEconomy buyer) {
        return seller.knows(buyer.getId()) && state(seller, buyer).blocksTrade();
    }

    /**
     * After a trade between two villages that know each other, the gauge goes up by relations.relationPerTrade, but
     * a pair gains at most relations.maxTradeGainPerDay points a day from trades (step 7), however many they make.
     */
    public static void onTrade(VillageEconomy seller, VillageEconomy buyer) {
        if (!seller.knows(buyer.getId())) {
            return;
        }
        int gainedToday = seller.getTradeRelationGainToday(buyer.getId());
        int gain = Math.min(Config.RELATION_PER_TRADE.getAsInt(),
                Math.max(0, Config.RELATION_MAX_TRADE_GAIN_PER_DAY.getAsInt() - gainedToday));
        if (gain > 0) {
            change(seller, buyer, gain);
            seller.setTradeRelationGainToday(buyer.getId(), gainedToday + gain);
            buyer.setTradeRelationGainToday(seller.getId(), gainedToday + gain);
        }
    }

    /**
     * The neighbours a new village knows from the start: the relations.knownNeighbors nearest candidates within
     * relations.knownRadius blocks, nearest first.
     */
    public static List<VillageId> nearestNeighbors(List<Candidate> candidates) {
        long radius = Config.KNOWN_NEIGHBORS_RADIUS.getAsInt();
        List<Candidate> inRange = new ArrayList<>();
        for (Candidate candidate : candidates) {
            if (candidate.distanceSquared() <= radius * radius) {
                inRange.add(candidate);
            }
        }
        inRange.sort(Comparator.comparingLong(Candidate::distanceSquared));
        List<VillageId> result = new ArrayList<>();
        for (int i = 0; i < Math.min(Config.KNOWN_NEIGHBORS.getAsInt(), inRange.size()); i++) {
            result.add(inRange.get(i).id());
        }
        return result;
    }
}
