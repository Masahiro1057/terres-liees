package fr.terresliees.population;

import fr.terresliees.Config;
import fr.terresliees.economy.VillageEconomy;
import fr.terresliees.governor.NeedsRules;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Daily consumption (phase 3, step 9a): each calendar day a village uses up, from its virtual stock, a quantity per
 * inhabitant of each needs.consumptionPerInhabitant category (food, logs) and per producing worker of each
 * needs.consumptionPerProducer category (tool wear). Rates have decimals: the thousandths that do not make a whole
 * unit are carried to the next day, so no unit is lost or invented. Within a category the largest stock goes first;
 * meals are first shared between food families (FoodVariety).
 * What is missing is recorded (shortage, days in a row); the share of food that was in stock lowers the food gauge of
 * an autonomous village. Physical items are never touched: the virtual stock is the economy's own layer.
 * <p>
 * A player's colony consumes only on days its MineColonies colony is not active: when it is, its citizens eat and
 * wear their tools for real, and counting it twice would make a false famine.
 */
public final class ConsumptionRules {

    /** One rate: the category and thousandths of a unit per inhabitant (or per producer) per day. */
    public record Rate(NeedsRules.NeedCategory category, long milliPerHead, boolean perProducer) {
    }

    /** One category's day: units due, consumed and missing. */
    public record Use(String category, long due, long consumed, long missing) {
    }

    private ConsumptionRules() {
    }

    /** The configured rates, per inhabitant first (the first of them is food), then per producer. */
    public static List<Rate> rates() {
        List<Rate> rates = new ArrayList<>();
        for (NeedsRules.NeedCategory category : NeedsRules.parse(Config.CONSUMPTION_PER_INHABITANT.get())) {
            rates.add(new Rate(category, Math.round(category.perInhabitant() * 1000), false));
        }
        for (NeedsRules.NeedCategory category : NeedsRules.parse(Config.CONSUMPTION_PER_PRODUCER.get())) {
            rates.add(new Rate(category, Math.round(category.perInhabitant() * 1000), true));
        }
        return rates;
    }

    /** The rates of virtual villages: the usual ones, then config virtualVillages.extraConsumption. */
    public static List<Rate> virtualRates() {
        List<Rate> rates = rates();
        for (NeedsRules.NeedCategory category : NeedsRules.parse(Config.VIRTUAL_EXTRA_CONSUMPTION.get())) {
            rates.add(new Rate(category, Math.round(category.perInhabitant() * 1000), false));
        }
        return rates;
    }

    public static List<Rate> rates(VillageEconomy village) {
        return village.getId().isVirtual() ? virtualRates() : rates();
    }

    /**
     * Whether the village consumes from its virtual stock today: always for a village run by its governor and for
     * test villages; for a player's colony only when its colony is not active (colonyActive false).
     */
    public static boolean consumesToday(VillageEconomy village, boolean colonyActive) {
        return village.isAutonomous() || village.getId().isTest() || !colonyActive;
    }

    /** One day of consumption; returns what each category used and missed. */
    public static List<Use> consumeDay(VillageEconomy village) {
        List<Use> uses = new ArrayList<>();
        boolean first = true;
        for (Rate rate : rates(village)) {
            String key = rate.category().key();
            long heads = rate.perProducer() ? village.getProducers() : village.getPopulation();
            long milli = village.getConsumptionCarry(key) + heads * rate.milliPerHead();
            long due = milli / 1000;
            // food already handed to hungry workers as real items (step 9c-2) was taken from this stock: it counts
            long handed = first && !rate.perProducer() ? Math.min(due, village.takePhysicalFood()) : 0;
            boolean food = first && !rate.perProducer();
            long consumed = handed + (food ? FoodVariety.eat(village, rate.category(), due - handed)
                    : take(village, rate.category(), due - handed));
            long missing = due - consumed;
            village.recordConsumption(key, milli % 1000, missing);
            if (first && !rate.perProducer()) {
                village.setFoodSupplyPercent(due == 0 ? 100 : (int) (consumed * 100 / due));
            }
            first = false;
            uses.add(new Use(key, due, consumed, missing));
        }
        return uses;
    }

    /** Removes up to amount units of the category from the stock, largest stock first; returns what was removed. */
    static long take(VillageEconomy village, NeedsRules.NeedCategory category, long amount) {
        return take(village, category::matches, amount);
    }

    static long take(VillageEconomy village, Predicate<ResourceLocation> category, long amount) {
        List<Map.Entry<ResourceLocation, Long>> stocks = new ArrayList<>();
        for (Map.Entry<ResourceLocation, Long> stock : village.getStocks().entrySet()) {
            if (stock.getValue() > 0 && category.test(stock.getKey())) {
                stocks.add(Map.entry(stock.getKey(), stock.getValue()));
            }
        }
        stocks.sort(Map.Entry.<ResourceLocation, Long>comparingByValue().reversed());
        long taken = 0;
        for (Map.Entry<ResourceLocation, Long> stock : stocks) {
            long portion = Math.min(amount - taken, stock.getValue());
            if (portion <= 0) {
                break;
            }
            village.removeStock(stock.getKey(), portion);
            taken += portion;
        }
        return taken;
    }
}
