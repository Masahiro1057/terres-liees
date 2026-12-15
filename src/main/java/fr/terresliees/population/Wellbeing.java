package fr.terresliees.population;

import net.minecraft.nbt.CompoundTag;

/**
 * Well-being of a village on one day (phase 3, step 5): five gauges and the weighted score, all from 0 to 100.
 * See {@link WellbeingRules#compute}.
 */
public record Wellbeing(int food, int housing, int safety, int employment, int salary, int score) {

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("food", food);
        tag.putInt("housing", housing);
        tag.putInt("safety", safety);
        tag.putInt("employment", employment);
        tag.putInt("salary", salary);
        tag.putInt("score", score);
        return tag;
    }

    public static Wellbeing load(CompoundTag tag) {
        return new Wellbeing(tag.getInt("food"), tag.getInt("housing"), tag.getInt("safety"), tag.getInt("employment"),
                tag.getInt("salary"), tag.getInt("score"));
    }
}
