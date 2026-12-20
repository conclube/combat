package com.example.combat.command;

import com.example.combat.action.CombatActionMenu;
import com.mojang.brigadier.Command;
import com.mojang.brigadier.tree.LiteralCommandNode;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

public final class ActionsCommand {

    private ActionsCommand() {
    }

    public static @NotNull LiteralCommandNode<CommandSourceStack> create(@NotNull CombatActionMenu actionMenu) {
        return Commands.literal("actions")
            .executes(ctx -> {
                CommandSender sender = ctx.getSource().getSender();
                if (!(sender instanceof Player player)) {
                    sender.sendMessage(Component.text("Only players can open the actions menu.", NamedTextColor.RED));
                    return Command.SINGLE_SUCCESS;
                }
                actionMenu.openForSelf(player);
                return Command.SINGLE_SUCCESS;
            })
            .build();
    }
}
