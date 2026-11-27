package com.hidingspots;

import java.util.Map;

/** Noms français et couleurs des familles de cachettes. */
final class Families {
    private static final Map<String, String> LABELS = Map.of(
            "GRASS", "Herbe",
            "SAND", "Sable",
            "WATER", "Eau",
            "SNOW", "Neige",
            "LEAVES", "Feuilles",
            "SOUL_FLAME", "Âmes",
            "NETHER_FLAME", "Flammes du Nether",
            "CAVE", "Grotte",
            "FLYING", "Vol");

    private static final Map<String, Integer> COLORS = Map.of(
            "GRASS", 0x7FD15A,
            "SAND", 0xE8D28A,
            "WATER", 0x5AA9E6,
            "SNOW", 0xF2F6FA,
            "LEAVES", 0x4FA34A,
            "SOUL_FLAME", 0x6FE3E8,
            "NETHER_FLAME", 0xF07A3A,
            "CAVE", 0xA8A29A,
            "FLYING", 0xB8C7F0);

    private Families() {
    }

    static String label(String family) {
        return LABELS.getOrDefault(family, family);
    }

    static int color(String family) {
        return COLORS.getOrDefault(family, 0xFFFFFF);
    }
}
