package com.example.combat.condition;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * A concrete temporary condition currently applied to a player or combat dummy,
 * such as {@code Injured left leg} (type {@code injured<BodyPart>}, argument {@code LEFT_LEG}).
 *
 * @param <T> argument value type
 */
public record ConditionInstance<T>(
    @NotNull ConditionType<T> type,
    @Nullable T argument
) {

    public ConditionInstance {
        Objects.requireNonNull(type, "type");
        if (type.requiresArgument() && argument == null) {
            throw new IllegalArgumentException("Condition '" + type.id() + "' requires an argument.");
        }
        if (!type.requiresArgument() && argument != null) {
            throw new IllegalArgumentException("Condition '" + type.id() + "' does not accept an argument.");
        }
    }

    public @NotNull String conditionId() {
        return type.id();
    }

    public @Nullable String argumentId() {
        ConditionArgumentType<T> argType = type.argumentType();
        if (argType == null || argument == null) {
            return null;
        }
        return argType.idOf(argument);
    }

    public @NotNull String fullKey() {
        String argId = argumentId();
        return argId == null ? type.id() : type.id() + ":" + argId;
    }

    public @NotNull String displayName() {
        return type.formatDisplayName(argument);
    }

    public @NotNull TextColor color() {
        return type.color();
    }

    public @NotNull Component displayComponent() {
        return type.styledText(displayName());
    }
}
