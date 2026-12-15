package fr.terresliees.governor;

import fr.terresliees.economy.VillageId;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;

/**
 * A contract a governor (or a right hand) proposes (phase 3, step 8): the seller gives amount of resource at unitPrice
 * (per day for CONTINUOUS and EXCHANGE, in total for DIRECT); in an EXCHANGE the buyer also gives counterAmount of
 * counterResource at counterPrice every day. The initiator is the village that proposes it.
 */
public record Proposal(Kind kind, VillageId initiator, VillageId seller, VillageId buyer, ResourceLocation resource,
                       long amount, long unitPrice, ResourceLocation counterResource, long counterAmount,
                       long counterPrice, int days) {

    public enum Kind {
        CONTINUOUS("contrat continu"),
        EXCHANGE("échange mutuel"),
        DIRECT("commande directe");

        private final String label;

        Kind(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putString("kind", kind.name());
        tag.put("initiator", initiator.save());
        tag.put("seller", seller.save());
        tag.put("buyer", buyer.save());
        tag.putString("resource", resource.toString());
        tag.putLong("amount", amount);
        tag.putLong("unitPrice", unitPrice);
        if (counterResource != null) {
            tag.putString("counterResource", counterResource.toString());
            tag.putLong("counterAmount", counterAmount);
            tag.putLong("counterPrice", counterPrice);
        }
        tag.putInt("days", days);
        return tag;
    }

    /** The saved proposal, or null if it cannot be read. */
    public static Proposal load(CompoundTag tag) {
        try {
            ResourceLocation counter = tag.contains("counterResource")
                    ? ResourceLocation.parse(tag.getString("counterResource")) : null;
            VillageId initiator = VillageId.load(tag.getCompound("initiator"));
            VillageId seller = VillageId.load(tag.getCompound("seller"));
            VillageId buyer = VillageId.load(tag.getCompound("buyer"));
            if (initiator == null || seller == null || buyer == null) {
                return null;
            }
            return new Proposal(Kind.valueOf(tag.getString("kind")), initiator, seller, buyer,
                    ResourceLocation.parse(tag.getString("resource")), tag.getLong("amount"), tag.getLong("unitPrice"),
                    counter, tag.getLong("counterAmount"), tag.getLong("counterPrice"), tag.getInt("days"));
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** True if both describe the same deal (whoever proposed it). */
    public boolean sameDeal(Proposal other) {
        return kind == other.kind && seller.equals(other.seller) && buyer.equals(other.buyer)
                && resource.equals(other.resource) && java.util.Objects.equals(counterResource, other.counterResource);
    }

    /** The other party: the village that has to answer. */
    public VillageId responder() {
        return initiator.equals(seller) ? buyer : seller;
    }

    /** Short French description, for the log and the commands. */
    public String describe(String sellerName, String buyerName) {
        StringBuilder text = new StringBuilder(kind.label()).append(" : ").append(sellerName).append(" -> ").append(buyerName)
                .append(", ").append(amount).append(" ").append(resource).append(" à ").append(unitPrice);
        if (kind == Kind.EXCHANGE) {
            text.append(" contre ").append(counterAmount).append(" ").append(counterResource).append(" à ").append(counterPrice);
        }
        if (kind != Kind.DIRECT) {
            text.append(" par jour pendant ").append(days).append(" jours");
        }
        return text.toString();
    }
}
