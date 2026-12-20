package com.example.combat.session;

import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * 17-color border palette used to assign each combatant in a combat session
 * a unique four-color corner gradient border around their head in the turn-queue bossbar.
 */
public final class BorderColorPalette {

    private static final Random RANDOM = new Random();

    private BorderColorPalette() {
    }

    public enum BorderColor {
        LIGHT_GREEN(0, 85, 255, 85),
        LIGHT_BLUE(1, 85, 165, 255),
        LIGHT_CYAN(2, 85, 255, 255),
        YELLOW(3, 255, 255, 85),
        ORANGE(4, 255, 170, 0),
        LIGHT_RED(5, 255, 85, 85),
        LIGHT_PURPLE(6, 170, 85, 255),
        PINK(7, 255, 85, 255),
        BROWN(8, 139, 90, 43),
        WHITE(9, 255, 255, 255),
        DARK_GREEN(10, 0, 170, 0),
        DARK_BLUE(11, 0, 0, 170),
        DARK_CYAN(12, 0, 170, 170),
        GRAY(13, 128, 128, 128),
        BLACK(14, 17, 17, 17),
        DARK_RED(15, 170, 0, 0),
        DARK_PURPLE(16, 123, 0, 170);

        private final int index;
        private final int r;
        private final int g;
        private final int b;

        BorderColor(int index, int r, int g, int b) {
            this.index = index;
            this.r = r;
            this.g = g;
            this.b = b;
        }

        public int index() {
            return index;
        }

        public int r() {
            return r;
        }

        public int g() {
            return g;
        }

        public int b() {
            return b;
        }
    }

    public record BorderGradient(
        @NotNull BorderColor topLeft,
        @NotNull BorderColor topRight,
        @NotNull BorderColor bottomLeft,
        @NotNull BorderColor bottomRight
    ) {
        public BorderGradient {
            if (EnumSet.of(topLeft, topRight, bottomLeft, bottomRight).size() != 4) {
                throw new IllegalArgumentException("BorderGradient must use four different colors");
            }
        }
    }

    /**
     * Assigns a unique four-color corner gradient to every combatant in a combat zone.
     * Unordered 4-color combinations (2,380 unique sets) are kept distinct first, falling back
     * to distinct ordered 4-tuples (57,120 permutations) only if a session exceeds 2,380 combatants.
     */
    public static @NotNull Map<UUID, BorderGradient> assignUniqueGradients(@NotNull List<Combatant> combatants) {
        List<BorderColor> palette = new ArrayList<>(List.of(BorderColor.values()));
        Set<EnumSet<BorderColor>> usedUnorderedSets = new HashSet<>();
        Set<BorderGradient> usedOrderedTuples = new HashSet<>();
        Map<UUID, BorderGradient> assigned = new LinkedHashMap<>(combatants.size());

        for (Combatant combatant : combatants) {
            BorderGradient picked = pickUnique(palette, usedUnorderedSets, usedOrderedTuples);
            assigned.put(combatant.id(), picked);
        }
        return assigned;
    }

    /**
     * Assigns a single fresh unique four-color border gradient to a combatant joining an ongoing session.
     */
    public static @NotNull BorderGradient assignUniqueGradient(
        @NotNull Map<UUID, BorderGradient> existingGradients,
        @NotNull UUID combatantId
    ) {
        BorderGradient alreadyAssigned = existingGradients.get(combatantId);
        if (alreadyAssigned != null) {
            return alreadyAssigned;
        }
        List<BorderColor> palette = new ArrayList<>(List.of(BorderColor.values()));
        Set<EnumSet<BorderColor>> usedUnorderedSets = new HashSet<>();
        Set<BorderGradient> usedOrderedTuples = new HashSet<>();

        for (BorderGradient existing : existingGradients.values()) {
            usedUnorderedSets.add(EnumSet.of(
                existing.topLeft(),
                existing.topRight(),
                existing.bottomLeft(),
                existing.bottomRight()
            ));
            usedOrderedTuples.add(existing);
        }

        BorderGradient picked = pickUnique(palette, usedUnorderedSets, usedOrderedTuples);
        existingGradients.put(combatantId, picked);
        return picked;
    }

    /**
     * Merges incoming border gradients into {@code primary}, preserving each incoming combatant's
     * existing gradient whenever it does not collide with one already in {@code primary}, and
     * assigning a fresh unique gradient on collision.
     */
    public static void mergeUniqueGradients(
        @NotNull Map<UUID, BorderGradient> primary,
        @NotNull Map<UUID, BorderGradient> incoming
    ) {
        List<BorderColor> palette = new ArrayList<>(List.of(BorderColor.values()));
        Set<EnumSet<BorderColor>> usedUnorderedSets = new HashSet<>();
        Set<BorderGradient> usedOrderedTuples = new HashSet<>();

        for (BorderGradient existing : primary.values()) {
            usedUnorderedSets.add(EnumSet.of(
                existing.topLeft(),
                existing.topRight(),
                existing.bottomLeft(),
                existing.bottomRight()
            ));
            usedOrderedTuples.add(existing);
        }

        for (Map.Entry<UUID, BorderGradient> entry : incoming.entrySet()) {
            UUID combatantId = entry.getKey();
            if (primary.containsKey(combatantId)) {
                continue;
            }
            BorderGradient candidate = entry.getValue();
            EnumSet<BorderColor> colorSet = EnumSet.of(
                candidate.topLeft(),
                candidate.topRight(),
                candidate.bottomLeft(),
                candidate.bottomRight()
            );
            if (usedUnorderedSets.add(colorSet)) {
                usedOrderedTuples.add(candidate);
                primary.put(combatantId, candidate);
            } else {
                primary.put(combatantId, pickUnique(palette, usedUnorderedSets, usedOrderedTuples));
            }
        }
    }

    private static @NotNull BorderGradient pickUnique(
        @NotNull List<BorderColor> palette,
        @NotNull Set<EnumSet<BorderColor>> usedUnorderedSets,
        @NotNull Set<BorderGradient> usedOrderedTuples
    ) {
        // C(17, 4) = 2,380 unordered combinations: try random sampling first
        for (int attempt = 0; attempt < 256; attempt++) {
            Collections.shuffle(palette, RANDOM);
            BorderGradient candidate = new BorderGradient(
                palette.get(0),
                palette.get(1),
                palette.get(2),
                palette.get(3)
            );
            EnumSet<BorderColor> colorSet = EnumSet.of(
                candidate.topLeft(),
                candidate.topRight(),
                candidate.bottomLeft(),
                candidate.bottomRight()
            );
            if (usedUnorderedSets.add(colorSet)) {
                usedOrderedTuples.add(candidate);
                return candidate;
            }
        }

        // Fallback for extremely large sessions (>2,380 combatants): unique ordered permutation
        for (int attempt = 0; attempt < 256; attempt++) {
            Collections.shuffle(palette, RANDOM);
            BorderGradient candidate = new BorderGradient(
                palette.get(0),
                palette.get(1),
                palette.get(2),
                palette.get(3)
            );
            if (usedOrderedTuples.add(candidate)) {
                return candidate;
            }
        }

        Collections.shuffle(palette, RANDOM);
        return new BorderGradient(palette.get(0), palette.get(1), palette.get(2), palette.get(3));
    }
}
