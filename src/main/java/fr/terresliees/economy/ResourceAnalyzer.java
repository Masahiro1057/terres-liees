package fr.terresliees.economy;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import fr.terresliees.Config;
import fr.terresliees.TerresLiees;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Finds the natural resources around a village by sampling the blocks and biomes of the land.
 * Mod-agnostic: it only uses block and biome tags from the config, never a fixed list of blocks or biomes.
 *
 * Runs once per village. Only loaded chunks are read: chunks are never loaded or generated for the analysis.
 */
public final class ResourceAnalyzer {

    /** What the analysis found. {@code columnsScanned == 0} means nothing could be read (chunks not loaded). */
    public record Result(Map<ResourceLocation, Long> resources, int columnsScanned) {
    }

    private record BiomeResource(TagKey<Biome> biomeTag, ResourceLocation item) {
    }

    private ResourceAnalyzer() {
    }

    public static Result analyze(ServerLevel level, BlockPos center) {
        int radius = Config.SCAN_RADIUS.getAsInt();
        int step = Config.SCAN_STEP.getAsInt();
        int depth = Config.SCAN_DEPTH.getAsInt();
        // Each sampled column stands for a step x step square of land.
        long weight = (long) step * step;

        List<TagKey<Block>> blockTags = Config.RESOURCE_BLOCK_TAGS.get().stream()
                .map(tag -> TagKey.create(Registries.BLOCK, ResourceLocation.parse(tag)))
                .toList();
        List<BiomeResource> biomeResources = readBiomeResources();

        Map<ResourceLocation, Long> found = new HashMap<>();
        int columnsScanned = 0;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

        for (int x = center.getX() - radius; x <= center.getX() + radius; x += step) {
            for (int z = center.getZ() - radius; z <= center.getZ() + radius; z += step) {
                if (!level.hasChunk(x >> 4, z >> 4)) {
                    continue;
                }
                columnsScanned++;
                int surface = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);

                // Biome at the surface of the column.
                Holder<Biome> biome = level.getBiome(pos.set(x, surface, z));
                for (BiomeResource biomeResource : biomeResources) {
                    if (biome.is(biomeResource.biomeTag())) {
                        found.merge(biomeResource.item(), weight, Long::sum);
                    }
                }

                // Blocks from the surface down.
                int bottom = Math.max(level.getMinBuildHeight(), surface - depth);
                for (int y = surface; y >= bottom; y--) {
                    BlockState state = level.getBlockState(pos.set(x, y, z));
                    for (TagKey<Block> tag : blockTags) {
                        if (state.is(tag)) {
                            itemOf(state).ifPresent(item -> found.merge(item, weight, Long::sum));
                            break; // count a block only once, even if it is in several tags
                        }
                    }
                }
            }
        }

        long minAbundance = Config.MIN_ABUNDANCE.getAsInt();
        found.values().removeIf(amount -> amount < minAbundance);
        return new Result(found, columnsScanned);
    }

    /**
     * Items a biome gives as resources (config biomeResources), for a site whose chunks are not generated
     * (virtual villages, phase 4 step 0a).
     */
    public static List<ResourceLocation> biomeItems(Holder<Biome> biome) {
        List<ResourceLocation> items = new ArrayList<>();
        for (BiomeResource biomeResource : readBiomeResources()) {
            if (biome.is(biomeResource.biomeTag())) {
                items.add(biomeResource.item());
            }
        }
        return items;
    }

    /** The item a block gives as a resource, if it has one (some blocks, like fire, have no item). */
    private static Optional<ResourceLocation> itemOf(BlockState state) {
        Item item = state.getBlock().asItem();
        return item == Items.AIR ? Optional.empty() : Optional.of(BuiltInRegistries.ITEM.getKey(item));
    }

    private static List<BiomeResource> readBiomeResources() {
        List<BiomeResource> result = new ArrayList<>();
        for (String entry : Config.BIOME_RESOURCES.get()) {
            String[] parts = entry.split("=");
            ResourceLocation item = ResourceLocation.parse(parts[1].trim());
            if (!BuiltInRegistries.ITEM.containsKey(item)) {
                TerresLiees.LOGGER.warn("Unknown item {} in biomeResources config, ignored", item);
                continue;
            }
            result.add(new BiomeResource(
                    TagKey.create(Registries.BIOME, ResourceLocation.parse(parts[0].trim())), item));
        }
        return result;
    }
}
