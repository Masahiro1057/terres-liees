package fr.terresliees.diplomacy;

import fr.terresliees.Config;
import fr.terresliees.economy.EconomyData;
import fr.terresliees.economy.VillageEconomy;
import fr.terresliees.journal.JournalEntry;
import fr.terresliees.economy.VillageId;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.core.BlockPos;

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
        RelationState before = a.knows(b.getId()) ? state(a, b) : RelationState.NEUTRAL;
        a.setRelationValue(b.getId(), clamped);
        b.setRelationValue(a.getId(), clamped);
        RelationState after = state(clamped);
        if (after != before) { // in both journals (step 12)
            String text = stateChange(a.getName(), b.getName(), before, after);
            a.note(JournalEntry.Kind.RELATION, text);
            b.note(JournalEntry.Kind.RELATION, text);
        }
    }

    /** Journal line when the relation between two villages changes state (phase 3, step 12). */
    public static String stateChange(String a, String b, RelationState before, RelationState after) {
        boolean better = after.ordinal() < before.ordinal(); // ALLY first, CONFLICT last
        return switch (after) {
            case ALLY -> a + " et " + b + " deviennent alliés.";
            case NEUTRAL -> better ? "Les relations entre " + a + " et " + b + " s'apaisent : elles redeviennent neutres."
                    : a + " et " + b + " ne sont plus alliés : leurs relations redeviennent neutres.";
            case TENSE -> better ? "Fin de l'embargo entre " + a + " et " + b + " ; les relations restent tendues."
                    : "Les relations entre " + a + " et " + b + " se tendent.";
            case EMBARGO -> better ? "Fin du conflit entre " + a + " et " + b + " ; l'embargo demeure."
                    : "Embargo entre " + a + " et " + b + " : plus aucun échange entre eux.";
            case CONFLICT -> "Conflit ouvert entre " + a + " et " + b + ".";
        };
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
    /** True on the calendar days when gauges move back towards neutral (every relations.decayIntervalDays days). */
    public static boolean decaysToday(long calendarDay) {
        return calendarDay % Config.RELATION_DECAY_INTERVAL_DAYS.getAsInt() == 0;
    }

    public static void decay(VillageEconomy village) {
        decay(null, village);
    }

    /**
     * Same as {@link #decay(VillageEconomy)}; with the data, a change of state is also written in the village's
     * journal (the other village writes it when its own gauge decays, the same day).
     */
    public static void decay(EconomyData data, VillageEconomy village) {
        int step = Config.RELATION_DECAY_PER_DAY.getAsInt();
        if (step == 0) {
            return;
        }
        for (Map.Entry<VillageId, Integer> relation : List.copyOf(village.getRelations().entrySet())) {
            int value = relation.getValue();
            int decayed = value > 0 ? Math.max(0, value - step) : Math.min(0, value + step);
            if (decayed != value) {
                village.setRelationValue(relation.getKey(), decayed);
                RelationState before = state(value);
                RelationState after = state(decayed);
                if (data != null && before != after) {
                    String other = data.get(relation.getKey()).map(VillageEconomy::getName)
                            .orElse(String.valueOf(relation.getKey().colonyId()));
                    village.note(JournalEntry.Kind.RELATION, stateChange(village.getName(), other, before, after));
                }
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
     * A new village (with a center) gets to know its nearest neighbours: the relations.knownNeighbors nearest villages
     * of its dimension within relations.knownNeighborsRadius, MineColonies colonies and virtual villages alike (test
     * villages have no place in the world). Both sides know each other, with a neutral gauge. Done once per village.
     *
     * @param colonyCenters centers of the colonies as MineColonies knows them: some may have no village record yet
     */
    public static void discoverNeighbors(EconomyData data, VillageEconomy village, Map<VillageId, BlockPos> colonyCenters) {
        BlockPos center = village.getCenter();
        if (center == null) {
            return;
        }
        Map<VillageId, BlockPos> centers = new HashMap<>(colonyCenters);
        for (VillageEconomy other : data.getAll()) {
            if (!other.getId().isTest() && other.getCenter() != null) {
                centers.putIfAbsent(other.getId(), other.getCenter());
            }
        }
        List<Candidate> candidates = new ArrayList<>();
        centers.forEach((id, position) -> {
            if (!id.equals(village.getId()) && id.dimension().equals(village.getId().dimension())) {
                candidates.add(new Candidate(id, (long) center.distSqr(position)));
            }
        });
        for (VillageId neighbor : nearestNeighbors(candidates)) {
            meet(village, data.getOrCreate(neighbor));
        }
        village.markNeighborsDiscovered();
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
