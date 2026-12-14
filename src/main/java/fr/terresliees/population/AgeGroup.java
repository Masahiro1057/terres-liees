package fr.terresliees.population;

/** The three ages of a villager (phase 3, step 3). See {@link AgeRules#group}. */
public enum AgeGroup {
    CHILD("enfant"),
    ADULT("adulte"),
    ELDER("ancien");

    private final String label;

    AgeGroup(String label) {
        this.label = label;
    }

    /** French name, for the debug command. */
    public String label() {
        return label;
    }
}
