package com.example.combat.session;

import com.example.combat.pack.InvisibleBossBarContributor;
import com.example.combat.pack.TurnQueueHudContributor;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.jetbrains.annotations.NotNull;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Renders an invisible bossbar displaying combatant head icons separated by a 3-pixel gap
 * (1px border + 1px space + 1px border), each framed by a unique two-color gradient 1px border,
 * with the active combatant's head at 2x size (16x16), queued heads at 1x size (8x8),
 * and a scaled-down vanilla {@code minecraft:default} countdown centered below the active head.
 */
public final class TurnQueueBossBar {

    private static final int LOW_TIME_WARNING_SECONDS = 10;

    private static final Component GAP_3PX = TurnQueueHudContributor.space(3);
    private static final Component EXTRA_ADVANCE_8PX = TurnQueueHudContributor.space(8);
    private static final Component SHIFT_LEFT_1PX = TurnQueueHudContributor.space(-1);
    private static final Component ACTIVE_BORDER_RETURN = TurnQueueHudContributor.space(-18);
    private static final Component QUEUED_BORDER_RETURN = TurnQueueHudContributor.space(-10);

    private final BossBar bossBar;

    public TurnQueueBossBar() {
        this.bossBar = BossBar.bossBar(
            Component.empty(),
            0.0f,
            InvisibleBossBarContributor.INVISIBLE_COLOR,
            InvisibleBossBarContributor.INVISIBLE_OVERLAY
        );
    }

    public @NotNull BossBar bossBar() {
        return bossBar;
    }

    public void update(
        @NotNull List<Combatant> turnQueue,
        @NotNull Map<UUID, BorderColorPalette.BorderGradient> borderGradients,
        int remainingSeconds
    ) {
        TextComponent.Builder builder = Component.text();
        int combatantCount = turnQueue.size();

        for (int i = 0; i < combatantCount; i++) {
            if (i > 0) {
                builder.append(GAP_3PX);
            }

            Combatant combatant = turnQueue.get(i);
            BorderColorPalette.BorderGradient gradient = borderGradients.get(combatant.id());
            if (gradient != null) {
                appendBorderFrame(builder, gradient, i == 0);
            }

            Component head = combatant.headComponent()
                .shadowColor(ShadowColor.none())
                .decoration(TextDecoration.BOLD, false)
                .decoration(TextDecoration.ITALIC, false);

            if (i == 0) {
                builder.append(head.color(TurnQueueHudContributor.ACTIVE_HEAD_COLOR))
                    .append(EXTRA_ADVANCE_8PX);

                if (remainingSeconds >= 0) {
                    appendCenteredTimerBelowActiveHead(builder, combatantCount, remainingSeconds);
                }
            } else {
                builder.append(head.color(TurnQueueHudContributor.QUEUED_HEAD_COLOR));
            }
        }
        bossBar.name(builder.build());
    }

    public void showToAll(@NotNull Collection<Combatant> participants) {
        for (Combatant participant : participants) {
            participant.showBossBar(bossBar);
        }
    }

    public void hideFromAll(@NotNull Collection<Combatant> participants) {
        for (Combatant participant : participants) {
            participant.hideBossBar(bossBar);
        }
    }

    public static @NotNull String formatDuration(int totalSeconds) {
        int clamped = Math.max(0, totalSeconds);
        int hours = clamped / 3600;
        int minutes = (clamped % 3600) / 60;
        int seconds = clamped % 60;

        if (hours > 0) {
            return hours + "h " + minutes + "m " + seconds + "s";
        }
        if (minutes > 0) {
            return minutes + "m " + seconds + "s";
        }
        return seconds + "s";
    }

    private static void appendBorderFrame(
        @NotNull TextComponent.Builder builder,
        @NotNull BorderColorPalette.BorderGradient gradient,
        boolean activeHead
    ) {
        Component frame = Component.text(
                activeHead ? TurnQueueHudContributor.ACTIVE_BORDER_GLYPH : TurnQueueHudContributor.QUEUED_BORDER_GLYPH,
                TurnQueueHudContributor.borderGradientColor(gradient)
            )
            .font(TurnQueueHudContributor.BORDER_FONT)
            .shadowColor(ShadowColor.none())
            .decoration(TextDecoration.BOLD, false)
            .decoration(TextDecoration.ITALIC, false);

        // Shift left 1px so the outer border wraps [x-1..x+size+1], then return cursor to exact head start x (net advance = 0).
        builder.append(SHIFT_LEFT_1PX)
            .append(frame)
            .append(activeHead ? ACTIVE_BORDER_RETURN : QUEUED_BORDER_RETURN);
    }

    private static void appendCenteredTimerBelowActiveHead(
        @NotNull TextComponent.Builder builder,
        int combatantCount,
        int remainingSeconds
    ) {
        String text = formatDuration(remainingSeconds);
        int textWidth = TurnQueueHudContributor.measureDefaultTimerWidth(text);
        int halfInk = (textWidth - 1) / 2;

        // Cursor is currently at textX + 16 (right edge of 16x16 active head; head center is textX + 8).
        // Center the normal minecraft:default text at textX + 8, let text.vsh scale it cleanly to an exact
        // integer screen-pixel size and move it to Y=20 (1px below the active head's 1px border), then return to textX + 16.
        int shiftBefore = -(8 + halfInk);
        int shiftAfter = -shiftBefore - textWidth;

        boolean lowTime = remainingSeconds <= LOW_TIME_WARNING_SECONDS;
        TextColor textColor = TurnQueueHudContributor.timerTextColor(combatantCount, lowTime);
        ShadowColor shadowColor = TurnQueueHudContributor.timerShadowColor(combatantCount, lowTime);

        Component timerComponent = Component.text(text, textColor)
            .font(TurnQueueHudContributor.DEFAULT_FONT)
            .shadowColor(shadowColor)
            .decoration(TextDecoration.BOLD, false)
            .decoration(TextDecoration.ITALIC, false);

        builder.append(TurnQueueHudContributor.space(shiftBefore))
            .append(timerComponent)
            .append(TurnQueueHudContributor.space(shiftAfter));
    }
}
