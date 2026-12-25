package fr.terresliees.season;

/** The four seasons, in order. */
public enum YearSeason {
    SPRING("printemps"),
    SUMMER("été"),
    AUTUMN("automne"),
    WINTER("hiver");

    private final String french;

    YearSeason(String french) {
        this.french = french;
    }

    public String french() {
        return french;
    }
}
