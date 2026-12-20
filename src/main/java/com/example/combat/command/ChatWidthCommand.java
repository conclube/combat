package com.example.combat.command;

import com.example.combat.action.ActionEmoteDialog;
import com.example.combat.session.CombatManager;
import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.tree.LiteralCommandNode;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

public final class ChatWidthCommand {

    private ChatWidthCommand() {
    }

    public static @NotNull LiteralCommandNode<CommandSourceStack> create(@NotNull CombatManager combatManager) {
        return Commands.literal("chatwidth")
            .executes(ctx -> {
                CommandSender sender = ctx.getSource().getSender();
                if (!(sender instanceof Player player)) {
                    sender.sendMessage(Component.text("Only players can use /chatwidth.", NamedTextColor.RED));
                    return 0;
                }
                int current = combatManager.chatWidth(player);
                player.sendMessage(
                    Component.text()
                        .append(Component.text("Chat Width: ", NamedTextColor.GRAY))
                        .append(Component.text(current + "px", NamedTextColor.GOLD))
                        .append(Component.text(
                            " (Client Chat Settings range: " + ActionEmoteDialog.MIN_CHAT_WIDTH
                                + "-" + ActionEmoteDialog.MAX_CHAT_WIDTH + "px). Use /chatwidth <pixels> to change.",
                            NamedTextColor.GRAY
                        ))
                        .build()
                );
                return Command.SINGLE_SUCCESS;
            })
            .then(Commands.argument(
                    "width",
                    IntegerArgumentType.integer(ActionEmoteDialog.MIN_CHAT_WIDTH, ActionEmoteDialog.MAX_CHAT_WIDTH)
                )
                .executes(ctx -> {
                    CommandSender sender = ctx.getSource().getSender();
                    if (!(sender instanceof Player player)) {
                        sender.sendMessage(Component.text("Only players can use /chatwidth.", NamedTextColor.RED));
                        return 0;
                    }
                    int requested = IntegerArgumentType.getInteger(ctx, "width");
                    int saved = combatManager.setChatWidth(player, requested);
                    player.sendMessage(
                        Component.text()
                            .append(Component.text("Chat Width set to ", NamedTextColor.GREEN))
                            .append(Component.text(saved + "px", NamedTextColor.GOLD))
                            .append(Component.text(".", NamedTextColor.GREEN))
                            .build()
                    );
                    return Command.SINGLE_SUCCESS;
                })
            )
            .build();
    }
}
