package fr.terresliees.governor;

/** The four character traits of a governor, from 0 to 100 (phase 3, step 1). Stored by name: never rename. */
public enum Trait {
    AMBITION("ambition"),
    PRUDENCE("prudence"),
    GENEROSITY("générosité"),
    AGGRESSIVENESS("agressivité");

    private final String label;

    Trait(String label) {
        this.label = label;
    }

    /** French name, for the debug command. */
    public String label() {
        return label;
    }
}
