package fr.terresliees.economy;

/**
 * The production specialty of a village. Specialty levels and the remaining specialties come in step 4.
 * The names are stored in the save file: never rename an existing value, only add new ones.
 */
public enum Specialty {
    NONE,
    WOOD,
    ORE;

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
