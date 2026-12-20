package com.example.combat.action;

import com.example.combat.condition.BodyPart;
import com.example.combat.condition.ConditionInstance;
import com.example.combat.condition.ConditionManager;
import com.example.combat.condition.ConditionRegistry;
import com.example.combat.condition.ConditionType;
import com.example.combat.pack.BodyDollContributor;
import com.example.combat.pack.TurnQueueHudContributor;
import com.example.combat.session.CombatManager;
import com.example.combat.session.Combatant;
import io.papermc.paper.connection.PlayerGameConnection;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.event.player.PlayerCustomClickEvent;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.nbt.api.BinaryTagHolder;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.jetbrains.annotations.NotNull;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Renders an interactive 2.5D anatomical body-part targeting dialog inside a native Paper
 * {@link Dialog} using the target's live 64x64 player skin texture (both base and 2nd layer),
 * dynamically choosing one of 8 viewing octants ({@code 0, pi/4, pi/2, 3pi/4, pi, 5pi/4, 3pi/2, 7pi/4})
 * from the attacker's position relative to the target's facing yaw and hiding occluded body parts.
 */
@SuppressWarnings("UnstableApiUsage")
public final class BodyPartPickerDialog implements Listener {

    private static final Key BODY_PART_CLICK_KEY = Key.key("combat", "body_part_pick");
    private static final Duration PICK_LIFETIME = Duration.ofMinutes(2);
    private static final int PLAYER_HEAD_ADVANCE = 8;

    private final Map<UUID, PendingPick> pendingPicks = new HashMap<>();

    public void open(
        @NotNull Player viewer,
        @NotNull Combatant actor,
        @NotNull Combatant target,
        @NotNull ConditionManager conditionManager,
        @NotNull BiConsumer<Player, BodyPart> onSelect,
        @NotNull Consumer<Player> onBack
    ) {
        BodyDollLayout.ViewAngle angle = BodyDollLayout.resolveViewAngle(actor.location(), target.location());
        String token = UUID.randomUUID().toString();
        pendingPicks.put(viewer.getUniqueId(), new PendingPick(
            token,
            angle,
            Instant.now().plus(PICK_LIFETIME),
            onSelect
        ));

        Component dollBody = buildDollBodyComponent(target, angle, token, conditionManager);

        ClickCallback.Options backOptions = ClickCallback.Options.builder()
            .uses(1)
            .lifetime(PICK_LIFETIME)
            .build();
        ActionButton backButton = ActionButton.builder(Component.text("Back", NamedTextColor.GRAY))
            .width(120)
            .action(DialogAction.customClick((response, audience) -> {
                if (audience instanceof Player clicker) {
                    pendingPicks.remove(clicker.getUniqueId());
                    onBack.accept(clicker);
                }
            }, backOptions))
            .build();

        Component title = Component.text("Punch — Aim at " + target.displayName(), NamedTextColor.GOLD, TextDecoration.BOLD);

        Dialog dialog = Dialog.create(factory -> factory.empty()
            .base(DialogBase.builder(title)
                .body(List.of(DialogBody.plainMessage(dollBody, BodyDollLayout.DIALOG_BODY_WIDTH)))
                .canCloseWithEscape(true)
                .pause(false)
                .afterAction(DialogBase.DialogAfterAction.NONE)
                .build())
            .type(DialogType.notice(backButton))
        );

        viewer.showDialog(dialog);
    }

    @EventHandler
    public void onCustomClick(@NotNull PlayerCustomClickEvent event) {
        if (!BODY_PART_CLICK_KEY.equals(event.getIdentifier())) {
            return;
        }
        if (!(event.getCommonConnection() instanceof PlayerGameConnection gameConnection)) {
            return;
        }
        DialogResponseView view = event.getDialogResponseView();
        if (view == null) {
            return;
        }

        String token = view.getText("token");
        String partId = view.getText("part");
        if (token == null || partId == null) {
            return;
        }

        Player clicker = gameConnection.getPlayer();
        PendingPick pick = pendingPicks.get(clicker.getUniqueId());
        if (pick == null || !pick.token().equals(token)) {
            return;
        }
        if (Instant.now().isAfter(pick.expiresAt())) {
            pendingPicks.remove(clicker.getUniqueId());
            return;
        }

        BodyPart part = BodyPart.fromId(partId);
        if (part == null || !BodyDollLayout.isVisible(pick.angle(), part)) {
            return;
        }

        pendingPicks.remove(clicker.getUniqueId());
        clicker.closeDialog();
        pick.onSelect().accept(clicker, part);
    }

    @EventHandler
    public void onQuit(@NotNull PlayerQuitEvent event) {
        pendingPicks.remove(event.getPlayer().getUniqueId());
    }

    private static @NotNull Component buildDollBodyComponent(
        @NotNull Combatant target,
        @NotNull BodyDollLayout.ViewAngle angle,
        @NotNull String token,
        @NotNull ConditionManager conditionManager
    ) {
        boolean slimArms = target.hasSlimArms();
        List<BodyDollLayout.PartBox> visibleParts = BodyDollLayout.partsFor(angle, slimArms);
        Component rawTargetHead = target.headComponent();

        // Precompute hover & click events per visible body part
        Map<BodyPart, Interaction> interactions = new HashMap<>(visibleParts.size());
        for (BodyDollLayout.PartBox box : visibleParts) {
            ConditionInstance<BodyPart> existing = conditionManager.injuryOnBodyPart(target.id(), box.part());
            HoverEvent<Component> hover = HoverEvent.showText(buildPartHoverTooltip(box, existing));
            ClickEvent click = ClickEvent.custom(
                BODY_PART_CLICK_KEY,
                BinaryTagHolder.binaryTagHolder("{\"token\":\"" + token + "\",\"part\":\"" + box.part().id() + "\"}")
            );
            interactions.put(box.part(), new Interaction(hover, click));
        }

        TextComponent.Builder doc = Component.text();

        // Line 0: Compact viewing angle indicator (max ~160px << 272px usable width, guaranteed single line)
        Component line0 = Component.text("View: ", NamedTextColor.GRAY)
            .append(Component.text(angle.displayName(), NamedTextColor.GOLD, TextDecoration.BOLD))
            .append(Component.text(" (" + angle.radiansLabel() + ")", NamedTextColor.GRAY));
        doc.append(line0).appendNewline();

        // Line 1: 9px vertical spacer
        doc.append(invisibleAnchor()).appendNewline();

        // Lines 2..12: 11 anatomical rows (each padded to exact ROW_WIDTH = 160px)
        for (int lineIdx = BodyDollLayout.DOLL_START_LINE; lineIdx <= BodyDollLayout.DOLL_END_LINE; lineIdx++) {
            doc.append(buildDollRow(lineIdx, visibleParts, interactions, rawTargetHead, slimArms));
            doc.appendNewline();
        }

        // Line 13: 9px vertical spacer
        doc.append(invisibleAnchor()).appendNewline();

        // Line 14: Interactive prompt footer
        Component line14 = Component.text("Hover a part to inspect  |  Click to punch", NamedTextColor.GRAY);
        doc.append(line14);

        return doc.build();
    }

    private static @NotNull Component buildDollRow(
        int lineIdx,
        @NotNull List<BodyDollLayout.PartBox> allParts,
        @NotNull Map<BodyPart, Interaction> interactions,
        @NotNull Component rawTargetHead,
        boolean slimArms
    ) {
        List<BodyDollLayout.PartBox> rowParts = new ArrayList<>();
        for (BodyDollLayout.PartBox box : allParts) {
            if (lineIdx >= box.startLine() && lineIdx <= box.endLine()) {
                rowParts.add(box);
            }
        }
        rowParts.sort(Comparator.comparingInt(BodyDollLayout.PartBox::x));

        final int halfRow = BodyDollLayout.ROW_WIDTH / 2; // 80
        TextComponent.Builder row = Component.text();

        // Left 1px invisible anchor at x = -80 (net advance = 1px -> cursor = -79)
        row.append(invisibleAnchor()).append(TurnQueueHudContributor.space(-1));
        int cursor = -halfRow + 1;

        for (BodyDollLayout.PartBox box : rowParts) {
            int gap = box.x() - cursor;
            if (gap != 0) {
                row.append(TurnQueueHudContributor.space(gap));
            }
            cursor = box.x();

            Interaction inter = interactions.get(box.part());

            // On the top row of this body part, draw its UV-remapped 1:1 skin slices (0 net advance, no outlines).
            // Hover/click events live solely on the pixel-exact hitbox glyphs below so PlayerGlyphProvider's
            // unshifted 8x8 CPU bounds never bleed into neighboring touching parts.
            if (lineIdx == box.startLine()) {
                for (BodyDollLayout.SkinSlice slice : box.slices()) {
                    if (slice.offsetX() != 0) {
                        row.append(TurnQueueHudContributor.space(slice.offsetX()));
                    }
                    Component skinQuad = rawTargetHead
                        .color(BodyDollContributor.encodeSkinSliceColor(
                            slimArms,
                            slice.uvId(),
                            slice.sizePreset(),
                            slice.shadeMode()
                        ))
                        .shadowColor(ShadowColor.none())
                        .decoration(TextDecoration.BOLD, false)
                        .decoration(TextDecoration.ITALIC, false);
                    row.append(skinQuad)
                        .append(TurnQueueHudContributor.space(-(slice.offsetX() + PLAYER_HEAD_ADVANCE)));
                }
            }

            // Continuous pixel-exact invisible clickable/hoverable hitbox for this row (net advance = box.width())
            String hitChar = (box.part() == BodyPart.HEAD && lineIdx == box.startLine())
                ? BodyDollContributor.headTopHitboxGlyph(box.width())
                : BodyDollContributor.hitboxGlyph(box.width());
            Component hitbox = Component.text(hitChar, NamedTextColor.WHITE)
                .font(BodyDollContributor.DOLL_FONT)
                .shadowColor(ShadowColor.none())
                .decoration(TextDecoration.BOLD, false)
                .decoration(TextDecoration.ITALIC, false)
                .hoverEvent(inter.hoverEvent())
                .clickEvent(inter.clickEvent());

            row.append(hitbox).append(TurnQueueHudContributor.space(-1));
            cursor += box.width();
        }

        // Pad to right edge +79 and emit right 1px invisible anchor so total row width is strictly 160px
        int trailingGap = (halfRow - 1) - cursor;
        if (trailingGap != 0) {
            row.append(TurnQueueHudContributor.space(trailingGap));
        }
        row.append(invisibleAnchor()).append(TurnQueueHudContributor.space(-1));

        return row.build();
    }

    private static @NotNull Component buildPartHoverTooltip(
        @NotNull BodyDollLayout.PartBox box,
        @org.jetbrains.annotations.Nullable ConditionInstance<BodyPart> existing
    ) {
        BodyPart bodyPart = box.part();
        String titleName = bodyPart.displayName();
        String clickLine = "Click to punch " + bodyPart.inlineName();

        int maxTipW;
        int lineCount;
        TextComponent.Builder headerLine = Component.text()
            .append(Component.text(titleName, NamedTextColor.GOLD, TextDecoration.BOLD));
        List<Component> bodyLines = new ArrayList<>();

        List<ConditionType<?>> stages = ConditionRegistry.BODY_INJURY_TRACK.conditions();
        if (existing != null) {
            String badge = existing.type().baseDisplayName();
            headerLine.append(Component.text(" [", NamedTextColor.DARK_GRAY))
                .append(Component.text(badge, existing.color(), TextDecoration.BOLD))
                .append(Component.text("]", NamedTextColor.DARK_GRAY));

            int line0W = TurnQueueHudContributor.measureTooltipTextWidth(titleName, true)
                + TurnQueueHudContributor.measureTooltipTextWidth(" [", false)
                + TurnQueueHudContributor.measureTooltipTextWidth(badge, true)
                + TurnQueueHudContributor.measureTooltipTextWidth("]", false);
            int line1W = TurnQueueHudContributor.measureTooltipTextWidth("Current: " + existing.displayName(), false);
            maxTipW = Math.max(line0W, line1W);

            bodyLines.add(Component.text("Current: ", NamedTextColor.GRAY).append(existing.displayComponent()));

            int stageIdx = ConditionRegistry.BODY_INJURY_TRACK.indexOf(existing.type());
            if (stageIdx >= 0 && stageIdx < stages.size() - 1) {
                ConditionType<?> nextStage = stages.get(stageIdx + 1);
                String promoHeader = "2d10 >= " + CombatManager.PUNCH_INJURY_DC + " promotes to:";
                String promoTarget = nextStage.baseDisplayName() + " " + bodyPart.inlineName();
                maxTipW = Math.max(maxTipW, TurnQueueHudContributor.measureTooltipTextWidth(promoHeader, false));
                maxTipW = Math.max(maxTipW, TurnQueueHudContributor.measureTooltipTextWidth("  -> " + promoTarget, false));
                bodyLines.add(Component.text(promoHeader, NamedTextColor.GRAY));
                bodyLines.add(Component.text("  -> ", NamedTextColor.DARK_GRAY)
                    .append(Component.text(promoTarget, nextStage.color())));
            } else {
                String maxStageLine = "Already at max Body Injury stage.";
                maxTipW = Math.max(maxTipW, TurnQueueHudContributor.measureTooltipTextWidth(maxStageLine, false));
                bodyLines.add(Component.text(maxStageLine, NamedTextColor.YELLOW));
            }
        } else {
            int line0W = TurnQueueHudContributor.measureTooltipTextWidth(titleName, true);
            int line1W = TurnQueueHudContributor.measureTooltipTextWidth("Status: Uninjured", false);
            String rollHeader = "d20 >= " + CombatManager.PUNCH_HIT_DC + " hits, 2d10 >= " + CombatManager.PUNCH_INJURY_DC + ":";
            String soreTarget = "Sore " + bodyPart.inlineName();
            maxTipW = Math.max(line0W, line1W);
            maxTipW = Math.max(maxTipW, TurnQueueHudContributor.measureTooltipTextWidth(rollHeader, false));
            maxTipW = Math.max(maxTipW, TurnQueueHudContributor.measureTooltipTextWidth("  -> " + soreTarget, false));

            bodyLines.add(Component.text("Status: ", NamedTextColor.GRAY)
                .append(Component.text("Uninjured", NamedTextColor.GREEN)));
            bodyLines.add(Component.text(rollHeader, NamedTextColor.GRAY));
            bodyLines.add(Component.text("  -> ", NamedTextColor.DARK_GRAY)
                .append(Component.text(soreTarget, ConditionRegistry.SORE.color())));
        }

        maxTipW = Math.max(maxTipW, TurnQueueHudContributor.measureTooltipTextWidth(clickLine, false));
        bodyLines.add(Component.text(clickLine, NamedTextColor.YELLOW));
        lineCount = 1 + bodyLines.size();

        // Zero-width pulsating yellow hover wash snapped over exact WxH skin part in text.vsh
        // and clipped pixel-exactly outside the vanilla tooltip box in text.fsh.
        Component zeroWidthWash = BodyDollContributor.zeroWidthHoverWash(
            box.x(),
            box.hoverYSlot(),
            box.hoverSizeId(),
            maxTipW,
            lineCount
        );

        TextComponent.Builder tip = Component.text()
            .append(zeroWidthWash)
            .append(headerLine.build());
        for (Component line : bodyLines) {
            tip.appendNewline().append(line);
        }
        return tip.build();
    }

    private static @NotNull Component invisibleAnchor() {
        return Component.text(BodyDollContributor.rowAnchorGlyph(), NamedTextColor.WHITE)
            .font(BodyDollContributor.DOLL_FONT)
            .shadowColor(ShadowColor.none())
            .decoration(TextDecoration.BOLD, false)
            .decoration(TextDecoration.ITALIC, false);
    }

    private record Interaction(
        @NotNull HoverEvent<Component> hoverEvent,
        @NotNull ClickEvent clickEvent
    ) {
    }

    private record PendingPick(
        @NotNull String token,
        @NotNull BodyDollLayout.ViewAngle angle,
        @NotNull Instant expiresAt,
        @NotNull BiConsumer<Player, BodyPart> onSelect
    ) {
    }
}
