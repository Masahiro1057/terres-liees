package fr.terresliees.governor;

import fr.terresliees.economy.VillageId;
import net.minecraft.nbt.CompoundTag;

/**
 * A proposal waiting for a player's decision (phase 3, step 8c): a recommendation of the colony's right hand
 * (fromRightHand, with its advice) or an offer from another village's governor. Held by EconomyData; changed only
 * through {@link RightHand}.
 *
 * @param colony the player's colony that has to decide
 * @param day    calendar day it was made; it expires after rightHand.proposalExpiryDays
 */
public record PendingProposal(int id, VillageId colony, Proposal proposal, long day, boolean fromRightHand,
                              String advice) {

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("id", id);
        tag.put("colony", colony.save());
        tag.put("proposal", proposal.save());
        tag.putLong("day", day);
        tag.putBoolean("fromRightHand", fromRightHand);
        tag.putString("advice", advice);
        return tag;
    }

    /** The saved pending proposal, or null if it cannot be read. */
    public static PendingProposal load(CompoundTag tag) {
        VillageId colony = VillageId.load(tag.getCompound("colony"));
        Proposal proposal = Proposal.load(tag.getCompound("proposal"));
        if (colony == null || proposal == null) {
            return null;
        }
        return new PendingProposal(tag.getInt("id"), colony, proposal, tag.getLong("day"),
                tag.getBoolean("fromRightHand"), tag.getString("advice"));
    }
}
