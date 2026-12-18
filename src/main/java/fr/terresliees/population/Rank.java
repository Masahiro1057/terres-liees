package fr.terresliees.population;

/**
 * A village's rank (phase 3, step 11), in order. Stored by name: never rename the values.
 */
public enum Rank {
    OUTPOST("avant-poste"),
    HAMLET("hameau"),
    TOWN("bourg"),
    CITY("ville");

    private final String frenchName;

    Rank(String frenchName) {
        this.frenchName = frenchName;
    }

    /** The rank's name for players, in French. */
    public String frenchName() {
        return frenchName;
    }

    /** The next rank, or null for a city. */
    public Rank next() {
        return this == CITY ? null : values()[ordinal() + 1];
    }

    public static Rank byName(String name) {
        try {
            return valueOf(name);
        } catch (IllegalArgumentException e) {
            return OUTPOST;
        }
    }
}
