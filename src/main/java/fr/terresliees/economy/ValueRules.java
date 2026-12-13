package fr.terresliees.economy;

import java.util.List;

import fr.terresliees.Config;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;

/**
 * Rules of phase 2, step 7: base value of resources, GDP and taxes.
 * Values are whole numbers of virtual money, like the treasury. The base value is also meant to be the
 * starting point of prices (steps 9 and 10).
 */
public final class ValueRules {

    /** A base value and where it comes from (for the debug command). */
    public record Value(long value, String source) {
    }

    private static final String DEFAULT_SOURCE = "valeur par défaut";

    private ValueRules() {
    }

    public static long baseValue(ResourceLocation resource) {
        return describeValue(resource).value();
    }

    /**
     * True if the config gives this resource a value (exact item or tag entry), rather than the default value.
     * The trading post only buys from players the village's own resources and such explicitly valued items.
     */
    public static boolean hasExplicitValue(ResourceLocation resource) {
        return !describeValue(resource).source().equals(DEFAULT_SOURCE);
    }

    /**
     * Base value of one unit of a resource: an exact item entry of the config wins, otherwise the first
     * matching tag entry in config order, otherwise the default value.
     */
    public static Value describeValue(ResourceLocation resource) {
        List<? extends String> entries = Config.BASE_VALUES.get();
        for (String entry : entries) {
            String[] parts = entry.split("=");
            if (parts[0].trim().equals(resource.toString())) {
                return new Value(Long.parseLong(parts[1].trim()), parts[0].trim());
            }
        }
        Holder<Item> item = BuiltInRegistries.ITEM.getHolder(resource).orElse(null);
        if (item != null) {
            for (String entry : entries) {
                String[] parts = entry.split("=");
                String key = parts[0].trim();
                if (key.startsWith("#")
                        && item.is(TagKey.create(Registries.ITEM, ResourceLocation.parse(key.substring(1))))) {
                    return new Value(Long.parseLong(parts[1].trim()), key);
                }
            }
        }
        return new Value(Config.DEFAULT_VALUE.get(), DEFAULT_SOURCE);
    }

    /**
     * GDP of one day: the value of everything the village produces in a day.
     *
     * @throws ArithmeticException if the result is too large to be represented
     */
    public static long dailyGdp(List<Production> productions) {
        long gdp = 0;
        for (Production production : productions) {
            gdp = Math.addExact(gdp, Math.multiplyExact(production.amountPerDay(), baseValue(production.resource())));
        }
        return gdp;
    }

    /** Taxes of one day: taxRatePercent of the GDP, rounded down. */
    public static long dailyTaxes(long gdp) {
        return Math.multiplyExact(gdp, (long) Config.TAX_RATE_PERCENT.getAsInt()) / 100;
    }
}
