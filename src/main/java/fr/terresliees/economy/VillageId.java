package fr.terresliees.economy;

import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

/**
 * Identifies an economic village: the MineColonies colony it belongs to.
 * MineColonies colony ids are only unique within a dimension, so the dimension is part of the id.
 *
 * Test villages (created by a debug command, with no colony) have a negative id: MineColonies ids start at 1.
 * Virtual villages (phase 4, step 0a: starting villages with no colony yet) have an id of {@link #VIRTUAL_ID_BASE}
 * or below; they will get a colony id when they are materialized (step 0b).
 */
public record VillageId(ResourceKey<Level> dimension, int colonyId) {

    /** Highest id of a virtual village: -1000, -1001... Test villages use -1 to -999. */
    public static final int VIRTUAL_ID_BASE = -1000;

    /** True for a fictitious test village, which has no MineColonies colony. */
    public boolean isTest() {
        return colonyId < 0 && colonyId > VIRTUAL_ID_BASE;
    }

    /** True for a virtual starting village (phase 4, step 0a), which has no MineColonies colony yet. */
    public boolean isVirtual() {
        return colonyId <= VIRTUAL_ID_BASE;
    }

    /** True if the village belongs to a MineColonies colony. */
    public boolean hasColony() {
        return colonyId > 0;
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putString("dimension", dimension.location().toString());
        tag.putInt("colonyId", colonyId);
        return tag;
    }

    public static VillageId load(CompoundTag tag) {
        ResourceKey<Level> dimension = ResourceKey.create(Registries.DIMENSION,
                ResourceLocation.parse(tag.getString("dimension")));
        return new VillageId(dimension, tag.getInt("colonyId"));
    }

    @Override
    public String toString() {
        return dimension.location() + "#" + colonyId;
    }
}
