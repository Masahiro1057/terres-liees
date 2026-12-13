package fr.terresliees.economy;

/**
 * The kinds of trades a village offers, unlocked by its specialty level (phase 2, step 4).
 * The trades themselves come with the trading post (step 11).
 */
public enum TradeTier {
    /** Level 1: raw resources (logs, ores, fish...). */
    RAW_RESOURCES(1),
    /** Level 2: crafted items. */
    CRAFTED_ITEMS(2),
    /** Level 3: enchanted books and advanced items. */
    ADVANCED_ITEMS(3);

    private final int requiredLevel;

    TradeTier(int requiredLevel) {
        this.requiredLevel = requiredLevel;
    }

    public int getRequiredLevel() {
        return requiredLevel;
    }
}
