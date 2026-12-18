package fr.terresliees.journal;

import fr.terresliees.Config;
import fr.terresliees.economy.EconomyData;
import fr.terresliees.economy.VillageEconomy;
import fr.terresliees.economy.VillageId;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

import java.util.function.BiConsumer;

/**
 * Journals and messengers (phase 3, step 12). A village writes its own events in its journal at once
 * ({@link VillageEconomy#note}); news of public events (a governor's succession, a new rank) also leaves by messenger
 * for every village it knows, and reaches each one after {@link #delayDays} days. Each calendar day
 * {@link #deliverNews} moves the news that has arrived into the journals.
 */
public final class JournalRules {

    private JournalRules() {
    }

    /**
     * Days a messenger takes between two villages: one per started stretch of journal.messengerBlocksPerDay blocks
     * between their centers, at most journal.messengerMaxDelayDays. Unknown distance (a test village): one day.
     */
    public static int delayDays(VillageEconomy from, VillageEconomy to) {
        int max = Config.MESSENGER_MAX_DELAY_DAYS.getAsInt();
        if (from.getCenter() == null || to.getCenter() == null) {
            return Math.min(1, max);
        }
        return delayDays((long) Math.sqrt(from.getCenter().distSqr(to.getCenter())));
    }

    /** Days a messenger takes for the given distance in blocks. */
    public static int delayDays(long distance) {
        long perDay = Config.MESSENGER_BLOCKS_PER_DAY.getAsInt();
        long days = (Math.max(0, distance) + perDay - 1) / perDay;
        return (int) Math.min(days, Config.MESSENGER_MAX_DELAY_DAYS.getAsInt());
    }

    /**
     * A public event of the source village: written in its own journal today (ownText), and sent by messenger as
     * newsText to every village it knows, which reads it after the delay of its distance.
     */
    public static void announce(EconomyData data, VillageEconomy source, JournalEntry.Kind kind, String ownText,
                                String newsText) {
        source.note(kind, ownText);
        long today = data.getCalendarDay();
        for (VillageId known : source.getRelations().keySet()) {
            VillageEconomy other = data.get(known).orElse(null);
            if (other == null || other == source) {
                continue;
            }
            JournalEntry news = new JournalEntry(today, today + delayDays(source, other), kind, newsText, source.getId());
            if (news.arrivalDay() <= today) {
                other.addJournalEntry(news);
            } else {
                other.queueNews(news);
            }
        }
    }

    /** Every village receives the news that has arrived by today. @return how many pieces of news arrived */
    public static int deliverNews(EconomyData data, long today) {
        return deliverNews(data, today, (village, news) -> {
        });
    }

    /** Same, and calls onArrival for each piece of news that arrived (to tell the colony's managers, step 12b). */
    public static int deliverNews(EconomyData data, long today, BiConsumer<VillageEconomy, JournalEntry> onArrival) {
        int arrived = 0;
        for (VillageEconomy village : data.getAll()) {
            for (JournalEntry news : village.deliverNews(today)) {
                onArrival.accept(village, news);
                arrived++;
            }
        }
        return arrived;
    }

    /** Name of a resource for the journal (the item's name in the server's language, its id otherwise). */
    public static String itemName(ResourceLocation resource) {
        if (resource == null) {
            return "?";
        }
        Item item = BuiltInRegistries.ITEM.get(resource);
        if (item == Items.AIR) {
            return resource.getPath();
        }
        return item.getDescription().getString();
    }

    /** "12 Wheat": an amount and the resource's name. */
    public static String amount(long units, ResourceLocation resource) {
        return units + " " + itemName(resource);
    }
}
