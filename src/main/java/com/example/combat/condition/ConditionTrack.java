package com.example.combat.condition;

import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Defines a mutual-exclusion / progression track shared by a group of {@link ConditionType}s.
 *
 * <p>On an {@link Directionality#UNDIRECTED} track, any two distinct conditions belonging to the
 * same track with an equal argument (for example {@code Sore left leg} and {@code Bruised left leg})
 * are mutually exclusive: adding one automatically removes the other. Supports future
 * {@link Directionality#DIRECTIONAL} tracks without changing callers.</p>
 */
public final class ConditionTrack {

    public enum Directionality {
        UNDIRECTED,
        DIRECTIONAL
    }

    private final String id;
    private final Directionality directionality;
    private final List<ConditionType<?>> conditions;

    private ConditionTrack(
        @NotNull String id,
        @NotNull Directionality directionality,
        @NotNull List<ConditionType<?>> conditions
    ) {
        this.id = Objects.requireNonNull(id, "id").toLowerCase(Locale.ROOT);
        this.directionality = Objects.requireNonNull(directionality, "directionality");
        this.conditions = List.copyOf(conditions);
    }

    public static @NotNull ConditionTrack undirected(
        @NotNull String id,
        @NotNull ConditionType<?>... conditions
    ) {
        return new ConditionTrack(id, Directionality.UNDIRECTED, List.of(conditions));
    }

    public static @NotNull ConditionTrack directional(
        @NotNull String id,
        @NotNull ConditionType<?>... orderedConditions
    ) {
        return new ConditionTrack(id, Directionality.DIRECTIONAL, List.of(orderedConditions));
    }

    public @NotNull String id() {
        return id;
    }

    public @NotNull Directionality directionality() {
        return directionality;
    }

    public @NotNull List<ConditionType<?>> conditions() {
        return conditions;
    }

    public boolean contains(@NotNull ConditionType<?> type) {
        return conditions.contains(type);
    }

    public int indexOf(@NotNull ConditionType<?> type) {
        return conditions.indexOf(type);
    }

    /**
     * Returns {@code true} if applying {@code incoming} should remove {@code existing} according
     * to this track's rules (both conditions belong to this track, have distinct types, and share
     * an equal argument).
     */
    public boolean shouldReplace(
        @NotNull ConditionInstance<?> existing,
        @NotNull ConditionInstance<?> incoming
    ) {
        if (existing.type().equals(incoming.type())) {
            return false;
        }
        int existingIdx = indexOf(existing.type());
        int incomingIdx = indexOf(incoming.type());
        if (existingIdx < 0 || incomingIdx < 0) {
            return false;
        }
        if (!Objects.equals(existing.argument(), incoming.argument())) {
            return false;
        }
        return switch (directionality) {
            case UNDIRECTED -> true;
            case DIRECTIONAL -> incomingIdx > existingIdx;
        };
    }

    /**
     * Returns {@code true} if {@code existing} blocks {@code incoming} from being applied on a
     * directional track (for undirected tracks, always {@code false}).
     */
    public boolean blocksIncoming(
        @NotNull ConditionInstance<?> existing,
        @NotNull ConditionInstance<?> incoming
    ) {
        if (directionality != Directionality.DIRECTIONAL || existing.type().equals(incoming.type())) {
            return false;
        }
        int existingIdx = indexOf(existing.type());
        int incomingIdx = indexOf(incoming.type());
        if (existingIdx < 0 || incomingIdx < 0) {
            return false;
        }
        return Objects.equals(existing.argument(), incoming.argument()) && incomingIdx < existingIdx;
    }
}
