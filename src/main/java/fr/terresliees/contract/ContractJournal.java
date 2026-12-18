package fr.terresliees.contract;

import fr.terresliees.economy.VillageEconomy;
import fr.terresliees.journal.JournalEntry;
import fr.terresliees.journal.JournalRules;

/**
 * What contracts write in the journals of both parties (phase 3, step 12): signatures, defaults and ends. Daily
 * deliveries that go as planned are not written, so the journal stays short. Texts name both villages, so the same
 * line is written in both journals.
 */
final class ContractJournal {

    private ContractJournal() {
    }

    /** A continuous contract was signed (direct orders are only written when they end). */
    static void signed(Contract contract, VillageEconomy seller, VillageEconomy buyer) {
        String what = contract.isMutual() ? "Échange n°" : "Contrat n°";
        both(seller, buyer, what + contract.id() + " signé : " + describe(contract, seller, buyer) + ".");
    }

    /** A day of a continuous contract with a default. */
    static void defaulted(Contract contract, VillageEconomy seller, VillageEconomy buyer, ContractRules.DayResult day) {
        String who = switch (day.fault()) {
            case SELLER -> contract.isMutual() ? seller.getName() + " n'a pas fourni sa part"
                    : seller.getName() + " n'a livré que " + day.delivered() + " sur "
                    + JournalRules.amount(contract.amount(), contract.resource());
            case BUYER -> contract.isMutual() ? buyer.getName() + " n'a pas fourni sa part"
                    : buyer.getName() + " n'a pas pu payer la livraison";
            case BOTH -> "ni " + seller.getName() + " ni " + buyer.getName() + " n'ont fourni leur part";
            case NONE -> "";
        };
        both(seller, buyer, "Contrat n°" + contract.id() + " : " + who + " ; pénalité de " + day.penaltyPaid()
                + " (jour de défaut " + contract.consecutiveDefaults() + " de suite).");
    }

    /** A contract or order ended. seller or buyer may be null if that village is gone. */
    static void ended(Contract contract, VillageEconomy seller, VillageEconomy buyer, ContractRules.End end) {
        boolean direct = contract.type() == ContractType.DIRECT;
        String id = label(contract) + contract.id();
        String sellerName = seller == null ? "?" : seller.getName();
        String buyerName = buyer == null ? "?" : buyer.getName();
        String text = switch (end) {
            case COMPLETED -> direct
                    ? id + " livrée : " + JournalRules.amount(contract.amount(), contract.resource()) + " de "
                    + sellerName + " pour " + buyerName + ", à " + contract.unitPrice() + " l'unité."
                    : contract.isMutual()
                    ? id + " terminé après " + contract.daysDone() + " jours entre " + sellerName + " et " + buyerName + "."
                    : id + " terminé : " + sellerName + " a livré "
                    + JournalRules.amount(contract.delivered(), contract.resource()) + " à " + buyerName + ".";
            case BROKEN -> id + " entre " + sellerName + " et " + buyerName + " rompu après "
                    + contract.consecutiveDefaults() + " jours de défaut de suite.";
            case EMBARGO -> id + (direct ? " arrêtée" : " arrêté") + " : embargo ou conflit entre " + sellerName + " et " + buyerName + ".";
            case EXPIRED -> id + " close : " + contract.delivered() + " sur "
                    + JournalRules.amount(contract.amount(), contract.resource()) + " livrés par " + sellerName
                    + " à " + buyerName + " dans le délai.";
            case GONE -> id + (direct ? " annulée : " : " annulé : ") + (seller == null ? "le vendeur" : "l'acheteur") + " n'existe plus.";
            case STILL_RUNNING -> null;
        };
        if (text != null) {
            both(seller, buyer, text);
        }
    }

    /** One party cancelled a contract (a breach). */
    static void cancelled(Contract contract, VillageEconomy seller, VillageEconomy buyer, VillageEconomy by) {
        both(seller, buyer, label(contract) + contract.id() + " annulé" + (contract.type() == ContractType.DIRECT ? "e" : "")
                + " par " + (by == null ? "?" : by.getName()) + " (rupture).");
    }

    /** "Rochegrise -> Pierrelune, 4 Wheat par jour pendant 10 jours à 3 l'unité". */
    static String describe(Contract contract, VillageEconomy seller, VillageEconomy buyer) {
        if (contract.type() == ContractType.DIRECT) {
            return buyer.getName() + " commande " + JournalRules.amount(contract.amount(), contract.resource()) + " à "
                    + seller.getName() + ", à " + contract.unitPrice() + " l'unité";
        }
        String days = " par jour pendant " + contract.durationDays() + " jours";
        if (contract.isMutual()) {
            return seller.getName() + " donne " + JournalRules.amount(contract.amount(), contract.resource()) + " et "
                    + buyer.getName() + " " + JournalRules.amount(contract.counterAmount(), contract.counterResource())
                    + days;
        }
        return seller.getName() + " -> " + buyer.getName() + ", "
                + JournalRules.amount(contract.amount(), contract.resource()) + days + " à " + contract.unitPrice()
                + " l'unité";
    }

    private static String label(Contract contract) {
        return contract.type() == ContractType.DIRECT ? "Commande n°" : contract.isMutual() ? "Échange n°" : "Contrat n°";
    }

    private static void both(VillageEconomy a, VillageEconomy b, String text) {
        if (a != null) {
            a.note(JournalEntry.Kind.CONTRACT, text);
        }
        if (b != null && b != a) {
            b.note(JournalEntry.Kind.CONTRACT, text);
        }
    }
}
