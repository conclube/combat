package com.example.combat.session;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.time.Duration;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Collectors;

@SuppressWarnings("UnstableApiUsage")
public final class CombatConfirmDialog {

    public static final Duration PROMPT_LIFETIME = Duration.ofSeconds(30);

    private CombatConfirmDialog() {
    }

    public static @NotNull Dialog create(
        @NotNull Combatant target,
        @NotNull Consumer<Player> onConfirm,
        @NotNull Consumer<Player> onDecline
    ) {
        ClickCallback.Options clickOptions = ClickCallback.Options.builder()
            .uses(1)
            .lifetime(PROMPT_LIFETIME)
            .build();

        Component title = Component.text("Start Combat?", NamedTextColor.GOLD, TextDecoration.BOLD);
        Component bodyText = Component.text("Do you want to start combat with ", NamedTextColor.GRAY)
            .append(target.headComponent())
            .append(Component.text(" " + target.displayName(), NamedTextColor.WHITE, TextDecoration.BOLD))
            .append(Component.text("?", NamedTextColor.GRAY));

        ActionButton yesButton = ActionButton.builder(Component.text("Yes", NamedTextColor.GREEN, TextDecoration.BOLD))
            .tooltip(Component.text("Enter combat with " + target.displayName(), NamedTextColor.GREEN))
            .action(DialogAction.customClick((response, audience) -> {
                if (audience instanceof Player player) {
                    onConfirm.accept(player);
                }
            }, clickOptions))
            .build();

        ActionButton noButton = ActionButton.builder(Component.text("No", NamedTextColor.RED, TextDecoration.BOLD))
            .tooltip(Component.text("Cancel", NamedTextColor.GRAY))
            .action(DialogAction.customClick((response, audience) -> {
                if (audience instanceof Player player) {
                    onDecline.accept(player);
                }
            }, clickOptions))
            .build();

        return Dialog.create(factory -> factory.empty()
            .base(DialogBase.builder(title)
                .body(List.of(DialogBody.plainMessage(bodyText)))
                .canCloseWithEscape(true)
                .pause(false)
                .afterAction(DialogBase.DialogAfterAction.CLOSE)
                .build())
            .type(DialogType.confirmation(yesButton, noButton))
        );
    }

    public static @NotNull Dialog createJoinViaEmote(
        @NotNull CombatSession session,
        @NotNull String playerName,
        @NotNull String emoteMessage,
        @NotNull Consumer<Player> onConfirm,
        @NotNull Consumer<Player> onDecline
    ) {
        ClickCallback.Options clickOptions = ClickCallback.Options.builder()
            .uses(1)
            .lifetime(PROMPT_LIFETIME)
            .build();

        String participantNames = session.participants().stream()
            .map(Combatant::displayName)
            .collect(Collectors.joining(", "));

        Component title = Component.text("Join Combat?", NamedTextColor.GOLD, TextDecoration.BOLD);
        List<DialogBody> body = List.of(
            DialogBody.plainMessage(
                Component.text("You are near an active combat zone (", NamedTextColor.GRAY)
                    .append(Component.text(participantNames, NamedTextColor.WHITE))
                    .append(Component.text("). Do you want to join?", NamedTextColor.GRAY))
            ),
            DialogBody.plainMessage(
                Component.text("Joining places you last in queue and skips your first turn.", NamedTextColor.YELLOW)
            ),
            DialogBody.plainMessage(
                Component.text("Emote: ", NamedTextColor.DARK_GRAY)
                    .append(Component.text(playerName + " " + emoteMessage, NamedTextColor.GRAY))
            )
        );

        ActionButton yesButton = ActionButton.builder(Component.text("Yes", NamedTextColor.GREEN, TextDecoration.BOLD))
            .tooltip(Component.text("Join combat (last in queue, first turn skipped) and send your emote.", NamedTextColor.GREEN))
            .action(DialogAction.customClick((response, audience) -> {
                if (audience instanceof Player player) {
                    onConfirm.accept(player);
                }
            }, clickOptions))
            .build();

        ActionButton noButton = ActionButton.builder(Component.text("No", NamedTextColor.RED, TextDecoration.BOLD))
            .tooltip(Component.text("Send your emote without joining combat.", NamedTextColor.GRAY))
            .action(DialogAction.customClick((response, audience) -> {
                if (audience instanceof Player player) {
                    onDecline.accept(player);
                }
            }, clickOptions))
            .build();

        return Dialog.create(factory -> factory.empty()
            .base(DialogBase.builder(title)
                .body(body)
                .canCloseWithEscape(true)
                .pause(false)
                .afterAction(DialogBase.DialogAfterAction.CLOSE)
                .build())
            .type(DialogType.confirmation(yesButton, noButton))
        );
    }
}
