package fr.terresliees.governor;

import net.minecraft.util.RandomSource;

import java.util.List;

/**
 * Names of governors: a first name and a family name drawn from small fixed lists. Temporary, like VillageNames:
 * to be replaced later by names that depend on the village's origin.
 */
public final class GovernorNames {
    private static final List<String> FIRST_NAMES = List.of(
            "Aldric", "Bérénice", "Clovis", "Domitille", "Enguerrand", "Florine", "Gauvain", "Héloïse",
            "Isambert", "Jehanne", "Lothaire", "Mahaut", "Norbert", "Ombeline", "Perceval", "Sibylle");
    private static final List<String> FAMILY_NAMES = List.of(
            "Fontaine", "Duchêne", "Marchal", "Beaulieu", "Rochefort", "Vasseur", "Lambert", "Moreau",
            "Courtois", "Delorme", "Fabre", "Garnier", "Leclerc", "Mercier", "Perrin", "Vidal");

    private GovernorNames() {
    }

    public static String pick(RandomSource random) {
        return FIRST_NAMES.get(random.nextInt(FIRST_NAMES.size())) + " " + FAMILY_NAMES.get(random.nextInt(FAMILY_NAMES.size()));
    }
}
