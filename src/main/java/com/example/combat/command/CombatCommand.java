package com.example.combat.command;

import com.example.combat.session.CombatManager;
import com.example.combat.session.CombatSession;
import com.example.combat.session.Combatant;
import com.example.combat.session.TurnQueueBossBar;
import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.tree.LiteralCommandNode;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import io.papermc.paper.command.brigadier.argument.ArgumentTypes;
import io.papermc.paper.command.brigadier.argument.resolvers.selector.PlayerSelectorArgumentResolver;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.List;

public final class CombatCommand {

    private CombatCommand() {
    }

    public static @NotNull LiteralCommandNode<CommandSourceStack> create(@NotNull CombatManager combatManager) {
        return Commands.literal("combat")
            .then(Commands.literal("leave")
                .executes(ctx -> {
                    CommandSender sender = ctx.getSource().getSender();
                    if (!(sender instanceof Player player)) {
                        sender.sendMessage(Component.text("Only players can leave combat.", NamedTextColor.RED));
                        return Command.SINGLE_SUCCESS;
                    }

                    CombatSession session = combatManager.sessionOf(player.getUniqueId());
                    if (session == null) {
                        player.sendMessage(Component.text("You are not currently in combat.", NamedTextColor.RED));
                        return Command.SINGLE_SUCCESS;
                    }

                    combatManager.leaveCombat(player);
                    return Command.SINGLE_SUCCESS;
                })
            )
            .then(Commands.literal("next")
                .executes(ctx -> {
                    CommandSender sender = ctx.getSource().getSender();
                    if (!(sender instanceof Player player)) {
                        sender.sendMessage(Component.text("Only players can advance combat turns.", NamedTextColor.RED));
                        return Command.SINGLE_SUCCESS;
                    }

                    CombatSession session = combatManager.sessionOf(player.getUniqueId());
                    if (session == null) {
                        player.sendMessage(Component.text("You are not currently in combat.", NamedTextColor.RED));
                        return Command.SINGLE_SUCCESS;
                    }

                    combatManager.advanceTurn(session);
                    return Command.SINGLE_SUCCESS;
                })
            )
            .then(Commands.literal("timelimit")
                .requires(source -> source.getSender().hasPermission("combat.admin"))
                .executes(ctx -> {
                    CommandSender sender = ctx.getSource().getSender();
                    int limit = combatManager.turnTimeLimitSeconds();
                    if (limit <= 0) {
                        sender.sendMessage(Component.text("Turn time limit is currently disabled.", NamedTextColor.YELLOW));
                    } else {
                        sender.sendMessage(
                            Component.text("Current turn time limit: ", NamedTextColor.GRAY)
                                .append(Component.text(TurnQueueBossBar.formatDuration(limit), NamedTextColor.GOLD))
                                .append(Component.text(" (" + limit + "s)", NamedTextColor.DARK_GRAY))
                        );
                    }
                    return Command.SINGLE_SUCCESS;
                })
                .then(Commands.argument("seconds", IntegerArgumentType.integer(0))
                    .executes(ctx -> {
                        CommandSender sender = ctx.getSource().getSender();
                        int seconds = IntegerArgumentType.getInteger(ctx, "seconds");
                        combatManager.setTurnTimeLimitSeconds(seconds);
                        if (seconds <= 0) {
                            sender.sendMessage(Component.text("Turn time limit disabled.", NamedTextColor.YELLOW));
                        } else {
                            sender.sendMessage(
                                Component.text("Turn time limit set to ", NamedTextColor.GREEN)
                                    .append(Component.text(TurnQueueBossBar.formatDuration(seconds), NamedTextColor.GOLD))
                                    .append(Component.text(".", NamedTextColor.GREEN))
                            );
                        }
                        return Command.SINGLE_SUCCESS;
                    })
                )
            )
            .then(Commands.literal("start")
                .requires(source -> source.getSender().hasPermission("combat.admin"))
                .then(Commands.argument("target", ArgumentTypes.player())
                    .executes(ctx -> {
                        CommandSender sender = ctx.getSource().getSender();
                        if (!(sender instanceof Player player)) {
                            sender.sendMessage(Component.text("Only players can start combat.", NamedTextColor.RED));
                            return Command.SINGLE_SUCCESS;
                        }

                        PlayerSelectorArgumentResolver resolver = ctx.getArgument("target", PlayerSelectorArgumentResolver.class);
                        List<Player> resolved = resolver.resolve(ctx.getSource());
                        if (resolved.isEmpty()) {
                            player.sendMessage(Component.text("Target player not found.", NamedTextColor.RED));
                            return Command.SINGLE_SUCCESS;
                        }

                        Player target = resolved.getFirst();
                        if (target.getUniqueId().equals(player.getUniqueId())) {
                            player.sendMessage(Component.text("You cannot start combat with yourself.", NamedTextColor.RED));
                            return Command.SINGLE_SUCCESS;
                        }

                        Combatant initiator = Combatant.ofPlayer(player);
                        Combatant targetCombatant = Combatant.ofPlayer(target);
                        if (combatManager.isInCombat(initiator.id()) || combatManager.isInCombat(targetCombatant.id())) {
                            player.sendMessage(Component.text("One of you is already in combat.", NamedTextColor.RED));
                            return Command.SINGLE_SUCCESS;
                        }
                        if (combatManager.isBlockedByNearbyCombatZone(initiator, targetCombatant)) {
                            player.sendMessage(Component.text(combatManager.zoneExclusionMessage(), NamedTextColor.RED));
                            return Command.SINGLE_SUCCESS;
                        }
                        if (combatManager.startCombat(initiator, targetCombatant) == null) {
                            player.sendMessage(Component.text("Unable to start combat.", NamedTextColor.RED));
                        }
                        return Command.SINGLE_SUCCESS;
                    })
                )
            )
            .build();
    }
}
