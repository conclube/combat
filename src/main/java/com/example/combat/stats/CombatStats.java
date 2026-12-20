package com.example.combat.stats;

import org.jetbrains.annotations.NotNull;

import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;

/**
 * Immutable combat stat block holding {@link StatType} values in {@code [0, 100]}.
 * Participants start at {@code 0} in every stat and progress them through external grinding.
 */
public final class CombatStats {

    public static final int MIN_SCORE = 0;
    public static final int MAX_SCORE = 100;

    private static final CombatStats ZERO = createZero();

    private final EnumMap<StatType, Integer> scores;

    public CombatStats(@NotNull Map<StatType, Integer> scores) {
        Objects.requireNonNull(scores, "scores");
        EnumMap<StatType, Integer> copy = new EnumMap<>(StatType.class);
        for (StatType stat : StatType.values()) {
            Integer value = scores.get(stat);
            copy.put(stat, clamp(value != null ? value : MIN_SCORE));
        }
        this.scores = copy;
    }

    private static @NotNull CombatStats createZero() {
        EnumMap<StatType, Integer> map = new EnumMap<>(StatType.class);
        for (StatType stat : StatType.values()) {
            map.put(stat, MIN_SCORE);
        }
        return new CombatStats(map);
    }

    public static @NotNull CombatStats zero() {
        return ZERO;
    }

    public static int clamp(int value) {
        return Math.max(MIN_SCORE, Math.min(MAX_SCORE, value));
    }

    public int score(@NotNull StatType stat) {
        return scores.get(stat);
    }

    public int endurance() {
        return score(StatType.ENDURANCE);
    }

    public int strength() {
        return score(StatType.STRENGTH);
    }

    public int athleticism() {
        return score(StatType.ATHLETICISM);
    }

    public int pace() {
        return score(StatType.PACE);
    }

    public boolean isAllZero() {
        for (StatType stat : StatType.values()) {
            if (scores.get(stat) != 0) {
                return false;
            }
        }
        return true;
    }

    public @NotNull CombatStats withScore(@NotNull StatType stat, int newValue) {
        EnumMap<StatType, Integer> updated = new EnumMap<>(scores);
        updated.put(stat, clamp(newValue));
        return new CombatStats(updated);
    }

    public @NotNull CombatStats withAdded(@NotNull StatType stat, int delta) {
        return withScore(stat, score(stat) + delta);
    }
}
