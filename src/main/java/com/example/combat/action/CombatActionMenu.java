package com.example.combat.action;

import com.example.combat.condition.BodyPart;
import com.example.combat.condition.ConditionInstance;
import com.example.combat.condition.ConditionsMenu;
import com.example.combat.pack.ActionBarContributor;
import com.example.combat.pack.ReceiptGuiContributor;
import com.example.combat.session.CombatManager;
import com.example.combat.session.CombatRules;
import com.example.combat.session.CombatSession;
import com.example.combat.session.Combatant;
import com.example.combat.session.TurnQueueBossBar;
import com.example.combat.vote.CombatVote;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@SuppressWarnings("UnstableApiUsage")
public final class CombatActionMenu {

    private static final double DEFAULT_PUNCH_REACH = 4.0;
    private static final Duration MENU_LIFETIME = Duration.ofMinutes(2);
    private static final String DURATION_INPUT_KEY = "duration";
    private static final String LEAVE_TURNS_INPUT_KEY = "leave_turns";

    private final JavaPlugin plugin;
    private final CombatManager combatManager;
    private final BodyPartPickerDialog bodyPartPickerDialog;
    private final CombatLogGui combatLogGui;
    private final ParticipantsGui participantsGui;
    private final ActionBarGui actionBarGui;
    private final ConditionInspectorGui conditionInspectorGui;
    private final ConditionsMenu fallbackConditionsMenu;

    public CombatActionMenu(
        @NotNull JavaPlugin plugin,
        @NotNull CombatManager combatManager,
        @NotNull BodyPartPickerDialog bodyPartPickerDialog,
        @NotNull CombatLogGui combatLogGui,
        @NotNull ParticipantsGui participantsGui,
        @NotNull ActionBarGui actionBarGui,
        @NotNull ConditionInspectorGui conditionInspectorGui,
        @NotNull ConditionsMenu fallbackConditionsMenu
    ) {
        this.plugin = plugin;
        this.combatManager = combatManager;
        this.bodyPartPickerDialog = bodyPartPickerDialog;
        this.combatLogGui = combatLogGui;
        this.participantsGui = participantsGui;
        this.actionBarGui = actionBarGui;
        this.conditionInspectorGui = conditionInspectorGui;
        this.fallbackConditionsMenu = fallbackConditionsMenu;
    }

    public double punchReachBlocks() {
        return Math.max(0.5, plugin.getConfig().getDouble("combat.punch-reach", DEFAULT_PUNCH_REACH));
    }

    public void openForSelf(@NotNull Player viewer) {
        CombatSession session = combatManager.sessionOf(viewer.getUniqueId());
        if (session == null) {
            viewer.sendMessage(Component.text("You are not currently in combat.", NamedTextColor.RED));
            return;
        }
        Combatant actor = session.combatant(viewer.getUniqueId());
        if (actor == null) {
            viewer.sendMessage(Component.text("You are not currently in combat.", NamedTextColor.RED));
            return;
        }
        openActionsMenu(viewer, actor, session, false);
    }

    public void openForCombatant(@NotNull Player viewer, @NotNull Combatant actor) {
        CombatSession session = combatManager.sessionOf(actor.id());
        if (session == null) {
            viewer.sendMessage(Component.text(actor.displayName() + " is not currently in combat.", NamedTextColor.RED));
            return;
        }
        Combatant sessionActor = session.combatant(actor.id());
        openActionsMenu(viewer, sessionActor != null ? sessionActor : actor, session, false);
    }

    /**
     * Opens a target-scoped Action Bar for {@code viewer} containing only the actions they can
     * currently perform that directly involve {@code targetCombatantId} (e.g. direct Punch when on
     * turn and within reach, plus 3D Condition Inspection).
     */
    public void openForTarget(@NotNull Player viewer, @NotNull UUID targetCombatantId) {
        CombatSession session = combatManager.sessionOf(viewer.getUniqueId());
        if (session == null || !combatManager.isSessionActive(session)) {
            return;
        }
        Combatant actor = session.combatant(viewer.getUniqueId());
        Combatant target = session.combatant(targetCombatantId);
        if (actor == null || target == null || actor.id().equals(target.id()) || !target.isAvailable()) {
            return;
        }
        openActionsMenuForTarget(viewer, actor, target, session, false);
    }

    public boolean isInCombat(@NotNull UUID playerId) {
        CombatSession session = combatManager.sessionOf(playerId);
        return session != null && combatManager.isSessionActive(session) && session.contains(playerId);
    }

    /**
     * Builds the live combat {@link ActionBarGui.ActionBarSnapshot} for a player currently in combat,
     * used by the always-on {@link CombatActionHud} above the player's vanilla hotbar.
     */
    public @Nullable ActionBarGui.ActionBarSnapshot buildPassiveSnapshot(@NotNull Player viewer) {
        CombatSession session = combatManager.sessionOf(viewer.getUniqueId());
        if (session == null || !combatManager.isSessionActive(session)) {
            return null;
        }
        Combatant actor = session.combatant(viewer.getUniqueId());
        if (actor == null) {
            return null;
        }
        return buildActionBarSnapshot(viewer, actor, session);
    }

    private void openActionsMenu(
        @NotNull Player viewer,
        @NotNull Combatant actor,
        @NotNull CombatSession session,
        boolean fromDialog
    ) {
        if (!combatManager.isSessionActive(session) || !session.contains(actor.id())) {
            viewer.closeDialog();
            viewer.sendMessage(Component.text("Combat has already ended.", NamedTextColor.RED));
            return;
        }
        if (combatManager.reopenPendingActionEmote(viewer, session, actor)) {
            return;
        }

        // Toggle off cleanly if already showing the custom action bar
        if (!fromDialog && actionBarGui.isOpen(viewer.getUniqueId())) {
            actionBarGui.close(viewer.getUniqueId(), "toggled");
            return;
        }
        if (!CameraMenuAnchor.requireGroundedOrNotify(viewer)) {
            return;
        }

        boolean hadInspectorOpen = conditionInspectorGui.isOpen(viewer.getUniqueId());
        if (hadInspectorOpen) {
            conditionInspectorGui.close(viewer.getUniqueId(), "switched-hud");
        }
        if (fromDialog) {
            viewer.closeDialog();
        }

        Runnable launchBar = () -> {
            if (!viewer.isOnline() || !combatManager.isSessionActive(session) || !session.contains(actor.id())) {
                return;
            }
            if (!CameraMenuAnchor.requireGroundedOrNotify(viewer)) {
                return;
            }
            if (session.isCurrentTurn(actor.id())
                && !combatManager.isWithinTurnMovementArea(session, actor)
                && actor.id().equals(viewer.getUniqueId())) {
                combatManager.showMovementAreaHighlight(session, viewer);
            }
            boolean openedBar = actionBarGui.open(viewer, () -> buildActionBarSnapshot(viewer, actor, session));
            if (!openedBar) {
                // Graceful dialog fallback for Spectator mode or non-air eye cell
                openActionsDialogFallback(viewer, actor, session);
            }
        };

        if (hadInspectorOpen) {
            Bukkit.getScheduler().runTaskLater(plugin, launchBar, 2L);
        } else if (fromDialog) {
            Bukkit.getScheduler().runTaskLater(plugin, launchBar, 1L);
        } else {
            launchBar.run();
        }
    }

    private void openActionsMenuForTarget(
        @NotNull Player viewer,
        @NotNull Combatant actor,
        @NotNull Combatant target,
        @NotNull CombatSession session,
        boolean fromDialog
    ) {
        if (!combatManager.isSessionActive(session)
            || !session.contains(actor.id())
            || !session.contains(target.id())
            || !target.isAvailable()) {
            viewer.closeDialog();
            return;
        }
        if (combatManager.reopenPendingActionEmote(viewer, session, actor)) {
            return;
        }
        if (!fromDialog && actionBarGui.isOpen(viewer.getUniqueId())) {
            actionBarGui.close(viewer.getUniqueId(), "toggled");
            return;
        }
        if (!CameraMenuAnchor.requireGroundedOrNotify(viewer)) {
            return;
        }

        boolean hadInspectorOpen = conditionInspectorGui.isOpen(viewer.getUniqueId());
        if (hadInspectorOpen) {
            conditionInspectorGui.close(viewer.getUniqueId(), "switched-hud");
        }
        if (fromDialog) {
            viewer.closeDialog();
        }

        Runnable launchBar = () -> {
            if (!viewer.isOnline()
                || !combatManager.isSessionActive(session)
                || !session.contains(actor.id())
                || !session.contains(target.id())
                || !target.isAvailable()) {
                return;
            }
            if (!CameraMenuAnchor.requireGroundedOrNotify(viewer)) {
                return;
            }
            if (session.isCurrentTurn(actor.id())
                && !combatManager.isWithinTurnMovementArea(session, actor)
                && actor.id().equals(viewer.getUniqueId())) {
                combatManager.showMovementAreaHighlight(session, viewer);
            }
            boolean openedBar = actionBarGui.open(
                viewer,
                () -> buildTargetedActionBarSnapshot(viewer, actor, target, session)
            );
            if (!openedBar) {
                openTargetedActionsDialogFallback(viewer, actor, target, session);
            }
        };

        if (hadInspectorOpen) {
            Bukkit.getScheduler().runTaskLater(plugin, launchBar, 2L);
        } else if (fromDialog) {
            Bukkit.getScheduler().runTaskLater(plugin, launchBar, 1L);
        } else {
            launchBar.run();
        }
    }

    private @Nullable ActionBarGui.ActionBarSnapshot buildTargetedActionBarSnapshot(
        @NotNull Player viewer,
        @NotNull Combatant actor,
        @NotNull Combatant target,
        @NotNull CombatSession session
    ) {
        if (!combatManager.isSessionActive(session)
            || !session.contains(actor.id())
            || !session.contains(target.id())
            || !target.isAvailable()) {
            return null;
        }

        int expectedTurn = session.turnNumber();
        boolean isActorsTurn = session.isCurrentTurn(actor.id());
        boolean inMovementArea = combatManager.isWithinTurnMovementArea(session, actor);
        boolean canAct = isActorsTurn && inMovementArea && !session.isActionResolving();
        double reach = punchReachBlocks();
        Double dist = actor.distanceTo(target);
        boolean inReach = dist != null && dist <= reach;
        boolean canPunch = canAct && inReach;
        String distText = dist != null ? String.format(Locale.ROOT, "%.1fm", dist) : "Far";
        int condCount = combatManager.conditionManager().conditionsOf(target.id()).size();
        int descWrapWidth = ActionBarContributor.TOOLTIP_WIDTH - 18;

        String headerText = "TARGET: " + target.displayName() + (dist != null ? " (" + distText + ")" : "");
        int headerPalette = canPunch
            ? ReceiptGuiContributor.PALETTE_CARD_GREEN
            : (isActorsTurn && !inMovementArea
                ? ReceiptGuiContributor.PALETTE_CARD_RED
                : ReceiptGuiContributor.PALETTE_CARD_GOLD);

        // Combat slots: ONLY actions the player can currently execute that directly involve this target
        List<ActionBarGui.ActionSlot> combatSlots = new ArrayList<>();
        if (canPunch) {
            combatSlots.add(new ActionBarGui.ActionSlot(
                "punch_target",
                ActionBarGui.Section.COMBAT,
                ActionBarContributor.ICON_PUNCH_GLYPH,
                "Punch " + target.displayName(),
                ReceiptGuiContributor.PALETTE_CARD_GOLD,
                "READY",
                ReceiptGuiContributor.PALETTE_CARD_GREEN,
                ActionBarGui.wrapTooltipText(
                    "Strike " + target.displayName() + " (" + distText + "). Choose a body part to punch.",
                    descWrapWidth,
                    3
                ),
                "Click to pick body part",
                ReceiptGuiContributor.PALETTE_CARD_GOLD,
                true,
                false,
                clicker -> {
                    if (!validateTurn(clicker, actor, session, expectedTurn)) {
                        return;
                    }
                    Double latestDist = actor.distanceTo(target);
                    if (!target.isAvailable() || !session.contains(target.id())) {
                        clicker.sendMessage(Component.text(target.displayName() + " is no longer available.", NamedTextColor.RED));
                        return;
                    }
                    if (latestDist == null || latestDist > punchReachBlocks()) {
                        clicker.sendMessage(Component.text(
                            String.format(Locale.ROOT, "%s is out of reach (max %.1f blocks).", target.displayName(), punchReachBlocks()),
                            NamedTextColor.RED
                        ));
                        return;
                    }
                    openPunchBodyPartDialog(clicker, actor, target, session, expectedTurn, true);
                }
            ));
        }

        // Utility slots: direct target inspection (available anytime in combat at any range)
        List<ActionBarGui.ActionSlot> utilitySlots = new ArrayList<>();
        String condBadge = condCount == 0
            ? "HEALTHY"
            : (condCount == 1 ? "1 COND." : condCount + " CONDS.");
        utilitySlots.add(new ActionBarGui.ActionSlot(
            "inspect_target",
            ActionBarGui.Section.UTILITY,
            ActionBarContributor.ICON_INSPECT_GLYPH,
            "Inspect Conditions",
            ReceiptGuiContributor.PALETTE_CARD_BLUE,
            condBadge,
            condCount == 0 ? ReceiptGuiContributor.PALETTE_CARD_GREEN : ReceiptGuiContributor.PALETTE_CARD_RED,
            ActionBarGui.wrapTooltipText(
                "Inspect " + target.displayName() + "'s 3D body model and active temporary conditions.",
                descWrapWidth,
                3
            ),
            "Click to inspect 3D model",
            ReceiptGuiContributor.PALETTE_CARD_GOLD,
            true,
            condCount > 0,
            clicker -> {
                if (!validateInSession(clicker, actor, session)) {
                    return;
                }
                if (!target.isAvailable() || !session.contains(target.id())) {
                    clicker.sendMessage(Component.text(target.displayName() + " is no longer available.", NamedTextColor.RED));
                    return;
                }
                Double latestDist = actor.distanceTo(target);
                String meta = latestDist != null
                    ? String.format(Locale.ROOT, " (%.1fm)", latestDist)
                    : null;
                if (!CameraMenuAnchor.requireGroundedOrNotify(clicker)) {
                    return;
                }
                boolean opened3d = conditionInspectorGui.open(
                    clicker,
                    target,
                    meta,
                    () -> openActionsMenuForTarget(clicker, actor, target, session, false)
                );
                if (!opened3d) {
                    fallbackConditionsMenu.openConditionsSheet(
                        clicker,
                        Component.text("Conditions: " + target.displayName(), NamedTextColor.GOLD, TextDecoration.BOLD),
                        combatManager.conditionManager().conditionsOf(target.id())
                    );
                }
            }
        ));

        String stateKey = "target|" + target.id() + "|" + expectedTurn + "|" + isActorsTurn
            + "|" + inMovementArea + "|" + session.isActionResolving()
            + "|" + canPunch + "|" + distText + "|" + condCount;
        TurnQueueSnapshot queueSnap = buildTurnQueueSnapshot(viewer, actor, session);

        return new ActionBarGui.ActionBarSnapshot(
            headerText,
            headerPalette,
            target.headComponent(),
            List.copyOf(combatSlots),
            List.copyOf(utilitySlots),
            queueSnap.entries(),
            stateKey,
            queueSnap.key()
        );
    }

    private void openTargetedActionsDialogFallback(
        @NotNull Player viewer,
        @NotNull Combatant actor,
        @NotNull Combatant target,
        @NotNull CombatSession session
    ) {
        if (!combatManager.isSessionActive(session)
            || !session.contains(actor.id())
            || !session.contains(target.id())
            || !target.isAvailable()) {
            viewer.closeDialog();
            return;
        }

        int expectedTurn = session.turnNumber();
        boolean canAct = session.isCurrentTurn(actor.id())
            && combatManager.isWithinTurnMovementArea(session, actor)
            && !session.isActionResolving();
        double reach = punchReachBlocks();
        Double dist = actor.distanceTo(target);
        boolean canPunch = canAct && dist != null && dist <= reach;
        String distText = dist != null ? String.format(Locale.ROOT, "%.1fm", dist) : "Far";
        ClickCallback.Options clickOptions = oneShotOptions();

        List<ActionButton> buttons = new ArrayList<>();
        if (canPunch) {
            buttons.add(ActionButton.builder(
                    Component.text("Punch " + target.displayName(), NamedTextColor.GOLD, TextDecoration.BOLD)
                )
                .width(200)
                .tooltip(Component.text("Pick a body part of " + target.displayName() + " to strike (" + distText + ").", NamedTextColor.GOLD))
                .action(DialogAction.customClick((response, audience) -> {
                    if (!(audience instanceof Player clicker)) {
                        return;
                    }
                    if (!validateTurn(clicker, actor, session, expectedTurn)) {
                        clicker.closeDialog();
                        return;
                    }
                    openPunchBodyPartDialog(clicker, actor, target, session, expectedTurn, true);
                }, clickOptions))
                .build());
        }

        buttons.add(ActionButton.builder(
                Component.text("Inspect Conditions", NamedTextColor.AQUA, TextDecoration.BOLD)
            )
            .width(200)
            .tooltip(Component.text("Inspect " + target.displayName() + "'s active conditions.", NamedTextColor.GRAY))
            .action(DialogAction.customClick((response, audience) -> {
                if (!(audience instanceof Player clicker)) {
                    return;
                }
                clicker.closeDialog();
                if (!validateInSession(clicker, actor, session) || !target.isAvailable()) {
                    return;
                }
                fallbackConditionsMenu.openConditionsSheet(
                    clicker,
                    Component.text("Conditions: " + target.displayName(), NamedTextColor.GOLD, TextDecoration.BOLD),
                    combatManager.conditionManager().conditionsOf(target.id())
                );
            }, clickOptions))
            .build());

        ActionButton closeButton = ActionButton.builder(Component.text("Close", NamedTextColor.GRAY))
            .action(DialogAction.customClick((response, audience) -> {
                if (audience instanceof Player clicker) {
                    clicker.closeDialog();
                }
            }, clickOptions))
            .build();

        Component title = Component.text("Target: " + target.displayName(), NamedTextColor.GOLD, TextDecoration.BOLD);
        Component body = target.headComponent()
            .append(Component.text(" " + target.displayName() + " (" + distText + ")", NamedTextColor.WHITE, TextDecoration.BOLD));

        Dialog dialog = Dialog.create(factory -> factory.empty()
            .base(DialogBase.builder(title)
                .body(List.of(DialogBody.plainMessage(body)))
                .canCloseWithEscape(true)
                .pause(false)
                .afterAction(DialogBase.DialogAfterAction.NONE)
                .build())
            .type(DialogType.multiAction(buttons)
                .columns(1)
                .exitAction(closeButton)
                .build())
        );
        viewer.showDialog(dialog);
    }

    private @Nullable ActionBarGui.ActionBarSnapshot buildActionBarSnapshot(
        @NotNull Player viewer,
        @NotNull Combatant actor,
        @NotNull CombatSession session
    ) {
        if (!combatManager.isSessionActive(session) || !session.contains(actor.id())) {
            return null;
        }

        int expectedTurn = session.turnNumber();
        boolean isActorsTurn = session.isCurrentTurn(actor.id());
        boolean controllingSelf = actor.id().equals(viewer.getUniqueId());
        boolean inMovementArea = combatManager.isWithinTurnMovementArea(session, actor);
        boolean canAct = isActorsTurn && inMovementArea;
        int movementLimit = combatManager.turnMovementLimitBlocks();
        double reach = punchReachBlocks();
        int activeVotes = session.activeVoteCount();
        int peacefulTurns = session.peacefulTurns(actor.id());
        int requiredLeaveTurns = session.rules().leaveRequiredTurns();
        boolean leaveUnlocked = session.canLeave(actor.id());
        boolean hasActiveVote = session.hasActiveVote();
        boolean canStartVote = canAct && !hasActiveVote;
        int participantCount = session.participantCount();
        int logCount = session.combatLog().size();
        Combatant currentTurnActor = session.currentTurn();

        // Header status banner inside the Action Dock
        String headerText;
        int headerPalette;
        Component headerHead;
        if (isActorsTurn && !inMovementArea) {
            headerText = controllingSelf
                ? "OUTSIDE \u00B1" + movementLimit + "m MOVE AREA"
                : actor.displayName() + " OUTSIDE MOVE AREA";
            headerPalette = ReceiptGuiContributor.PALETTE_CARD_RED;
            headerHead = controllingSelf ? null : actor.headComponent();
        } else if (isActorsTurn) {
            headerText = controllingSelf ? "YOUR TURN" : "DUMMY: " + actor.displayName();
            headerPalette = controllingSelf
                ? ReceiptGuiContributor.PALETTE_CARD_GREEN
                : ReceiptGuiContributor.PALETTE_CARD_BLUE;
            headerHead = controllingSelf ? null : actor.headComponent();
        } else {
            headerText = "WAITING: " + currentTurnActor.displayName();
            headerPalette = ReceiptGuiContributor.PALETTE_CARD_GOLD;
            headerHead = currentTurnActor.headComponent();
        }

        int descWrapWidth = ActionBarContributor.TOOLTIP_WIDTH - 18;
        String notTurnReason = "Wait until it is " + (controllingSelf ? "your" : actor.displayName() + "'s") + " turn.";
        String moveAreaReason = controllingSelf
            ? "Return to your highlighted movement area."
            : actor.displayName() + " must return to their move area.";

        // --- Combat Action Slots (extensible list; scales automatically across pages for 20+ actions) ---
        List<ActionBarGui.ActionSlot> combatSlots = new ArrayList<>();

        // 1. Punch
        combatSlots.add(new ActionBarGui.ActionSlot(
            "punch",
            ActionBarGui.Section.COMBAT,
            ActionBarContributor.ICON_PUNCH_GLYPH,
            "Punch",
            canAct ? ReceiptGuiContributor.PALETTE_CARD_GOLD : ReceiptGuiContributor.PALETTE_CARD_MUTED,
            canAct ? "READY" : (isActorsTurn ? "OUT OF ZONE" : "WAIT"),
            canAct ? ReceiptGuiContributor.PALETTE_CARD_GREEN : ReceiptGuiContributor.PALETTE_CARD_RED,
            ActionBarGui.wrapTooltipText(
                canAct
                    ? String.format(Locale.ROOT, "Choose a target within %.1f blocks and pick a body part to strike.", reach)
                    : (isActorsTurn ? moveAreaReason : notTurnReason),
                descWrapWidth,
                3
            ),
            canAct ? "Click to choose target" : (isActorsTurn ? "Move back inside zone" : "Unlocks on your turn"),
            canAct ? ReceiptGuiContributor.PALETTE_CARD_GOLD : ReceiptGuiContributor.PALETTE_CARD_RED,
            canAct,
            false,
            clicker -> {
                if (!validateTurn(clicker, actor, session, expectedTurn)) {
                    return;
                }
                openPunchTargetDialog(clicker, actor, session, expectedTurn);
            }
        ));

        // 2. Skip Turn
        combatSlots.add(new ActionBarGui.ActionSlot(
            "skip_turn",
            ActionBarGui.Section.COMBAT,
            ActionBarContributor.ICON_SKIP_GLYPH,
            "Skip Turn",
            canAct ? ReceiptGuiContributor.PALETTE_CARD_GOLD : ReceiptGuiContributor.PALETTE_CARD_MUTED,
            canAct ? "READY" : (isActorsTurn ? "OUT OF ZONE" : "WAIT"),
            canAct ? ReceiptGuiContributor.PALETTE_CARD_GREEN : ReceiptGuiContributor.PALETTE_CARD_RED,
            ActionBarGui.wrapTooltipText(
                canAct
                    ? "End your turn cleanly without taking an action."
                    : (isActorsTurn ? moveAreaReason : notTurnReason),
                descWrapWidth,
                3
            ),
            canAct ? "Click to end turn" : (isActorsTurn ? "Move back inside zone" : "Unlocks on your turn"),
            canAct ? ReceiptGuiContributor.PALETTE_CARD_GOLD : ReceiptGuiContributor.PALETTE_CARD_RED,
            canAct,
            false,
            clicker -> {
                if (!validateTurn(clicker, actor, session, expectedTurn)) {
                    return;
                }
                combatManager.skipCurrentTurn(session, false);
            }
        ));

        // 3. Leave Combat
        boolean canLeaveNow = canAct && leaveUnlocked;
        String leaveBadge = leaveUnlocked ? "READY" : (peacefulTurns + "/" + requiredLeaveTurns);
        String leaveDesc;
        if (!isActorsTurn) {
            leaveDesc = leaveUnlocked
                ? "Leave is ready. " + notTurnReason
                : (peacefulTurns < 0
                    ? "First turn after joining is skipped (" + peacefulTurns + "/" + requiredLeaveTurns + ")."
                    : "Leave progress: " + peacefulTurns + "/" + requiredLeaveTurns + " peaceful turns. " + notTurnReason);
        } else if (!inMovementArea) {
            leaveDesc = moveAreaReason;
        } else if (leaveUnlocked) {
            leaveDesc = requiredLeaveTurns == 0
                ? "Leave combat immediately."
                : "Leave combat immediately (" + CombatRules.formatLeaveRequiredTurns(requiredLeaveTurns) + " peaceful turns reached).";
        } else {
            leaveDesc = "Go " + CombatRules.formatLeaveRequiredTurns(requiredLeaveTurns)
                + " without attacking or being attacked (" + peacefulTurns + "/" + requiredLeaveTurns + ").";
        }
        combatSlots.add(new ActionBarGui.ActionSlot(
            "leave",
            ActionBarGui.Section.COMBAT,
            ActionBarContributor.ICON_LEAVE_GLYPH,
            leaveUnlocked ? "Leave Combat" : "Leave (" + peacefulTurns + "/" + requiredLeaveTurns + ")",
            canLeaveNow ? ReceiptGuiContributor.PALETTE_CARD_GREEN : ReceiptGuiContributor.PALETTE_CARD_MUTED,
            leaveBadge,
            canLeaveNow ? ReceiptGuiContributor.PALETTE_CARD_GREEN : ReceiptGuiContributor.PALETTE_CARD_RED,
            ActionBarGui.wrapTooltipText(leaveDesc, descWrapWidth, 3),
            canLeaveNow ? "Click to leave combat" : (leaveUnlocked ? "Unlocks on your turn" : "Locked until peaceful turns met"),
            canLeaveNow ? ReceiptGuiContributor.PALETTE_CARD_GREEN : ReceiptGuiContributor.PALETTE_CARD_RED,
            canLeaveNow,
            false,
            clicker -> {
                if (!validateTurn(clicker, actor, session, expectedTurn)) {
                    return;
                }
                if (!session.canLeave(actor.id())) {
                    int current = session.peacefulTurns(actor.id());
                    int required = session.rules().leaveRequiredTurns();
                    clicker.sendMessage(Component.text(
                        "Cannot leave combat yet (" + current + "/" + required
                            + " consecutive turns without attacking or being attacked).",
                        NamedTextColor.RED
                    ));
                    return;
                }
                combatManager.performLeaveAction(session, actor);
            }
        ));

        // 4. Vote Surrender
        String surrenderDesc = !isActorsTurn
            ? notTurnReason
            : (!inMovementArea
                ? moveAreaReason
                : (hasActiveVote
                    ? "A voting is already in progress. Wait until it concludes."
                    : "Start a vote to surrender and end combat (all others must vote Yes before your turn ends)."));
        combatSlots.add(new ActionBarGui.ActionSlot(
            "vote_surrender",
            ActionBarGui.Section.COMBAT,
            ActionBarContributor.ICON_SURRENDER_GLYPH,
            "Vote Surrender",
            canStartVote ? ReceiptGuiContributor.PALETTE_CARD_RED : ReceiptGuiContributor.PALETTE_CARD_MUTED,
            canStartVote ? "READY" : (hasActiveVote ? "VOTE OPEN" : "LOCKED"),
            canStartVote ? ReceiptGuiContributor.PALETTE_CARD_GREEN : ReceiptGuiContributor.PALETTE_CARD_RED,
            ActionBarGui.wrapTooltipText(surrenderDesc, descWrapWidth, 3),
            canStartVote ? "Click to propose surrender" : (hasActiveVote ? "Wait for active vote" : "Unlocks on your turn"),
            canStartVote ? ReceiptGuiContributor.PALETTE_CARD_GOLD : ReceiptGuiContributor.PALETTE_CARD_RED,
            canStartVote,
            false,
            clicker -> {
                if (!validateCanStartVote(clicker, actor, session, expectedTurn)) {
                    return;
                }
                CombatManager.VoteStartResult result = combatManager.startVote(
                    session,
                    actor,
                    CombatVote.Proposal.Surrender.INSTANCE
                );
                if (result.status() == CombatManager.VoteStartStatus.VOTE_IN_PROGRESS && result.vote() != null) {
                    sendVoteInProgressMessage(clicker, result.vote());
                }
            }
        ));

        // 5. Vote Combat Rule
        String ruleDesc = !isActorsTurn
            ? notTurnReason
            : (!inMovementArea
                ? moveAreaReason
                : (hasActiveVote
                    ? "A voting is already in progress. Wait until it concludes."
                    : "Start a vote to change Timer, Free Movement, or Leave Turns for this combat."));
        combatSlots.add(new ActionBarGui.ActionSlot(
            "vote_rule",
            ActionBarGui.Section.COMBAT,
            ActionBarContributor.ICON_RULE_GLYPH,
            "Vote Combat Rule",
            canStartVote ? ReceiptGuiContributor.PALETTE_CARD_BLUE : ReceiptGuiContributor.PALETTE_CARD_MUTED,
            canStartVote ? "READY" : (hasActiveVote ? "VOTE OPEN" : "LOCKED"),
            canStartVote ? ReceiptGuiContributor.PALETTE_CARD_GREEN : ReceiptGuiContributor.PALETTE_CARD_RED,
            ActionBarGui.wrapTooltipText(ruleDesc, descWrapWidth, 3),
            canStartVote ? "Click to pick a rule" : (hasActiveVote ? "Wait for active vote" : "Unlocks on your turn"),
            canStartVote ? ReceiptGuiContributor.PALETTE_CARD_GOLD : ReceiptGuiContributor.PALETTE_CARD_RED,
            canStartVote,
            false,
            clicker -> {
                if (!validateCanStartVote(clicker, actor, session, expectedTurn)) {
                    return;
                }
                openCombatRulePickerDialog(clicker, actor, session, expectedTurn);
            }
        ));

        // --- Tactical Utility Slots (right 3x2 section, always open while in combat) ---
        List<ActionBarGui.ActionSlot> utilitySlots = new ArrayList<>();

        // 6. Votings
        utilitySlots.add(new ActionBarGui.ActionSlot(
            "votings",
            ActionBarGui.Section.UTILITY,
            ActionBarContributor.ICON_VOTINGS_GLYPH,
            "Votings (" + activeVotes + ")",
            activeVotes > 0 ? ReceiptGuiContributor.PALETTE_CARD_BLUE : ReceiptGuiContributor.PALETTE_CARD_WHITE,
            activeVotes > 0 ? activeVotes + " ACTIVE" : "NONE",
            activeVotes > 0 ? ReceiptGuiContributor.PALETTE_CARD_BLUE : ReceiptGuiContributor.PALETTE_CARD_MUTED,
            ActionBarGui.wrapTooltipText(
                activeVotes > 0
                    ? "View active votes in this combat and cast or update your ballot."
                    : "No active votes right now. Open to view vote status.",
                descWrapWidth,
                3
            ),
            "Click to open votings",
            ReceiptGuiContributor.PALETTE_CARD_BLUE,
            true,
            activeVotes > 0,
            clicker -> {
                if (!validateInSession(clicker, actor, session)) {
                    return;
                }
                openVotingsDialog(clicker, actor, session);
            }
        ));

        // 7. Participants
        utilitySlots.add(new ActionBarGui.ActionSlot(
            "participants",
            ActionBarGui.Section.UTILITY,
            ActionBarContributor.ICON_PARTICIPANTS_GLYPH,
            "Participants (" + participantCount + ")",
            ReceiptGuiContributor.PALETTE_CARD_GOLD,
            "4x4 GRID",
            ReceiptGuiContributor.PALETTE_CARD_GOLD,
            ActionBarGui.wrapTooltipText(
                "Browse all " + participantCount + " combatants sorted by distance and inspect their 3D body conditions.",
                descWrapWidth,
                3
            ),
            "Click to browse roster",
            ReceiptGuiContributor.PALETTE_CARD_GOLD,
            true,
            false,
            clicker -> {
                if (!validateInSession(clicker, actor, session)) {
                    return;
                }
                participantsGui.openGrid(
                    clicker,
                    actor,
                    session,
                    returningPlayer -> openActionsMenu(returningPlayer, actor, session, true)
                );
            }
        ));

        // 8. Combat Log
        utilitySlots.add(new ActionBarGui.ActionSlot(
            "combat_log",
            ActionBarGui.Section.UTILITY,
            ActionBarContributor.ICON_COMBAT_LOG_GLYPH,
            "Combat Log (" + logCount + ")",
            ReceiptGuiContributor.PALETTE_CARD_GOLD,
            "LEDGER",
            ReceiptGuiContributor.PALETTE_CARD_MUTED,
            ActionBarGui.wrapTooltipText(
                "Open the chronological combat ledger (" + logCount + " logged entries with roll & emote details).",
                descWrapWidth,
                3
            ),
            "Click to open ledger",
            ReceiptGuiContributor.PALETTE_CARD_GOLD,
            true,
            false,
            clicker -> {
                if (!validateInSession(clicker, actor, session)) {
                    return;
                }
                combatLogGui.open(
                    clicker,
                    session.combatLog(),
                    returningPlayer -> openActionsMenu(returningPlayer, actor, session, true)
                );
            }
        ));

        String stateKey = expectedTurn + "|" + isActorsTurn + "|" + inMovementArea
            + "|" + activeVotes + "|" + peacefulTurns + "|" + requiredLeaveTurns
            + "|" + leaveUnlocked + "|" + hasActiveVote + "|" + participantCount
            + "|" + logCount + "|" + currentTurnActor.id();
        TurnQueueSnapshot queueSnap = buildTurnQueueSnapshot(viewer, actor, session);

        return new ActionBarGui.ActionBarSnapshot(
            headerText,
            headerPalette,
            headerHead,
            List.copyOf(combatSlots),
            List.copyOf(utilitySlots),
            queueSnap.entries(),
            stateKey,
            queueSnap.key()
        );
    }

    private record TurnQueueSnapshot(
        @NotNull List<ActionBarGui.TurnQueueEntry> entries,
        @NotNull String key
    ) {
    }

    private @NotNull TurnQueueSnapshot buildTurnQueueSnapshot(
        @NotNull Player viewer,
        @NotNull Combatant actor,
        @NotNull CombatSession session
    ) {
        List<Combatant> queue = session.turnQueue();
        List<ActionBarGui.TurnQueueEntry> entries = new ArrayList<>(queue.size());
        StringBuilder keySb = new StringBuilder();

        for (Combatant member : queue) {
            UUID memberId = member.id();
            String displayName = member.displayName();
            String headerMeta;
            if (memberId.equals(viewer.getUniqueId())) {
                headerMeta = " (You)";
            } else {
                Double dist = actor.distanceTo(member);
                headerMeta = dist != null ? String.format(Locale.ROOT, " (%.1fm)", dist) : null;
            }
            List<ConditionInstance<?>> conditions = List.copyOf(combatManager.conditionManager().conditionsOf(memberId));
            String condFp = ConditionInspectorGui.conditionsFingerprint(conditions);
            keySb.append(memberId).append(':')
                .append(displayName).append(':')
                .append(headerMeta != null ? headerMeta : "").append(':')
                .append(condFp).append(';');

            entries.add(new ActionBarGui.TurnQueueEntry(
                memberId,
                displayName,
                headerMeta,
                member.headComponent(),
                member.hasSlimArms(),
                conditions
            ));
        }

        return new TurnQueueSnapshot(List.copyOf(entries), keySb.toString());
    }

    private void openActionsDialogFallback(
        @NotNull Player viewer,
        @NotNull Combatant actor,
        @NotNull CombatSession session
    ) {
        if (!combatManager.isSessionActive(session) || !session.contains(actor.id())) {
            viewer.closeDialog();
            viewer.sendMessage(Component.text("Combat has already ended.", NamedTextColor.RED));
            return;
        }
        if (combatManager.reopenPendingActionEmote(viewer, session, actor)) {
            return;
        }

        int expectedTurn = session.turnNumber();
        boolean isActorsTurn = session.isCurrentTurn(actor.id());
        boolean controllingSelf = actor.id().equals(viewer.getUniqueId());
        boolean inMovementArea = combatManager.isWithinTurnMovementArea(session, actor);
        boolean canAct = isActorsTurn && inMovementArea;
        int movementLimit = combatManager.turnMovementLimitBlocks();
        double reach = punchReachBlocks();
        int activeVotes = session.activeVoteCount();
        int peacefulTurns = session.peacefulTurns(actor.id());
        int requiredLeaveTurns = session.rules().leaveRequiredTurns();
        boolean leaveUnlocked = session.canLeave(actor.id());
        boolean hasActiveVote = session.hasActiveVote();
        boolean canStartVote = canAct && !hasActiveVote;

        if (isActorsTurn && !inMovementArea && controllingSelf) {
            combatManager.showMovementAreaHighlight(session, viewer);
        }

        ClickCallback.Options clickOptions = oneShotOptions();

        Component title = controllingSelf
            ? Component.text("Combat Actions", NamedTextColor.GOLD, TextDecoration.BOLD)
            : Component.text("Dummy Actions: " + actor.displayName(), NamedTextColor.AQUA, TextDecoration.BOLD);

        Component bodyMessage;
        if (isActorsTurn && !inMovementArea) {
            bodyMessage = controllingSelf
                ? Component.text(
                    "You are outside your \u00B1" + movementLimit
                        + " block movement area! Walk back into the highlighted area to take an action.",
                    NamedTextColor.RED
                )
                : Component.text(
                    actor.displayName() + " is outside their \u00B1" + movementLimit
                        + " block movement area! Return them to take an action.",
                    NamedTextColor.RED
                );
        } else if (isActorsTurn) {
            bodyMessage = controllingSelf
                ? Component.text("It is your turn! Choose one action:", NamedTextColor.GREEN)
                : Component.text("It is ", NamedTextColor.GREEN)
                    .append(actor.headComponent())
                    .append(Component.text(" " + actor.displayName() + "'s turn! Choose one action:", NamedTextColor.GREEN));
        } else {
            Combatant active = session.currentTurn();
            bodyMessage = Component.text("Waiting for ", NamedTextColor.GRAY)
                .append(active.headComponent())
                .append(Component.text(" " + active.displayName(), NamedTextColor.YELLOW))
                .append(Component.text("'s turn. Combat actions unlock on ", NamedTextColor.GRAY))
                .append(Component.text(controllingSelf ? "your" : actor.displayName() + "'s", NamedTextColor.WHITE))
                .append(Component.text(" turn.", NamedTextColor.GRAY));
        }

        ActionButton punchButton = ActionButton.builder(
                Component.text("Punch", canAct ? NamedTextColor.GOLD : NamedTextColor.DARK_GRAY, TextDecoration.BOLD)
            )
            .width(200)
            .tooltip(actionTooltip(
                isActorsTurn,
                inMovementArea,
                controllingSelf,
                actor,
                String.format(Locale.ROOT, "Choose a target within %.1f blocks to punch.", reach)
            ))
            .action(DialogAction.customClick((response, audience) -> {
                if (!(audience instanceof Player clicker)) {
                    return;
                }
                if (!validateTurn(clicker, actor, session, expectedTurn)) {
                    clicker.closeDialog();
                    return;
                }
                openPunchTargetDialog(clicker, actor, session, expectedTurn);
            }, clickOptions))
            .build();

        ActionButton skipButton = ActionButton.builder(
                Component.text("Skip Turn", canAct ? NamedTextColor.YELLOW : NamedTextColor.DARK_GRAY, TextDecoration.BOLD)
            )
            .width(200)
            .tooltip(actionTooltip(
                isActorsTurn,
                inMovementArea,
                controllingSelf,
                actor,
                "End turn without taking an action."
            ))
            .action(DialogAction.customClick((response, audience) -> {
                if (!(audience instanceof Player clicker)) {
                    return;
                }
                clicker.closeDialog();
                if (!validateTurn(clicker, actor, session, expectedTurn)) {
                    return;
                }
                combatManager.skipCurrentTurn(session, false);
            }, clickOptions))
            .build();

        Component leaveLabel;
        if (leaveUnlocked) {
            leaveLabel = canAct
                ? Component.text("Leave", NamedTextColor.GREEN, TextDecoration.BOLD)
                : Component.text("Leave ", NamedTextColor.DARK_GRAY, TextDecoration.BOLD)
                    .append(Component.text("(Ready)", NamedTextColor.DARK_GRAY));
        } else {
            leaveLabel = Component.text("Leave ", NamedTextColor.DARK_GRAY, TextDecoration.BOLD)
                .append(Component.text("(" + peacefulTurns + "/" + requiredLeaveTurns + ")", NamedTextColor.DARK_GRAY));
        }

        ActionButton leaveButton = ActionButton.builder(leaveLabel)
            .width(200)
            .tooltip(leaveTooltip(isActorsTurn, inMovementArea, peacefulTurns, requiredLeaveTurns, leaveUnlocked, controllingSelf, actor))
            .action(DialogAction.customClick((response, audience) -> {
                if (!(audience instanceof Player clicker)) {
                    return;
                }
                clicker.closeDialog();
                if (!validateTurn(clicker, actor, session, expectedTurn)) {
                    return;
                }
                if (!session.canLeave(actor.id())) {
                    int current = session.peacefulTurns(actor.id());
                    int required = session.rules().leaveRequiredTurns();
                    clicker.sendMessage(Component.text(
                        "Cannot leave combat yet (" + current + "/" + required
                            + " consecutive turns without attacking or being attacked).",
                        NamedTextColor.RED
                    ));
                    return;
                }
                combatManager.performLeaveAction(session, actor);
            }, clickOptions))
            .build();

        ActionButton voteSurrenderButton = ActionButton.builder(
                Component.text("Vote Surrender", canStartVote ? NamedTextColor.RED : NamedTextColor.DARK_GRAY, TextDecoration.BOLD)
            )
            .width(200)
            .tooltip(voteStartTooltip(
                isActorsTurn,
                inMovementArea,
                hasActiveVote,
                controllingSelf,
                actor,
                "Start a vote to surrender and end this combat (all others must vote Yes before your turn ends)."
            ))
            .action(DialogAction.customClick((response, audience) -> {
                if (!(audience instanceof Player clicker)) {
                    return;
                }
                clicker.closeDialog();
                if (!validateCanStartVote(clicker, actor, session, expectedTurn)) {
                    return;
                }
                CombatManager.VoteStartResult result = combatManager.startVote(
                    session,
                    actor,
                    CombatVote.Proposal.Surrender.INSTANCE
                );
                if (result.status() == CombatManager.VoteStartStatus.VOTE_IN_PROGRESS && result.vote() != null) {
                    sendVoteInProgressMessage(clicker, result.vote());
                }
            }, clickOptions))
            .build();

        ActionButton voteRuleButton = ActionButton.builder(
                Component.text("Vote Combat Rule", canStartVote ? NamedTextColor.LIGHT_PURPLE : NamedTextColor.DARK_GRAY, TextDecoration.BOLD)
            )
            .width(200)
            .tooltip(voteStartTooltip(
                isActorsTurn,
                inMovementArea,
                hasActiveVote,
                controllingSelf,
                actor,
                "Start a vote to change a combat rule (all others must vote Yes before your turn ends)."
            ))
            .action(DialogAction.customClick((response, audience) -> {
                if (!(audience instanceof Player clicker)) {
                    return;
                }
                if (!validateCanStartVote(clicker, actor, session, expectedTurn)) {
                    clicker.closeDialog();
                    return;
                }
                openCombatRulePickerDialog(clicker, actor, session, expectedTurn);
            }, clickOptions))
            .build();

        Component votingsLabel = activeVotes > 0
            ? Component.text("Votings (" + activeVotes + ")", NamedTextColor.AQUA, TextDecoration.BOLD)
            : Component.text("Votings (0)", NamedTextColor.GRAY);

        ActionButton votingsButton = ActionButton.builder(votingsLabel)
            .width(200)
            .tooltip(Component.text("View active votes in this combat and cast your vote.", NamedTextColor.GRAY))
            .action(DialogAction.customClick((response, audience) -> {
                if (!(audience instanceof Player clicker)) {
                    return;
                }
                if (!validateInSession(clicker, actor, session)) {
                    clicker.closeDialog();
                    return;
                }
                openVotingsDialog(clicker, actor, session);
            }, clickOptions))
            .build();

        int participantCount = session.participantCount();
        ActionButton participantsButton = ActionButton.builder(
                Component.text()
                    .append(Component.text("Participants ", NamedTextColor.YELLOW, TextDecoration.BOLD))
                    .append(Component.text("(" + participantCount + ")", NamedTextColor.GRAY))
                    .build()
            )
            .width(200)
            .tooltip(Component.text("View all combatants in a 4x4 grid and inspect their body conditions.", NamedTextColor.YELLOW))
            .action(DialogAction.customClick((response, audience) -> {
                if (!(audience instanceof Player clicker)) {
                    return;
                }
                clicker.closeDialog();
                if (!validateInSession(clicker, actor, session)) {
                    return;
                }
                participantsGui.openGrid(
                    clicker,
                    actor,
                    session,
                    returningPlayer -> openActionsMenu(returningPlayer, actor, session, true)
                );
            }, clickOptions))
            .build();

        int logCount = session.combatLog().size();
        ActionButton combatLogButton = ActionButton.builder(
                Component.text()
                    .append(Component.text("Combat Log ", NamedTextColor.GOLD, TextDecoration.BOLD))
                    .append(Component.text("(" + logCount + ")", NamedTextColor.GRAY))
                    .build()
            )
            .width(200)
            .tooltip(Component.text("Open the chronological combat log ledger for this combat.", NamedTextColor.GOLD))
            .action(DialogAction.customClick((response, audience) -> {
                if (!(audience instanceof Player clicker)) {
                    return;
                }
                clicker.closeDialog();
                if (!validateInSession(clicker, actor, session)) {
                    return;
                }
                combatLogGui.open(
                    clicker,
                    session.combatLog(),
                    returningPlayer -> openActionsMenu(returningPlayer, actor, session, true)
                );
            }, clickOptions))
            .build();

        ActionButton closeButton = ActionButton.builder(Component.text("Close", NamedTextColor.GRAY))
            .action(DialogAction.customClick((response, audience) -> {
                if (audience instanceof Player clicker) {
                    clicker.closeDialog();
                }
            }, clickOptions))
            .build();

        Dialog dialog = Dialog.create(factory -> factory.empty()
            .base(DialogBase.builder(title)
                .body(List.of(DialogBody.plainMessage(bodyMessage)))
                .canCloseWithEscape(true)
                .pause(false)
                .afterAction(DialogBase.DialogAfterAction.NONE)
                .build())
            .type(DialogType.multiAction(List.of(
                    punchButton,
                    skipButton,
                    leaveButton,
                    voteSurrenderButton,
                    voteRuleButton,
                    votingsButton,
                    participantsButton,
                    combatLogButton
                ))
                .columns(1)
                .exitAction(closeButton)
                .build())
        );

        viewer.showDialog(dialog);
    }

    private void openPunchTargetDialog(
        @NotNull Player viewer,
        @NotNull Combatant actor,
        @NotNull CombatSession session,
        int expectedTurn
    ) {
        if (!validateTurn(viewer, actor, session, expectedTurn)) {
            viewer.closeDialog();
            return;
        }

        double reach = punchReachBlocks();
        List<CombatSession.ReachableTarget> reachable = session.targetsWithinReach(actor, reach);
        ClickCallback.Options clickOptions = oneShotOptions();

        ActionButton backButton = ActionButton.builder(Component.text("Back", NamedTextColor.GRAY))
            .action(DialogAction.customClick((response, audience) -> {
                if (audience instanceof Player clicker) {
                    openActionsMenu(clicker, actor, session, true);
                }
            }, clickOptions))
            .build();

        Component title = Component.text("Punch — Select Target", NamedTextColor.GOLD, TextDecoration.BOLD);

        if (reachable.isEmpty()) {
            Component emptyBody = Component.text(
                String.format(Locale.ROOT, "No targets within reach (%.1f blocks).", reach),
                NamedTextColor.RED
            );
            Dialog emptyDialog = Dialog.create(factory -> factory.empty()
                .base(DialogBase.builder(title)
                    .body(List.of(DialogBody.plainMessage(emptyBody)))
                    .canCloseWithEscape(true)
                    .pause(false)
                    .afterAction(DialogBase.DialogAfterAction.NONE)
                    .build())
                .type(DialogType.notice(backButton))
            );
            viewer.showDialog(emptyDialog);
            return;
        }

        List<ActionButton> targetButtons = new ArrayList<>(reachable.size());
        for (CombatSession.ReachableTarget candidate : reachable) {
            Combatant target = candidate.target();
            String distanceLabel = String.format(Locale.ROOT, "%.1fm", candidate.distance());

            Component label = target.headComponent()
                .append(Component.text(" " + target.displayName(), NamedTextColor.WHITE, TextDecoration.BOLD))
                .append(Component.text(" (" + distanceLabel + ")", NamedTextColor.GRAY));

            targetButtons.add(ActionButton.builder(label)
                .width(200)
                .tooltip(Component.text("Choose which body part of " + target.displayName() + " to punch (" + distanceLabel + ")", NamedTextColor.GOLD))
                .action(DialogAction.customClick((response, audience) -> {
                    if (!(audience instanceof Player clicker)) {
                        return;
                    }
                    if (!validateTurn(clicker, actor, session, expectedTurn)) {
                        clicker.closeDialog();
                        return;
                    }
                    openPunchBodyPartDialog(clicker, actor, target, session, expectedTurn);
                }, clickOptions))
                .build());
        }

        Component body = Component.text(
            String.format(Locale.ROOT, "Select a target within %.1f blocks:", reach),
            NamedTextColor.GRAY
        );

        Dialog targetDialog = Dialog.create(factory -> factory.empty()
            .base(DialogBase.builder(title)
                .body(List.of(DialogBody.plainMessage(body)))
                .canCloseWithEscape(true)
                .pause(false)
                .afterAction(DialogBase.DialogAfterAction.NONE)
                .build())
            .type(DialogType.multiAction(targetButtons)
                .columns(1)
                .exitAction(backButton)
                .build())
        );

        viewer.showDialog(targetDialog);
    }

    private void openPunchBodyPartDialog(
        @NotNull Player viewer,
        @NotNull Combatant actor,
        @NotNull Combatant target,
        @NotNull CombatSession session,
        int expectedTurn
    ) {
        openPunchBodyPartDialog(viewer, actor, target, session, expectedTurn, false);
    }

    private void openPunchBodyPartDialog(
        @NotNull Player viewer,
        @NotNull Combatant actor,
        @NotNull Combatant target,
        @NotNull CombatSession session,
        int expectedTurn,
        boolean returnToTargetMenu
    ) {
        if (!validateTurn(viewer, actor, session, expectedTurn)) {
            viewer.closeDialog();
            return;
        }
        if (!target.isAvailable() || !session.contains(target.id())) {
            viewer.sendMessage(Component.text(target.displayName() + " is no longer available.", NamedTextColor.RED));
            if (returnToTargetMenu) {
                viewer.closeDialog();
            } else {
                openPunchTargetDialog(viewer, actor, session, expectedTurn);
            }
            return;
        }

        bodyPartPickerDialog.open(
            viewer,
            actor,
            target,
            combatManager.conditionManager(),
            (clicker, bodyPart) -> {
                if (!validateTurn(clicker, actor, session, expectedTurn)) {
                    return;
                }
                commitPunch(clicker, actor, target, bodyPart, session);
            },
            clicker -> {
                if (returnToTargetMenu) {
                    openActionsMenuForTarget(clicker, actor, target, session, true);
                } else {
                    openPunchTargetDialog(clicker, actor, session, expectedTurn);
                }
            }
        );
    }

    private void openCombatRulePickerDialog(
        @NotNull Player viewer,
        @NotNull Combatant actor,
        @NotNull CombatSession session,
        int expectedTurn
    ) {
        if (!validateCanStartVote(viewer, actor, session, expectedTurn)) {
            viewer.closeDialog();
            return;
        }

        ClickCallback.Options clickOptions = oneShotOptions();
        CombatRules rules = session.rules();
        String currentTimer = rules.formattedTurnTimeLimit();
        String currentFreeMovement = rules.formattedFreeMovement();
        String currentLeaveTurns = rules.formattedLeaveRequiredTurns();

        ActionButton timerRuleButton = ActionButton.builder(
                Component.text("Timer ", NamedTextColor.GOLD, TextDecoration.BOLD)
                    .append(Component.text("(" + currentTimer + ")", NamedTextColor.GRAY))
            )
            .width(220)
            .tooltip(Component.text("Propose a new turn time limit for this combat.", NamedTextColor.GRAY))
            .action(DialogAction.customClick((response, audience) -> {
                if (audience instanceof Player clicker) {
                    openTimerRuleProposalDialog(clicker, actor, session, expectedTurn, null, null);
                }
            }, clickOptions))
            .build();

        ActionButton freeMovementRuleButton = ActionButton.builder(
                Component.text("Free Movement ", NamedTextColor.AQUA, TextDecoration.BOLD)
                    .append(Component.text("(" + currentFreeMovement + ")", rules.freeMovement() ? NamedTextColor.GREEN : NamedTextColor.GRAY))
            )
            .width(220)
            .tooltip(Component.text("Vote to allow or restrict moving freely regardless of whose turn it is.", NamedTextColor.GRAY))
            .action(DialogAction.customClick((response, audience) -> {
                if (audience instanceof Player clicker) {
                    openFreeMovementRuleProposalDialog(clicker, actor, session, expectedTurn);
                }
            }, clickOptions))
            .build();

        ActionButton leaveTurnsRuleButton = ActionButton.builder(
                Component.text("Leave Turns ", NamedTextColor.GREEN, TextDecoration.BOLD)
                    .append(Component.text("(" + currentLeaveTurns + ")", NamedTextColor.GRAY))
            )
            .width(220)
            .tooltip(Component.text("Vote to change how many consecutive peaceful turns (0-10) are required to leave combat.", NamedTextColor.GRAY))
            .action(DialogAction.customClick((response, audience) -> {
                if (audience instanceof Player clicker) {
                    openLeaveTurnsRuleProposalDialog(clicker, actor, session, expectedTurn, null, null);
                }
            }, clickOptions))
            .build();

        ActionButton backButton = ActionButton.builder(Component.text("Back", NamedTextColor.GRAY))
            .action(DialogAction.customClick((response, audience) -> {
                if (audience instanceof Player clicker) {
                    openActionsMenu(clicker, actor, session, true);
                }
            }, clickOptions))
            .build();

        Dialog dialog = Dialog.create(factory -> factory.empty()
            .base(DialogBase.builder(Component.text("Vote Combat Rule", NamedTextColor.LIGHT_PURPLE, TextDecoration.BOLD))
                .body(List.of(DialogBody.plainMessage(
                    Component.text("Select a combat rule to vote on changing:", NamedTextColor.GRAY)
                )))
                .canCloseWithEscape(true)
                .pause(false)
                .afterAction(DialogBase.DialogAfterAction.NONE)
                .build())
            .type(DialogType.multiAction(List.of(timerRuleButton, freeMovementRuleButton, leaveTurnsRuleButton))
                .columns(1)
                .exitAction(backButton)
                .build())
        );

        viewer.showDialog(dialog);
    }

    private void openFreeMovementRuleProposalDialog(
        @NotNull Player viewer,
        @NotNull Combatant actor,
        @NotNull CombatSession session,
        int expectedTurn
    ) {
        if (!validateCanStartVote(viewer, actor, session, expectedTurn)) {
            viewer.closeDialog();
            return;
        }

        ClickCallback.Options clickOptions = oneShotOptions();
        boolean currentlyFree = session.rules().freeMovement();
        boolean proposedFree = !currentlyFree;

        List<DialogBody> bodyEntries = List.of(
            DialogBody.plainMessage(
                Component.text("Current setting: ", NamedTextColor.GRAY)
                    .append(Component.text(CombatRules.formatFreeMovement(currentlyFree), currentlyFree ? NamedTextColor.GREEN : NamedTextColor.YELLOW))
            ),
            DialogBody.plainMessage(Component.text(
                proposedFree
                    ? "Propose allowing everyone in this combat to move freely regardless of whose turn it is?"
                    : "Propose restricting movement back to only the combatant whose turn it is?",
                NamedTextColor.WHITE
            ))
        );

        ActionButton proposeButton = ActionButton.builder(Component.text("Start Vote", NamedTextColor.GREEN, TextDecoration.BOLD))
            .tooltip(Component.text(
                proposedFree ? "Start a vote to enable Free Movement." : "Start a vote to disable Free Movement.",
                NamedTextColor.GREEN
            ))
            .action(DialogAction.customClick((response, audience) -> {
                if (!(audience instanceof Player clicker)) {
                    return;
                }
                clicker.closeDialog();
                if (!validateCanStartVote(clicker, actor, session, expectedTurn)) {
                    return;
                }
                if (session.rules().freeMovement() == proposedFree) {
                    clicker.sendMessage(Component.text(
                        "Free Movement is already " + CombatRules.formatFreeMovement(proposedFree) + ".",
                        NamedTextColor.YELLOW
                    ));
                    return;
                }
                CombatManager.VoteStartResult result = combatManager.startVote(
                    session,
                    actor,
                    new CombatVote.Proposal.ChangeFreeMovement(proposedFree)
                );
                if (result.status() == CombatManager.VoteStartStatus.VOTE_IN_PROGRESS && result.vote() != null) {
                    sendVoteInProgressMessage(clicker, result.vote());
                }
            }, clickOptions))
            .build();

        ActionButton backButton = ActionButton.builder(Component.text("Back", NamedTextColor.GRAY))
            .action(DialogAction.customClick((response, audience) -> {
                if (audience instanceof Player clicker) {
                    openCombatRulePickerDialog(clicker, actor, session, expectedTurn);
                }
            }, clickOptions))
            .build();

        Dialog dialog = Dialog.create(factory -> factory.empty()
            .base(DialogBase.builder(Component.text("Vote: Free Movement", NamedTextColor.AQUA, TextDecoration.BOLD))
                .body(bodyEntries)
                .canCloseWithEscape(true)
                .pause(false)
                .afterAction(DialogBase.DialogAfterAction.NONE)
                .build())
            .type(DialogType.confirmation(proposeButton, backButton))
        );

        viewer.showDialog(dialog);
    }

    private void openLeaveTurnsRuleProposalDialog(
        @NotNull Player viewer,
        @NotNull Combatant actor,
        @NotNull CombatSession session,
        int expectedTurn,
        @Nullable Integer previousSelection,
        @Nullable String errorMessage
    ) {
        if (!validateCanStartVote(viewer, actor, session, expectedTurn)) {
            viewer.closeDialog();
            return;
        }

        ClickCallback.Options clickOptions = oneShotOptions();
        int currentTurns = session.rules().leaveRequiredTurns();
        int initialTurns = previousSelection != null ? CombatRules.clampLeaveTurns(previousSelection) : currentTurns;

        List<DialogBody> bodyEntries = new ArrayList<>();
        bodyEntries.add(DialogBody.plainMessage(
            Component.text("Current leave turns: ", NamedTextColor.GRAY)
                .append(Component.text(CombatRules.formatLeaveRequiredTurns(currentTurns), NamedTextColor.GREEN))
        ));
        bodyEntries.add(DialogBody.plainMessage(
            Component.text("Choose 0-10 consecutive turns without attacking or being attacked to leave combat.", NamedTextColor.DARK_GRAY)
        ));
        if (errorMessage != null) {
            bodyEntries.add(DialogBody.plainMessage(Component.text(errorMessage, NamedTextColor.RED)));
        }

        DialogInput turnsSlider = DialogInput.numberRange(
                LEAVE_TURNS_INPUT_KEY,
                Component.text("Turns Until Leave", NamedTextColor.WHITE),
                CombatRules.MIN_LEAVE_REQUIRED_TURNS,
                CombatRules.MAX_LEAVE_REQUIRED_TURNS
            )
            .width(220)
            .labelFormat("options.generic_value")
            .initial((float) initialTurns)
            .step(1.0f)
            .build();

        ActionButton proposeButton = ActionButton.builder(Component.text("Start Vote", NamedTextColor.GREEN, TextDecoration.BOLD))
            .tooltip(Component.text("Propose this leave-turns rule change.", NamedTextColor.GREEN))
            .action(DialogAction.customClick((response, audience) -> {
                if (!(audience instanceof Player clicker)) {
                    return;
                }
                if (!validateCanStartVote(clicker, actor, session, expectedTurn)) {
                    clicker.closeDialog();
                    return;
                }

                Float raw = response.getFloat(LEAVE_TURNS_INPUT_KEY);
                if (raw == null || !Float.isFinite(raw)) {
                    openLeaveTurnsRuleProposalDialog(
                        clicker,
                        actor,
                        session,
                        expectedTurn,
                        currentTurns,
                        "Please choose a value between " + CombatRules.MIN_LEAVE_REQUIRED_TURNS
                            + " and " + CombatRules.MAX_LEAVE_REQUIRED_TURNS + "."
                    );
                    return;
                }

                int selectedTurns = CombatRules.clampLeaveTurns(Math.round(raw));
                if (selectedTurns == session.rules().leaveRequiredTurns()) {
                    openLeaveTurnsRuleProposalDialog(
                        clicker,
                        actor,
                        session,
                        expectedTurn,
                        selectedTurns,
                        "Leave turns is already set to " + CombatRules.formatLeaveRequiredTurns(selectedTurns) + "."
                    );
                    return;
                }

                CombatManager.VoteStartResult result = combatManager.startVote(
                    session,
                    actor,
                    new CombatVote.Proposal.ChangeLeaveTurns(selectedTurns)
                );
                clicker.closeDialog();
                if (result.status() == CombatManager.VoteStartStatus.VOTE_IN_PROGRESS && result.vote() != null) {
                    sendVoteInProgressMessage(clicker, result.vote());
                }
            }, clickOptions))
            .build();

        ActionButton backButton = ActionButton.builder(Component.text("Back", NamedTextColor.GRAY))
            .action(DialogAction.customClick((response, audience) -> {
                if (audience instanceof Player clicker) {
                    openCombatRulePickerDialog(clicker, actor, session, expectedTurn);
                }
            }, clickOptions))
            .build();

        Dialog dialog = Dialog.create(factory -> factory.empty()
            .base(DialogBase.builder(Component.text("Vote: Leave Turns", NamedTextColor.GREEN, TextDecoration.BOLD))
                .body(bodyEntries)
                .inputs(List.of(turnsSlider))
                .canCloseWithEscape(true)
                .pause(false)
                .afterAction(DialogBase.DialogAfterAction.NONE)
                .build())
            .type(DialogType.confirmation(proposeButton, backButton))
        );

        viewer.showDialog(dialog);
    }

    private void openTimerRuleProposalDialog(
        @NotNull Player viewer,
        @NotNull Combatant actor,
        @NotNull CombatSession session,
        int expectedTurn,
        @Nullable String previousInput,
        @Nullable String errorMessage
    ) {
        if (!validateCanStartVote(viewer, actor, session, expectedTurn)) {
            viewer.closeDialog();
            return;
        }

        ClickCallback.Options clickOptions = oneShotOptions();
        int currentSeconds = session.rules().turnTimeLimitSeconds();
        String initialValue = previousInput != null
            ? previousInput
            : (currentSeconds > 0 ? TurnQueueBossBar.formatDuration(currentSeconds) : "off");

        List<DialogBody> bodyEntries = new ArrayList<>();
        bodyEntries.add(DialogBody.plainMessage(
            Component.text("Current turn timer: ", NamedTextColor.GRAY)
                .append(Component.text(CombatRules.formatLimit(currentSeconds), NamedTextColor.GOLD))
        ));
        bodyEntries.add(DialogBody.plainMessage(
            Component.text("Format examples: 30s, 2m, 1m 30s, 1h, or off", NamedTextColor.DARK_GRAY)
        ));
        if (errorMessage != null) {
            bodyEntries.add(DialogBody.plainMessage(Component.text(errorMessage, NamedTextColor.RED)));
        }

        DialogInput durationInput = DialogInput.text(
                DURATION_INPUT_KEY,
                Component.text("New Timer Duration", NamedTextColor.WHITE)
            )
            .width(220)
            .initial(initialValue)
            .maxLength(32)
            .build();

        ActionButton proposeButton = ActionButton.builder(Component.text("Start Vote", NamedTextColor.GREEN, TextDecoration.BOLD))
            .tooltip(Component.text("Propose this timer rule change.", NamedTextColor.GREEN))
            .action(DialogAction.customClick((response, audience) -> {
                if (!(audience instanceof Player clicker)) {
                    return;
                }
                if (!validateCanStartVote(clicker, actor, session, expectedTurn)) {
                    clicker.closeDialog();
                    return;
                }

                String raw = response.getText(DURATION_INPUT_KEY);
                Integer parsedSeconds = CombatRules.parseDurationSeconds(raw);
                if (parsedSeconds == null) {
                    openTimerRuleProposalDialog(
                        clicker,
                        actor,
                        session,
                        expectedTurn,
                        raw,
                        "Invalid duration. Use formats like 30s, 5m, 1h 30m, 120, or off."
                    );
                    return;
                }

                if (parsedSeconds == session.rules().turnTimeLimitSeconds()) {
                    openTimerRuleProposalDialog(
                        clicker,
                        actor,
                        session,
                        expectedTurn,
                        raw,
                        "Turn timer is already set to " + CombatRules.formatLimit(parsedSeconds) + "."
                    );
                    return;
                }

                CombatManager.VoteStartResult result = combatManager.startVote(
                    session,
                    actor,
                    new CombatVote.Proposal.ChangeTimer(parsedSeconds)
                );
                clicker.closeDialog();
                if (result.status() == CombatManager.VoteStartStatus.VOTE_IN_PROGRESS && result.vote() != null) {
                    sendVoteInProgressMessage(clicker, result.vote());
                }
            }, clickOptions))
            .build();

        ActionButton backButton = ActionButton.builder(Component.text("Back", NamedTextColor.GRAY))
            .action(DialogAction.customClick((response, audience) -> {
                if (audience instanceof Player clicker) {
                    openCombatRulePickerDialog(clicker, actor, session, expectedTurn);
                }
            }, clickOptions))
            .build();

        Dialog dialog = Dialog.create(factory -> factory.empty()
            .base(DialogBase.builder(Component.text("Vote: Change Timer", NamedTextColor.GOLD, TextDecoration.BOLD))
                .body(bodyEntries)
                .inputs(List.of(durationInput))
                .canCloseWithEscape(true)
                .pause(false)
                .afterAction(DialogBase.DialogAfterAction.NONE)
                .build())
            .type(DialogType.confirmation(proposeButton, backButton))
        );

        viewer.showDialog(dialog);
    }

    private void openVotingsDialog(
        @NotNull Player viewer,
        @NotNull Combatant actor,
        @NotNull CombatSession session
    ) {
        if (!validateInSession(viewer, actor, session)) {
            viewer.closeDialog();
            return;
        }

        ClickCallback.Options clickOptions = oneShotOptions();
        boolean controllingSelf = actor.id().equals(viewer.getUniqueId());
        Component title = controllingSelf
            ? Component.text("Current Votings", NamedTextColor.AQUA, TextDecoration.BOLD)
            : Component.text("Votings (" + actor.displayName() + ")", NamedTextColor.AQUA, TextDecoration.BOLD);

        ActionButton backButton = ActionButton.builder(Component.text("Back", NamedTextColor.GRAY))
            .action(DialogAction.customClick((response, audience) -> {
                if (audience instanceof Player clicker) {
                    openActionsMenu(clicker, actor, session, true);
                }
            }, clickOptions))
            .build();

        Collection<CombatVote> votes = session.activeVotes();
        if (votes.isEmpty()) {
            Dialog emptyDialog = Dialog.create(factory -> factory.empty()
                .base(DialogBase.builder(title)
                    .body(List.of(DialogBody.plainMessage(
                        Component.text("There are no active votings right now.", NamedTextColor.GRAY)
                    )))
                    .canCloseWithEscape(true)
                    .pause(false)
                    .afterAction(DialogBase.DialogAfterAction.NONE)
                    .build())
                .type(DialogType.notice(backButton))
            );
            viewer.showDialog(emptyDialog);
            return;
        }

        int required = CombatVote.requiredYes(session.participantCount());
        List<ActionButton> voteButtons = new ArrayList<>(votes.size());

        for (CombatVote vote : votes) {
            Component ballotTag;
            if (vote.isProposer(actor.id())) {
                ballotTag = Component.text(" [Proposer]", NamedTextColor.GOLD);
            } else {
                Boolean actorBallot = vote.ballotOf(actor.id());
                if (Boolean.TRUE.equals(actorBallot)) {
                    ballotTag = Component.text(" [Yes]", NamedTextColor.GREEN);
                } else if (Boolean.FALSE.equals(actorBallot)) {
                    ballotTag = Component.text(" [No]", NamedTextColor.RED);
                } else {
                    ballotTag = Component.text(" [Unvoted]", NamedTextColor.YELLOW);
                }
            }

            Component label = Component.text(vote.proposal().shortTitle(), NamedTextColor.WHITE, TextDecoration.BOLD)
                .append(Component.text(" (" + vote.yesCount() + "/" + required + ")", NamedTextColor.GRAY))
                .append(ballotTag);

            Component tooltip = Component.text("Proposed by " + vote.proposerName(), NamedTextColor.GRAY)
                .appendNewline()
                .append(Component.text("Yes: " + vote.yesCount() + " | No: " + vote.noCount() + " | Needs: " + required, NamedTextColor.AQUA));

            UUID voteId = vote.id();
            voteButtons.add(ActionButton.builder(label)
                .width(240)
                .tooltip(tooltip)
                .action(DialogAction.customClick((response, audience) -> {
                    if (audience instanceof Player clicker) {
                        openVoteDetailDialog(clicker, actor, session, voteId);
                    }
                }, clickOptions))
                .build());
        }

        Dialog listDialog = Dialog.create(factory -> factory.empty()
            .base(DialogBase.builder(title)
                .body(List.of(DialogBody.plainMessage(
                    Component.text("Select a voting to cast or update your vote:", NamedTextColor.GRAY)
                )))
                .canCloseWithEscape(true)
                .pause(false)
                .afterAction(DialogBase.DialogAfterAction.NONE)
                .build())
            .type(DialogType.multiAction(voteButtons)
                .columns(1)
                .exitAction(backButton)
                .build())
        );

        viewer.showDialog(listDialog);
    }

    private void openVoteDetailDialog(
        @NotNull Player viewer,
        @NotNull Combatant actor,
        @NotNull CombatSession session,
        @NotNull UUID voteId
    ) {
        if (!validateInSession(viewer, actor, session)) {
            viewer.closeDialog();
            return;
        }

        CombatVote vote = session.findVote(voteId);
        if (vote == null) {
            viewer.sendMessage(Component.text("That vote is no longer active.", NamedTextColor.YELLOW));
            openVotingsDialog(viewer, actor, session);
            return;
        }

        ClickCallback.Options clickOptions = oneShotOptions();
        int required = CombatVote.requiredYes(session.participantCount());
        boolean isProposer = vote.isProposer(actor.id());
        boolean controllingSelf = actor.id().equals(viewer.getUniqueId());

        ActionButton backButton = ActionButton.builder(Component.text("Back", NamedTextColor.GRAY))
            .action(DialogAction.customClick((response, audience) -> {
                if (audience instanceof Player clicker) {
                    openVotingsDialog(clicker, actor, session);
                }
            }, clickOptions))
            .build();

        if (isProposer) {
            List<DialogBody> proposerBody = List.of(
                DialogBody.plainMessage(Component.text(vote.proposal().description(), NamedTextColor.WHITE, TextDecoration.BOLD)),
                DialogBody.plainMessage(
                    Component.text("Yes: ", NamedTextColor.GREEN)
                        .append(Component.text(vote.yesCount() + "/" + required, NamedTextColor.WHITE))
                        .append(Component.text(" (all other combatants must vote Yes)", NamedTextColor.GRAY))
                ),
                DialogBody.plainMessage(Component.text(
                    (controllingSelf ? "You" : actor.displayName())
                        + " started this vote and cannot vote on it. Ending "
                        + (controllingSelf ? "your" : "their")
                        + " turn will interrupt this vote.",
                    NamedTextColor.YELLOW
                ))
            );

            Dialog proposerDialog = Dialog.create(factory -> factory.empty()
                .base(DialogBase.builder(Component.text("Vote: " + vote.proposal().shortTitle(), NamedTextColor.AQUA, TextDecoration.BOLD))
                    .body(proposerBody)
                    .canCloseWithEscape(true)
                    .pause(false)
                    .afterAction(DialogBase.DialogAfterAction.NONE)
                    .build())
                .type(DialogType.notice(backButton))
            );

            viewer.showDialog(proposerDialog);
            return;
        }

        Boolean currentBallot = vote.ballotOf(actor.id());
        Component ballotDisplay;
        if (Boolean.TRUE.equals(currentBallot)) {
            ballotDisplay = Component.text("Yes", NamedTextColor.GREEN, TextDecoration.BOLD);
        } else if (Boolean.FALSE.equals(currentBallot)) {
            ballotDisplay = Component.text("No", NamedTextColor.RED, TextDecoration.BOLD);
        } else {
            ballotDisplay = Component.text("Not voted yet", NamedTextColor.YELLOW);
        }

        List<DialogBody> body = List.of(
            DialogBody.plainMessage(Component.text(vote.proposal().description(), NamedTextColor.WHITE, TextDecoration.BOLD)),
            DialogBody.plainMessage(
                Component.text("Proposed by: ", NamedTextColor.GRAY)
                    .append(Component.text(vote.proposerName(), NamedTextColor.YELLOW))
            ),
            DialogBody.plainMessage(
                Component.text("Yes: ", NamedTextColor.GREEN)
                    .append(Component.text(vote.yesCount() + "/" + required, NamedTextColor.WHITE))
                    .append(Component.text("   |   No: ", NamedTextColor.RED))
                    .append(Component.text(String.valueOf(vote.noCount()), NamedTextColor.WHITE))
            ),
            DialogBody.plainMessage(
                Component.text((controllingSelf ? "Your vote: " : actor.displayName() + "'s vote: "), NamedTextColor.GRAY)
                    .append(ballotDisplay)
            )
        );

        ActionButton yesButton = ActionButton.builder(Component.text("Vote Yes", NamedTextColor.GREEN, TextDecoration.BOLD))
            .width(110)
            .action(DialogAction.customClick((response, audience) -> {
                if (!(audience instanceof Player clicker)) {
                    return;
                }
                handleCastVote(clicker, actor, session, voteId, true);
            }, clickOptions))
            .build();

        ActionButton noButton = ActionButton.builder(Component.text("Vote No", NamedTextColor.RED, TextDecoration.BOLD))
            .width(110)
            .action(DialogAction.customClick((response, audience) -> {
                if (!(audience instanceof Player clicker)) {
                    return;
                }
                handleCastVote(clicker, actor, session, voteId, false);
            }, clickOptions))
            .build();

        Dialog detailDialog = Dialog.create(factory -> factory.empty()
            .base(DialogBase.builder(Component.text("Vote: " + vote.proposal().shortTitle(), NamedTextColor.AQUA, TextDecoration.BOLD))
                .body(body)
                .canCloseWithEscape(true)
                .pause(false)
                .afterAction(DialogBase.DialogAfterAction.NONE)
                .build())
            .type(DialogType.multiAction(List.of(yesButton, noButton))
                .columns(2)
                .exitAction(backButton)
                .build())
        );

        viewer.showDialog(detailDialog);
    }

    private void handleCastVote(
        @NotNull Player viewer,
        @NotNull Combatant actor,
        @NotNull CombatSession session,
        @NotNull UUID voteId,
        boolean approve
    ) {
        if (!validateInSession(viewer, actor, session)) {
            viewer.closeDialog();
            return;
        }
        if (session.findVote(voteId) == null) {
            viewer.sendMessage(Component.text("That vote is no longer active.", NamedTextColor.YELLOW));
            openVotingsDialog(viewer, actor, session);
            return;
        }

        CombatVote.Outcome outcome = combatManager.castVote(session, actor, voteId, approve);
        if (!combatManager.isSessionActive(session)) {
            viewer.closeDialog();
            return;
        }
        if (outcome == CombatVote.Outcome.OPEN) {
            openVotingsDialog(viewer, actor, session);
        } else if (session.activeVoteCount() > 0) {
            openVotingsDialog(viewer, actor, session);
        } else {
            viewer.closeDialog();
        }
    }

    private void commitPunch(
        @NotNull Player viewer,
        @NotNull Combatant actor,
        @NotNull Combatant target,
        @NotNull BodyPart bodyPart,
        @NotNull CombatSession session
    ) {
        if (!target.isAvailable()) {
            viewer.sendMessage(Component.text(target.displayName() + " is no longer available.", NamedTextColor.RED));
            return;
        }

        double reach = punchReachBlocks();
        Double distance = actor.distanceTo(target);
        if (distance == null || distance > reach) {
            viewer.sendMessage(Component.text(
                String.format(Locale.ROOT, "%s is out of reach (max %.1f blocks).", target.displayName(), reach),
                NamedTextColor.RED
            ));
            return;
        }

        combatManager.performPunch(viewer, session, actor, target, bodyPart);
    }

    private boolean validateInSession(
        @NotNull Player viewer,
        @NotNull Combatant actor,
        @NotNull CombatSession session
    ) {
        if (!combatManager.isSessionActive(session) || !session.contains(actor.id())) {
            viewer.sendMessage(Component.text("Combat has already ended.", NamedTextColor.RED));
            return false;
        }
        return true;
    }

    private boolean validateTurn(
        @NotNull Player viewer,
        @NotNull Combatant actor,
        @NotNull CombatSession session,
        int expectedTurn
    ) {
        if (!validateInSession(viewer, actor, session)) {
            return false;
        }
        if (session.turnNumber() != expectedTurn || !session.isCurrentTurn(actor.id())) {
            boolean self = actor.id().equals(viewer.getUniqueId());
            viewer.sendMessage(Component.text(
                self ? "It is not your turn!" : "It is not " + actor.displayName() + "'s turn!",
                NamedTextColor.RED
            ));
            return false;
        }
        if (session.isActionResolving()) {
            viewer.sendMessage(Component.text(
                "Finish your current action before starting another.",
                NamedTextColor.YELLOW
            ));
            return false;
        }
        if (!combatManager.isWithinTurnMovementArea(session, actor)) {
            boolean self = actor.id().equals(viewer.getUniqueId());
            viewer.sendMessage(Component.text(
                self
                    ? "You are outside your movement area! Return to the highlighted zone to take actions."
                    : actor.displayName() + " is outside their movement area!",
                NamedTextColor.RED
            ));
            if (self) {
                combatManager.showMovementAreaHighlight(session, viewer);
            }
            return false;
        }
        return true;
    }

    private boolean validateCanStartVote(
        @NotNull Player viewer,
        @NotNull Combatant actor,
        @NotNull CombatSession session,
        int expectedTurn
    ) {
        if (!validateTurn(viewer, actor, session, expectedTurn)) {
            return false;
        }
        CombatVote activeVote = session.activeVote();
        if (activeVote != null) {
            sendVoteInProgressMessage(viewer, activeVote);
            return false;
        }
        return true;
    }

    private static void sendVoteInProgressMessage(@NotNull Player viewer, @NotNull CombatVote activeVote) {
        viewer.sendMessage(Component.text(
            "A voting is already in progress (" + activeVote.proposal().shortTitle()
                + "). Wait until it concludes before starting another.",
            NamedTextColor.RED
        ));
    }

    private static @NotNull Component actionTooltip(
        boolean isActorsTurn,
        boolean inMovementArea,
        boolean controllingSelf,
        @NotNull Combatant actor,
        @NotNull String enabledText
    ) {
        if (!isActorsTurn) {
            return Component.text(
                "Wait until it is " + (controllingSelf ? "your" : actor.displayName() + "'s") + " turn.",
                NamedTextColor.RED
            );
        }
        if (!inMovementArea) {
            return Component.text(
                controllingSelf
                    ? "Return to your highlighted movement area to take actions."
                    : actor.displayName() + " must return to their movement area to take actions.",
                NamedTextColor.RED
            );
        }
        return Component.text(enabledText, NamedTextColor.GRAY);
    }

    private static @NotNull Component leaveTooltip(
        boolean isActorsTurn,
        boolean inMovementArea,
        int peacefulTurns,
        int requiredLeaveTurns,
        boolean leaveUnlocked,
        boolean controllingSelf,
        @NotNull Combatant actor
    ) {
        if (!isActorsTurn) {
            String waitText = "Wait until it is " + (controllingSelf ? "your" : actor.displayName() + "'s") + " turn.";
            if (leaveUnlocked) {
                return Component.text("Leave is ready. " + waitText, NamedTextColor.RED);
            }
            if (peacefulTurns < 0) {
                return Component.text(
                    "First turn after joining will be skipped (" + peacefulTurns + "/"
                        + requiredLeaveTurns + "). Leave progress starts after that turn.",
                    NamedTextColor.RED
                );
            }
            return Component.text(
                "Leave progress: " + peacefulTurns + "/" + requiredLeaveTurns
                    + " consecutive peaceful turns. " + waitText,
                NamedTextColor.RED
            );
        }

        if (!inMovementArea) {
            return Component.text(
                controllingSelf
                    ? "Return to your highlighted movement area to take actions."
                    : actor.displayName() + " must return to their movement area to take actions.",
                NamedTextColor.RED
            );
        }

        if (leaveUnlocked) {
            if (requiredLeaveTurns == 0) {
                return Component.text("Leave combat immediately.", NamedTextColor.GREEN);
            }
            return Component.text(
                "Leave combat immediately (you have gone " + CombatRules.formatLeaveRequiredTurns(requiredLeaveTurns)
                    + " without attacking or being attacked).",
                NamedTextColor.GREEN
            );
        }
        return Component.text(
            "Locked: go " + CombatRules.formatLeaveRequiredTurns(requiredLeaveTurns)
                + " without attacking or being attacked to leave ("
                + peacefulTurns + "/" + requiredLeaveTurns + ").",
            NamedTextColor.RED
        );
    }

    private static @NotNull Component voteStartTooltip(
        boolean isActorsTurn,
        boolean inMovementArea,
        boolean hasActiveVote,
        boolean controllingSelf,
        @NotNull Combatant actor,
        @NotNull String enabledText
    ) {
        if (!isActorsTurn) {
            return Component.text(
                "Wait until it is " + (controllingSelf ? "your" : actor.displayName() + "'s") + " turn.",
                NamedTextColor.RED
            );
        }
        if (!inMovementArea) {
            return Component.text(
                controllingSelf
                    ? "Return to your highlighted movement area to take actions."
                    : actor.displayName() + " must return to their movement area to take actions.",
                NamedTextColor.RED
            );
        }
        if (hasActiveVote) {
            return Component.text(
                "A voting is already in progress. Wait until it concludes before starting another.",
                NamedTextColor.RED
            );
        }
        return Component.text(enabledText, NamedTextColor.GRAY);
    }

    private static @NotNull ClickCallback.Options oneShotOptions() {
        return ClickCallback.Options.builder()
            .uses(1)
            .lifetime(MENU_LIFETIME)
            .build();
    }
}
