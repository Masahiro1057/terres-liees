package fr.terresliees.economy;

import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

/**
 * Identifies an economic village: the MineColonies colony it belongs to.
 * MineColonies colony ids are only unique within a dimension, so the dimension is part of the id.
 */
public record VillageId(ResourceKey<Level> dimension, int colonyId) {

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
