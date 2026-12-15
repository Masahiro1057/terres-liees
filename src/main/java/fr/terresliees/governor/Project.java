package fr.terresliees.governor;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;

/**
 * A governor's building project (phase 3, step 9b): upgrade the building of this type at this position to
 * targetLevel, to produce the need (a needs category key) at home. Carried out from step 9c.
 */
public record Project(ResourceLocation buildingType, BlockPos position, int targetLevel, String need, long startDay) {

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putString("buildingType", buildingType.toString());
        tag.putLong("position", position.asLong());
        tag.putInt("targetLevel", targetLevel);
        tag.putString("need", need);
        tag.putLong("startDay", startDay);
        return tag;
    }

    /** The saved project, or null if it cannot be read. */
    public static Project load(CompoundTag tag) {
        ResourceLocation type = ResourceLocation.tryParse(tag.getString("buildingType"));
        if (type == null || !tag.contains("position")) {
            return null;
        }
        return new Project(type, BlockPos.of(tag.getLong("position")), tag.getInt("targetLevel"), tag.getString("need"),
                tag.getLong("startDay"));
    }
}
