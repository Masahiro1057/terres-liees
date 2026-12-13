package fr.terresliees.economy;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;

/**
 * One thing a village produces: a resource (an item id such as "minecraft:oak_log", so it works with any mod)
 * and the amount produced per Minecraft day.
 */
public record Production(ResourceLocation resource, long amountPerDay) {

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putString("resource", resource.toString());
        tag.putLong("amountPerDay", amountPerDay);
        return tag;
    }

    public static Production load(CompoundTag tag) {
        return new Production(ResourceLocation.parse(tag.getString("resource")), tag.getLong("amountPerDay"));
    }
}
