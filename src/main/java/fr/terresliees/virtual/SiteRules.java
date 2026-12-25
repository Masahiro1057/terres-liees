package fr.terresliees.virtual;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

import fr.terresliees.Config;
import fr.terresliees.economy.ResourceAnalyzer;
import fr.terresliees.economy.Specialty;
import fr.terresliees.economy.SpecialtyRules;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.biome.Biome;

/**
 * Whether a virtual village can be founded at a position (phase 4, step 0a-2): far enough from every other village,
 * on dry and rather flat land, in a biome where something grows. The land is read through {@link Terrain}, so
 * GameTests use an invented one; {@link StartingVillages} gives the world generator's, which loads no chunk.
 */
public final class SiteRules {

    /** The land, as the world generator would make it. */
    public interface Terrain {
        /** Height of the solid ground (first free block above it), under the water if there is any. */
        int groundHeight(int x, int z);

        Holder<Biome> biome(int x, int y, int z);

        /** The ground is under water below this height. */
        int seaLevel();

        boolean inWorld(int x, int z);
    }

    public enum Verdict {
        OK("site valable"),
        TOO_CLOSE("trop près d'un autre village ou d'une colonie"),
        OUTSIDE("hors des limites du monde"),
        BIOME("biome exclu (océan, rivière, plage, sommet)"),
        NO_CROPS("rien ne pousse dans ce biome"),
        WATER("sous l'eau, ou trop d'eau autour"),
        STEEP("terrain trop en pente");

        private final String french;

        Verdict(String french) {
            this.french = french;
        }

        public String french() {
            return french;
        }
    }

    /**
     * Result for a position.
     *
     * @param heightDifference between the lowest and the highest measured points (0 if not measured)
     * @param biome            null if not read
     */
    public record Check(Verdict verdict, int x, int y, int z, int heightDifference, Holder<Biome> biome) {
        public boolean ok() {
            return verdict == Verdict.OK;
        }
    }

    private SiteRules() {
    }

    /** Smallest distance between a new village and the others, given MineColonies' largest colony radius in chunks. */
    public static int minSpacing(int maxColonyRadiusChunks) {
        return Math.max(Config.SITE_MIN_SPACING.getAsInt(), 2 * 16 * maxColonyRadiusChunks + 150);
    }

    /** True if the position is at least {@code spacing} blocks (horizontally) from every occupied center. */
    public static boolean farEnough(int x, int z, Collection<BlockPos> occupied, int spacing) {
        for (BlockPos other : occupied) {
            long dx = x - other.getX();
            long dz = z - other.getZ();
            if (dx * dx + dz * dz < (long) spacing * spacing) {
                return false;
            }
        }
        return true;
    }

    /** Checks a position, cheapest tests first (a height costs much more than a biome). */
    public static Check check(Terrain terrain, int x, int z, Collection<BlockPos> occupied, int spacing) {
        if (!terrain.inWorld(x, z)) {
            return new Check(Verdict.OUTSIDE, x, 0, z, 0, null);
        }
        if (!farEnough(x, z, occupied, spacing)) {
            return new Check(Verdict.TOO_CLOSE, x, 0, z, 0, null);
        }
        // A first look well above the sea avoids measuring the ground of the oceans.
        Holder<Biome> glimpse = terrain.biome(x, terrain.seaLevel() + 64, z);
        if (excluded(glimpse)) {
            return new Check(Verdict.BIOME, x, 0, z, 0, glimpse);
        }
        int y = terrain.groundHeight(x, z);
        if (y < terrain.seaLevel()) {
            return new Check(Verdict.WATER, x, y, z, 0, glimpse);
        }
        Holder<Biome> biome = terrain.biome(x, y, z);
        if (excluded(biome)) {
            return new Check(Verdict.BIOME, x, y, z, 0, biome);
        }
        if (!hasCrops(biome)) {
            return new Check(Verdict.NO_CROPS, x, y, z, 0, biome);
        }
        int radius = Config.SITE_RADIUS.getAsInt();
        int lowest = y;
        int highest = y;
        int wet = 0;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) {
                    continue;
                }
                int height = terrain.groundHeight(x + dx * radius, z + dz * radius);
                if (height < terrain.seaLevel()) {
                    wet++;
                    height = terrain.seaLevel(); // the depth of the water is no slope
                }
                lowest = Math.min(lowest, height);
                highest = Math.max(highest, height);
                if (wet > Config.SITE_MAX_WET_POINTS.getAsInt()) {
                    return new Check(Verdict.WATER, x, y, z, highest - lowest, biome);
                }
                if (highest - lowest > Config.SITE_MAX_HEIGHT_DIFFERENCE.getAsInt()) {
                    return new Check(Verdict.STEEP, x, y, z, highest - lowest, biome);
                }
            }
        }
        return new Check(Verdict.OK, x, y, z, highest - lowest, biome);
    }

    static boolean excluded(Holder<Biome> biome) {
        for (String tag : Config.SITE_EXCLUDED_BIOMES.get()) {
            if (biome.is(TagKey.create(Registries.BIOME, ResourceLocation.parse(tag)))) {
                return true;
            }
        }
        return false;
    }

    /** True if farmers have something to grow there: a crop of the biome's climate or of the biome itself. */
    static boolean hasCrops(Holder<Biome> biome) {
        Map<ResourceLocation, Long> resources = new LinkedHashMap<>();
        VirtualClimate.of(biome).ifPresent(climate -> resources.putAll(climate.resources()));
        ResourceAnalyzer.biomeItems(biome).forEach(item -> resources.put(item, 1L));
        return SpecialtyRules.groupBySpecialty(resources).containsKey(Specialty.FARMING);
    }

    /** True if a village there would be a farming one. */
    static boolean isFarming(Holder<Biome> biome) {
        return SpecialtyRules.chooseSpecialty(VirtualVillageRules.naturalResources(
                VirtualClimate.of(biome).orElse(null), java.util.List.of(biome), 10_000)) == Specialty.FARMING;
    }

    /** True if the village would have wood: every climate but those without logs. */
    static boolean hasWood(Holder<Biome> biome) {
        return VirtualClimate.of(biome).map(VirtualClimate::hasWood).orElse(true);
    }
}
