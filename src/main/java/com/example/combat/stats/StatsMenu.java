package com.example.combat.stats;

import com.example.combat.dummy.DummyNpc;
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
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * Dialog menus for viewing player stats ({@code /stats}) and viewing/configuring
 * combat dummy stats ({@code /dummy-stats <id>}).
 */
@SuppressWarnings("UnstableApiUsage")
public final class StatsMenu {

    private static final Duration MENU_LIFETIME = Duration.ofMinutes(5);
    private static final int BAR_SEGMENTS = 10;

    private final StatsManager statsManager;

    public StatsMenu(@NotNull StatsManager statsManager) {
        this.statsManager = statsManager;
    }

    public void openPlayerStats(@NotNull Player player) {
        CombatStats stats = statsManager.playerStats(player.getUniqueId());
        openReadOnlySheet(
            player,
            Component.text("Your Stats", NamedTextColor.GOLD, TextDecoration.BOLD),
            stats,
            null
        );
    }

    public void openDummyStats(
        @NotNull Player viewer,
        @NotNull DummyNpc dummy,
        @NotNull BooleanSupplier inCombatCheck
    ) {
        CombatStats existing = statsManager.dummyStats(dummy.entityId());
        if (inCombatCheck.getAsBoolean()) {
            openReadOnlySheet(
                viewer,
                Component.text("Dummy Stats: " + dummy.id(), NamedTextColor.AQUA, TextDecoration.BOLD),
                existing,
                "Dummy stats cannot be changed while in combat."
            );
            return;
        }

        ClickCallback.Options clickOptions = oneShotOptions();

        List<DialogBody> body = List.of(
            DialogBody.plainMessage(
                Component.text("Configure stats (0-100) for dummy ", NamedTextColor.GRAY)
                    .append(Component.text(dummy.id(), NamedTextColor.AQUA, TextDecoration.BOLD))
                    .append(Component.text(":", NamedTextColor.GRAY))
            )
        );

        List<DialogInput> inputs = new ArrayList<>(StatType.values().length);
        for (StatType stat : StatType.values()) {
            inputs.add(DialogInput.numberRange(
                    stat.configKey(),
                    Component.text(stat.displayName(), statColor(stat)),
                    CombatStats.MIN_SCORE,
                    CombatStats.MAX_SCORE
                )
                .width(220)
                .labelFormat("options.generic_value")
                .initial((float) existing.score(stat))
                .step(1.0f)
                .build());
        }

        ActionButton saveButton = ActionButton.builder(Component.text("Save Stats", NamedTextColor.GREEN, TextDecoration.BOLD))
            .tooltip(Component.text("Apply these stats to dummy " + dummy.id() + ".", NamedTextColor.GREEN))
            .action(DialogAction.customClick((response, audience) -> {
                if (!(audience instanceof Player clicker)) {
                    return;
                }
                clicker.closeDialog();
                if (!dummy.isAlive()) {
                    clicker.sendMessage(Component.text("Dummy '" + dummy.id() + "' no longer exists.", NamedTextColor.RED));
                    return;
                }
                if (inCombatCheck.getAsBoolean()) {
                    clicker.sendMessage(Component.text(
                        "Cannot change stats for dummy '" + dummy.id() + "' while it is in combat.",
                        NamedTextColor.RED
                    ));
                    return;
                }

                EnumMap<StatType, Integer> updatedScores = new EnumMap<>(StatType.class);
                for (StatType stat : StatType.values()) {
                    Float value = response.getFloat(stat.configKey());
                    int score = value != null && Float.isFinite(value)
                        ? CombatStats.clamp(Math.round(value))
                        : existing.score(stat);
                    updatedScores.put(stat, score);
                }

                statsManager.setDummyStats(dummy.entityId(), new CombatStats(updatedScores));
                clicker.sendMessage(
                    Component.text("Saved stats for dummy ", NamedTextColor.GREEN)
                        .append(Component.text(dummy.id(), NamedTextColor.AQUA))
                        .append(Component.text(".", NamedTextColor.GREEN))
                );
            }, clickOptions))
            .build();

        ActionButton cancelButton = ActionButton.builder(Component.text("Cancel", NamedTextColor.GRAY))
            .action(DialogAction.customClick((response, audience) -> {
                if (audience instanceof Player clicker) {
                    clicker.closeDialog();
                }
            }, clickOptions))
            .build();

        Dialog dialog = Dialog.create(factory -> factory.empty()
            .base(DialogBase.builder(Component.text("Dummy Stats: " + dummy.id(), NamedTextColor.AQUA, TextDecoration.BOLD))
                .body(body)
                .inputs(inputs)
                .canCloseWithEscape(true)
                .pause(false)
                .afterAction(DialogBase.DialogAfterAction.NONE)
                .build())
            .type(DialogType.confirmation(saveButton, cancelButton))
        );

        viewer.showDialog(dialog);
    }

    private void openReadOnlySheet(
        @NotNull Player viewer,
        @NotNull Component title,
        @NotNull CombatStats stats,
        @Nullable String footerNote
    ) {
        ClickCallback.Options clickOptions = oneShotOptions();
        List<DialogBody> body = new ArrayList<>();

        for (StatType stat : StatType.values()) {
            int value = stats.score(stat);
            int filled = (value * BAR_SEGMENTS) / CombatStats.MAX_SCORE;
            String filledBar = "\u2588".repeat(filled);
            String emptyBar = "\u2591".repeat(BAR_SEGMENTS - filled);

            Component line = Component.text(stat.displayName() + ": ", NamedTextColor.GRAY)
                .append(Component.text(String.valueOf(value), statColor(stat), TextDecoration.BOLD))
                .append(Component.text(" / " + CombatStats.MAX_SCORE + "  ", NamedTextColor.DARK_GRAY))
                .append(Component.text("[", NamedTextColor.DARK_GRAY))
                .append(Component.text(filledBar, statColor(stat)))
                .append(Component.text(emptyBar, NamedTextColor.DARK_GRAY))
                .append(Component.text("]", NamedTextColor.DARK_GRAY));
            body.add(DialogBody.plainMessage(line));
        }

        if (footerNote != null && !footerNote.isBlank()) {
            body.add(DialogBody.plainMessage(Component.text(footerNote, NamedTextColor.DARK_GRAY)));
        }

        ActionButton closeButton = ActionButton.builder(Component.text("Close", NamedTextColor.GRAY))
            .action(DialogAction.customClick((response, audience) -> {
                if (audience instanceof Player clicker) {
                    clicker.closeDialog();
                }
            }, clickOptions))
            .build();

        Dialog dialog = Dialog.create(factory -> factory.empty()
            .base(DialogBase.builder(title)
                .body(body)
                .canCloseWithEscape(true)
                .pause(false)
                .afterAction(DialogBase.DialogAfterAction.NONE)
                .build())
            .type(DialogType.notice(closeButton))
        );
        viewer.showDialog(dialog);
    }

    private static @NotNull NamedTextColor statColor(@NotNull StatType stat) {
        return switch (stat) {
            case ENDURANCE -> NamedTextColor.GREEN;
            case STRENGTH -> NamedTextColor.RED;
            case ATHLETICISM -> NamedTextColor.GOLD;
            case PACE -> NamedTextColor.AQUA;
        };
    }

    private static @NotNull ClickCallback.Options oneShotOptions() {
        return ClickCallback.Options.builder()
            .uses(1)
            .lifetime(MENU_LIFETIME)
            .build();
    }
}
