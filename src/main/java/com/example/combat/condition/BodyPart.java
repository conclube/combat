package com.example.combat.condition;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * Anatomical body parts usable as type arguments for parameterized conditions
 * such as {@code Injured<BodyPart>}.
 */
public enum BodyPart {

    LEFT_LEG("left_leg", "Left leg"),
    RIGHT_LEG("right_leg", "Right leg"),
    LEFT_FOOT("left_foot", "Left foot"),
    RIGHT_FOOT("right_foot", "Right foot"),
    LEFT_ARM("left_arm", "Left arm"),
    RIGHT_ARM("right_arm", "Right arm"),
    LEFT_HAND("left_hand", "Left hand"),
    RIGHT_HAND("right_hand", "Right hand"),
    BELLY("belly", "Belly"),
    CHEST("chest", "Chest"),
    BACK("back", "Back"),
    HEAD("head", "Head");

    private final String id;
    private final String displayName;
    private final String inlineName;

    BodyPart(@NotNull String id, @NotNull String displayName) {
        this.id = id;
        this.displayName = displayName;
        this.inlineName = displayName.toLowerCase(Locale.ROOT);
    }

    public @NotNull String id() {
        return id;
    }

    public @NotNull String displayName() {
        return displayName;
    }

    /**
     * Lowercase phrasing used when composing a condition display name (e.g. {@code "Injured left leg"}).
     */
    public @NotNull String inlineName() {
        return inlineName;
    }

    public static @Nullable BodyPart fromId(@NotNull String raw) {
        String normalized = raw.trim().toLowerCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
        for (BodyPart part : values()) {
            if (part.id.equals(normalized)) {
                return part;
            }
        }
        return null;
    }
}
