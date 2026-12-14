package fr.terresliees.governor;

/** What a governor cares about most (phase 3, step 1). Stored by name: never rename. */
public enum Priority {
    WEALTH("richesse"),
    POWER("puissance"),
    KNOWLEDGE("savoir"),
    WELLBEING("bien-être");

    private final String label;

    Priority(String label) {
        this.label = label;
    }

    /** French name, for the debug command. */
    public String label() {
        return label;
    }

    /** The priority with this name, or null if there is none. */
    public static Priority fromName(String name) {
        for (Priority priority : values()) {
            if (priority.name().equals(name)) {
                return priority;
            }
        }
        return null;
    }
}
