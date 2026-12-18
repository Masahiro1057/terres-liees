package fr.terresliees.journal;

import fr.terresliees.economy.VillageId;
import net.minecraft.nbt.CompoundTag;

/**
 * One line of a village's journal (phase 3, step 12): what happened ({@code text}, French, ready to show to the
 * player), on which calendar day ({@code day}), and when the village learnt it ({@code arrivalDay}: the same day for
 * its own events, later for news a messenger brought from {@code from}).
 *
 * @param from the village the news came from, or null for the village's own events
 */
public record JournalEntry(long day, long arrivalDay, Kind kind, String text, VillageId from) {

    /** What the entry is about, for future filters and icons. Stored by name: never rename the values. */
    public enum Kind {
        /** A contract signed, delivered, in default, broken or ended. */
        CONTRACT,
        /** The relation between two villages changed state (alliance, tension, embargo, conflict). */
        RELATION,
        /** A governor (or right hand) died and was succeeded. */
        GOVERNOR,
        /** The village reached a new rank. */
        RANK,
        /** A villager left or arrived. */
        MIGRATION
    }

    /** True for news brought by a messenger from another village. */
    public boolean isNews() {
        return from != null;
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putLong("day", day);
        tag.putLong("arrivalDay", arrivalDay);
        tag.putString("kind", kind.name());
        tag.putString("text", text);
        if (from != null) {
            tag.put("from", from.save());
        }
        return tag;
    }

    /** The saved entry, or null if it cannot be read. */
    public static JournalEntry load(CompoundTag tag) {
        Kind kind;
        VillageId from;
        try {
            kind = Kind.valueOf(tag.getString("kind"));
            from = tag.contains("from") ? VillageId.load(tag.getCompound("from")) : null;
        } catch (RuntimeException e) {
            return null;
        }
        return new JournalEntry(tag.getLong("day"), tag.getLong("arrivalDay"), kind, tag.getString("text"), from);
    }
}
