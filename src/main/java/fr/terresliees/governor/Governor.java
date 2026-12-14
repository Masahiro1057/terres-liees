package fr.terresliees.governor;

import net.minecraft.nbt.CompoundTag;

/**
 * The governor of a village (phase 3, step 1): a name, four traits from 0 to 100 and a priority. Immutable: to change
 * it, build a new one ({@code withTrait}, {@code withName}, {@code withPriority}) and give it to the village, which
 * saves it. Its personality is deduced from the traits by {@link GovernorRules#personality}.
 */
public record Governor(String name, int ambition, int prudence, int generosity, int aggressiveness, Priority priority) {
    public static final int MIN_TRAIT = 0;
    public static final int MAX_TRAIT = 100;

    public Governor {
        for (int value : new int[] {ambition, prudence, generosity, aggressiveness}) {
            if (value < MIN_TRAIT || value > MAX_TRAIT) {
                throw new IllegalArgumentException("trait out of range: " + value);
            }
        }
        if (priority == null) {
            throw new IllegalArgumentException("no priority");
        }
    }

    public int trait(Trait trait) {
        return switch (trait) {
            case AMBITION -> ambition;
            case PRUDENCE -> prudence;
            case GENEROSITY -> generosity;
            case AGGRESSIVENESS -> aggressiveness;
        };
    }

    public Governor withTrait(Trait trait, int value) {
        return new Governor(name,
                trait == Trait.AMBITION ? value : ambition,
                trait == Trait.PRUDENCE ? value : prudence,
                trait == Trait.GENEROSITY ? value : generosity,
                trait == Trait.AGGRESSIVENESS ? value : aggressiveness,
                priority);
    }

    public Governor withName(String newName) {
        return new Governor(newName, ambition, prudence, generosity, aggressiveness, priority);
    }

    public Governor withPriority(Priority newPriority) {
        return new Governor(name, ambition, prudence, generosity, aggressiveness, newPriority);
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putString("name", name);
        for (Trait trait : Trait.values()) {
            tag.putInt(trait.name(), trait(trait));
        }
        tag.putString("priority", priority.name());
        return tag;
    }

    /** Reads a saved governor; out-of-range traits are brought back into 0-100, an unknown priority becomes WEALTH. */
    public static Governor load(CompoundTag tag) {
        Priority priority = Priority.fromName(tag.getString("priority"));
        return new Governor(tag.getString("name"),
                clamp(tag.getInt(Trait.AMBITION.name())),
                clamp(tag.getInt(Trait.PRUDENCE.name())),
                clamp(tag.getInt(Trait.GENEROSITY.name())),
                clamp(tag.getInt(Trait.AGGRESSIVENESS.name())),
                priority == null ? Priority.WEALTH : priority);
    }

    private static int clamp(int value) {
        return Math.max(MIN_TRAIT, Math.min(MAX_TRAIT, value));
    }
}
