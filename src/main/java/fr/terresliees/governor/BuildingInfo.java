package fr.terresliees.governor;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;

/**
 * A MineColonies building as governors see it (phase 3, step 9b): its type (building id), position, level and
 * highest level. Read from the colony by VillageService; GameTests build them by hand.
 */
public record BuildingInfo(ResourceLocation type, BlockPos position, int level, int maxLevel) {
}
