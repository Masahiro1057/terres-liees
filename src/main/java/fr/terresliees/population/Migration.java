package fr.terresliees.population;

import fr.terresliees.economy.VillageId;
import net.minecraft.nbt.CompoundTag;

/**
 * A migration decided or carried out (phase 3, step 10), noted on both villages: the calendar day, the citizen (its
 * id in the village it left), where it went, and what happened.
 */
public record Migration(long day, int citizenId, String citizenName, VillageId from, String fromName, VillageId to,
                        String toName, Outcome outcome) {

    /** What became of the decision. Stored by name: never rename the values. */
    public enum Outcome {
        /** Decision only (step 10a, or real migrations switched off). */
        DECIDED,
        /** Arrived as a visitor at the destination's tavern (step 10b). */
        TAVERN,
        /** No tavern, or a full one: arrived as a new citizen at the town hall (step 10b). */
        TOWN_HALL,
        /** Nowhere to welcome it (or the move failed): it stayed home. */
        STAYED
    }

    public Migration withOutcome(Outcome newOutcome) {
        return new Migration(day, citizenId, citizenName, from, fromName, to, toName, newOutcome);
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putLong("day", day);
        tag.putInt("citizenId", citizenId);
        tag.putString("citizenName", citizenName);
        tag.put("from", from.save());
        tag.putString("fromName", fromName);
        tag.put("to", to.save());
        tag.putString("toName", toName);
        tag.putString("outcome", outcome.name());
        return tag;
    }

    /** The saved migration, or null if it cannot be read. */
    public static Migration load(CompoundTag tag) {
        VillageId from;
        VillageId to;
        try {
            from = VillageId.load(tag.getCompound("from"));
            to = VillageId.load(tag.getCompound("to"));
        } catch (RuntimeException e) {
            return null;
        }
        Outcome outcome;
        try {
            outcome = Outcome.valueOf(tag.getString("outcome"));
        } catch (IllegalArgumentException e) {
            outcome = Outcome.DECIDED;
        }
        return new Migration(tag.getLong("day"), tag.getInt("citizenId"), tag.getString("citizenName"), from,
                tag.getString("fromName"), to, tag.getString("toName"), outcome);
    }
}
