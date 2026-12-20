package com.example.combat.command;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.tree.LiteralCommandNode;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

public final class PingCommand {

    private PingCommand() {
    }

    public static LiteralCommandNode<CommandSourceStack> create() {
        return Commands.literal("ping")
            .executes(ctx -> {
                ctx.getSource().getSender().sendMessage(
                    Component.text("Pong!", NamedTextColor.GREEN)
                );
                return Command.SINGLE_SUCCESS;
            })
            .build();
    }
}
