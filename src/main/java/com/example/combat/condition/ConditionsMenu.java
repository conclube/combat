package com.example.combat.condition;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Paper Dialog sheet for viewing active temporary conditions ({@code /conditions-view}).
 */
@SuppressWarnings("UnstableApiUsage")
public final class ConditionsMenu {

    private static final Duration MENU_LIFETIME = Duration.ofMinutes(5);

    public void openConditionsSheet(
        @NotNull Player viewer,
        @NotNull Component title,
        @NotNull List<ConditionInstance<?>> conditions
    ) {
        List<DialogBody> body = new ArrayList<>();
        if (conditions.isEmpty()) {
            body.add(DialogBody.plainMessage(Component.text("No active conditions.", NamedTextColor.GRAY)));
        } else {
            for (ConditionInstance<?> condition : conditions) {
                Component line = Component.text("\u2022 ", NamedTextColor.DARK_GRAY)
                    .append(condition.displayComponent())
                    .append(Component.text("  (" + condition.conditionId() + ")", NamedTextColor.DARK_GRAY));
                body.add(DialogBody.plainMessage(line));
            }
        }

        ClickCallback.Options clickOptions = ClickCallback.Options.builder()
            .uses(1)
            .lifetime(MENU_LIFETIME)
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
                .body(body)
                .canCloseWithEscape(true)
                .pause(false)
                .afterAction(DialogBase.DialogAfterAction.NONE)
                .build())
            .type(DialogType.notice(closeButton))
        );
        viewer.showDialog(dialog);
    }
}
