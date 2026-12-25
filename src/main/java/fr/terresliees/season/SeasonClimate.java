package fr.terresliees.season;

/** How a village's fields feel the seasons, from its biome (config seasons.warmBiomes and coldBiomes). */
public enum SeasonClimate {
    TEMPERATE("tempéré"),
    COLD("froid"),
    WARM("chaud");

    private final String french;

    SeasonClimate(String french) {
        this.french = french;
    }

    public String french() {
        return french;
    }
}
