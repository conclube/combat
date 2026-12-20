package com.example.combat.condition;

import com.example.combat.pack.TurnQueueHudContributor;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;
import java.util.Objects;

/**
 * Defines a temporary status condition type, optionally parameterized by a variance type {@code T}
 * (e.g. {@code ConditionType<Void>} for {@code Unconscious}, or {@code ConditionType<BodyPart>}
 * for {@code Injured<BodyPart>} / {@code Bleeding<BodyPart>}).
 *
 * <p>A condition may use either a static {@link TextColor} or an animated {@link ColorFlow}
 * cycling sequentially through any list of 2+ colors.</p>
 *
 * @param <T> argument value type, or {@link Void} for parameterless conditions
 */
public final class ConditionType<T> {

    private final String id;
    private final String baseDisplayName;
    private final TextColor color;
    private final @Nullable ColorFlow colorFlow;
    private final int colorFlowId;
    private final @Nullable ConditionArgumentType<T> argumentType;

    private ConditionType(
        @NotNull String id,
        @NotNull String baseDisplayName,
        @NotNull TextColor color,
        @Nullable ColorFlow colorFlow,
        @Nullable ConditionArgumentType<T> argumentType
    ) {
        this.id = Objects.requireNonNull(id, "id").toLowerCase(Locale.ROOT);
        this.baseDisplayName = Objects.requireNonNull(baseDisplayName, "baseDisplayName");
        this.color = Objects.requireNonNull(color, "color");
        this.colorFlow = colorFlow;
        this.colorFlowId = colorFlow != null ? ColorFlowRegistry.register(colorFlow) : 0;
        this.argumentType = argumentType;
    }

    public static @NotNull ConditionType<Void> simple(
        @NotNull String id,
        @NotNull String displayName,
        @NotNull TextColor color
    ) {
        return new ConditionType<>(id, displayName, color, null, null);
    }

    public static @NotNull ConditionType<Void> simple(
        @NotNull String id,
        @NotNull String displayName,
        @NotNull ColorFlow colorFlow
    ) {
        Objects.requireNonNull(colorFlow, "colorFlow");
        return new ConditionType<>(id, displayName, colorFlow.primaryColor(), colorFlow, null);
    }

    public static <T> @NotNull ConditionType<T> parameterized(
        @NotNull String id,
        @NotNull String displayName,
        @NotNull TextColor color,
        @NotNull ConditionArgumentType<T> argumentType
    ) {
        return new ConditionType<>(id, displayName, color, null, Objects.requireNonNull(argumentType, "argumentType"));
    }

    public static <T> @NotNull ConditionType<T> parameterized(
        @NotNull String id,
        @NotNull String displayName,
        @NotNull ColorFlow colorFlow,
        @NotNull ConditionArgumentType<T> argumentType
    ) {
        Objects.requireNonNull(colorFlow, "colorFlow");
        return new ConditionType<>(
            id,
            displayName,
            colorFlow.primaryColor(),
            colorFlow,
            Objects.requireNonNull(argumentType, "argumentType")
        );
    }

    public @NotNull String id() {
        return id;
    }

    public @NotNull String baseDisplayName() {
        return baseDisplayName;
    }

    public @NotNull TextColor color() {
        return color;
    }

    public @Nullable ColorFlow colorFlow() {
        return colorFlow;
    }

    public boolean hasColorFlow() {
        return colorFlowId > 0;
    }

    public int colorFlowId() {
        return colorFlowId;
    }

    /**
     * Styles {@code text} for chat and dialog display, automatically attaching the inline shader
     * color-flow sentinel when this condition uses a {@link ColorFlow}.
     */
    public @NotNull Component styledText(@NotNull String text) {
        if (colorFlowId > 0) {
            return Component.text(text, TurnQueueHudContributor.inlineColorFlowTextColor(colorFlowId));
        }
        return Component.text(text, color);
    }

    public @Nullable ConditionArgumentType<T> argumentType() {
        return argumentType;
    }

    public boolean requiresArgument() {
        return argumentType != null;
    }

    public @NotNull String formatDisplayName(@Nullable T argument) {
        if (argumentType == null || argument == null) {
            return baseDisplayName;
        }
        return baseDisplayName + " " + argumentType.inlineDisplayName(argument);
    }

    public @NotNull ConditionInstance<T> instantiate(@Nullable T argument) {
        if (argumentType != null && argument == null) {
            throw new IllegalArgumentException(
                "Condition '" + id + "' requires a " + argumentType.typeName() + " argument."
            );
        }
        if (argumentType == null && argument != null) {
            throw new IllegalArgumentException("Condition '" + id + "' does not accept an argument.");
        }
        return new ConditionInstance<>(this, argument);
    }

    /**
     * Parses a raw string argument according to this condition type's {@link ConditionArgumentType}.
     * Throws {@link IllegalArgumentException} with a user-facing message on invalid input.
     */
    public @NotNull ConditionInstance<T> parseInstance(@Nullable String rawArgument) {
        if (argumentType == null) {
            if (rawArgument != null && !rawArgument.isBlank()) {
                throw new IllegalArgumentException("Condition '" + id + "' does not take an argument.");
            }
            return new ConditionInstance<>(this, null);
        }

        if (rawArgument == null || rawArgument.isBlank()) {
            throw new IllegalArgumentException(
                "Condition '" + id + "' requires a " + argumentType.typeName()
                    + " argument (" + String.join(", ", argumentType.validIds()) + ")."
            );
        }

        T parsed = argumentType.parse(rawArgument);
        if (parsed == null) {
            throw new IllegalArgumentException(
                "Unknown " + argumentType.typeName() + " '" + rawArgument
                    + "'. Valid options: " + String.join(", ", argumentType.validIds()) + "."
            );
        }
        return new ConditionInstance<>(this, parsed);
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        return obj instanceof ConditionType<?> other && id.equals(other.id);
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }

    @Override
    public String toString() {
        return argumentType == null
            ? id
            : id + "<" + argumentType.typeName() + ">";
    }
}
