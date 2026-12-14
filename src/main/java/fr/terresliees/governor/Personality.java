package fr.terresliees.governor;

/**
 * How a governor behaves with other villages (phase 3, step 1). It is not stored: it is deduced from the traits
 * by {@link GovernorRules#personality}, so it changes if the traits change.
 */
public enum Personality {
    /** Keeps its word and its partners. */
    LOYAL("loyal"),
    /** Goes where the best deal is. */
    OPPORTUNIST("opportuniste"),
    /** Avoids risks, prefers to depend on no one. */
    CAUTIOUS("prudent");

    private final String label;

    Personality(String label) {
        this.label = label;
    }

    /** French name, for the debug command. */
    public String label() {
        return label;
    }
}
