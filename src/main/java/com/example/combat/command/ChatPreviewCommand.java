package com.example.combat.command;

import com.example.combat.action.ActionEmoteDialog;
import com.example.combat.session.CombatManager;
import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.tree.LiteralCommandNode;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

public final class ChatPreviewCommand {

    private ChatPreviewCommand() {
    }

    public static @NotNull LiteralCommandNode<CommandSourceStack> create(@NotNull CombatManager combatManager) {
        return Commands.literal("chat-preview")
            .executes(ctx -> execute(ctx.getSource().getSender(), "", combatManager))
            .then(Commands.argument("message", StringArgumentType.greedyString())
                .executes(ctx -> execute(
                    ctx.getSource().getSender(),
                    StringArgumentType.getString(ctx, "message").trim(),
                    combatManager
                ))
            )
            .build();
    }

    private static int execute(
        @NotNull CommandSender sender,
        @NotNull String initialMessage,
        @NotNull CombatManager combatManager
    ) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(Component.text("Only players can use /chat-preview.", NamedTextColor.RED));
            return 0;
        }

        ActionEmoteDialog.openStandalonePreview(
            player,
            initialMessage,
            combatManager.chatWidth(player),
            !initialMessage.isEmpty(),
            null,
            updatedWidth -> combatManager.setChatWidth(player, updatedWidth),
            (clicker, message) -> {
                if (combatManager.promptJoinCombatViaEmote(clicker, message, () -> EmoteCommand.broadcastEmote(clicker, message))) {
                    return;
                }
                EmoteCommand.broadcastEmote(clicker, message);
            }
        );
        return Command.SINGLE_SUCCESS;
    }
}
