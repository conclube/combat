package com.example.combat.command;

import com.example.combat.action.CombatActionMenu;
import com.example.combat.dummy.DummyManager;
import com.example.combat.dummy.DummyNpc;
import com.example.combat.session.CombatManager;
import com.example.combat.session.Combatant;
import com.example.combat.stats.StatsMenu;
import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.mojang.brigadier.tree.LiteralCommandNode;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

public final class DummyCommands {

    private static final String DUMMY_PERMISSION = "combat.dummy";

    private DummyCommands() {
    }

    public static @NotNull LiteralCommandNode<CommandSourceStack> createDummy(@NotNull DummyManager dummyManager) {
        return Commands.literal("dummy-create")
            .requires(source -> source.getSender().hasPermission(DUMMY_PERMISSION))
            .then(Commands.argument("id", StringArgumentType.word())
                .executes(ctx -> executeCreateDummy(
                    ctx.getSource().getSender(),
                    dummyManager,
                    StringArgumentType.getString(ctx, "id"),
                    null
                ))
                .then(Commands.argument("skin", StringArgumentType.word())
                    .suggests((ctx, builder) -> {
                        String remaining = builder.getRemainingLowerCase();
                        for (Player online : Bukkit.getOnlinePlayers()) {
                            if (online.getName().toLowerCase(Locale.ROOT).startsWith(remaining)) {
                                builder.suggest(online.getName());
                            }
                        }
                        return builder.buildFuture();
                    })
                    .executes(ctx -> executeCreateDummy(
                        ctx.getSource().getSender(),
                        dummyManager,
                        StringArgumentType.getString(ctx, "id"),
                        StringArgumentType.getString(ctx, "skin")
                    ))
                )
            )
            .build();
    }

    private static int executeCreateDummy(
        @NotNull CommandSender sender,
        @NotNull DummyManager dummyManager,
        @NotNull String id,
        @Nullable String skinUsername
    ) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(Component.text("Only players can create a dummy.", NamedTextColor.RED));
            return Command.SINGLE_SUCCESS;
        }

        if (dummyManager.exists(id)) {
            player.sendMessage(Component.text("A dummy with id '" + id + "' already exists.", NamedTextColor.RED));
            return Command.SINGLE_SUCCESS;
        }

        if (skinUsername != null && !DummyManager.isValidSkinUsername(skinUsername)) {
            player.sendMessage(Component.text(
                "Invalid skin username '" + skinUsername + "' (must be 1-16 letters, numbers, or underscores).",
                NamedTextColor.RED
            ));
            return Command.SINGLE_SUCCESS;
        }

        DummyNpc dummy = dummyManager.create(id, player, skinUsername);
        if (skinUsername == null) {
            player.sendMessage(
                Component.text("Created combat dummy ", NamedTextColor.GREEN)
                    .append(Component.text(dummy.id(), NamedTextColor.AQUA))
                    .append(Component.text(".", NamedTextColor.GREEN))
            );
        } else {
            player.sendMessage(
                Component.text("Created combat dummy ", NamedTextColor.GREEN)
                    .append(Component.text(dummy.id(), NamedTextColor.AQUA))
                    .append(Component.text(" with skin ", NamedTextColor.GREEN))
                    .append(Component.text(skinUsername, NamedTextColor.YELLOW))
                    .append(Component.text(".", NamedTextColor.GREEN))
            );
        }
        return Command.SINGLE_SUCCESS;
    }

    public static @NotNull LiteralCommandNode<CommandSourceStack> removeDummy(
        @NotNull DummyManager dummyManager,
        @NotNull CombatManager combatManager
    ) {
        return Commands.literal("dummy-remove")
            .requires(source -> source.getSender().hasPermission(DUMMY_PERMISSION))
            .then(Commands.argument("id", StringArgumentType.word())
                .suggests((ctx, builder) -> suggestDummies(dummyManager, builder, false, combatManager))
                .executes(ctx -> {
                    CommandSender sender = ctx.getSource().getSender();
                    String id = StringArgumentType.getString(ctx, "id");

                    DummyNpc dummy = dummyManager.findById(id);
                    if (dummy == null) {
                        sender.sendMessage(Component.text("No dummy found with id '" + id + "'.", NamedTextColor.RED));
                        return Command.SINGLE_SUCCESS;
                    }

                    if (combatManager.isInCombat(dummy.entityId())) {
                        sender.sendMessage(Component.text(
                            "Cannot remove dummy '" + dummy.id() + "' while it is in combat.",
                            NamedTextColor.RED
                        ));
                        return Command.SINGLE_SUCCESS;
                    }

                    dummyManager.remove(dummy.id());
                    sender.sendMessage(
                        Component.text("Removed combat dummy ", NamedTextColor.YELLOW)
                            .append(Component.text(dummy.id(), NamedTextColor.AQUA))
                            .append(Component.text(".", NamedTextColor.YELLOW))
                    );
                    return Command.SINGLE_SUCCESS;
                })
            )
            .build();
    }

    public static @NotNull LiteralCommandNode<CommandSourceStack> dummyActions(
        @NotNull DummyManager dummyManager,
        @NotNull CombatManager combatManager,
        @NotNull CombatActionMenu actionMenu
    ) {
        return Commands.literal("dummy-actions")
            .requires(source -> source.getSender().hasPermission(DUMMY_PERMISSION))
            .then(Commands.argument("id", StringArgumentType.word())
                .suggests((ctx, builder) -> suggestDummies(dummyManager, builder, true, combatManager))
                .executes(ctx -> {
                    CommandSender sender = ctx.getSource().getSender();
                    if (!(sender instanceof Player player)) {
                        sender.sendMessage(Component.text("Only players can open the dummy actions menu.", NamedTextColor.RED));
                        return Command.SINGLE_SUCCESS;
                    }

                    String id = StringArgumentType.getString(ctx, "id");
                    DummyNpc dummy = dummyManager.findById(id);
                    if (dummy == null) {
                        player.sendMessage(Component.text("No dummy found with id '" + id + "'.", NamedTextColor.RED));
                        return Command.SINGLE_SUCCESS;
                    }

                    if (!combatManager.isInCombat(dummy.entityId())) {
                        player.sendMessage(Component.text(
                            "Dummy '" + dummy.id() + "' is not currently in combat.",
                            NamedTextColor.RED
                        ));
                        return Command.SINGLE_SUCCESS;
                    }

                    actionMenu.openForCombatant(player, Combatant.ofDummy(dummy));
                    return Command.SINGLE_SUCCESS;
                })
            )
            .build();
    }

    public static @NotNull LiteralCommandNode<CommandSourceStack> teleportDummyHere(
        @NotNull DummyManager dummyManager,
        @NotNull CombatManager combatManager
    ) {
        return Commands.literal("dummy-tphere")
            .requires(source -> source.getSender().hasPermission(DUMMY_PERMISSION))
            .then(Commands.argument("id", StringArgumentType.word())
                .suggests((ctx, builder) -> suggestDummies(dummyManager, builder, false, combatManager))
                .executes(ctx -> {
                    CommandSender sender = ctx.getSource().getSender();
                    if (!(sender instanceof Player player)) {
                        sender.sendMessage(Component.text("Only players can teleport a dummy to themselves.", NamedTextColor.RED));
                        return Command.SINGLE_SUCCESS;
                    }

                    String id = StringArgumentType.getString(ctx, "id");
                    DummyNpc dummy = dummyManager.findById(id);
                    if (dummy == null) {
                        player.sendMessage(Component.text("No dummy found with id '" + id + "'.", NamedTextColor.RED));
                        return Command.SINGLE_SUCCESS;
                    }

                    if (!dummy.teleport(player.getLocation())) {
                        player.sendMessage(Component.text("Could not teleport dummy '" + dummy.id() + "'.", NamedTextColor.RED));
                        return Command.SINGLE_SUCCESS;
                    }

                    player.sendMessage(
                        Component.text("Teleported combat dummy ", NamedTextColor.GREEN)
                            .append(Component.text(dummy.id(), NamedTextColor.AQUA))
                            .append(Component.text(" to your location.", NamedTextColor.GREEN))
                    );
                    return Command.SINGLE_SUCCESS;
                })
            )
            .build();
    }

    public static @NotNull LiteralCommandNode<CommandSourceStack> dummyStats(
        @NotNull DummyManager dummyManager,
        @NotNull CombatManager combatManager,
        @NotNull StatsMenu statsMenu
    ) {
        return Commands.literal("dummy-stats")
            .requires(source -> source.getSender().hasPermission(DUMMY_PERMISSION))
            .then(Commands.argument("id", StringArgumentType.word())
                .suggests((ctx, builder) -> suggestDummies(dummyManager, builder, false, combatManager))
                .executes(ctx -> {
                    CommandSender sender = ctx.getSource().getSender();
                    if (!(sender instanceof Player player)) {
                        sender.sendMessage(Component.text("Only players can open the dummy stats menu.", NamedTextColor.RED));
                        return 0;
                    }

                    String id = StringArgumentType.getString(ctx, "id");
                    DummyNpc dummy = dummyManager.findById(id);
                    if (dummy == null) {
                        player.sendMessage(Component.text("No dummy found with id '" + id + "'.", NamedTextColor.RED));
                        return Command.SINGLE_SUCCESS;
                    }

                    statsMenu.openDummyStats(player, dummy, () -> combatManager.isInCombat(dummy.entityId()));
                    return Command.SINGLE_SUCCESS;
                })
            )
            .build();
    }

    private static java.util.concurrent.CompletableFuture<com.mojang.brigadier.suggestion.Suggestions> suggestDummies(
        @NotNull DummyManager dummyManager,
        @NotNull SuggestionsBuilder builder,
        boolean onlyInCombat,
        @NotNull CombatManager combatManager
    ) {
        String remaining = builder.getRemainingLowerCase();
        for (DummyNpc dummy : dummyManager.all()) {
            if (onlyInCombat && !combatManager.isInCombat(dummy.entityId())) {
                continue;
            }
            if (dummy.id().toLowerCase(Locale.ROOT).startsWith(remaining)) {
                builder.suggest(dummy.id());
            }
        }
        return builder.buildFuture();
    }
}
