package fr.terresliees.governor;

import fr.terresliees.economy.VillageId;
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
