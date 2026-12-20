package com.example.combat.condition;

import com.example.combat.pack.InvisibleBossBarContributor;
import com.example.combat.pack.TurnQueueHudContributor;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Renders a player's active temporary conditions as a crisp, right-aligned HUD list in the
 * bottom-right corner of the screen using an invisible {@link BossBar} anchored by
 * {@code assets/minecraft/shaders/core/text.vsh}.
 *
 * <p>When a player has no active conditions, the BossBar is hidden completely.</p>
 */
public final class ConditionsHud {

    private static final int MAX_SHADER_ROWS = 16; // 4-bit row index (0..15)
    private static final int MAX_CONDITION_LINES_WITH_HEADER = MAX_SHADER_ROWS - 1; // 15
    private static final TextColor HEADER_COLOR = TextColor.color(0xAAAAAA);
    private static final TextColor OVERFLOW_COLOR = TextColor.color(0xAAAAAA);

    private final Map<UUID, BossBar> activeBars = new HashMap<>();

    public void update(@NotNull Player player, @NotNull List<ConditionInstance<?>> conditions) {
        UUID playerId = player.getUniqueId();
        if (conditions.isEmpty()) {
            hide(player);
            return;
        }

        Component hudName = buildHudComponent(conditions);
        BossBar bar = activeBars.get(playerId);
        if (bar == null) {
            bar = BossBar.bossBar(
                hudName,
                0.0f,
                InvisibleBossBarContributor.INVISIBLE_COLOR,
                InvisibleBossBarContributor.INVISIBLE_OVERLAY
            );
            activeBars.put(playerId, bar);
            player.showBossBar(bar);
        } else {
            bar.name(hudName);
        }
    }

    /**
     * Moves this player's Conditions HUD BossBar behind any newly shown {@code TurnQueueBossBar}
     * so the top turn-queue bar always occupies BossBar slot 0 ({@code textY = 3}).
     */
    public void reorderAfterTurnQueue(@NotNull Player player) {
        BossBar bar = activeBars.get(player.getUniqueId());
        if (bar != null) {
            player.hideBossBar(bar);
            player.showBossBar(bar);
        }
    }

    public void hide(@NotNull Player player) {
        BossBar bar = activeBars.remove(player.getUniqueId());
        if (bar != null) {
            player.hideBossBar(bar);
        }
    }

    public void forget(@NotNull UUID playerId) {
        activeBars.remove(playerId);
    }

    public void clearAll() {
        for (Map.Entry<UUID, BossBar> entry : activeBars.entrySet()) {
            Player player = Bukkit.getPlayer(entry.getKey());
            if (player != null) {
                player.hideBossBar(entry.getValue());
            }
        }
        activeBars.clear();
    }

    private static @NotNull Component buildHudComponent(@NotNull List<ConditionInstance<?>> conditions) {
        List<HudLine> lines = new ArrayList<>();
        lines.add(new HudLine("Conditions", HEADER_COLOR, 0));

        if (conditions.size() <= MAX_CONDITION_LINES_WITH_HEADER) {
            for (ConditionInstance<?> condition : conditions) {
                lines.add(new HudLine(condition.displayName(), condition.color(), condition.type().colorFlowId()));
            }
        } else {
            int visible = MAX_CONDITION_LINES_WITH_HEADER - 1;
            for (int i = 0; i < visible; i++) {
                ConditionInstance<?> condition = conditions.get(i);
                lines.add(new HudLine(condition.displayName(), condition.color(), condition.type().colorFlowId()));
            }
            int remaining = conditions.size() - visible;
            lines.add(new HudLine("+" + remaining + " more...", OVERFLOW_COLOR, 0));
        }

        // Emit lines with exact net advance = 0: shift left by -W, draw text (+W), leaving cursor back at centerX.
        // text.vsh decodes rowFromBottom (0 = bottom-most line) and shifts right edge cleanly to bottom-right corner.
        TextComponent.Builder builder = Component.text();
        int totalLines = lines.size();
        for (int i = 0; i < totalLines; i++) {
            HudLine line = lines.get(i);
            int rowFromBottom = totalLines - 1 - i;
            int width = TurnQueueHudContributor.measureDefaultTextWidth(line.text());

            TextColor encodedColor;
            ShadowColor encodedShadow;
            if (line.colorFlowId() > 0) {
                encodedColor = TurnQueueHudContributor.conditionHudFlowTextColor(rowFromBottom, line.colorFlowId());
                encodedShadow = TurnQueueHudContributor.conditionHudFlowShadowColor(rowFromBottom, line.colorFlowId());
            } else {
                encodedColor = TurnQueueHudContributor.conditionHudTextColor(rowFromBottom, line.color());
                encodedShadow = TurnQueueHudContributor.conditionHudShadowColor(rowFromBottom, line.color());
            }

            Component textComp = Component.text(line.text(), encodedColor)
                .font(TurnQueueHudContributor.DEFAULT_FONT)
                .shadowColor(encodedShadow)
                .decoration(TextDecoration.BOLD, false)
                .decoration(TextDecoration.ITALIC, false);

            builder.append(TurnQueueHudContributor.space(-width))
                .append(textComp);
        }
        return builder.build();
    }

    private record HudLine(@NotNull String text, @NotNull TextColor color, int colorFlowId) {
    }
}
