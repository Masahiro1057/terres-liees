package fr.terresliees.population;

import fr.terresliees.Config;
import fr.terresliees.diplomacy.RelationRules;
import fr.terresliees.economy.EconomyData;
import fr.terresliees.economy.SalaryRules;
import fr.terresliees.economy.VillageEconomy;
import fr.terresliees.economy.VillageId;
import net.minecraft.util.RandomSource;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.IntUnaryOperator;

/**
 * Migrations (phase 3, step 10a: decisions), plain rules with no MineColonies so GameTests cover them. Each calendar
 * day, every adult of a village of at least {@code migration.minPopulation} inhabitants (a hamlet) may decide to
 * leave: the chance is small even in a stable village and grows as well-being falls. It goes to the best known
 * village that lives better: well-being gained, relation and distance (config section {@code migration}). With nowhere
 * better to go, it stays. Step 10b carries the decisions out ({@link MigrationService}): see {@link #arrival}.
 */
public final class MigrationRules {

    /** A citizen as the rules see it: its id, name, and whether it is a child (children never leave alone). */
    public record Resident(int id, String name, boolean child) {
    }

    /** A possible destination and its score (the higher, the better). */
    public record Destination(VillageEconomy village, long score) {
    }

    private MigrationRules() {
    }

    /** Migrations are on, and the village is big enough (a hamlet) and has a well-being score. */
    public static boolean canLeave(VillageEconomy village) {
        return Config.MIGRATION_ENABLED.getAsBoolean() && village.getWellbeing() != null
                && village.getPopulation() >= Config.MIGRATION_MIN_POPULATION.getAsInt();
    }

    /**
     * Daily chance (ten-thousandths) that one adult decides to leave: {@code minChance} at well-being 100, rising in a
     * straight line to {@code maxChance} at 0.
     */
    public static int departureChance(int wellbeingScore) {
        int score = Math.max(0, Math.min(100, wellbeingScore));
        int min = Config.MIGRATION_MIN_CHANCE.getAsInt();
        int max = Math.max(min, Config.MIGRATION_MAX_CHANCE.getAsInt());
        return min + (max - min) * (100 - score) / 100;
    }

    /**
     * Where a migrant of the village may go, best first: known hamlets (at least {@code minPopulation} inhabitants,
     * like for departures) below the cap of their buildings (step 11) with a well-being score at least
     * {@code minWellbeingGain} above the village's, trade not blocked either way (no embargo or conflict). Score =
     * well-being gained x weight + relation x weight - distance in hundreds of blocks x weight.
     */
    public static List<Destination> destinations(EconomyData data, VillageEconomy origin) {
        List<Destination> result = new ArrayList<>();
        if (origin.getWellbeing() == null) {
            return result;
        }
        int originScore = origin.getWellbeing().score();
        for (VillageId id : origin.getRelations().keySet()) {
            VillageEconomy other = data.get(id).orElse(null);
            if (other == null || id.isVirtual() // no colony to arrive in before step 0b
                    || other.getWellbeing() == null
                    || other.getPopulation() < Config.MIGRATION_MIN_POPULATION.getAsInt()
                    || GrowthRules.atCap(other)
                    || RelationRules.tradeBlocked(origin, other)
                    || RelationRules.tradeBlocked(other, origin)) {
                continue;
            }
            int gain = other.getWellbeing().score() - originScore;
            if (gain < Config.MIGRATION_MIN_WELLBEING_GAIN.getAsInt()) {
                continue;
            }
            long score = (long) gain * Config.MIGRATION_WELLBEING_WEIGHT.getAsInt()
                    + (long) origin.getRelation(id) * Config.MIGRATION_RELATION_WEIGHT.getAsInt()
                    - distance(origin, other) * Config.MIGRATION_DISTANCE_WEIGHT.getAsInt() / 100;
            result.add(new Destination(other, score));
        }
        result.sort(Comparator.comparingLong(Destination::score).reversed());
        return result;
    }

    /**
     * Today's departures from the village: each adult draws its chance, in the order given, until
     * {@code maxDeparturesPerDay}; each one goes to the best destination. Nothing if the village cannot lose anybody or
     * nobody lives better. The migrations are DECIDED: carrying them out is step 10b.
     */
    public static List<Migration> decideDay(EconomyData data, VillageEconomy origin, List<Resident> residents, long today,
                                            RandomSource random) {
        return decideDay(data, origin, residents, today, random::nextInt);
    }

    /** Same, with the draws given (roll(10 000) returns 0 to 9 999), for GameTests. */
    public static List<Migration> decideDay(EconomyData data, VillageEconomy origin, List<Resident> residents, long today,
                                            IntUnaryOperator roll) {
        List<Migration> decided = new ArrayList<>();
        if (!canLeave(origin)) {
            return decided;
        }
        List<Destination> destinations = destinations(data, origin);
        if (destinations.isEmpty()) {
            return decided;
        }
        int chance = departureChance(origin.getWellbeing().score());
        int max = Config.MIGRATION_MAX_DEPARTURES_PER_DAY.getAsInt();
        for (Resident resident : residents) {
            if (decided.size() >= max) {
                break;
            }
            if (resident.child() || chance <= 0 || roll.applyAsInt(10_000) >= chance) {
                continue;
            }
            VillageEconomy to = destinations.get(0).village();
            decided.add(new Migration(today, resident.id(), resident.name(), origin.getId(), origin.getName(),
                    to.getId(), to.getName(), Migration.Outcome.DECIDED));
        }
        return decided;
    }

    /** Visitors a tavern welcomes per level (MineColonies' own rule: it stops inviting at 3 x level). */
    public static final int VISITORS_PER_TAVERN_LEVEL = 3;

    /**
     * Where a migrant arrives (step 10b): the tavern if there is one with room (level above 0, fewer visitors than
     * 3 x level), otherwise the town hall as a new citizen if there is one and a free bed, otherwise nowhere (it stays
     * home: no crash, nobody lost).
     *
     * @param tavernLevel the level of the destination's tavern with the most room, 0 if none
     */
    public static Migration.Outcome arrival(int tavernLevel, int tavernVisitors, boolean townHall, int citizens,
                                            int maxCitizens) {
        if (tavernLevel > 0 && tavernVisitors < tavernLevel * VISITORS_PER_TAVERN_LEVEL) {
            return Migration.Outcome.TAVERN;
        }
        if (townHall && citizens < maxCitizens) {
            return Migration.Outcome.TOWN_HALL;
        }
        return Migration.Outcome.STAYED;
    }

    /** A migrant's recruitment cost at the tavern: {@code recruitCostPercent} of MineColonies' usual cost, at least 1. */
    public static int recruitCount(int usualCount) {
        return Math.max(1, (int) ((long) usualCount * Config.MIGRATION_RECRUIT_COST_PERCENT.getAsInt() / 100));
    }

    /**
     * What the departure changes in the village it leaves: its savings go back to the treasury (money conserved, like
     * a death) and its age is forgotten.
     *
     * @return the savings returned to the treasury
     */
    public static long onDeparture(VillageEconomy origin, int citizenId) {
        long savings = SalaryRules.returnSavings(origin, citizenId);
        origin.forgetCitizenAge(citizenId);
        return savings;
    }

    /** Blocks between the two villages' centers; 0 if either has none (test villages). */
    static long distance(VillageEconomy a, VillageEconomy b) {
        if (a.getCenter() == null || b.getCenter() == null) {
            return 0;
        }
        return (long) Math.sqrt(a.getCenter().distSqr(b.getCenter()));
    }
}
