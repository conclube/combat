package com.example.combat.command;

import com.example.combat.pack.PackConfig;
import com.example.combat.pack.ResourcePackService;
import com.mojang.brigadier.Command;
import com.mojang.brigadier.tree.LiteralCommandNode;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import team.unnamed.creative.BuiltResourcePack;

import java.io.IOException;

public final class PackCommand {

    private PackCommand() {
    }

    public static @NotNull LiteralCommandNode<CommandSourceStack> create(@NotNull ResourcePackService packService) {
        return Commands.literal("pack")
            .then(Commands.literal("send")
                .executes(ctx -> {
                    CommandSender sender = ctx.getSource().getSender();
                    if (!(sender instanceof Player player)) {
                        sender.sendMessage(Component.text("Only players can receive the resource pack.", NamedTextColor.RED));
                        return Command.SINGLE_SUCCESS;
                    }
                    if (packService.sendTo(player)) {
                        player.sendMessage(Component.text("Sending server resource pack...", NamedTextColor.GREEN));
                    } else {
                        player.sendMessage(Component.text("Server resource pack is disabled or still building.", NamedTextColor.RED));
                    }
                    return Command.SINGLE_SUCCESS;
                })
            )
            .then(Commands.literal("reload")
                .requires(source -> source.getSender().hasPermission("combat.pack.reload"))
                .executes(ctx -> {
                    CommandSender sender = ctx.getSource().getSender();
                    sender.sendMessage(Component.text("Rebuilding server resource pack...", NamedTextColor.YELLOW));
                    packService.reload().whenComplete((pack, error) -> {
                        if (error != null) {
                            sender.sendMessage(Component.text("Failed to rebuild resource pack: " + error.getMessage(), NamedTextColor.RED));
                        } else if (pack == null) {
                            sender.sendMessage(Component.text("Resource pack server is disabled or failed to build.", NamedTextColor.RED));
                        } else {
                            sender.sendMessage(Component.text(
                                "Resource pack rebuilt and pushed (sha1=" + pack.hash() + ").",
                                NamedTextColor.GREEN
                            ));
                        }
                    });
                    return Command.SINGLE_SUCCESS;
                })
            )
            .then(Commands.literal("status")
                .requires(source -> source.getSender().hasPermission("combat.pack.reload"))
                .executes(ctx -> {
                    CommandSender sender = ctx.getSource().getSender();
                    PackConfig config = packService.config();
                    BuiltResourcePack pack = packService.currentPack();

                    if (!config.enabled() || !packService.isServerRunning()) {
                        sender.sendMessage(Component.text("Resource pack server is not running.", NamedTextColor.RED));
                        return Command.SINGLE_SUCCESS;
                    }

                    if (pack == null) {
                        sender.sendMessage(Component.text("Resource pack is currently building...", NamedTextColor.YELLOW));
                        return Command.SINGLE_SUCCESS;
                    }

                    int sizeBytes = 0;
                    try {
                        sizeBytes = pack.data().toByteArray().length;
                    } catch (IOException ignored) {
                        // Best-effort size readout
                    }

                    sender.sendMessage(Component.text("Combat Resource Pack Status", NamedTextColor.GOLD));
                    sender.sendMessage(Component.text("URL: " + config.packUri(pack.hash()), NamedTextColor.GRAY));
                    sender.sendMessage(Component.text("SHA-1: " + pack.hash(), NamedTextColor.GRAY));
                    sender.sendMessage(Component.text("Size: " + sizeBytes + " bytes", NamedTextColor.GRAY));
                    sender.sendMessage(Component.text(
                        "BetterModel merged: " + packService.hasMergedBetterModel(),
                        NamedTextColor.GRAY
                    ));
                    return Command.SINGLE_SUCCESS;
                })
            )
            .build();
    }
}
