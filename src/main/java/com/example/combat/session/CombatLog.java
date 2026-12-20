package com.example.combat.session;

import com.example.combat.condition.BodyPart;
import com.example.combat.condition.ConditionManager;
import com.example.combat.pack.ReceiptGuiContributor;
import net.kyori.adventure.text.Component;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Chronological action ledger for a single combat zone. When two combat zones merge,
 * each pre-merge log is frozen into an archived {@link CombatLog} snapshot and the
 * merged session starts a new log whose opening entries point directly to both archived
 * pre-merge zones (recursively supporting chained merges).
 */
public final class CombatLog {

    private static final AtomicLong NEXT_LOG_ID = new AtomicLong(1);

    public enum EntryKind {
        MERGED_ZONE,
        COMBAT_START,
        PUNCH,
        SKIP,
        LEAVE,
        JOIN,
        VOTE
    }

    public record Entry(
        @NotNull EntryKind kind,
        @NotNull Instant timestamp,
        @Nullable String actorName,
        @Nullable Component actorHead,
        @Nullable BorderColorPalette.BorderGradient actorBorder,
        @Nullable String targetName,
        @Nullable Component targetHead,
        @Nullable BorderColorPalette.BorderGradient targetBorder,
        @NotNull String leadText,
        @Nullable String tailText,
        @NotNull String hoverTitle,
        int textPalette,
        @NotNull List<String> detailLines,
        @Nullable String emoteMessage,
        @Nullable CombatLog mergedSourceLog
    ) {
        public boolean isMergedZonePointer() {
            return kind == EntryKind.MERGED_ZONE && mergedSourceLog != null;
        }
    }

    private final long id;
    private final Instant createdAt;
    private final List<Entry> entries;
    private final List<String> archivedParticipants;
    private final boolean archived;

    public CombatLog() {
        this(NEXT_LOG_ID.getAndIncrement(), Instant.now(), new ArrayList<>(), List.of(), false);
    }

    private CombatLog(
        long id,
        @NotNull Instant createdAt,
        @NotNull List<Entry> entries,
        @NotNull List<String> archivedParticipants,
        boolean archived
    ) {
        this.id = id;
        this.createdAt = createdAt;
        this.entries = entries;
        this.archivedParticipants = archivedParticipants;
        this.archived = archived;
    }

    public long id() {
        return id;
    }

    public @NotNull Instant createdAt() {
        return createdAt;
    }

    public boolean isArchived() {
        return archived;
    }

    public @NotNull List<String> archivedParticipants() {
        return archivedParticipants;
    }

    public @NotNull List<Entry> entries() {
        return Collections.unmodifiableList(entries);
    }

    public int size() {
        return entries.size();
    }

    /**
     * Freezes this log into an immutable pre-merge archive snapshot retaining its exact {@link #id}.
     */
    public @NotNull CombatLog archiveSnapshot(@NotNull Collection<Combatant> participants) {
        List<String> names = participants.stream()
            .map(Combatant::displayName)
            .toList();
        return new CombatLog(
            this.id,
            this.createdAt,
            List.copyOf(this.entries),
            List.copyOf(names),
            true
        );
    }

    /**
     * Creates a new merged combat log beginning with two clickable chronological pointers
     * to each pre-merge combat zone.
     */
    public static @NotNull CombatLog createMerged(
        @NotNull CombatLog firstArchived,
        @NotNull CombatLog secondArchived,
        @NotNull Instant mergeTimestamp
    ) {
        CombatLog merged = new CombatLog();
        merged.appendMergedZoneEntry(firstArchived, mergeTimestamp);
        merged.appendMergedZoneEntry(secondArchived, mergeTimestamp);
        return merged;
    }

    private void appendMergedZoneEntry(@NotNull CombatLog source, @NotNull Instant timestamp) {
        String participantsText = source.archivedParticipants().isEmpty()
            ? "Unknown"
            : String.join(", ", source.archivedParticipants());
        List<String> details = List.of(
            "Pre-merge combat zone #" + source.id(),
            "Recorded actions: " + source.size(),
            "Participants: " + participantsText
        );
        String label = "Combat zone merged #" + source.id();
        entries.add(new Entry(
            EntryKind.MERGED_ZONE,
            timestamp,
            null,
            null,
            null,
            null,
            null,
            null,
            label,
            null,
            "Combat Zone #" + source.id() + " (Pre-Merge)",
            ReceiptGuiContributor.PALETTE_CRIT_GOLD,
            details,
            null,
            source
        ));
    }

    public void recordCombatStarted(@NotNull List<Combatant> participants) {
        if (archived) {
            return;
        }
        String names = participants.stream()
            .map(Combatant::displayName)
            .reduce((a, b) -> a + ", " + b)
            .orElse("");
        Combatant first = participants.isEmpty() ? null : participants.getFirst();
        entries.add(new Entry(
            EntryKind.COMBAT_START,
            Instant.now(),
            null,
            null,
            null,
            null,
            null,
            null,
            "Combat started (" + participants.size() + ")",
            null,
            "Combat started (" + participants.size() + " combatants)",
            ReceiptGuiContributor.PALETTE_CRIT_GOLD,
            List.of(
                "Participants: " + names,
                first != null ? "First turn: " + first.displayName() : ""
            ).stream().filter(s -> !s.isEmpty()).toList(),
            null,
            null
        ));
    }

    public void recordPunch(
        @NotNull Combatant actor,
        @Nullable BorderColorPalette.BorderGradient actorBorder,
        @NotNull Combatant target,
        @Nullable BorderColorPalette.BorderGradient targetBorder,
        @NotNull BodyPart bodyPart,
        int attackD20,
        boolean hit,
        int injuryD10First,
        int injuryD10Second,
        @Nullable ConditionManager.BodyInjuryPromotion promotion,
        @NotNull String emoteMessage
    ) {
        if (archived) {
            return;
        }
        String lead;
        String tail;
        String hoverTitle;
        int palette;
        List<String> details = new ArrayList<>();
        details.add("Action: Punch -> " + target.displayName() + "'s " + bodyPart.inlineName());

        if (!hit) {
            lead = "missed";
            tail = bodyPart.inlineName();
            hoverTitle = actor.displayName() + " missed " + target.displayName() + "'s " + bodyPart.inlineName();
            palette = ReceiptGuiContributor.PALETTE_MISS_RED;
            details.add("Attack Roll: d20 = " + attackD20 + " vs DC " + CombatManager.PUNCH_HIT_DC + " (MISS)");
        } else {
            int total = injuryD10First + injuryD10Second;
            details.add("Attack Roll: d20 = " + attackD20 + " vs DC " + CombatManager.PUNCH_HIT_DC + " (HIT)");
            details.add("Injury Roll: 2d10 = " + injuryD10First + " + " + injuryD10Second + " = " + total
                + " vs DC " + CombatManager.PUNCH_INJURY_DC);

            if (promotion == null) {
                lead = "punched";
                tail = bodyPart.inlineName() + " (No injury)";
                hoverTitle = actor.displayName() + " punched " + target.displayName() + "'s " + bodyPart.inlineName() + " (No injury)";
                palette = ReceiptGuiContributor.PALETTE_RESIST_BLUE;
                details.add("Outcome: Hit, no body injury");
            } else {
                lead = "punched";
                tail = promotion.current().displayName();
                hoverTitle = actor.displayName() + " punched " + target.displayName() + " (" + promotion.current().displayName() + ")";
                palette = ReceiptGuiContributor.PALETTE_BODY_PART;
                switch (promotion.status()) {
                    case ADDED -> details.add("Outcome: Added " + promotion.current().displayName());
                    case PROMOTED -> details.add("Outcome: Promoted to " + promotion.current().displayName());
                    case ALREADY_MAX -> details.add("Outcome: Already " + promotion.current().displayName());
                }
            }
        }

        String storedEmote = emoteMessage.isBlank() ? null : emoteMessage;

        entries.add(new Entry(
            EntryKind.PUNCH,
            Instant.now(),
            actor.displayName(),
            actor.headComponent(),
            actorBorder,
            target.displayName(),
            target.headComponent(),
            targetBorder,
            lead,
            tail,
            hoverTitle,
            palette,
            List.copyOf(details),
            storedEmote,
            null
        ));
    }

    public void recordSkip(
        @NotNull Combatant actor,
        @Nullable BorderColorPalette.BorderGradient actorBorder,
        boolean timedOut
    ) {
        if (archived) {
            return;
        }
        String action = timedOut ? "turn timed out" : "skipped turn";
        entries.add(new Entry(
            EntryKind.SKIP,
            Instant.now(),
            actor.displayName(),
            actor.headComponent(),
            actorBorder,
            null,
            null,
            null,
            action,
            null,
            actor.displayName() + " " + action,
            timedOut ? ReceiptGuiContributor.PALETTE_CRIT_GOLD : ReceiptGuiContributor.PALETTE_INK_MUTED,
            List.of(timedOut
                ? actor.displayName() + "'s turn timer expired and was skipped."
                : actor.displayName() + " ended their turn without taking an action."),
            null,
            null
        ));
    }

    public void recordEntryTurnSkipped(
        @NotNull Combatant actor,
        @Nullable BorderColorPalette.BorderGradient actorBorder
    ) {
        if (archived) {
            return;
        }
        entries.add(new Entry(
            EntryKind.SKIP,
            Instant.now(),
            actor.displayName(),
            actor.headComponent(),
            actorBorder,
            null,
            null,
            null,
            "entry turn skipped",
            null,
            actor.displayName() + " entry turn skipped",
            ReceiptGuiContributor.PALETTE_INK_MUTED,
            List.of(actor.displayName() + "'s first turn after joining ongoing combat was skipped."),
            null,
            null
        ));
    }

    public void recordJoin(
        @NotNull Combatant combatant,
        @Nullable BorderColorPalette.BorderGradient actorBorder
    ) {
        if (archived) {
            return;
        }
        entries.add(new Entry(
            EntryKind.JOIN,
            Instant.now(),
            combatant.displayName(),
            combatant.headComponent(),
            actorBorder,
            null,
            null,
            null,
            "joined combat",
            null,
            combatant.displayName() + " joined combat",
            ReceiptGuiContributor.PALETTE_HIT_GREEN,
            List.of(combatant.displayName() + " joined the ongoing combat at the back of the queue."),
            null,
            null
        ));
    }

    public void recordLeave(
        @NotNull Combatant combatant,
        @Nullable BorderColorPalette.BorderGradient actorBorder,
        @NotNull String reasonDetail
    ) {
        if (archived) {
            return;
        }
        entries.add(new Entry(
            EntryKind.LEAVE,
            Instant.now(),
            combatant.displayName(),
            combatant.headComponent(),
            actorBorder,
            null,
            null,
            null,
            "left combat",
            null,
            combatant.displayName() + " left combat",
            ReceiptGuiContributor.PALETTE_RESIST_BLUE,
            List.of(reasonDetail),
            null,
            null
        ));
    }

    public void recordVoteStarted(
        @NotNull Combatant proposer,
        @Nullable BorderColorPalette.BorderGradient proposerBorder,
        @NotNull String proposalTitle,
        @NotNull String proposalDesc
    ) {
        if (archived) {
            return;
        }
        String action = "started vote: " + proposalTitle;
        entries.add(new Entry(
            EntryKind.VOTE,
            Instant.now(),
            proposer.displayName(),
            proposer.headComponent(),
            proposerBorder,
            null,
            null,
            null,
            action,
            null,
            proposer.displayName() + " " + action,
            ReceiptGuiContributor.PALETTE_CRIT_GOLD,
            List.of("Proposal: " + proposalDesc),
            null,
            null
        ));
    }

    public void recordVoteCast(
        @NotNull Combatant voter,
        @Nullable BorderColorPalette.BorderGradient voterBorder,
        boolean yes,
        @NotNull String proposalTitle
    ) {
        if (archived) {
            return;
        }
        String action = (yes ? "voted Yes (" : "voted No (") + proposalTitle + ")";
        entries.add(new Entry(
            EntryKind.VOTE,
            Instant.now(),
            voter.displayName(),
            voter.headComponent(),
            voterBorder,
            null,
            null,
            null,
            action,
            null,
            voter.displayName() + " " + action,
            yes ? ReceiptGuiContributor.PALETTE_HIT_GREEN : ReceiptGuiContributor.PALETTE_MISS_RED,
            List.of(voter.displayName() + " voted " + (yes ? "Yes" : "No") + " on: " + proposalTitle),
            null,
            null
        ));
    }

    public void recordVoteOutcome(@NotNull String summary, int palette, @NotNull String detail) {
        if (archived) {
            return;
        }
        entries.add(new Entry(
            EntryKind.VOTE,
            Instant.now(),
            null,
            null,
            null,
            null,
            null,
            null,
            summary,
            null,
            summary,
            palette,
            List.of(detail),
            null,
            null
        ));
    }

    /**
     * Formats an elapsed duration as a compact relative timestamp ({@code now}, {@code 14s},
     * {@code 3m}, {@code 1h 12m}) without trailing {@code ago}.
     */
    public static @NotNull String formatTimeElapsed(@NotNull Instant timestamp, @NotNull Instant now) {
        long seconds = Math.max(0L, Duration.between(timestamp, now).getSeconds());
        if (seconds < 5) {
            return "now";
        }
        if (seconds < 60) {
            return seconds + "s";
        }
        long minutes = seconds / 60;
        if (minutes < 60) {
            return minutes + "m";
        }
        long hours = minutes / 60;
        long remMinutes = minutes % 60;
        return remMinutes > 0 ? hours + "h " + remMinutes + "m" : hours + "h";
    }
}
