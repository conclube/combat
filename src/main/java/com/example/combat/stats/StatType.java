package com.example.combat.stats;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * The four core combat stats (each ranging from 0 to 100).
 */
public enum StatType {
    ENDURANCE("Endurance", "END"),
    STRENGTH("Strength", "STR"),
    ATHLETICISM("Athleticism", "ATH"),
    PACE("Pace", "PAC");

    private final String displayName;
    private final String abbreviation;

    StatType(@NotNull String displayName, @NotNull String abbreviation) {
        this.displayName = displayName;
        this.abbreviation = abbreviation;
    }

    public @NotNull String displayName() {
        return displayName;
    }

    public @NotNull String abbreviation() {
        return abbreviation;
    }

    public @NotNull String configKey() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static @Nullable StatType fromKey(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT);
        for (StatType type : values()) {
            if (type.name().equals(normalized) || type.abbreviation.equals(normalized)) {
                return type;
            }
        }
        return null;
    }
}
