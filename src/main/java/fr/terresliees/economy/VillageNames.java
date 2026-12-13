package fr.terresliees.economy;

import java.util.List;
import java.util.Set;

import net.minecraft.util.RandomSource;

/**
 * Picks a name for a new village.
 * Temporary: a small fixed list, to be replaced later by names based on the village's origin (phase 6).
 */
public final class VillageNames {
    private static final List<String> NAMES = List.of(
            "Valbrume", "Clairefont", "Brisemont", "Fontaubois", "Rochegrise",
            "Bellerive", "Hautcombe", "Pierrelune", "Sombreval", "Mirefleur",
            "Courtenoue", "Boisjoli", "Ventadour", "Lacombe", "Fougeraie",
            "Saulnaie", "Ormeval", "Grisemer", "Chantepie", "Valfroide");

    private VillageNames() {
    }

    /**
     * Returns a random name that no other village uses yet.
     * When every name is taken, adds a roman numeral: "Valbrume II", "Valbrume III"...
     */
    public static String pick(RandomSource random, Set<String> usedNames) {
        List<String> free = NAMES.stream().filter(name -> !usedNames.contains(name)).toList();
        if (!free.isEmpty()) {
            return free.get(random.nextInt(free.size()));
        }
        String base = NAMES.get(random.nextInt(NAMES.size()));
        for (int number = 2; ; number++) {
            String candidate = base + " " + toRoman(number);
            if (!usedNames.contains(candidate)) {
                return candidate;
            }
        }
    }

    private static String toRoman(int number) {
        int[] values = {1000, 900, 500, 400, 100, 90, 50, 40, 10, 9, 5, 4, 1};
        String[] symbols = {"M", "CM", "D", "CD", "C", "XC", "L", "XL", "X", "IX", "V", "IV", "I"};
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < values.length; i++) {
            while (number >= values[i]) {
                result.append(symbols[i]);
                number -= values[i];
            }
        }
        return result.toString();
    }
}
