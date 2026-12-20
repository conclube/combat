package com.example.combat.condition;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Manages temporary active {@link ConditionInstance}s for both players and combat dummy NPCs,
 * enforcing {@link ConditionTrack} mutual-exclusion rules and keeping each online player's
 * bottom-right {@link ConditionsHud} synchronized.
 */
public final class ConditionManager {

    public record AddResult(
        boolean added,
        @NotNull List<ConditionInstance<?>> replaced,
        @Nullable ConditionInstance<?> blockedBy
    ) {
    }

    public enum InjuryPromotionStatus {
        ADDED,
        PROMOTED,
        ALREADY_MAX
    }

    public record BodyInjuryPromotion(
        @NotNull BodyPart bodyPart,
        @Nullable ConditionInstance<BodyPart> previous,
        @NotNull ConditionInstance<BodyPart> current,
        @NotNull InjuryPromotionStatus status,
        int stageNumber,
        int totalStages
    ) {
    }

    private final Map<UUID, List<ConditionInstance<?>>> conditionsByEntity = new HashMap<>();
    private final ConditionsHud hud;

    public ConditionManager(@NotNull ConditionsHud hud) {
        this.hud = hud;
    }

    public @NotNull ConditionsHud hud() {
        return hud;
    }

    public @NotNull List<ConditionInstance<?>> conditionsOf(@NotNull UUID entityId) {
        List<ConditionInstance<?>> active = conditionsByEntity.get(entityId);
        if (active == null || active.isEmpty()) {
            return List.of();
        }
        return List.copyOf(active);
    }

    /**
     * Returns the entity's current active condition on {@link ConditionRegistry#BODY_INJURY_TRACK}
     * for {@code bodyPart}, or {@code null} if that body part is currently uninjured.
     */
    @SuppressWarnings("unchecked")
    public @Nullable ConditionInstance<BodyPart> injuryOnBodyPart(
        @NotNull UUID entityId,
        @NotNull BodyPart bodyPart
    ) {
        List<ConditionInstance<?>> active = conditionsByEntity.get(entityId);
        if (active == null || active.isEmpty()) {
            return null;
        }
        for (ConditionInstance<?> instance : active) {
            if (ConditionRegistry.BODY_INJURY_TRACK.contains(instance.type())
                && bodyPart.equals(instance.argument())) {
                return (ConditionInstance<BodyPart>) instance;
            }
        }
        return null;
    }

    /**
     * Returns the 1-based stage index ({@code 1..5}) of {@code bodyPart} on
     * {@link ConditionRegistry#BODY_INJURY_TRACK}, or {@code 0} if uninjured.
     */
    public int bodyInjuryStage(@NotNull UUID entityId, @NotNull BodyPart bodyPart) {
        ConditionInstance<BodyPart> existing = injuryOnBodyPart(entityId, bodyPart);
        if (existing == null) {
            return 0;
        }
        return ConditionRegistry.BODY_INJURY_TRACK.indexOf(existing.type()) + 1;
    }

    /**
     * Computes what {@link #promoteOnBodyInjuryTrack(UUID, BodyPart)} would produce for
     * {@code bodyPart} WITHOUT mutating active conditions or refreshing the HUD.
     */
    @SuppressWarnings("unchecked")
    public @NotNull BodyInjuryPromotion previewBodyInjuryPromotion(
        @NotNull UUID entityId,
        @NotNull BodyPart bodyPart
    ) {
        List<ConditionType<?>> stages = ConditionRegistry.BODY_INJURY_TRACK.conditions();
        int totalStages = stages.size();
        ConditionInstance<BodyPart> existing = injuryOnBodyPart(entityId, bodyPart);

        if (existing == null) {
            ConditionType<BodyPart> firstStage = (ConditionType<BodyPart>) stages.getFirst();
            ConditionInstance<BodyPart> added = firstStage.instantiate(bodyPart);
            return new BodyInjuryPromotion(bodyPart, null, added, InjuryPromotionStatus.ADDED, 1, totalStages);
        }

        int currentIdx = ConditionRegistry.BODY_INJURY_TRACK.indexOf(existing.type());
        if (currentIdx < 0 || currentIdx >= totalStages - 1) {
            return new BodyInjuryPromotion(
                bodyPart,
                existing,
                existing,
                InjuryPromotionStatus.ALREADY_MAX,
                totalStages,
                totalStages
            );
        }

        int nextIdx = currentIdx + 1;
        ConditionType<BodyPart> nextStage = (ConditionType<BodyPart>) stages.get(nextIdx);
        ConditionInstance<BodyPart> promoted = nextStage.instantiate(bodyPart);
        return new BodyInjuryPromotion(
            bodyPart,
            existing,
            promoted,
            InjuryPromotionStatus.PROMOTED,
            nextIdx + 1,
            totalStages
        );
    }

    /**
     * Adds {@code bodyPart} to {@link ConditionRegistry#BODY_INJURY_TRACK} at {@code Sore}, or
     * promotes an existing injury on {@code bodyPart} to the next severity stage
     * ({@code Sore -> Bruised -> Strained -> Injured -> Disabled}).
     */
    public @NotNull BodyInjuryPromotion promoteOnBodyInjuryTrack(
        @NotNull UUID entityId,
        @NotNull BodyPart bodyPart
    ) {
        BodyInjuryPromotion promotion = previewBodyInjuryPromotion(entityId, bodyPart);
        if (promotion.status() != InjuryPromotionStatus.ALREADY_MAX) {
            add(entityId, promotion.current());
        }
        return promotion;
    }

    public @NotNull AddResult add(@NotNull UUID entityId, @NotNull ConditionInstance<?> incoming) {
        List<ConditionInstance<?>> active = conditionsByEntity.computeIfAbsent(entityId, ignored -> new ArrayList<>());
        if (active.contains(incoming)) {
            return new AddResult(false, List.of(), null);
        }

        List<ConditionTrack> tracks = ConditionRegistry.tracksFor(incoming.type());

        // Check directional track blocks first (always false for undirected tracks)
        for (ConditionInstance<?> existing : active) {
            for (ConditionTrack track : tracks) {
                if (track.blocksIncoming(existing, incoming)) {
                    return new AddResult(false, List.of(), existing);
                }
            }
        }

        // Remove any mutually exclusive conditions on shared tracks with an equal argument,
        // inserting the new condition at the first replaced slot to keep HUD row order steady.
        List<ConditionInstance<?>> replaced = new ArrayList<>();
        int insertIndex = -1;
        for (int i = 0; i < active.size(); ) {
            ConditionInstance<?> existing = active.get(i);
            boolean shouldRemove = false;
            for (ConditionTrack track : tracks) {
                if (track.shouldReplace(existing, incoming)) {
                    shouldRemove = true;
                    break;
                }
            }
            if (shouldRemove) {
                if (insertIndex < 0) {
                    insertIndex = i;
                }
                replaced.add(active.remove(i));
            } else {
                i++;
            }
        }

        if (insertIndex >= 0) {
            active.add(insertIndex, incoming);
        } else {
            active.add(incoming);
        }

        refreshPlayerHud(entityId);
        return new AddResult(true, List.copyOf(replaced), null);
    }

    /**
     * Removes all active instances matching {@code conditionId} (for example, removing {@code injured}
     * removes every {@code Injured <BodyPart>} currently on the target).
     */
    public @NotNull List<ConditionInstance<?>> removeByConditionId(
        @NotNull UUID entityId,
        @NotNull String conditionId
    ) {
        List<ConditionInstance<?>> active = conditionsByEntity.get(entityId);
        if (active == null || active.isEmpty()) {
            return List.of();
        }

        String normalizedId = conditionId.trim().toLowerCase(Locale.ROOT);
        List<ConditionInstance<?>> removed = new ArrayList<>();
        Iterator<ConditionInstance<?>> it = active.iterator();
        while (it.hasNext()) {
            ConditionInstance<?> current = it.next();
            if (current.conditionId().equals(normalizedId)) {
                removed.add(current);
                it.remove();
            }
        }

        if (active.isEmpty()) {
            conditionsByEntity.remove(entityId);
        }
        if (!removed.isEmpty()) {
            refreshPlayerHud(entityId);
        }
        return removed;
    }

    /**
     * Removes one specific variance instance (for example, {@code Injured left leg} while leaving
     * {@code Injured right arm} untouched).
     */
    public boolean removeExact(@NotNull UUID entityId, @NotNull ConditionInstance<?> instance) {
        List<ConditionInstance<?>> active = conditionsByEntity.get(entityId);
        if (active == null || active.isEmpty()) {
            return false;
        }
        boolean removed = active.remove(instance);
        if (active.isEmpty()) {
            conditionsByEntity.remove(entityId);
        }
        if (removed) {
            refreshPlayerHud(entityId);
        }
        return removed;
    }

    public void clearEntity(@NotNull UUID entityId) {
        conditionsByEntity.remove(entityId);
        Player player = Bukkit.getPlayer(entityId);
        if (player != null) {
            hud.hide(player);
        } else {
            hud.forget(entityId);
        }
    }

    public void syncPlayerHud(@NotNull Player player) {
        hud.update(player, conditionsOf(player.getUniqueId()));
    }

    public void handlePlayerQuit(@NotNull Player player) {
        hud.hide(player);
    }

    public void reorderHudAfterTurnQueue(@NotNull Player player) {
        hud.reorderAfterTurnQueue(player);
    }

    public void shutdown() {
        hud.clearAll();
        conditionsByEntity.clear();
    }

    private void refreshPlayerHud(@NotNull UUID entityId) {
        @Nullable Player player = Bukkit.getPlayer(entityId);
        if (player != null && player.isOnline()) {
            hud.update(player, conditionsOf(entityId));
        }
    }
}
