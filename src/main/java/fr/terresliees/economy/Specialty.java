package fr.terresliees.economy;

/**
 * The production specialty of a village, chosen from its natural resources by {@link SpecialtyRules}.
 * The names are stored in the save file and used in the config: never rename an existing value, only add new ones.
 */
public enum Specialty {
    NONE,
    WOOD,
    ORE,
    FISHING,
    CONSTRUCTION,
    /** Crops grown by farmers, from the biomes around the village (added before phase 3, step 9c). */
    FARMING;

    /** Reads a specialty from the save file, falling back to NONE if the name is unknown. */
    public static Specialty fromName(String name) {
        for (Specialty specialty : values()) {
            if (specialty.name().equals(name)) {
                return specialty;
            }
        }
        return NONE;
    }
}
