package fr.terresliees.diplomacy;

/** State of the relation between two villages (phase 3, step 6), from the gauge: see {@link RelationRules#state}. */
public enum RelationState {
    ALLY("allié"),
    NEUTRAL("neutre"),
    TENSE("tendu"),
    EMBARGO("embargo"),
    CONFLICT("conflit");

    private final String label;

    RelationState(String label) {
        this.label = label;
    }

    /** French name, for the debug command. */
    public String label() {
        return label;
    }

    /** Embargo and conflict stop all trade between the two villages. */
    public boolean blocksTrade() {
        return this == EMBARGO || this == CONFLICT;
    }
}
