package com.example.combat.session;

import com.example.combat.vote.CombatVote;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

public final class CombatSession {

    private static final AtomicLong NEXT_SEQUENCE = new AtomicLong(1);

    private final UUID id;
    private final long createdSequence;
    private final List<Combatant> turnQueue;
    private final Map<UUID, Combatant> participantsById;
    private final Map<UUID, BorderColorPalette.BorderGradient> borderGradients;
    private final Map<UUID, Integer> peacefulTurns = new HashMap<>();
    private final Set<UUID> pendingTurnSkips = new HashSet<>();
    private final CombatRules rules;
    private @Nullable CombatVote activeVote;
    private final TurnQueueBossBar bossBar;
    private @NotNull CombatLog combatLog;
    private @Nullable Location currentTurnStartLocation;
    private int turnNumber = 1;
    private int remainingTurnSeconds = -1;
    private boolean actionResolving;

    public CombatSession(@NotNull List<Combatant> initialTurnOrder, int initialTurnTimeLimitSeconds) {
        if (initialTurnOrder.size() < 2) {
            throw new IllegalArgumentException("CombatSession requires at least 2 participants");
        }
        this.id = UUID.randomUUID();
        this.createdSequence = NEXT_SEQUENCE.getAndIncrement();
        this.turnQueue = new ArrayList<>(initialTurnOrder);

        this.participantsById = new LinkedHashMap<>();
        for (Combatant combatant : initialTurnOrder) {
            this.participantsById.put(combatant.id(), combatant);
        }
        this.borderGradients = BorderColorPalette.assignUniqueGradients(initialTurnOrder);
        this.rules = new CombatRules(initialTurnTimeLimitSeconds);
        this.bossBar = new TurnQueueBossBar();
        this.combatLog = new CombatLog();
    }

    public @NotNull UUID id() {
        return id;
    }

    public long createdSequence() {
        return createdSequence;
    }

    public @NotNull CombatRules rules() {
        return rules;
    }

    public @NotNull CombatLog combatLog() {
        return combatLog;
    }

    public @NotNull Collection<Combatant> participants() {
        return Collections.unmodifiableCollection(participantsById.values());
    }

    public @NotNull Set<UUID> participantIds() {
        return Collections.unmodifiableSet(participantsById.keySet());
    }

    public boolean contains(@NotNull UUID combatantId) {
        return participantsById.containsKey(combatantId);
    }

    public @Nullable Combatant combatant(@NotNull UUID combatantId) {
        return participantsById.get(combatantId);
    }

    public int participantCount() {
        return participantsById.size();
    }

    public long activePlayerCount() {
        return participantsById.values().stream()
            .filter(Combatant::isPlayer)
            .count();
    }

    public @NotNull List<Combatant> turnQueue() {
        return Collections.unmodifiableList(turnQueue);
    }

    public @NotNull Combatant currentTurn() {
        return turnQueue.getFirst();
    }

    public boolean isCurrentTurn(@NotNull UUID combatantId) {
        return !turnQueue.isEmpty() && currentTurn().id().equals(combatantId);
    }

    public int turnNumber() {
        return turnNumber;
    }

    public int remainingTurnSeconds() {
        return remainingTurnSeconds;
    }

    public boolean isActionResolving() {
        return actionResolving;
    }

    public void setActionResolving(boolean actionResolving) {
        this.actionResolving = actionResolving;
    }

    public @Nullable Location currentTurnStartLocation() {
        return currentTurnStartLocation != null ? currentTurnStartLocation.clone() : null;
    }

    public void captureCurrentTurnStartLocation() {
        if (turnQueue.isEmpty()) {
            this.currentTurnStartLocation = null;
            return;
        }
        Location loc = currentTurn().location();
        this.currentTurnStartLocation = loc != null ? loc.clone() : null;
    }

    /**
     * Checks whether {@code location} lies within the ±{@code limitBlocks} cube centered on
     * the active combatant's turn-start block.
     */
    public boolean isWithinCurrentTurnMovementCube(@Nullable Location location, int limitBlocks) {
        if (limitBlocks <= 0 || rules.freeMovement() || currentTurnStartLocation == null) {
            return true;
        }
        if (location == null || location.getWorld() == null
            || currentTurnStartLocation.getWorld() == null
            || !location.getWorld().equals(currentTurnStartLocation.getWorld())) {
            return false;
        }
        return Math.abs(location.getBlockX() - currentTurnStartLocation.getBlockX()) <= limitBlocks
            && Math.abs(location.getBlockY() - currentTurnStartLocation.getBlockY()) <= limitBlocks
            && Math.abs(location.getBlockZ() - currentTurnStartLocation.getBlockZ()) <= limitBlocks;
    }

    public @NotNull Map<UUID, BorderColorPalette.BorderGradient> borderGradients() {
        return Collections.unmodifiableMap(borderGradients);
    }

    public @Nullable BorderColorPalette.BorderGradient borderGradient(@NotNull UUID combatantId) {
        return borderGradients.get(combatantId);
    }

    public @NotNull Collection<CombatVote> activeVotes() {
        return activeVote == null ? List.of() : List.of(activeVote);
    }

    public boolean hasActiveVote() {
        return activeVote != null;
    }

    public @Nullable CombatVote activeVote() {
        return activeVote;
    }

    public int activeVoteCount() {
        return activeVote != null ? 1 : 0;
    }

    public @Nullable CombatVote findVote(@NotNull UUID voteId) {
        return activeVote != null && activeVote.id().equals(voteId) ? activeVote : null;
    }

    public void addVote(@NotNull CombatVote vote) {
        if (activeVote != null) {
            throw new IllegalStateException("Cannot start a new voting while another voting is still active");
        }
        activeVote = vote;
    }

    public void removeVote(@NotNull UUID voteId) {
        if (activeVote != null && activeVote.id().equals(voteId)) {
            activeVote = null;
        }
    }

    public int peacefulTurns(@NotNull UUID combatantId) {
        return peacefulTurns.getOrDefault(combatantId, 0);
    }

    public boolean canLeave(@NotNull UUID combatantId) {
        return peacefulTurns(combatantId) >= rules.leaveRequiredTurns();
    }

    public int recordPeacefulTurn(@NotNull UUID combatantId) {
        int next = Math.min(CombatRules.MAX_LEAVE_REQUIRED_TURNS, peacefulTurns(combatantId) + 1);
        peacefulTurns.put(combatantId, next);
        return next;
    }

    /**
     * Resets the combatant's consecutive non-combat turn count (e.g., after attacking or being attacked).
     * Negative values (late joiners whose initial turn has not been skipped yet) are preserved.
     *
     * @return {@code true} if the combatant had accumulated positive progress that was reset
     */
    public boolean resetPeacefulTurns(@NotNull UUID combatantId) {
        int previous = peacefulTurns.getOrDefault(combatantId, 0);
        if (previous > 0) {
            peacefulTurns.put(combatantId, 0);
            return true;
        }
        return false;
    }

    public boolean hasPendingTurnSkip(@NotNull UUID combatantId) {
        return pendingTurnSkips.contains(combatantId);
    }

    public boolean consumePendingTurnSkip(@NotNull UUID combatantId) {
        return pendingTurnSkips.remove(combatantId);
    }

    /**
     * Adds a combatant who joined an already ongoing combat zone at the back of the turn queue.
     * Their first turn will be skipped and their leavability counter starts at {@code -1/3}.
     */
    public void addLateParticipant(@NotNull Combatant combatant) {
        if (participantsById.containsKey(combatant.id())) {
            return;
        }
        turnQueue.addLast(combatant);
        participantsById.put(combatant.id(), combatant);
        BorderColorPalette.assignUniqueGradient(borderGradients, combatant.id());
        pendingTurnSkips.add(combatant.id());
        peacefulTurns.put(combatant.id(), -1);
        bossBar.update(turnQueue, borderGradients, remainingTurnSeconds);
        combatant.showBossBar(bossBar.bossBar());
    }

    public @NotNull List<ReachableTarget> targetsWithinReach(@NotNull Combatant actor, double reachBlocks) {
        List<ReachableTarget> reachable = new ArrayList<>();
        for (Combatant candidate : participantsById.values()) {
            if (candidate.id().equals(actor.id()) || !candidate.isAvailable()) {
                continue;
            }
            Double distance = actor.distanceTo(candidate);
            if (distance != null && distance <= reachBlocks) {
                reachable.add(new ReachableTarget(candidate, distance));
            }
        }
        reachable.sort(Comparator.comparingDouble(ReachableTarget::distance));
        return reachable;
    }

    public void start() {
        this.remainingTurnSeconds = normalizeLimit(rules.turnTimeLimitSeconds());
        captureCurrentTurnStartLocation();
        bossBar.update(turnQueue, borderGradients, remainingTurnSeconds);
        bossBar.showToAll(participantsById.values());
    }

    /**
     * Decrements the active turn timer by 1 second.
     *
     * @return {@code true} if the timer reached 0 and the turn should be auto-skipped
     */
    public boolean tickTimer() {
        if (remainingTurnSeconds < 0 || actionResolving) {
            return false;
        }
        remainingTurnSeconds--;
        if (remainingTurnSeconds <= 0) {
            remainingTurnSeconds = 0;
            return true;
        }
        bossBar.update(turnQueue, borderGradients, remainingTurnSeconds);
        return false;
    }

    public void applyTurnTimeLimit(int newLimitSeconds) {
        rules.setTurnTimeLimitSeconds(newLimitSeconds);
        int normalized = normalizeLimit(rules.turnTimeLimitSeconds());
        if (normalized < 0) {
            remainingTurnSeconds = -1;
        } else if (remainingTurnSeconds < 0 || remainingTurnSeconds > normalized) {
            remainingTurnSeconds = normalized;
        }
        refreshBossBar();
    }

    public @NotNull Combatant advanceTurn() {
        if (turnQueue.size() > 1) {
            Combatant finished = turnQueue.removeFirst();
            turnQueue.addLast(finished);
        }
        turnNumber++;
        actionResolving = false;
        remainingTurnSeconds = normalizeLimit(rules.turnTimeLimitSeconds());
        captureCurrentTurnStartLocation();
        bossBar.update(turnQueue, borderGradients, remainingTurnSeconds);
        return currentTurn();
    }

    /**
     * Removes a participant from an ongoing multi-combatant session and strips their ballots from active votes.
     * Returns {@code true} if the removed combatant held the active turn.
     */
    public boolean removeParticipant(@NotNull UUID combatantId) {
        Combatant removed = participantsById.remove(combatantId);
        if (removed == null) {
            return false;
        }
        boolean wasActiveTurn = isCurrentTurn(combatantId);
        turnQueue.removeIf(c -> c.id().equals(combatantId));
        peacefulTurns.remove(combatantId);
        pendingTurnSkips.remove(combatantId);
        if (activeVote != null) {
            activeVote.removeVoter(combatantId);
        }
        removed.hideBossBar(bossBar.bossBar());
        if (wasActiveTurn) {
            turnNumber++;
            actionResolving = false;
            remainingTurnSeconds = normalizeLimit(rules.turnTimeLimitSeconds());
            captureCurrentTurnStartLocation();
        }
        if (!turnQueue.isEmpty()) {
            bossBar.update(turnQueue, borderGradients, remainingTurnSeconds);
        }
        return wasActiveTurn;
    }

    public void refreshBossBar() {
        bossBar.update(turnQueue, borderGradients, remainingTurnSeconds);
    }

    public void showBossBarTo(@NotNull Collection<Combatant> participants) {
        bossBar.showToAll(participants);
    }

    /**
     * Merges a later-started combat zone ({@code laterSession}) into this earlier-started zone,
     * interleaving turn queues as {@code a1, b1, a2, b2, a3, b3, ...}.
     * Caller is responsible for retiring {@code laterSession} and calling {@link #showBossBarTo} / {@link #refreshBossBar}.
     */
    public void mergeFrom(@NotNull CombatSession laterSession) {
        List<Combatant> q1 = List.copyOf(this.turnQueue);
        List<Combatant> q2 = laterSession.turnQueue();
        CombatLog firstArchived = this.combatLog.archiveSnapshot(q1);
        CombatLog secondArchived = laterSession.combatLog.archiveSnapshot(q2);
        this.combatLog = CombatLog.createMerged(firstArchived, secondArchived, Instant.now());
        int maxSize = Math.max(q1.size(), q2.size());

        List<Combatant> interleaved = new ArrayList<>(q1.size() + q2.size());
        for (int i = 0; i < maxSize; i++) {
            if (i < q1.size()) {
                interleaved.add(q1.get(i));
            }
            if (i < q2.size()) {
                interleaved.add(q2.get(i));
            }
        }

        this.turnQueue.clear();
        this.turnQueue.addAll(interleaved);

        this.participantsById.clear();
        for (Combatant combatant : interleaved) {
            this.participantsById.put(combatant.id(), combatant);
        }

        BorderColorPalette.mergeUniqueGradients(this.borderGradients, laterSession.borderGradients);

        for (Combatant incoming : q2) {
            int turns = laterSession.peacefulTurns(incoming.id());
            if (turns != 0) {
                this.peacefulTurns.put(incoming.id(), turns);
            }
            if (laterSession.hasPendingTurnSkip(incoming.id())) {
                this.pendingTurnSkips.add(incoming.id());
            }
        }
    }

    public void broadcast(@NotNull Component message) {
        for (Combatant participant : participantsById.values()) {
            participant.sendMessage(message);
        }
    }

    public void end() {
        activeVote = null;
        actionResolving = false;
        peacefulTurns.clear();
        pendingTurnSkips.clear();
        currentTurnStartLocation = null;
        bossBar.hideFromAll(participantsById.values());
    }

    private static int normalizeLimit(int seconds) {
        return seconds > 0 ? seconds : -1;
    }

    public record ReachableTarget(@NotNull Combatant target, double distance) {
    }
}
