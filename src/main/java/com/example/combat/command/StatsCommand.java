package com.example.combat.command;

import com.example.combat.stats.CombatStats;
import com.example.combat.stats.StatType;
import com.example.combat.stats.StatsManager;
import com.example.combat.stats.StatsMenu;
import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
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
import java.util.Locale;

public final class StatsCommand {

    private StatsCommand() {
    }

    public static @NotNull LiteralCommandNode<CommandSourceStack> create(
        @NotNull StatsManager statsManager,
        @NotNull StatsMenu statsMenu
    ) {
        return Commands.literal("stats")
            .executes(ctx -> {
                CommandSender sender = ctx.getSource().getSender();
                if (!(sender instanceof Player player)) {
                    sender.sendMessage(Component.text("Only players can view their stats menu.", NamedTextColor.RED));
                    return 0;
                }
                statsMenu.openPlayerStats(player);
                return Command.SINGLE_SUCCESS;
            })
            .then(Commands.literal("set")
                .requires(source -> source.getSender().hasPermission("combat.admin"))
                .then(Commands.argument("target", ArgumentTypes.player())
                    .then(Commands.argument("stat", StringArgumentType.word())
                        .suggests((ctx, builder) -> {
                            String remaining = builder.getRemainingLowerCase();
                            for (StatType stat : StatType.values()) {
                                String key = stat.configKey();
                                if (key.startsWith(remaining)) {
                                    builder.suggest(key);
                                }
                            }
                            return builder.buildFuture();
                        })
                        .then(Commands.argument("value", IntegerArgumentType.integer(CombatStats.MIN_SCORE, CombatStats.MAX_SCORE))
                            .executes(ctx -> {
                                CommandSender sender = ctx.getSource().getSender();
                                PlayerSelectorArgumentResolver resolver = ctx.getArgument("target", PlayerSelectorArgumentResolver.class);
                                List<Player> resolved = resolver.resolve(ctx.getSource());
                                if (resolved.isEmpty()) {
                                    sender.sendMessage(Component.text("Target player not found.", NamedTextColor.RED));
                                    return 0;
                                }

                                String rawStat = StringArgumentType.getString(ctx, "stat");
                                StatType stat = StatType.fromKey(rawStat);
                                if (stat == null) {
                                    sender.sendMessage(Component.text(
                                        "Unknown stat '" + rawStat.toLowerCase(Locale.ROOT)
                                            + "'. Valid stats: endurance, strength, athleticism, pace.",
                                        NamedTextColor.RED
                                    ));
                                    return 0;
                                }

                                int value = IntegerArgumentType.getInteger(ctx, "value");
                                Player target = resolved.getFirst();
                                CombatStats updated = statsManager.setPlayerStat(target.getUniqueId(), stat, value);
                                sender.sendMessage(
                                    Component.text("Set ", NamedTextColor.GREEN)
                                        .append(Component.text(target.getName(), NamedTextColor.YELLOW))
                                        .append(Component.text("'s " + stat.displayName() + " to ", NamedTextColor.GREEN))
                                        .append(Component.text(updated.score(stat) + "/" + CombatStats.MAX_SCORE, NamedTextColor.GOLD))
                                        .append(Component.text(".", NamedTextColor.GREEN))
                                );
                                return Command.SINGLE_SUCCESS;
                            })
                        )
                    )
                )
            )
            .build();
    }
}
