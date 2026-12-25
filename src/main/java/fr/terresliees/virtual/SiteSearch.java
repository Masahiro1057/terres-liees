package fr.terresliees.virtual;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import fr.terresliees.Config;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;

/**
 * Looks for the sites of the starting villages, one position per {@link #step} so that the work can be
 * interrupted (phase 4, step 0a-2). For each village in turn it draws positions in its ring, in its own sector first and
 * then all around, until enough good ones are found or the attempts run out, and keeps the best: the flattest, with
 * a penalty for a biome the ring already has. In the near ring a minimum of villages must be farming ones and have wood, unless no such
 * site exists. If a village of the near ring finds no site, its search goes on a little further (config
 * nearRing.lastResortDistance). Nothing is created here.
 */
public final class SiteSearch {

    /** A village to place, {@code minDistance} to {@code maxDistance} blocks from the search's center. */
    public record Slot(VirtualProfile profile, boolean near, int minDistance, int maxDistance) {
    }

    public record Site(Slot slot, SiteRules.Check check) {
        public BlockPos center() {
            return new BlockPos(check.x(), check.y(), check.z());
        }
    }

    private final SiteRules.Terrain terrain;
    private final BlockPos center;
    private final int spacing;
    private final List<Slot> slots;
    private final RandomSource random;
    private final List<BlockPos> occupied;
    private final List<Site> sites = new ArrayList<>();
    private final Map<SiteRules.Verdict, Integer> verdicts = new EnumMap<>(SiteRules.Verdict.class);
    private final double firstAngle;
    private int slotIndex;
    private int attempt;
    private final List<SiteRules.Check> candidates = new ArrayList<>();
    /** Good sites that would leave the ring short of wood or food: used only if there is nothing else. */
    private final List<SiteRules.Check> lastResorts = new ArrayList<>();

    public SiteSearch(SiteRules.Terrain terrain, BlockPos center, Collection<BlockPos> occupied, int spacing,
                      List<Slot> slots, RandomSource random) {
        this.terrain = terrain;
        this.center = center;
        this.occupied = new ArrayList<>(occupied);
        this.spacing = spacing;
        this.slots = List.copyOf(slots);
        this.random = random;
        this.firstAngle = random.nextDouble() * Mth.TWO_PI;
    }

    public boolean finished() {
        return slotIndex >= slots.size();
    }

    public List<Site> sites() {
        return List.copyOf(sites);
    }

    /** How many positions got each verdict, for the log. */
    public Map<SiteRules.Verdict, Integer> verdicts() {
        return new EnumMap<>(verdicts);
    }

    /** Villages asked for. */
    public int wanted() {
        return slots.size();
    }

    /** Tests one position for the current village; does nothing once finished. */
    public void step() {
        if (finished()) {
            return;
        }
        Slot slot = slots.get(slotIndex);
        int maxAttempts = Config.SITE_MAX_ATTEMPTS.getAsInt();
        long ringSize = slots.stream().filter(other -> other.near() == slot.near()).count();
        long rank = slots.subList(0, slotIndex).stream().filter(other -> other.near() == slot.near()).count();
        // The sector widens from the village's own share of the circle to the whole circle.
        double share = Mth.TWO_PI / ringSize;
        double width = share + (Mth.TWO_PI - share) * attempt / maxAttempts;
        double angle = firstAngle + rank * share + (random.nextDouble() - 0.5) * width;
        // Near ring with no site after half of the attempts: look a little further rather than leave a village out.
        int maxDistance = slot.near() && candidates.isEmpty() && attempt >= maxAttempts / 2
                ? Math.max(slot.maxDistance(), Config.NEAR_RING_LAST_RESORT_DISTANCE.getAsInt()) : slot.maxDistance();
        double distance = slot.minDistance() + random.nextDouble() * (maxDistance - slot.minDistance());
        int x = center.getX() + (int) Math.round(Math.cos(angle) * distance);
        int z = center.getZ() + (int) Math.round(Math.sin(angle) * distance);

        SiteRules.Check check = SiteRules.check(terrain, x, z, occupied, spacing);
        verdicts.merge(check.verdict(), 1, Integer::sum);
        if (check.ok()) {
            (allowed(slot, check) ? candidates : lastResorts).add(check);
        }
        attempt++;
        if (candidates.size() >= Config.SITE_CANDIDATES.getAsInt() || attempt >= maxAttempts) {
            choose(slot);
        }
    }

    /**
     * In the near ring, the farming villages that feed the others come first, then the ones with wood: a woodless site is fine only once there are enough of them
     * (otherwise a village in the desert could take the room of the only forest around).
     */
    private boolean allowed(Slot slot, SiteRules.Check check) {
        if (!slot.near()) {
            return true;
        }
        if (sites.stream().filter(site -> site.slot().near() && SiteRules.isFarming(site.check().biome())).count()
                < Config.NEAR_RING_MIN_FARMING.getAsInt() && !SiteRules.isFarming(check.biome())) {
            return false;
        }
        if (SiteRules.hasWood(check.biome())) {
            return true;
        }
        return sites.stream().filter(site -> site.slot().near() && SiteRules.hasWood(site.check().biome())).count()
                >= Config.NEAR_RING_MIN_WOODED.getAsInt();
    }

    private void choose(Slot slot) {
        SiteRules.Check best = null;
        long bestScore = Long.MAX_VALUE;
        for (SiteRules.Check check : candidates.isEmpty() ? lastResorts : candidates) {
            long same = sites.stream().filter(site -> site.slot().near() == slot.near()
                    && site.check().biome().equals(check.biome())).count();
            long score = check.heightDifference() + same * Config.SITE_SAME_BIOME_PENALTY.getAsInt();
            if (score < bestScore) {
                best = check;
                bestScore = score;
            }
        }
        if (best != null) {
            Site site = new Site(slot, best);
            sites.add(site);
            occupied.add(site.center());
        }
        candidates.clear();
        lastResorts.clear();
        attempt = 0;
        slotIndex++;
    }
}
