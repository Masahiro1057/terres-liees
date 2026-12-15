package fr.terresliees.contract;

/** The two kinds of supply contracts (phase 3, step 7). Stored by name: never rename. */
public enum ContractType {
    /** Delivered every day for a fixed number of days; one-way, or a mutual exchange of two resources. */
    CONTINUOUS,
    /** A total amount, delivered as soon as possible, then closed. Takes no merchant place. */
    DIRECT
}
