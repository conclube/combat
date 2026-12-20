package com.example.combat.session;

import com.example.combat.action.ActionEmoteDialog;
import com.example.combat.action.PunchReceiptGui;
import com.example.combat.command.DiceRollAnimator;
import com.example.combat.command.EmoteCommand;
import com.example.combat.condition.BodyPart;
import com.example.combat.condition.ConditionManager;
import com.example.combat.dummy.DummyManager;
import com.example.combat.dummy.DummyNpc;
import com.example.combat.pack.ReceiptGuiContributor;
import com.example.combat.stats.StatsManager;
import com.example.combat.util.Xoroshiro128PlusPlus;
import com.example.combat.vote.CombatVote;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Collectors;

public final class CombatManager {

    private static final double DEFAULT_JOIN_RADIUS = 5.0;
    private static final double DEFAULT_ZONE_EXCLUSION_RADIUS = 32.0;
    private static final double DEFAULT_ZONE_MERGE_RADIUS = 16.0;
    private static final double DEFAULT_EMOTE_JOIN_RADIUS = 8.0;
    private static final int DEFAULT_TURN_MOVEMENT_LIMIT = 8;
    public static final int PUNCH_HIT_DC = 10;
    public static final int PUNCH_INJURY_DC = 10;

    private final JavaPlugin plugin;
    private final DummyManager dummyManager;
    private final StatsManager statsManager;
    private final ConditionManager conditionManager;
    private final DiceRollAnimator diceRollAnimator;
    private final Xoroshiro128PlusPlus diceRng;
    private final PunchReceiptGui punchReceiptGui;
    private final MovementAreaHighlighter movementAreaHighlighter;
    private final NamespacedKey chatWidthKey;
    private final Map<UUID, CombatSession> sessionsByCombatant = new HashMap<>();
    private final Set<CombatSession> activeSessions = new HashSet<>();
    private final Map<UUID, PendingPrompt> pendingPrompts = new HashMap<>();
    private final Map<UUID, PendingEmoteJoinPrompt> pendingEmotePrompts = new HashMap<>();
    private final Map<UUID, PendingPunchResolution> pendingPunchResolutions = new HashMap<>();
    private @Nullable BukkitTask timerTask;
    private @Nullable Consumer<Player> turnQueueShownListener;

    public CombatManager(
        @NotNull JavaPlugin plugin,
        @NotNull DummyManager dummyManager,
        @NotNull StatsManager statsManager,
        @NotNull ConditionManager conditionManager,
        @NotNull DiceRollAnimator diceRollAnimator,
        @NotNull Xoroshiro128PlusPlus diceRng,
        @NotNull PunchReceiptGui punchReceiptGui
    ) {
        this.plugin = plugin;
        this.dummyManager = dummyManager;
        this.statsManager = statsManager;
        this.conditionManager = conditionManager;
        this.diceRollAnimator = diceRollAnimator;
        this.diceRng = diceRng;
        this.punchReceiptGui = punchReceiptGui;
        this.movementAreaHighlighter = new MovementAreaHighlighter(plugin);
        this.chatWidthKey = new NamespacedKey(plugin, "chat_width");
    }

    public int chatWidth(@NotNull Player player) {
        Integer stored = player.getPersistentDataContainer().get(chatWidthKey, PersistentDataType.INTEGER);
        if (stored == null) {
            return ActionEmoteDialog.DEFAULT_CHAT_WIDTH;
        }
        return ActionEmoteDialog.clampChatWidth(stored);
    }

    public int setChatWidth(@NotNull Player player, int width) {
        int clamped = ActionEmoteDialog.clampChatWidth(width);
        player.getPersistentDataContainer().set(chatWidthKey, PersistentDataType.INTEGER, clamped);
        return clamped;
    }

    public @NotNull StatsManager statsManager() {
        return statsManager;
    }

    public @NotNull ConditionManager conditionManager() {
        return conditionManager;
    }

    public void setTurnQueueShownListener(@Nullable Consumer<Player> listener) {
        this.turnQueueShownListener = listener;
    }

    private void notifyTurnQueueShown(@NotNull Iterable<Combatant> combatants) {
        Consumer<Player> listener = turnQueueShownListener;
        if (listener == null) {
            return;
        }
        for (Combatant combatant : combatants) {
            if (combatant instanceof Combatant.PlayerCombatant pc) {
                Player player = pc.player();
                if (player != null) {
                    listener.accept(player);
                }
            }
        }
    }

    public void start() {
        if (timerTask != null) {
            timerTask.cancel();
        }
        timerTask = Bukkit.getScheduler().runTaskTimer(plugin, this::tickTurnTimers, 20L, 20L);
    }

    public double joinRadiusBlocks() {
        return Math.max(0.0, plugin.getConfig().getDouble("combat.join-radius", DEFAULT_JOIN_RADIUS));
    }

    public double zoneExclusionRadiusBlocks() {
        return Math.max(0.0, plugin.getConfig().getDouble("combat.zone-exclusion-radius", DEFAULT_ZONE_EXCLUSION_RADIUS));
    }

    public double zoneMergeRadiusBlocks() {
        return Math.max(0.0, plugin.getConfig().getDouble("combat.zone-merge-radius", DEFAULT_ZONE_MERGE_RADIUS));
    }

    public double emoteJoinRadiusBlocks() {
        return Math.max(0.0, plugin.getConfig().getDouble("combat.emote-join-radius", DEFAULT_EMOTE_JOIN_RADIUS));
    }

    public int turnMovementLimitBlocks() {
        return Math.max(0, plugin.getConfig().getInt("combat.turn-movement-limit", DEFAULT_TURN_MOVEMENT_LIMIT));
    }

    public boolean isWithinTurnMovementArea(@NotNull CombatSession session, @NotNull Combatant actor) {
        if (!session.isCurrentTurn(actor.id())) {
            return true;
        }
        return session.isWithinCurrentTurnMovementCube(actor.location(), turnMovementLimitBlocks());
    }

    public boolean isWithinTurnMovementArea(
        @NotNull CombatSession session,
        @NotNull Player player,
        @NotNull Location location
    ) {
        if (!session.isCurrentTurn(player.getUniqueId())) {
            return true;
        }
        return session.isWithinCurrentTurnMovementCube(location, turnMovementLimitBlocks());
    }

    public void updateActiveTurnMovementHighlight(
        @NotNull CombatSession session,
        @NotNull Player player,
        @NotNull Location targetLocation
    ) {
        int limit = turnMovementLimitBlocks();
        if (limit <= 0 || session.rules().freeMovement() || !session.isCurrentTurn(player.getUniqueId())) {
            movementAreaHighlighter.clear(player.getUniqueId());
            return;
        }

        if (session.isWithinCurrentTurnMovementCube(targetLocation, limit)) {
            if (movementAreaHighlighter.clear(player.getUniqueId())) {
                player.sendActionBar(Component.text("Back inside your movement area.", NamedTextColor.GREEN));
            }
        } else {
            showMovementAreaHighlight(session, player);
        }
    }

    public void showMovementAreaHighlight(@NotNull CombatSession session, @NotNull Player player) {
        showMovementAreaHighlight(session, player, false);
    }

    private void showMovementAreaHighlight(
        @NotNull CombatSession session,
        @NotNull Player player,
        boolean refreshActionBar
    ) {
        int limit = turnMovementLimitBlocks();
        if (limit <= 0 || session.rules().freeMovement() || !session.isCurrentTurn(player.getUniqueId())) {
            return;
        }
        Location turnStart = session.currentTurnStartLocation();
        if (turnStart == null) {
            return;
        }
        boolean newlyShown = movementAreaHighlighter.show(session, player, turnStart, limit);
        if (newlyShown || refreshActionBar) {
            player.sendActionBar(Component.text(
                "Outside your \u00B1" + limit + " block movement area! Return to the highlighted zone to take actions.",
                NamedTextColor.RED
            ));
        }
    }

    public void clearMovementAreaHighlight(@NotNull UUID playerId) {
        movementAreaHighlighter.clear(playerId);
    }

    public boolean isWithinActiveCombatZoneRadius(@NotNull Combatant candidate) {
        double radius = zoneExclusionRadiusBlocks();
        if (radius <= 0.0 || activeSessions.isEmpty()) {
            return false;
        }
        Location candidateLoc = candidate.location();
        if (candidateLoc == null || candidateLoc.getWorld() == null) {
            return false;
        }
        double radiusSquared = radius * radius;
        for (CombatSession session : activeSessions) {
            for (Combatant participant : session.participants()) {
                if (participant.id().equals(candidate.id())) {
                    continue;
                }
                Location participantLoc = participant.location();
                if (participantLoc == null || !candidateLoc.getWorld().equals(participantLoc.getWorld())) {
                    continue;
                }
                if (candidateLoc.distanceSquared(participantLoc) <= radiusSquared) {
                    return true;
                }
            }
        }
        return false;
    }

    public boolean isBlockedByNearbyCombatZone(@NotNull Combatant initiator, @NotNull Combatant target) {
        return isWithinActiveCombatZoneRadius(initiator) || isWithinActiveCombatZoneRadius(target);
    }

    public @NotNull String zoneExclusionMessage() {
        double radius = zoneExclusionRadiusBlocks();
        String formatted = radius == Math.rint(radius)
            ? String.valueOf((long) radius)
            : String.format(Locale.ROOT, "%.1f", radius);
        return "Cannot start combat within " + formatted + " blocks of an active combat zone.";
    }

    public int turnTimeLimitSeconds() {
        return Math.max(0, plugin.getConfig().getInt(
            "combat.turn-time-limit-seconds",
            CombatRules.DEFAULT_TURN_TIME_LIMIT_SECONDS
        ));
    }

    public void setTurnTimeLimitSeconds(int seconds) {
        int clamped = Math.max(0, seconds);
        plugin.getConfig().set("combat.turn-time-limit-seconds", clamped);
        plugin.saveConfig();
        for (CombatSession session : List.copyOf(activeSessions)) {
            session.applyTurnTimeLimit(clamped);
        }
    }

    public boolean isInCombat(@NotNull UUID combatantId) {
        return sessionsByCombatant.containsKey(combatantId);
    }

    public @Nullable CombatSession sessionOf(@NotNull UUID combatantId) {
        return sessionsByCombatant.get(combatantId);
    }

    public boolean isSessionActive(@NotNull CombatSession session) {
        return activeSessions.contains(session);
    }

    public boolean hasPendingPrompt(@NotNull UUID attackerId) {
        PendingPrompt prompt = pendingPrompts.get(attackerId);
        if (prompt == null) {
            return false;
        }
        if (Instant.now().isAfter(prompt.expiresAt())) {
            pendingPrompts.remove(attackerId);
            return false;
        }
        return true;
    }

    public void promptCombat(@NotNull Player attacker, @NotNull Combatant target) {
        if (attacker.getUniqueId().equals(target.id())) {
            return;
        }

        if (isInCombat(attacker.getUniqueId())) {
            attacker.sendActionBar(Component.text("You are already in combat.", NamedTextColor.RED));
            return;
        }

        if (isInCombat(target.id())) {
            attacker.sendActionBar(Component.text(target.displayName() + " is already in combat.", NamedTextColor.RED));
            return;
        }

        if (isBlockedByNearbyCombatZone(Combatant.ofPlayer(attacker), target)) {
            attacker.sendActionBar(Component.text(zoneExclusionMessage(), NamedTextColor.RED));
            return;
        }

        if (hasPendingPrompt(attacker.getUniqueId())) {
            return;
        }

        UUID promptId = UUID.randomUUID();
        PendingPrompt prompt = new PendingPrompt(
            promptId,
            attacker.getUniqueId(),
            target,
            Instant.now().plus(CombatConfirmDialog.PROMPT_LIFETIME)
        );
        pendingPrompts.put(attacker.getUniqueId(), prompt);

        var dialog = CombatConfirmDialog.create(
            target,
            confirmingPlayer -> handleConfirm(confirmingPlayer, promptId),
            decliningPlayer -> handleDecline(decliningPlayer, promptId)
        );
        attacker.showDialog(dialog);
    }

    /**
     * Checks if {@code player} is within {@link #emoteJoinRadiusBlocks()} of an active combat zone.
     * If so, shows a Yes/No confirmation menu before sending the emote and returns {@code true}.
     */
    public boolean promptJoinCombatViaEmote(
        @NotNull Player player,
        @NotNull String emoteMessage,
        @NotNull Runnable sendEmote
    ) {
        if (isInCombat(player.getUniqueId()) || player.getGameMode() == GameMode.SPECTATOR) {
            return false;
        }
        double radius = emoteJoinRadiusBlocks();
        if (radius <= 0.0 || activeSessions.isEmpty()) {
            return false;
        }

        NearbySessionMatch match = findNearestSessionWithinRadius(player.getLocation(), radius);
        if (match == null) {
            return false;
        }

        UUID promptId = UUID.randomUUID();
        PendingEmoteJoinPrompt prompt = new PendingEmoteJoinPrompt(
            promptId,
            player.getUniqueId(),
            match.session(),
            match.anchorParticipantId(),
            sendEmote
        );
        pendingEmotePrompts.put(player.getUniqueId(), prompt);

        var dialog = CombatConfirmDialog.createJoinViaEmote(
            match.session(),
            player.getName(),
            emoteMessage,
            confirmingPlayer -> handleEmoteJoinConfirm(confirmingPlayer, promptId),
            decliningPlayer -> handleEmoteJoinDecline(decliningPlayer, promptId)
        );
        player.showDialog(dialog);
        return true;
    }

    public @Nullable CombatSession startCombat(@NotNull Combatant initiator, @NotNull Combatant target) {
        UUID initiatorId = initiator.id();
        UUID targetId = target.id();

        if (initiatorId.equals(targetId) || isInCombat(initiatorId) || isInCombat(targetId)) {
            return null;
        }
        if (!initiator.isAvailable() || !target.isAvailable()) {
            return null;
        }
        if (isBlockedByNearbyCombatZone(initiator, target)) {
            return null;
        }

        List<Combatant> participants = new ArrayList<>();
        participants.add(initiator);
        participants.add(target);
        participants.addAll(findNearbyCombatants(initiator, target, joinRadiusBlocks()));

        for (Combatant participant : participants) {
            clearPromptsInvolving(participant.id());
        }

        CombatSession session = new CombatSession(participants, turnTimeLimitSeconds());
        session.combatLog().recordCombatStarted(participants);
        activeSessions.add(session);
        for (Combatant participant : participants) {
            sessionsByCombatant.put(participant.id(), session);
        }
        session.start();
        notifyTurnQueueShown(participants);

        Component startedMessage;
        if (participants.size() == 2) {
            startedMessage = Component.text("Combat started! ", NamedTextColor.GOLD)
                .append(Component.text(initiator.displayName(), NamedTextColor.YELLOW))
                .append(Component.text(" goes first.", NamedTextColor.GRAY));
        } else {
            String names = participants.stream()
                .map(Combatant::displayName)
                .collect(Collectors.joining(", "));
            startedMessage = Component.text("Combat started with " + participants.size() + " combatants (", NamedTextColor.GOLD)
                .append(Component.text(names, NamedTextColor.WHITE))
                .append(Component.text(")! ", NamedTextColor.GOLD))
                .append(Component.text(initiator.displayName(), NamedTextColor.YELLOW))
                .append(Component.text(" goes first.", NamedTextColor.GRAY));
        }

        session.broadcast(startedMessage);
        return session;
    }

    public @NotNull Combatant advanceTurn(@NotNull CombatSession session) {
        return advanceTurnInternal(session, false);
    }

    private @NotNull Combatant advanceTurnInternal(@NotNull CombatSession session, boolean attackedThisTurn) {
        Combatant finished = session.currentTurn();
        movementAreaHighlighter.clear(finished.id());
        if (!attackedThisTurn) {
            int requiredTurns = session.rules().leaveRequiredTurns();
            int previous = session.peacefulTurns(finished.id());
            int updated = session.recordPeacefulTurn(finished.id());
            if (requiredTurns > 0 && previous < requiredTurns && updated >= requiredTurns) {
                finished.sendMessage(Component.text(
                    "You have gone " + CombatRules.formatLeaveRequiredTurns(requiredTurns)
                        + " without attacking or being attacked. You can now use Leave on your next turn.",
                    NamedTextColor.GREEN
                ));
            }
        }
        interruptVotesStartedBy(session, finished.id(), finished.displayName() + " ended their turn");
        session.advanceTurn();

        MergeOutcome mergeOutcome = tryMergeNearbyZones(session, finished);
        CombatSession resultingSession = mergeOutcome.session();
        if (!mergeOutcome.merged()) {
            processPendingEntryTurnSkips(resultingSession);
            announceActiveTurn(resultingSession, resultingSession.currentTurn());
        }
        return resultingSession.currentTurn();
    }

    public void performPunch(
        @NotNull Player viewer,
        @NotNull CombatSession session,
        @NotNull Combatant actor,
        @NotNull Combatant target,
        @NotNull BodyPart bodyPart
    ) {
        if (!isSessionActive(session)
            || session.isActionResolving()
            || !session.isCurrentTurn(actor.id())
            || !session.contains(target.id())) {
            return;
        }
        if (!isWithinTurnMovementArea(session, actor)) {
            return;
        }

        int expectedTurn = session.turnNumber();
        session.setActionResolving(true);

        // Roll all dice upfront using the singular plugin-wide Xoroshiro128++ instance
        int attackD20 = diceRng.nextInt(1, 21);
        boolean hit = attackD20 >= PUNCH_HIT_DC;
        int injuryD10First = hit ? diceRng.nextInt(1, 11) : 0;
        int injuryD10Second = hit ? diceRng.nextInt(1, 11) : 0;
        int injuryTotal = injuryD10First + injuryD10Second;
        boolean injuryTriggered = hit && injuryTotal >= PUNCH_INJURY_DC;

        List<DiceRollAnimator.SequenceStep> steps = buildPunchRollSteps(
            target,
            bodyPart,
            attackD20,
            hit,
            injuryD10First,
            injuryD10Second,
            injuryTotal,
            injuryTriggered
        );

        boolean[] handled = {false};
        Runnable onRollsFinished = () -> presentPunchReceipt(
            handled,
            viewer,
            session,
            expectedTurn,
            actor,
            target,
            bodyPart,
            attackD20,
            hit,
            injuryD10First,
            injuryD10Second,
            injuryTriggered
        );
        Runnable onRollsAborted = () -> abortPendingPunchRolls(handled, session);

        diceRollAnimator.playSequence(viewer, steps, onRollsFinished, onRollsAborted);
    }

    private static @NotNull List<DiceRollAnimator.SequenceStep> buildPunchRollSteps(
        @NotNull Combatant target,
        @NotNull BodyPart bodyPart,
        int attackD20,
        boolean hit,
        int injuryD10First,
        int injuryD10Second,
        int injuryTotal,
        boolean injuryTriggered
    ) {
        List<DiceRollAnimator.SequenceStep> steps = new ArrayList<>(hit ? 3 : 1);

        // Step 1: 1d20 Hit Check (DC 10)
        Component attackRolling = Component.text("Punch -> " + target.displayName() + " (" + bodyPart.displayName() + ")", NamedTextColor.GRAY)
            .append(Component.text("  |  ", NamedTextColor.DARK_GRAY))
            .append(Component.text("Hit DC " + PUNCH_HIT_DC, NamedTextColor.GOLD));

        DiceRollAnimator.CheckOutcome attackOutcome;
        String attackBadge;
        NamedTextColor attackBadgeColor;
        if (attackD20 == 20) {
            attackOutcome = DiceRollAnimator.CheckOutcome.CRITICAL_SUCCESS;
            attackBadge = "CRITICAL HIT!";
            attackBadgeColor = NamedTextColor.GOLD;
        } else if (hit) {
            attackOutcome = DiceRollAnimator.CheckOutcome.SUCCESS;
            attackBadge = "HIT!";
            attackBadgeColor = NamedTextColor.GREEN;
        } else if (attackD20 == 1) {
            attackOutcome = DiceRollAnimator.CheckOutcome.CRITICAL_FAILURE;
            attackBadge = "CRITICAL MISS";
            attackBadgeColor = NamedTextColor.DARK_RED;
        } else {
            attackOutcome = DiceRollAnimator.CheckOutcome.FAILURE;
            attackBadge = "MISS";
            attackBadgeColor = NamedTextColor.RED;
        }

        Component attackResult = Component.text("d20: " + attackD20, NamedTextColor.WHITE, TextDecoration.BOLD)
            .append(Component.text("  |  ", NamedTextColor.DARK_GRAY))
            .append(Component.text(attackBadge, attackBadgeColor, TextDecoration.BOLD));

        steps.add(new DiceRollAnimator.SequenceStep(
            20,
            attackD20,
            PUNCH_HIT_DC,
            attackRolling,
            attackOutcome,
            attackResult,
            hit ? 18 : 22
        ));

        if (!hit) {
            return steps;
        }

        // Step 2: First d10 of 2d10 Injury Check (DC 10)
        Component firstD10Rolling = Component.text("Injury Roll 1/2", NamedTextColor.GRAY)
            .append(Component.text("  |  ", NamedTextColor.DARK_GRAY))
            .append(Component.text("2d10 vs DC " + PUNCH_INJURY_DC, NamedTextColor.GOLD));

        int needed = Math.max(0, PUNCH_INJURY_DC - injuryD10First);
        Component firstD10Result = Component.text("d10 #1: " + injuryD10First, NamedTextColor.WHITE, TextDecoration.BOLD)
            .append(Component.text("  |  ", NamedTextColor.DARK_GRAY))
            .append(needed == 0
                ? Component.text("DC " + PUNCH_INJURY_DC + " Reached!", NamedTextColor.GREEN, TextDecoration.BOLD)
                : Component.text("Need " + needed + "+ on 2nd d10", NamedTextColor.GOLD));

        steps.add(new DiceRollAnimator.SequenceStep(
            10,
            injuryD10First,
            0,
            firstD10Rolling,
            DiceRollAnimator.CheckOutcome.NONE,
            firstD10Result,
            15
        ));

        // Step 3: Second d10 of 2d10 Injury Check (DC 10)
        Component secondD10Rolling = Component.text("Injury Roll 2/2", NamedTextColor.GRAY)
            .append(Component.text("  |  ", NamedTextColor.DARK_GRAY))
            .append(Component.text("d10 #1: " + injuryD10First, NamedTextColor.WHITE))
            .append(needed == 0
                ? Component.text(" (Passed!)", NamedTextColor.GREEN)
                : Component.text(" (Need " + needed + "+)", NamedTextColor.GOLD));

        Component secondD10Result = Component.text(
                injuryD10First + " + " + injuryD10Second + " = " + injuryTotal,
                NamedTextColor.WHITE,
                TextDecoration.BOLD
            )
            .append(Component.text("  |  ", NamedTextColor.DARK_GRAY))
            .append(injuryTriggered
                ? Component.text("BODY INJURY!", NamedTextColor.RED, TextDecoration.BOLD)
                : Component.text("NO INJURY", NamedTextColor.AQUA, TextDecoration.BOLD));

        steps.add(new DiceRollAnimator.SequenceStep(
            10,
            injuryD10Second,
            0,
            secondD10Rolling,
            injuryTriggered ? DiceRollAnimator.CheckOutcome.SUCCESS : DiceRollAnimator.CheckOutcome.FAILURE,
            secondD10Result,
            20
        ));

        return steps;
    }

    private void abortPendingPunchRolls(boolean[] handled, @NotNull CombatSession session) {
        if (handled[0]) {
            return;
        }
        handled[0] = true;
        clearPendingPunchForSession(session, false);
    }

    private void presentPunchReceipt(
        boolean[] handled,
        @NotNull Player viewer,
        @NotNull CombatSession session,
        int expectedTurn,
        @NotNull Combatant actor,
        @NotNull Combatant target,
        @NotNull BodyPart bodyPart,
        int attackD20,
        boolean hit,
        int injuryD10First,
        int injuryD10Second,
        boolean injuryTriggered
    ) {
        if (handled[0]) {
            return;
        }
        handled[0] = true;

        if (!isSessionActive(session)
            || session.turnNumber() != expectedTurn
            || !session.isCurrentTurn(actor.id())
            || !session.contains(target.id())
            || !viewer.isOnline()) {
            session.setActionResolving(false);
            return;
        }

        // Compute read-only preview for the receipt WITHOUT applying any condition or ending the turn yet.
        ConditionManager.BodyInjuryPromotion previewPromotion = injuryTriggered
            ? conditionManager.previewBodyInjuryPromotion(target.id(), bodyPart)
            : null;
        int previewFinalStage = previewPromotion != null
            ? previewPromotion.stageNumber()
            : conditionManager.bodyInjuryStage(target.id(), bodyPart);

        PunchReceiptGui.PunchReceipt receipt = new PunchReceiptGui.PunchReceipt(
            expectedTurn,
            actor.displayName(),
            actor.headComponent(),
            target.displayName(),
            target.headComponent(),
            bodyPart,
            attackD20,
            PUNCH_HIT_DC,
            hit,
            injuryD10First,
            injuryD10Second,
            PUNCH_INJURY_DC,
            injuryTriggered,
            previewPromotion,
            previewFinalStage
        );

        PendingPunchResolution pending = new PendingPunchResolution(
            session,
            expectedTurn,
            viewer.getUniqueId(),
            actor,
            target,
            bodyPart,
            attackD20,
            hit,
            injuryD10First,
            injuryD10Second,
            injuryTriggered,
            receipt
        );
        pendingPunchResolutions.put(session.id(), pending);

        punchReceiptGui.open(viewer, receipt, () -> openPendingPunchEmoteDialog(session.id()));
    }

    public boolean reopenPendingActionEmote(
        @NotNull Player viewer,
        @NotNull CombatSession session,
        @NotNull Combatant actor
    ) {
        PendingPunchResolution pending = pendingPunchResolutions.get(session.id());
        if (pending == null) {
            return false;
        }
        if (!pending.viewerId().equals(viewer.getUniqueId()) || !pending.actor().id().equals(actor.id())) {
            return false;
        }
        if (!isPendingPunchValid(pending)) {
            clearPendingPunchForSession(session, false);
            return false;
        }
        openPendingPunchEmoteDialog(session.id());
        return true;
    }

    private void openPendingPunchEmoteDialog(@NotNull UUID sessionId) {
        PendingPunchResolution pending = pendingPunchResolutions.get(sessionId);
        if (pending == null) {
            return;
        }
        if (!isPendingPunchValid(pending)) {
            clearPendingPunchForSession(pending.session(), false);
            return;
        }
        Player viewer = Bukkit.getPlayer(pending.viewerId());
        if (viewer == null || !viewer.isOnline()) {
            clearPendingPunchForSession(pending.session(), false);
            return;
        }

        ActionEmoteDialog.open(
            viewer,
            pending.actor().displayName(),
            pending.receipt(),
            pending.draft(),
            chatWidth(viewer),
            false,
            null,
            pending::setDraft,
            updatedWidth -> setChatWidth(viewer, updatedWidth),
            (clicker, savedDraft) -> {
                pending.setDraft(savedDraft);
                if (!isPendingPunchValid(pending)) {
                    clearPendingPunchForSession(pending.session(), false);
                    return;
                }
                punchReceiptGui.open(clicker, pending.receipt(), () -> openPendingPunchEmoteDialog(sessionId));
            },
            (clicker, emoteMessage) -> commitPendingPunch(sessionId, clicker, emoteMessage)
        );
    }

    private void commitPendingPunch(
        @NotNull UUID sessionId,
        @NotNull Player sender,
        @NotNull String emoteMessage
    ) {
        PendingPunchResolution pending = pendingPunchResolutions.remove(sessionId);
        if (pending == null) {
            return;
        }

        CombatSession session = pending.session();
        session.setActionResolving(false);

        if (!isSessionActive(session)
            || session.turnNumber() != pending.expectedTurn()
            || !session.isCurrentTurn(pending.actor().id())
            || !session.contains(pending.target().id())) {
            return;
        }

        Combatant actor = pending.actor();
        Combatant target = pending.target();
        BodyPart bodyPart = pending.bodyPart();

        // 1. Broadcast the action emote as /emote <message> (15-block radius)
        Location emoteOrigin = actor.location() != null ? actor.location() : sender.getLocation();
        EmoteCommand.broadcastEmote(actor.displayName(), emoteOrigin, emoteMessage);

        // 2. Apply the injury condition now that the emote has been sent
        ConditionManager.BodyInjuryPromotion promotion = pending.injuryTriggered()
            ? conditionManager.promoteOnBodyInjuryTrack(target.id(), bodyPart)
            : null;

        session.combatLog().recordPunch(
            actor,
            session.borderGradient(actor.id()),
            target,
            session.borderGradient(target.id()),
            bodyPart,
            pending.attackD20(),
            pending.hit(),
            pending.injuryD10First(),
            pending.injuryD10Second(),
            promotion,
            emoteMessage
        );

        boolean actorWasReset = session.resetPeacefulTurns(actor.id());
        int requiredTurns = session.rules().leaveRequiredTurns();

        session.broadcast(buildPunchChatSummary(
            actor,
            target,
            bodyPart,
            pending.attackD20(),
            pending.hit(),
            pending.injuryD10First(),
            pending.injuryD10Second(),
            promotion
        ));

        if (actorWasReset && requiredTurns > 0) {
            actor.sendMessage(Component.text(
                "You attacked " + target.displayName() + "; your Leave progress has been reset (0/"
                    + requiredTurns + ").",
                NamedTextColor.YELLOW
            ));
        }

        if (session.resetPeacefulTurns(target.id()) && requiredTurns > 0) {
            target.sendMessage(Component.text(
                "You were attacked by " + actor.displayName() + "! Your Leave progress has been reset (0/"
                    + requiredTurns + ").",
                NamedTextColor.RED
            ));
        }

        // 3. End and advance the turn
        advanceTurnInternal(session, true);
    }

    private boolean isPendingPunchValid(@NotNull PendingPunchResolution pending) {
        CombatSession session = pending.session();
        return isSessionActive(session)
            && session.turnNumber() == pending.expectedTurn()
            && session.isCurrentTurn(pending.actor().id())
            && session.contains(pending.target().id());
    }

    private void clearPendingPunchForSession(@NotNull CombatSession session, boolean closeViewerUi) {
        PendingPunchResolution removed = pendingPunchResolutions.remove(session.id());
        session.setActionResolving(false);
        if (removed != null && closeViewerUi) {
            Player viewer = Bukkit.getPlayer(removed.viewerId());
            if (viewer != null && viewer.isOnline()) {
                punchReceiptGui.closeIfOpen(viewer);
                viewer.closeDialog();
            }
        }
    }

    private void clearPendingPunchesForViewer(@NotNull UUID viewerId) {
        pendingPunchResolutions.entrySet().removeIf(entry -> {
            PendingPunchResolution pending = entry.getValue();
            if (pending.viewerId().equals(viewerId)) {
                pending.session().setActionResolving(false);
                return true;
            }
            return false;
        });
    }

    private static @NotNull Component buildPunchChatSummary(
        @NotNull Combatant actor,
        @NotNull Combatant target,
        @NotNull BodyPart bodyPart,
        int attackD20,
        boolean hit,
        int injuryD10First,
        int injuryD10Second,
        @Nullable ConditionManager.BodyInjuryPromotion promotion
    ) {
        Component prefix = Component.text("[Punch] ", NamedTextColor.GOLD, TextDecoration.BOLD)
            .append(Component.text(actor.displayName(), NamedTextColor.YELLOW));

        if (!hit) {
            return prefix
                .append(Component.text(" swung at ", NamedTextColor.GRAY))
                .append(Component.text(target.displayName(), NamedTextColor.WHITE))
                .append(Component.text("'s " + bodyPart.inlineName() + " (d20: " + attackD20 + ") — ", NamedTextColor.GRAY))
                .append(Component.text("MISS", NamedTextColor.RED, TextDecoration.BOLD));
        }

        int total = injuryD10First + injuryD10Second;
        Component hitPart = prefix
            .append(Component.text(" punched ", NamedTextColor.GRAY))
            .append(Component.text(target.displayName(), NamedTextColor.WHITE))
            .append(Component.text(
                "'s " + bodyPart.inlineName()
                    + " (d20: " + attackD20
                    + ", 2d10: " + injuryD10First + "+" + injuryD10Second + "=" + total + ") — ",
                NamedTextColor.GRAY
            ));

        if (promotion == null) {
            return hitPart.append(Component.text("Hit, no injury", NamedTextColor.AQUA));
        }

        return switch (promotion.status()) {
            case ADDED -> hitPart
                .append(Component.text("Inflicted ", NamedTextColor.GRAY))
                .append(promotion.current().displayComponent());
            case PROMOTED -> hitPart
                .append(Component.text("Promoted ", NamedTextColor.GRAY))
                .append(promotion.previous() != null ? promotion.previous().displayComponent() : Component.empty())
                .append(Component.text(" -> ", NamedTextColor.DARK_GRAY))
                .append(promotion.current().displayComponent());
            case ALREADY_MAX -> hitPart
                .append(Component.text("Already at max injury: ", NamedTextColor.GRAY))
                .append(promotion.current().displayComponent());
        };
    }

    public boolean performLeaveAction(@NotNull CombatSession session, @NotNull Combatant actor) {
        if (!isSessionActive(session)
            || session.isActionResolving()
            || !session.contains(actor.id())
            || !session.isCurrentTurn(actor.id())) {
            return false;
        }
        if (!isWithinTurnMovementArea(session, actor) || !session.canLeave(actor.id())) {
            return false;
        }

        removeParticipantOrEnd(
            session,
            actor.id(),
            actor.displayName() + " left the combat.",
            actor.displayName() + " left the combat. Combat ended."
        );
        return true;
    }

    public void skipCurrentTurn(@NotNull CombatSession session, boolean timedOut) {
        if (!isSessionActive(session) || session.isActionResolving()) {
            return;
        }
        Combatant actor = session.currentTurn();
        if (!timedOut && !isWithinTurnMovementArea(session, actor)) {
            return;
        }
        if (timedOut && actor instanceof Combatant.PlayerCombatant playerCombatant) {
            Player player = playerCombatant.player();
            if (player != null) {
                player.closeDialog();
            }
        }

        session.combatLog().recordSkip(actor, session.borderGradient(actor.id()), timedOut);

        String suffix = timedOut
            ? " ran out of time and skipped their turn."
            : " skipped their turn.";
        session.broadcast(
            Component.text(actor.displayName(), NamedTextColor.YELLOW)
                .append(Component.text(suffix, NamedTextColor.GRAY))
        );
        advanceTurnInternal(session, false);
    }

    public @NotNull VoteStartResult startVote(
        @NotNull CombatSession session,
        @NotNull Combatant proposer,
        @NotNull CombatVote.Proposal proposal
    ) {
        if (!isSessionActive(session) || !session.contains(proposer.id())) {
            return new VoteStartResult(VoteStartStatus.NOT_IN_COMBAT, null);
        }
        if (!session.isCurrentTurn(proposer.id()) || session.isActionResolving()) {
            return new VoteStartResult(VoteStartStatus.NOT_YOUR_TURN, null);
        }
        if (!isWithinTurnMovementArea(session, proposer)) {
            return new VoteStartResult(VoteStartStatus.OUTSIDE_MOVEMENT_AREA, null);
        }

        CombatVote existing = session.activeVote();
        if (existing != null) {
            return new VoteStartResult(VoteStartStatus.VOTE_IN_PROGRESS, existing);
        }

        CombatVote vote = new CombatVote(proposal, proposer);
        session.addVote(vote);
        session.combatLog().recordVoteStarted(proposer, session.borderGradient(proposer.id()), proposal.shortTitle(), proposal.description());

        int required = CombatVote.requiredYes(session.participantCount());
        session.broadcast(
            Component.text("[Vote] ", NamedTextColor.AQUA)
                .append(Component.text(proposer.displayName(), NamedTextColor.YELLOW))
                .append(Component.text(" proposed: ", NamedTextColor.GRAY))
                .append(Component.text(proposal.description(), NamedTextColor.WHITE))
                .append(Component.text(" (0/" + required + " Yes required). Open /actions -> Votings to vote.", NamedTextColor.GRAY))
        );

        return new VoteStartResult(VoteStartStatus.STARTED, vote);
    }

    public @NotNull CombatVote.Outcome castVote(
        @NotNull CombatSession session,
        @NotNull Combatant voter,
        @NotNull UUID voteId,
        boolean approve
    ) {
        if (!isSessionActive(session) || !session.contains(voter.id())) {
            return CombatVote.Outcome.REJECTED;
        }
        CombatVote vote = session.findVote(voteId);
        if (vote == null) {
            return CombatVote.Outcome.REJECTED;
        }
        if (!vote.castVote(voter.id(), approve)) {
            return CombatVote.Outcome.OPEN;
        }
        session.combatLog().recordVoteCast(voter, session.borderGradient(voter.id()), approve, vote.proposal().shortTitle());

        int required = CombatVote.requiredYes(session.participantCount());
        session.broadcast(
            Component.text("[Vote] ", NamedTextColor.AQUA)
                .append(Component.text(voter.displayName(), NamedTextColor.YELLOW))
                .append(Component.text(" voted ", NamedTextColor.GRAY))
                .append(Component.text(approve ? "Yes" : "No", approve ? NamedTextColor.GREEN : NamedTextColor.RED))
                .append(Component.text(" on ", NamedTextColor.GRAY))
                .append(Component.text(vote.proposal().shortTitle(), NamedTextColor.WHITE))
                .append(Component.text(" (Yes: " + vote.yesCount() + "/" + required + ", No: " + vote.noCount() + ")", NamedTextColor.GRAY))
        );

        return evaluateAndResolveVote(session, vote);
    }

    public void leaveCombat(@NotNull Player player) {
        CombatSession session = sessionsByCombatant.get(player.getUniqueId());
        if (session == null) {
            return;
        }
        removeParticipantOrEnd(
            session,
            player.getUniqueId(),
            player.getName() + " left the combat.",
            player.getName() + " ended the combat."
        );
    }

    public void endCombat(@NotNull CombatSession session, @Nullable Component reason) {
        if (!activeSessions.remove(session)) {
            return;
        }
        clearPendingPunchForSession(session, true);
        movementAreaHighlighter.clearForSession(session);
        session.end();
        for (UUID participantId : session.participantIds()) {
            sessionsByCombatant.remove(participantId, session);
            diceRollAnimator.cancel(participantId);
        }
        if (reason != null) {
            session.broadcast(reason);
        }
    }

    public void handleQuit(@NotNull Player player) {
        UUID playerId = player.getUniqueId();
        movementAreaHighlighter.clear(playerId);
        clearPromptsInvolving(playerId);
        clearPendingPunchesForViewer(playerId);

        CombatSession session = sessionsByCombatant.get(playerId);
        if (session != null) {
            removeParticipantOrEnd(
                session,
                playerId,
                player.getName() + " disconnected and was removed from combat.",
                "Combat ended because " + player.getName() + " disconnected."
            );
        }
    }

    public void handleEntityRemoved(@NotNull UUID entityId, @NotNull String displayName) {
        clearPromptsInvolving(entityId);

        CombatSession session = sessionsByCombatant.get(entityId);
        if (session != null) {
            removeParticipantOrEnd(
                session,
                entityId,
                displayName + " was removed from combat.",
                "Combat ended because " + displayName + " was removed."
            );
        }
    }

    public void shutdown() {
        if (timerTask != null) {
            timerTask.cancel();
            timerTask = null;
        }

        for (PendingPrompt prompt : pendingPrompts.values()) {
            Player attacker = Bukkit.getPlayer(prompt.attackerId());
            if (attacker != null) {
                attacker.closeDialog();
            }
        }
        pendingPrompts.clear();

        for (PendingEmoteJoinPrompt prompt : pendingEmotePrompts.values()) {
            Player player = Bukkit.getPlayer(prompt.playerId());
            if (player != null) {
                player.closeDialog();
            }
        }
        pendingEmotePrompts.clear();

        for (PendingPunchResolution pending : pendingPunchResolutions.values()) {
            Player viewer = Bukkit.getPlayer(pending.viewerId());
            if (viewer != null) {
                viewer.closeDialog();
            }
            pending.session().setActionResolving(false);
        }
        pendingPunchResolutions.clear();

        movementAreaHighlighter.clearAll();

        for (CombatSession session : List.copyOf(activeSessions)) {
            session.end();
        }
        activeSessions.clear();
        sessionsByCombatant.clear();
    }

    private void interruptActiveVote(@NotNull CombatSession session, @NotNull String reason) {
        CombatVote vote = session.activeVote();
        if (vote == null) {
            return;
        }
        session.removeVote(vote.id());
        session.combatLog().recordVoteOutcome(
            "Vote interrupted (" + vote.proposal().shortTitle() + ")",
            ReceiptGuiContributor.PALETTE_CRIT_GOLD,
            "Voting interrupted because " + reason + ": " + vote.proposal().description()
        );
        session.broadcast(
            Component.text("[Vote] ", NamedTextColor.YELLOW)
                .append(Component.text("Voting interrupted because " + reason + ": ", NamedTextColor.YELLOW))
                .append(Component.text(vote.proposal().description(), NamedTextColor.GRAY))
                .append(Component.text(".", NamedTextColor.YELLOW))
        );
    }

    private @NotNull MergeOutcome tryMergeNearbyZones(@NotNull CombatSession session, @NotNull Combatant actor) {
        CombatSession current = session;
        boolean mergedAny = false;

        while (isSessionActive(current)) {
            CombatSession nearby = findEarliestNearbySessionForMerge(current, actor);
            if (nearby == null) {
                break;
            }
            current = mergeSessions(current, nearby);
            mergedAny = true;
        }

        if (mergedAny) {
            processPendingEntryTurnSkips(current);
            String orderNames = current.turnQueue().stream()
                .map(Combatant::displayName)
                .collect(Collectors.joining(" -> "));
            Combatant active = current.currentTurn();
            current.broadcast(
                Component.text("Combat zones merged! ", NamedTextColor.GOLD)
                    .append(Component.text("Turn order: ", NamedTextColor.GRAY))
                    .append(Component.text(orderNames, NamedTextColor.WHITE))
                    .append(Component.text(". Active turn: ", NamedTextColor.GRAY))
                    .append(active.headComponent())
                    .append(Component.text(" " + active.displayName(), NamedTextColor.YELLOW))
                    .append(Component.text(".", NamedTextColor.GRAY))
            );
        }

        return new MergeOutcome(current, mergedAny);
    }

    private void processPendingEntryTurnSkips(@NotNull CombatSession session) {
        int maxSkips = session.turnQueue().size();
        for (int i = 0; i < maxSkips && isSessionActive(session); i++) {
            Combatant active = session.currentTurn();
            if (!session.consumePendingTurnSkip(active.id())) {
                break;
            }
            movementAreaHighlighter.clear(active.id());
            session.recordPeacefulTurn(active.id());
            session.combatLog().recordEntryTurnSkipped(active, session.borderGradient(active.id()));
            session.broadcast(
                Component.text(active.displayName(), NamedTextColor.YELLOW)
                    .append(Component.text("'s first turn after joining combat was skipped.", NamedTextColor.GRAY))
            );
            session.advanceTurn();
        }
    }

    private @Nullable CombatSession findEarliestNearbySessionForMerge(
        @NotNull CombatSession currentSession,
        @NotNull Combatant actor
    ) {
        double radius = zoneMergeRadiusBlocks();
        if (radius <= 0.0 || activeSessions.size() < 2) {
            return null;
        }
        Location actorLoc = actor.location();
        if (actorLoc == null || actorLoc.getWorld() == null) {
            return null;
        }
        double radiusSquared = radius * radius;
        CombatSession earliestMatch = null;

        for (CombatSession candidate : activeSessions) {
            if (candidate == currentSession) {
                continue;
            }
            if (isSessionWithinDistance(candidate, actorLoc, radiusSquared)) {
                if (earliestMatch == null || candidate.createdSequence() < earliestMatch.createdSequence()) {
                    earliestMatch = candidate;
                }
            }
        }
        return earliestMatch;
    }

    private static boolean isSessionWithinDistance(
        @NotNull CombatSession session,
        @NotNull Location origin,
        double radiusSquared
    ) {
        for (Combatant participant : session.participants()) {
            Location participantLoc = participant.location();
            if (participantLoc == null || !origin.getWorld().equals(participantLoc.getWorld())) {
                continue;
            }
            if (origin.distanceSquared(participantLoc) <= radiusSquared) {
                return true;
            }
        }
        return false;
    }

    private @NotNull CombatSession mergeSessions(@NotNull CombatSession first, @NotNull CombatSession second) {
        CombatSession earlier = first.createdSequence() <= second.createdSequence() ? first : second;
        CombatSession later = earlier == first ? second : first;

        interruptActiveVote(earlier, "combat zones merged");
        interruptActiveVote(later, "combat zones merged");

        List<Combatant> incomingParticipants = List.copyOf(later.turnQueue());
        for (Combatant incoming : incomingParticipants) {
            if (incoming instanceof Combatant.PlayerCombatant playerCombatant) {
                Player player = playerCombatant.player();
                if (player != null) {
                    player.closeDialog();
                }
            }
        }

        activeSessions.remove(later);
        movementAreaHighlighter.clearForSession(later);
        earlier.mergeFrom(later);
        later.end();
        for (Combatant incoming : incomingParticipants) {
            sessionsByCombatant.put(incoming.id(), earlier);
        }
        earlier.showBossBarTo(incomingParticipants);
        notifyTurnQueueShown(incomingParticipants);
        earlier.refreshBossBar();
        return earlier;
    }

    private void interruptVotesStartedBy(
        @NotNull CombatSession session,
        @NotNull UUID proposerId,
        @NotNull String reason
    ) {
        for (CombatVote vote : List.copyOf(session.activeVotes())) {
            if (!vote.isProposer(proposerId)) {
                continue;
            }
            session.removeVote(vote.id());
            session.combatLog().recordVoteOutcome(
                "Vote interrupted (" + vote.proposal().shortTitle() + ")",
                ReceiptGuiContributor.PALETTE_CRIT_GOLD,
                "Voting interrupted because " + reason + ": " + vote.proposal().description()
            );
            session.broadcast(
                Component.text("[Vote] ", NamedTextColor.YELLOW)
                    .append(Component.text("Voting interrupted because " + reason + ": ", NamedTextColor.YELLOW))
                    .append(Component.text(vote.proposal().description(), NamedTextColor.GRAY))
                    .append(Component.text(".", NamedTextColor.YELLOW))
            );
        }
    }

    private @NotNull CombatVote.Outcome evaluateAndResolveVote(
        @NotNull CombatSession session,
        @NotNull CombatVote vote
    ) {
        int totalParticipants = session.participantCount();
        int required = CombatVote.requiredYes(totalParticipants);
        CombatVote.Outcome outcome = vote.evaluate(totalParticipants);

        if (outcome == CombatVote.Outcome.PASSED) {
            session.removeVote(vote.id());
            int yes = vote.yesCount();
            switch (vote.proposal()) {
                case CombatVote.Proposal.Surrender ignored -> {
                    session.broadcast(
                        Component.text("[Vote] ", NamedTextColor.GREEN)
                            .append(Component.text("Surrender vote passed (" + yes + "/" + required + ")! Combat ended.", NamedTextColor.GREEN))
                    );
                    endCombat(session, null);
                }
                case CombatVote.Proposal.ChangeTimer changeTimer -> {
                    int newLimit = changeTimer.newTurnTimeLimitSeconds();
                    session.applyTurnTimeLimit(newLimit);
                    session.combatLog().recordVoteOutcome(
                        "Vote passed: Timer " + CombatRules.formatLimit(newLimit),
                        ReceiptGuiContributor.PALETTE_HIT_GREEN,
                        "Rule change passed (" + yes + "/" + required + "): Turn Timer is now " + CombatRules.formatLimit(newLimit)
                    );
                    session.broadcast(
                        Component.text("[Vote] ", NamedTextColor.GREEN)
                            .append(Component.text("Rule change passed (" + yes + "/" + required + "): Turn Timer is now ", NamedTextColor.GREEN))
                            .append(Component.text(CombatRules.formatLimit(newLimit), NamedTextColor.GOLD))
                            .append(Component.text(".", NamedTextColor.GREEN))
                    );
                }
                case CombatVote.Proposal.ChangeFreeMovement changeFreeMovement -> {
                    boolean free = changeFreeMovement.allowFreeMovement();
                    session.rules().setFreeMovement(free);
                    if (free) {
                        movementAreaHighlighter.clearForSession(session);
                    } else {
                        session.captureCurrentTurnStartLocation();
                    }
                    session.combatLog().recordVoteOutcome(
                        "Vote passed: Free Move " + CombatRules.formatFreeMovement(free),
                        ReceiptGuiContributor.PALETTE_HIT_GREEN,
                        "Rule change passed (" + yes + "/" + required + "): Free Movement is now " + CombatRules.formatFreeMovement(free)
                    );
                    session.broadcast(
                        Component.text("[Vote] ", NamedTextColor.GREEN)
                            .append(Component.text("Rule change passed (" + yes + "/" + required + "): Free Movement is now ", NamedTextColor.GREEN))
                            .append(Component.text(CombatRules.formatFreeMovement(free), NamedTextColor.GOLD))
                            .append(Component.text(".", NamedTextColor.GREEN))
                    );
                }
                case CombatVote.Proposal.ChangeLeaveTurns changeLeaveTurns -> {
                    int newLimit = changeLeaveTurns.newLeaveRequiredTurns();
                    session.rules().setLeaveRequiredTurns(newLimit);
                    session.combatLog().recordVoteOutcome(
                        "Vote passed: Leave " + CombatRules.formatLeaveRequiredTurns(newLimit),
                        ReceiptGuiContributor.PALETTE_HIT_GREEN,
                        "Rule change passed (" + yes + "/" + required + "): Leave Turns is now " + CombatRules.formatLeaveRequiredTurns(newLimit)
                    );
                    session.broadcast(
                        Component.text("[Vote] ", NamedTextColor.GREEN)
                            .append(Component.text("Rule change passed (" + yes + "/" + required + "): Leave Turns is now ", NamedTextColor.GREEN))
                            .append(Component.text(CombatRules.formatLeaveRequiredTurns(newLimit), NamedTextColor.GOLD))
                            .append(Component.text(".", NamedTextColor.GREEN))
                    );
                }
            }
        } else if (outcome == CombatVote.Outcome.REJECTED) {
            session.removeVote(vote.id());
            session.combatLog().recordVoteOutcome(
                "Vote rejected (" + vote.proposal().shortTitle() + ")",
                ReceiptGuiContributor.PALETTE_MISS_RED,
                "Vote rejected (Yes: " + vote.yesCount() + "/" + required + ", No: " + vote.noCount() + "): "
                    + vote.proposal().description()
            );
            session.broadcast(
                Component.text("[Vote] ", NamedTextColor.RED)
                    .append(Component.text("Vote rejected (Yes: " + vote.yesCount() + "/" + required + ", No: " + vote.noCount() + "): ", NamedTextColor.RED))
                    .append(Component.text(vote.proposal().description(), NamedTextColor.GRAY))
                    .append(Component.text(".", NamedTextColor.RED))
            );
        }

        return outcome;
    }

    private void tickTurnTimers() {
        for (CombatSession session : List.copyOf(activeSessions)) {
            if (!isSessionActive(session)) {
                continue;
            }
            if (session.tickTimer()) {
                skipCurrentTurn(session, true);
                continue;
            }
            syncActiveTurnMovementHighlight(session);
        }
    }

    private void syncActiveTurnMovementHighlight(@NotNull CombatSession session) {
        int limit = turnMovementLimitBlocks();
        Combatant active = session.currentTurn();
        if (!(active instanceof Combatant.PlayerCombatant playerCombatant)) {
            return;
        }
        Player player = playerCombatant.player();
        if (player == null || !player.isOnline()) {
            return;
        }
        if (limit <= 0 || session.rules().freeMovement()) {
            movementAreaHighlighter.clear(player.getUniqueId());
            return;
        }
        if (session.isWithinCurrentTurnMovementCube(player.getLocation(), limit)) {
            if (movementAreaHighlighter.clear(player.getUniqueId())) {
                player.sendActionBar(Component.text("Back inside your movement area.", NamedTextColor.GREEN));
            }
        } else {
            showMovementAreaHighlight(session, player, true);
        }
    }

    private void announceActiveTurn(@NotNull CombatSession session, @NotNull Combatant active) {
        session.broadcast(
            Component.text("It is now ", NamedTextColor.GRAY)
                .append(active.headComponent())
                .append(Component.text(" " + active.displayName(), NamedTextColor.GOLD))
                .append(Component.text("'s turn.", NamedTextColor.GRAY))
        );
    }

    private void removeParticipantOrEnd(
        @NotNull CombatSession session,
        @NotNull UUID combatantId,
        @NotNull String leftMessage,
        @NotNull String endedMessage
    ) {
        Combatant leaving = session.combatant(combatantId);
        if (leaving == null) {
            return;
        }

        int remainingCount = session.participantCount() - 1;
        long remainingPlayers = session.activePlayerCount() - (leaving.isPlayer() ? 1 : 0);

        if (remainingCount < 2 || remainingPlayers <= 0) {
            endCombat(session, Component.text(endedMessage, NamedTextColor.YELLOW));
            return;
        }

        sessionsByCombatant.remove(combatantId, session);
        movementAreaHighlighter.clear(combatantId);
        PendingPunchResolution pendingPunch = pendingPunchResolutions.get(session.id());
        if (pendingPunch != null
            && (pendingPunch.actor().id().equals(combatantId)
                || pendingPunch.target().id().equals(combatantId)
                || pendingPunch.viewerId().equals(combatantId))) {
            clearPendingPunchForSession(session, true);
        }
        interruptVotesStartedBy(session, combatantId, leaving.displayName() + " left the combat");
        BorderColorPalette.BorderGradient leavingBorder = session.borderGradient(combatantId);
        boolean wasActiveTurn = session.removeParticipant(combatantId);
        session.combatLog().recordLeave(leaving, leavingBorder, leftMessage);
        leaving.sendMessage(Component.text("You left the combat.", NamedTextColor.YELLOW));
        session.broadcast(Component.text(leftMessage, NamedTextColor.YELLOW));

        if (wasActiveTurn) {
            processPendingEntryTurnSkips(session);
            announceActiveTurn(session, session.currentTurn());
        }

        // Re-evaluate open votes against the updated participant count
        for (CombatVote openVote : List.copyOf(session.activeVotes())) {
            if (!isSessionActive(session)) {
                break;
            }
            evaluateAndResolveVote(session, openVote);
        }
    }

    private @NotNull List<Combatant> findNearbyCombatants(
        @NotNull Combatant initiator,
        @NotNull Combatant target,
        double radius
    ) {
        if (radius <= 0.0) {
            return List.of();
        }

        List<NearbyCandidate> nearby = new ArrayList<>();

        for (Player player : Bukkit.getOnlinePlayers()) {
            UUID playerId = player.getUniqueId();
            if (playerId.equals(initiator.id()) || playerId.equals(target.id())) {
                continue;
            }
            if (player.getGameMode() == GameMode.SPECTATOR || isInCombat(playerId)) {
                continue;
            }

            Combatant candidate = Combatant.ofPlayer(player);
            if (isWithinActiveCombatZoneRadius(candidate)) {
                continue;
            }
            Double minDistance = minDistanceToPair(candidate, initiator, target);
            if (minDistance != null && minDistance <= radius) {
                nearby.add(new NearbyCandidate(candidate, minDistance));
            }
        }

        for (DummyNpc dummy : dummyManager.all()) {
            UUID dummyId = dummy.entityId();
            if (!dummy.isAlive() || dummyId.equals(initiator.id()) || dummyId.equals(target.id())) {
                continue;
            }
            if (isInCombat(dummyId)) {
                continue;
            }

            Combatant candidate = Combatant.ofDummy(dummy);
            if (isWithinActiveCombatZoneRadius(candidate)) {
                continue;
            }
            Double minDistance = minDistanceToPair(candidate, initiator, target);
            if (minDistance != null && minDistance <= radius) {
                nearby.add(new NearbyCandidate(candidate, minDistance));
            }
        }

        nearby.sort(Comparator.comparingDouble(NearbyCandidate::distance));
        return nearby.stream().map(NearbyCandidate::combatant).toList();
    }

    private static @Nullable Double minDistanceToPair(
        @NotNull Combatant candidate,
        @NotNull Combatant first,
        @NotNull Combatant second
    ) {
        Double distFirst = candidate.distanceTo(first);
        Double distSecond = candidate.distanceTo(second);
        if (distFirst == null) {
            return distSecond;
        }
        if (distSecond == null) {
            return distFirst;
        }
        return Math.min(distFirst, distSecond);
    }

    private void handleConfirm(@NotNull Player attacker, @NotNull UUID promptId) {
        PendingPrompt prompt = pendingPrompts.get(attacker.getUniqueId());
        if (prompt == null || !prompt.promptId().equals(promptId)) {
            return;
        }
        pendingPrompts.remove(attacker.getUniqueId());

        Combatant target = prompt.target();
        if (!target.isAvailable()) {
            attacker.sendMessage(Component.text(target.displayName() + " is no longer available.", NamedTextColor.RED));
            return;
        }
        if (isInCombat(attacker.getUniqueId())) {
            attacker.sendMessage(Component.text("You are already in combat.", NamedTextColor.RED));
            return;
        }
        if (isInCombat(target.id())) {
            attacker.sendMessage(Component.text(target.displayName() + " is already in combat.", NamedTextColor.RED));
            return;
        }
        Combatant initiator = Combatant.ofPlayer(attacker);
        if (isBlockedByNearbyCombatZone(initiator, target)) {
            attacker.sendMessage(Component.text(zoneExclusionMessage(), NamedTextColor.RED));
            return;
        }

        startCombat(initiator, target);
    }

    private void handleDecline(@NotNull Player attacker, @NotNull UUID promptId) {
        PendingPrompt prompt = pendingPrompts.get(attacker.getUniqueId());
        if (prompt != null && prompt.promptId().equals(promptId)) {
            pendingPrompts.remove(attacker.getUniqueId());
        }
    }

    private void handleEmoteJoinConfirm(@NotNull Player player, @NotNull UUID promptId) {
        PendingEmoteJoinPrompt prompt = pendingEmotePrompts.get(player.getUniqueId());
        if (prompt == null || !prompt.promptId().equals(promptId)) {
            return;
        }
        pendingEmotePrompts.remove(player.getUniqueId());

        prompt.sendEmote().run();

        if (isInCombat(player.getUniqueId())) {
            player.sendMessage(Component.text("You are already in combat.", NamedTextColor.RED));
            return;
        }

        CombatSession targetSession = isSessionActive(prompt.session())
            ? prompt.session()
            : sessionsByCombatant.get(prompt.anchorParticipantId());
        if (targetSession == null || !isSessionActive(targetSession)) {
            player.sendMessage(Component.text("That combat zone has already ended.", NamedTextColor.YELLOW));
            return;
        }

        double radius = emoteJoinRadiusBlocks();
        if (radius > 0.0 && !isSessionWithinDistance(targetSession, player.getLocation(), radius * radius)) {
            String formatted = radius == Math.rint(radius)
                ? String.valueOf((long) radius)
                : String.format(Locale.ROOT, "%.1f", radius);
            player.sendMessage(Component.text(
                "You are no longer within " + formatted + " blocks of the combat zone.",
                NamedTextColor.RED
            ));
            return;
        }

        clearPromptsInvolving(player.getUniqueId());
        Combatant joiner = Combatant.ofPlayer(player);
        targetSession.addLateParticipant(joiner);
        targetSession.combatLog().recordJoin(joiner, targetSession.borderGradient(joiner.id()));
        notifyTurnQueueShown(List.of(joiner));
        sessionsByCombatant.put(player.getUniqueId(), targetSession);

        targetSession.broadcast(
            Component.text(joiner.displayName(), NamedTextColor.YELLOW)
                .append(Component.text(" joined the combat! ", NamedTextColor.GOLD))
                .append(Component.text("(Placed last in queue; their next turn will be skipped.)", NamedTextColor.GRAY))
        );
    }

    private void handleEmoteJoinDecline(@NotNull Player player, @NotNull UUID promptId) {
        PendingEmoteJoinPrompt prompt = pendingEmotePrompts.get(player.getUniqueId());
        if (prompt == null || !prompt.promptId().equals(promptId)) {
            return;
        }
        pendingEmotePrompts.remove(player.getUniqueId());
        prompt.sendEmote().run();
    }

    private @Nullable NearbySessionMatch findNearestSessionWithinRadius(@NotNull Location origin, double radius) {
        if (origin.getWorld() == null) {
            return null;
        }
        double radiusSquared = radius * radius;
        NearbySessionMatch best = null;

        for (CombatSession session : activeSessions) {
            double bestSessionDistSq = Double.MAX_VALUE;
            UUID bestAnchor = null;
            for (Combatant participant : session.participants()) {
                Location participantLoc = participant.location();
                if (participantLoc == null || !origin.getWorld().equals(participantLoc.getWorld())) {
                    continue;
                }
                double distSq = origin.distanceSquared(participantLoc);
                if (distSq <= radiusSquared && distSq < bestSessionDistSq) {
                    bestSessionDistSq = distSq;
                    bestAnchor = participant.id();
                }
            }
            if (bestAnchor != null) {
                if (best == null
                    || bestSessionDistSq < best.distanceSquared()
                    || (bestSessionDistSq == best.distanceSquared()
                        && session.createdSequence() < best.session().createdSequence())) {
                    best = new NearbySessionMatch(session, bestAnchor, bestSessionDistSq);
                }
            }
        }
        return best;
    }

    private void clearPromptsInvolving(@NotNull UUID combatantId) {
        pendingPrompts.entrySet().removeIf(entry -> {
            PendingPrompt prompt = entry.getValue();
            boolean matches = prompt.attackerId().equals(combatantId) || prompt.target().id().equals(combatantId);
            if (matches) {
                Player attacker = Bukkit.getPlayer(prompt.attackerId());
                if (attacker != null) {
                    attacker.closeDialog();
                }
            }
            return matches;
        });

        PendingEmoteJoinPrompt emotePrompt = pendingEmotePrompts.remove(combatantId);
        if (emotePrompt != null) {
            Player player = Bukkit.getPlayer(emotePrompt.playerId());
            if (player != null) {
                player.closeDialog();
            }
        }
    }

    public enum VoteStartStatus {
        STARTED,
        VOTE_IN_PROGRESS,
        OUTSIDE_MOVEMENT_AREA,
        NOT_YOUR_TURN,
        NOT_IN_COMBAT
    }

    public record VoteStartResult(@NotNull VoteStartStatus status, @Nullable CombatVote vote) {
    }

    private record MergeOutcome(@NotNull CombatSession session, boolean merged) {
    }

    private record NearbyCandidate(@NotNull Combatant combatant, double distance) {
    }

    private record NearbySessionMatch(
        @NotNull CombatSession session,
        @NotNull UUID anchorParticipantId,
        double distanceSquared
    ) {
    }

    private record PendingPrompt(
        @NotNull UUID promptId,
        @NotNull UUID attackerId,
        @NotNull Combatant target,
        @NotNull Instant expiresAt
    ) {
    }

    private record PendingEmoteJoinPrompt(
        @NotNull UUID promptId,
        @NotNull UUID playerId,
        @NotNull CombatSession session,
        @NotNull UUID anchorParticipantId,
        @NotNull Runnable sendEmote
    ) {
    }

    private static final class PendingPunchResolution {
        private final CombatSession session;
        private final int expectedTurn;
        private final UUID viewerId;
        private final Combatant actor;
        private final Combatant target;
        private final BodyPart bodyPart;
        private final int attackD20;
        private final boolean hit;
        private final int injuryD10First;
        private final int injuryD10Second;
        private final boolean injuryTriggered;
        private final PunchReceiptGui.PunchReceipt receipt;
        private String draft = "";

        PendingPunchResolution(
            @NotNull CombatSession session,
            int expectedTurn,
            @NotNull UUID viewerId,
            @NotNull Combatant actor,
            @NotNull Combatant target,
            @NotNull BodyPart bodyPart,
            int attackD20,
            boolean hit,
            int injuryD10First,
            int injuryD10Second,
            boolean injuryTriggered,
            @NotNull PunchReceiptGui.PunchReceipt receipt
        ) {
            this.session = session;
            this.expectedTurn = expectedTurn;
            this.viewerId = viewerId;
            this.actor = actor;
            this.target = target;
            this.bodyPart = bodyPart;
            this.attackD20 = attackD20;
            this.hit = hit;
            this.injuryD10First = injuryD10First;
            this.injuryD10Second = injuryD10Second;
            this.injuryTriggered = injuryTriggered;
            this.receipt = receipt;
        }

        CombatSession session() {
            return session;
        }

        int expectedTurn() {
            return expectedTurn;
        }

        UUID viewerId() {
            return viewerId;
        }

        Combatant actor() {
            return actor;
        }

        Combatant target() {
            return target;
        }

        BodyPart bodyPart() {
            return bodyPart;
        }

        int attackD20() {
            return attackD20;
        }

        boolean hit() {
            return hit;
        }

        int injuryD10First() {
            return injuryD10First;
        }

        int injuryD10Second() {
            return injuryD10Second;
        }

        boolean injuryTriggered() {
            return injuryTriggered;
        }

        PunchReceiptGui.PunchReceipt receipt() {
            return receipt;
        }

        @NotNull String draft() {
            return draft;
        }

        void setDraft(@NotNull String draft) {
            this.draft = draft;
        }
    }
}
