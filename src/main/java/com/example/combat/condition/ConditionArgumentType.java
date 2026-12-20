package com.example.combat.condition;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.List;

/**
 * Defines a variance parameter domain for parameterized {@link ConditionType}s
 * (for example, {@code BodyPart} for {@code Injured<BodyPart>}).
 *
 * @param <T> the parameter value type
 */
public interface ConditionArgumentType<T> {

    @NotNull Class<T> valueType();

    @NotNull String typeName();

    @NotNull List<String> validIds();

    @Nullable T parse(@NotNull String raw);

    @NotNull String idOf(@NotNull T value);

    @NotNull String inlineDisplayName(@NotNull T value);

    final class BodyPartArgumentType implements ConditionArgumentType<BodyPart> {

        public static final BodyPartArgumentType INSTANCE = new BodyPartArgumentType();
        private static final List<String> VALID_IDS = Arrays.stream(BodyPart.values())
            .map(BodyPart::id)
            .toList();

        private BodyPartArgumentType() {
        }

        @Override
        public @NotNull Class<BodyPart> valueType() {
            return BodyPart.class;
        }

        @Override
        public @NotNull String typeName() {
            return "bodypart";
        }

        @Override
        public @NotNull List<String> validIds() {
            return VALID_IDS;
        }

        @Override
        public @Nullable BodyPart parse(@NotNull String raw) {
            return BodyPart.fromId(raw);
        }

        @Override
        public @NotNull String idOf(@NotNull BodyPart value) {
            return value.id();
        }

        @Override
        public @NotNull String inlineDisplayName(@NotNull BodyPart value) {
            return value.inlineName();
        }
    }
}
