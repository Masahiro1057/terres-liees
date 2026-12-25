package fr.terresliees.population;

import fr.terresliees.Config;

/**
 * Well-being of a village (phase 3, step 5), from concrete needs only. Each gauge is 0 to 100 (rounded down), the
 * score is their weighted average (config section wellbeing). Computed once a day after the pay day, from a
 * {@link Input} that VillageService builds from MineColonies (GameTests pass hand-made ones).
 */
public final class WellbeingRules {

    /**
     * What the well-being is computed from.
     *
     * @param citizens        all citizens, children included
     * @param adults          citizens who are not children
     * @param housed          citizens who have a home
     * @param employedAdults  adults who have a job (guards included)
     * @param totalSaturation sum of the citizens' saturation (MineColonies, 0 to 20 each)
     * @param sick            citizens who are sick
     * @param guards          citizens whose job is in wellbeing.guardJobs
     * @param salariesPaid    pay actually received by the citizens on the last pay day (production pay included)
     */
    public record Input(int citizens, int adults, int housed, int employedAdults, double totalSaturation, int sick,
                        int guards, long salariesPaid, int foodSupplyPercent) {

        /** Without a food supply limit (a player's colony, whose citizens eat for real). */
        public Input(int citizens, int adults, int housed, int employedAdults, double totalSaturation, int sick,
                     int guards, long salariesPaid) {
            this(citizens, adults, housed, employedAdults, totalSaturation, sick, guards, salariesPaid, 100);
        }
    }

    private WellbeingRules() {
    }

    public static Wellbeing compute(Input input) {
        int food = foodGauge(input);
        int housing = share(input.housed(), input.citizens());
        int safety = safetyGauge(input);
        int employment = share(input.employedAdults(), input.adults());
        int salary = salaryGauge(input);
        return of(food, housing, safety, employment, salary);
    }

    /** A well-being from its five gauges, with the weighted score. */
    public static Wellbeing of(int food, int housing, int safety, int employment, int salary) {
        long weightFood = Config.WELLBEING_WEIGHT_FOOD.getAsInt();
        long weightHousing = Config.WELLBEING_WEIGHT_HOUSING.getAsInt();
        long weightSafety = Config.WELLBEING_WEIGHT_SAFETY.getAsInt();
        long weightEmployment = Config.WELLBEING_WEIGHT_EMPLOYMENT.getAsInt();
        long weightSalary = Config.WELLBEING_WEIGHT_SALARY.getAsInt();
        long totalWeight = weightFood + weightHousing + weightSafety + weightEmployment + weightSalary;
        int score = totalWeight == 0 ? 0 : (int) ((food * weightFood + housing * weightHousing + safety * weightSafety
                + employment * weightEmployment + salary * weightSalary) / totalWeight);
        return new Wellbeing(food, housing, safety, employment, salary, score);
    }

    /**
     * Average saturation compared with production.wellFedSaturation, no higher than the share of the day's food
     * consumption that was in stock (phase 3 step 9a) and what the variety of the meals allows (FoodVariety), both in
     * foodSupplyPercent. No citizen: 100.
     */
    static int foodGauge(Input input) {
        if (input.citizens() == 0) {
            return 100;
        }
        double average = input.totalSaturation() / input.citizens();
        return Math.min(toGauge(average / Config.WELL_FED_SATURATION.get()), input.foodSupplyPercent());
    }

    /**
     * Average of health (share of citizens not sick) and protection (guards compared with
     * wellbeing.guardsPerHundredCitizens per 100 citizens). No citizen: 100.
     */
    static int safetyGauge(Input input) {
        if (input.citizens() == 0) {
            return 100;
        }
        double health = 1.0 - (double) input.sick() / input.citizens();
        double guardsNeeded = input.citizens() * Config.GUARDS_PER_HUNDRED_CITIZENS.getAsInt() / 100.0;
        double protection = guardsNeeded <= 0 ? 1.0 : input.guards() / guardsNeeded;
        return toGauge((Math.min(1.0, health) + Math.min(1.0, protection)) / 2);
    }

    /**
     * Average pay per adult on the last pay day, compared with wellbeing.salaryComfortPercent of
     * (rent + food per day). No adult: 100.
     */
    static int salaryGauge(Input input) {
        if (input.adults() == 0) {
            return 100;
        }
        double averagePay = (double) input.salariesPaid() / input.adults();
        double comfort = (Config.RENT_PER_DAY.get() + Config.FOOD_PER_DAY.get())
                * Config.SALARY_COMFORT_PERCENT.getAsInt() / 100.0;
        return comfort <= 0 ? 100 : toGauge(averagePay / comfort);
    }

    /** part / whole as a gauge; an empty whole counts as full. */
    static int share(int part, int whole) {
        return whole == 0 ? 100 : toGauge((double) part / whole);
    }

    /** 0 to 1 (or more) as a gauge from 0 to 100, rounded down. */
    static int toGauge(double ratio) {
        return (int) Math.floor(Math.max(0.0, Math.min(1.0, ratio)) * 100 + 1e-9);
    }
}
