package com.example.combat.command;

import com.example.combat.action.ActionBarGui;
import com.example.combat.action.CameraMenuAnchor;
import com.example.combat.action.ConditionInspectorGui;
import com.example.combat.condition.ConditionArgumentType;
import com.example.combat.condition.ConditionInstance;
import com.example.combat.condition.ConditionManager;
import com.example.combat.condition.ConditionRegistry;
import com.example.combat.condition.ConditionType;
import com.example.combat.condition.ConditionsMenu;
import com.example.combat.dummy.DummyManager;
import com.example.combat.dummy.DummyNpc;
import com.example.combat.session.Combatant;
import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.mojang.brigadier.tree.LiteralCommandNode;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import io.papermc.paper.command.brigadier.argument.ArgumentTypes;
import io.papermc.paper.command.brigadier.argument.resolvers.selector.PlayerSelectorArgumentResolver;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

public final class ConditionCommands {

    private static final String CONDITIONS_PERMISSION = "combat.conditions";

    private ConditionCommands() {
    }

    public static @NotNull LiteralCommandNode<CommandSourceStack> viewConditions(
        @NotNull JavaPlugin plugin,
        @NotNull ConditionManager conditionManager,
        @NotNull ConditionInspectorGui conditionInspectorGui,
        @NotNull ActionBarGui actionBarGui,
        @NotNull ConditionsMenu fallbackConditionsMenu,
        @NotNull DummyManager dummyManager
    ) {
        return Commands.literal("conditions-view")
            .executes(ctx -> {
                CommandSender sender = ctx.getSource().getSender();
                if (!(sender instanceof Player player)) {
                    sender.sendMessage(Component.text(
                        "Specify a target: /conditions-view player <player> or /conditions-view dummy <id>.",
                        NamedTextColor.RED
                    ));
                    return 0;
                }
                openInspectorOrFallback(
                    plugin,
                    player,
                    Combatant.ofPlayer(player),
                    " (You)",
                    Component.text("Your Conditions", NamedTextColor.GOLD, TextDecoration.BOLD),
                    conditionManager.conditionsOf(player.getUniqueId()),
                    conditionInspectorGui,
                    actionBarGui,
                    fallbackConditionsMenu
                );
                return Command.SINGLE_SUCCESS;
            })
            .then(Commands.literal("dummy")
                .then(Commands.argument("id", StringArgumentType.word())
                    .suggests((ctx, builder) -> suggestDummies(dummyManager, builder))
                    .executes(ctx -> {
                        CommandSender sender = ctx.getSource().getSender();
                        String id = StringArgumentType.getString(ctx, "id");
                        DummyNpc dummy = dummyManager.findById(id);
                        if (dummy == null) {
                            sender.sendMessage(Component.text("No dummy found with id '" + id + "'.", NamedTextColor.RED));
                            return Command.SINGLE_SUCCESS;
                        }
                        List<ConditionInstance<?>> conditions = conditionManager.conditionsOf(dummy.entityId());
                        if (sender instanceof Player viewer) {
                            if (!dummy.isAlive()) {
                                fallbackConditionsMenu.openConditionsSheet(
                                    viewer,
                                    Component.text("Conditions: " + dummy.id(), NamedTextColor.AQUA, TextDecoration.BOLD),
                                    conditions
                                );
                            } else {
                                openInspectorOrFallback(
                                    plugin,
                                    viewer,
                                    Combatant.ofDummy(dummy),
                                    null,
                                    Component.text("Conditions: " + dummy.id(), NamedTextColor.AQUA, TextDecoration.BOLD),
                                    conditions,
                                    conditionInspectorGui,
                                    actionBarGui,
                                    fallbackConditionsMenu
                                );
                            }
                        } else {
                            sendChatConditionList(sender, "Dummy " + dummy.id(), conditions);
                        }
                        return Command.SINGLE_SUCCESS;
                    })
                )
            )
            .then(Commands.literal("player")
                .then(Commands.argument("player", ArgumentTypes.player())
                    .executes(ctx -> {
                        CommandSender sender = ctx.getSource().getSender();
                        Player target = resolvePlayer(ctx);
                        if (target == null) {
                            sender.sendMessage(Component.text("Target player not found.", NamedTextColor.RED));
                            return 0;
                        }
                        List<ConditionInstance<?>> conditions = conditionManager.conditionsOf(target.getUniqueId());
                        if (sender instanceof Player viewer) {
                            String meta = viewer.getUniqueId().equals(target.getUniqueId()) ? " (You)" : null;
                            openInspectorOrFallback(
                                plugin,
                                viewer,
                                Combatant.ofPlayer(target),
                                meta,
                                Component.text("Conditions: " + target.getName(), NamedTextColor.GOLD, TextDecoration.BOLD),
                                conditions,
                                conditionInspectorGui,
                                actionBarGui,
                                fallbackConditionsMenu
                            );
                        } else {
                            sendChatConditionList(sender, target.getName(), conditions);
                        }
                        return Command.SINGLE_SUCCESS;
                    })
                )
            )
            .build();
    }

    private static void openInspectorOrFallback(
        @NotNull JavaPlugin plugin,
        @NotNull Player viewer,
        @NotNull Combatant target,
        @Nullable String headerMeta,
        @NotNull Component fallbackTitle,
        @NotNull List<ConditionInstance<?>> conditions,
        @NotNull ConditionInspectorGui conditionInspectorGui,
        @NotNull ActionBarGui actionBarGui,
        @NotNull ConditionsMenu fallbackConditionsMenu
    ) {
        boolean hadActionBarOpen = actionBarGui.isOpen(viewer.getUniqueId());
        if (!hadActionBarOpen && !CameraMenuAnchor.requireGroundedOrNotify(viewer)) {
            return;
        }
        if (hadActionBarOpen) {
            actionBarGui.close(viewer.getUniqueId(), "switched-hud");
        }
        Runnable openTask = () -> {
            if (!viewer.isOnline()) {
                return;
            }
            if (!CameraMenuAnchor.requireGroundedOrNotify(viewer)) {
                return;
            }
            if (!conditionInspectorGui.open(viewer, target, headerMeta, null)) {
                fallbackConditionsMenu.openConditionsSheet(viewer, fallbackTitle, conditions);
            }
        };
        if (hadActionBarOpen) {
            Bukkit.getScheduler().runTaskLater(plugin, openTask, 2L);
        } else {
            openTask.run();
        }
    }

    public static @NotNull LiteralCommandNode<CommandSourceStack> addCondition(
        @NotNull ConditionManager conditionManager,
        @NotNull DummyManager dummyManager
    ) {
        return Commands.literal("conditions-add")
            .requires(source -> source.getSender().hasPermission(CONDITIONS_PERMISSION))
            .then(Commands.literal("dummy")
                .then(Commands.argument("id", StringArgumentType.word())
                    .suggests((ctx, builder) -> suggestDummies(dummyManager, builder))
                    .then(Commands.argument("condition-id", StringArgumentType.word())
                        .suggests((ctx, builder) -> suggestAllConditionIds(builder))
                        .executes(ctx -> executeAddToDummy(
                            ctx.getSource().getSender(),
                            conditionManager,
                            dummyManager,
                            StringArgumentType.getString(ctx, "id"),
                            StringArgumentType.getString(ctx, "condition-id"),
                            null
                        ))
                        .then(Commands.argument("condition-argument", StringArgumentType.word())
                            .suggests(ConditionCommands::suggestConditionArguments)
                            .executes(ctx -> executeAddToDummy(
                                ctx.getSource().getSender(),
                                conditionManager,
                                dummyManager,
                                StringArgumentType.getString(ctx, "id"),
                                StringArgumentType.getString(ctx, "condition-id"),
                                StringArgumentType.getString(ctx, "condition-argument")
                            ))
                        )
                    )
                )
            )
            .then(Commands.literal("player")
                .then(Commands.argument("player", ArgumentTypes.player())
                    .then(Commands.argument("condition-id", StringArgumentType.word())
                        .suggests((ctx, builder) -> suggestAllConditionIds(builder))
                        .executes(ctx -> executeAddToPlayer(
                            ctx,
                            conditionManager,
                            StringArgumentType.getString(ctx, "condition-id"),
                            null
                        ))
                        .then(Commands.argument("condition-argument", StringArgumentType.word())
                            .suggests(ConditionCommands::suggestConditionArguments)
                            .executes(ctx -> executeAddToPlayer(
                                ctx,
                                conditionManager,
                                StringArgumentType.getString(ctx, "condition-id"),
                                StringArgumentType.getString(ctx, "condition-argument")
                            ))
                        )
                    )
                )
            )
            .build();
    }

    public static @NotNull LiteralCommandNode<CommandSourceStack> removeCondition(
        @NotNull ConditionManager conditionManager,
        @NotNull DummyManager dummyManager
    ) {
        return Commands.literal("conditions-remove")
            .requires(source -> source.getSender().hasPermission(CONDITIONS_PERMISSION))
            .then(Commands.literal("dummy")
                .then(Commands.argument("id", StringArgumentType.word())
                    .suggests((ctx, builder) -> suggestDummies(dummyManager, builder))
                    .then(Commands.argument("condition-id", StringArgumentType.word())
                        .suggests((ctx, builder) -> suggestActiveConditionIdsForDummy(ctx, conditionManager, dummyManager, builder))
                        .executes(ctx -> executeRemoveFromDummy(
                            ctx.getSource().getSender(),
                            conditionManager,
                            dummyManager,
                            StringArgumentType.getString(ctx, "id"),
                            StringArgumentType.getString(ctx, "condition-id"),
                            null
                        ))
                        .then(Commands.argument("condition-argument", StringArgumentType.word())
                            .suggests((ctx, builder) -> suggestActiveConditionArgumentsForDummy(ctx, conditionManager, dummyManager, builder))
                            .executes(ctx -> executeRemoveFromDummy(
                                ctx.getSource().getSender(),
                                conditionManager,
                                dummyManager,
                                StringArgumentType.getString(ctx, "id"),
                                StringArgumentType.getString(ctx, "condition-id"),
                                StringArgumentType.getString(ctx, "condition-argument")
                            ))
                        )
                    )
                )
            )
            .then(Commands.literal("player")
                .then(Commands.argument("player", ArgumentTypes.player())
                    .then(Commands.argument("condition-id", StringArgumentType.word())
                        .suggests((ctx, builder) -> suggestActiveConditionIdsForPlayer(ctx, conditionManager, builder))
                        .executes(ctx -> executeRemoveFromPlayer(
                            ctx,
                            conditionManager,
                            StringArgumentType.getString(ctx, "condition-id"),
                            null
                        ))
                        .then(Commands.argument("condition-argument", StringArgumentType.word())
                            .suggests((ctx, builder) -> suggestActiveConditionArgumentsForPlayer(ctx, conditionManager, builder))
                            .executes(ctx -> executeRemoveFromPlayer(
                                ctx,
                                conditionManager,
                                StringArgumentType.getString(ctx, "condition-id"),
                                StringArgumentType.getString(ctx, "condition-argument")
                            ))
                        )
                    )
                )
            )
            .build();
    }

    private static int executeAddToDummy(
        @NotNull CommandSender sender,
        @NotNull ConditionManager conditionManager,
        @NotNull DummyManager dummyManager,
        @NotNull String dummyId,
        @NotNull String rawConditionId,
        @Nullable String rawArgument
    ) {
        DummyNpc dummy = dummyManager.findById(dummyId);
        if (dummy == null) {
            sender.sendMessage(Component.text("No dummy found with id '" + dummyId + "'.", NamedTextColor.RED));
            return Command.SINGLE_SUCCESS;
        }
        return applyAdd(
            sender,
            conditionManager,
            dummy.entityId(),
            Component.text(dummy.id(), NamedTextColor.AQUA),
            null,
            rawConditionId,
            rawArgument
        );
    }

    private static int executeAddToPlayer(
        @NotNull CommandContext<CommandSourceStack> ctx,
        @NotNull ConditionManager conditionManager,
        @NotNull String rawConditionId,
        @Nullable String rawArgument
    ) {
        CommandSender sender = ctx.getSource().getSender();
        Player target = resolvePlayer(ctx);
        if (target == null) {
            sender.sendMessage(Component.text("Target player not found.", NamedTextColor.RED));
            return 0;
        }
        return applyAdd(
            sender,
            conditionManager,
            target.getUniqueId(),
            Component.text(target.getName(), NamedTextColor.YELLOW),
            target,
            rawConditionId,
            rawArgument
        );
    }

    private static int applyAdd(
        @NotNull CommandSender sender,
        @NotNull ConditionManager conditionManager,
        @NotNull UUID targetId,
        @NotNull Component targetLabel,
        @Nullable Player targetPlayer,
        @NotNull String rawConditionId,
        @Nullable String rawArgument
    ) {
        ConditionInstance<?> instance = parseCondition(sender, rawConditionId, rawArgument);
        if (instance == null) {
            return Command.SINGLE_SUCCESS;
        }

        ConditionManager.AddResult result = conditionManager.add(targetId, instance);
        if (!result.added()) {
            if (result.blockedBy() != null) {
                sender.sendMessage(
                    targetLabel
                        .append(Component.text(" cannot gain ", NamedTextColor.YELLOW))
                        .append(instance.displayComponent())
                        .append(Component.text(" while ", NamedTextColor.YELLOW))
                        .append(result.blockedBy().displayComponent())
                        .append(Component.text(" is active.", NamedTextColor.YELLOW))
                );
            } else {
                sender.sendMessage(
                    targetLabel
                        .append(Component.text(" already has ", NamedTextColor.YELLOW))
                        .append(instance.displayComponent())
                        .append(Component.text(".", NamedTextColor.YELLOW))
                );
            }
            return Command.SINGLE_SUCCESS;
        }

        Component replacedSuffix = result.replaced().isEmpty()
            ? Component.text(".", NamedTextColor.GREEN)
            : Component.text(" (replaced ", NamedTextColor.GRAY)
                .append(joinConditionComponents(result.replaced()))
                .append(Component.text(").", NamedTextColor.GRAY));

        sender.sendMessage(
            Component.text("Added ", NamedTextColor.GREEN)
                .append(instance.displayComponent())
                .append(Component.text(" to ", NamedTextColor.GREEN))
                .append(targetLabel)
                .append(replacedSuffix)
        );
        if (targetPlayer != null && !targetPlayer.equals(sender)) {
            Component targetReplacedSuffix = result.replaced().isEmpty()
                ? Component.text(".", NamedTextColor.GRAY)
                : Component.text(" (replaced ", NamedTextColor.DARK_GRAY)
                    .append(joinConditionComponents(result.replaced()))
                    .append(Component.text(").", NamedTextColor.DARK_GRAY));
            targetPlayer.sendMessage(
                Component.text("You gained condition ", NamedTextColor.GRAY)
                    .append(instance.displayComponent())
                    .append(targetReplacedSuffix)
            );
        }
        return Command.SINGLE_SUCCESS;
    }

    private static int executeRemoveFromDummy(
        @NotNull CommandSender sender,
        @NotNull ConditionManager conditionManager,
        @NotNull DummyManager dummyManager,
        @NotNull String dummyId,
        @NotNull String rawConditionId,
        @Nullable String rawArgument
    ) {
        DummyNpc dummy = dummyManager.findById(dummyId);
        if (dummy == null) {
            sender.sendMessage(Component.text("No dummy found with id '" + dummyId + "'.", NamedTextColor.RED));
            return Command.SINGLE_SUCCESS;
        }
        return applyRemove(
            sender,
            conditionManager,
            dummy.entityId(),
            Component.text(dummy.id(), NamedTextColor.AQUA),
            null,
            rawConditionId,
            rawArgument
        );
    }

    private static int executeRemoveFromPlayer(
        @NotNull CommandContext<CommandSourceStack> ctx,
        @NotNull ConditionManager conditionManager,
        @NotNull String rawConditionId,
        @Nullable String rawArgument
    ) {
        CommandSender sender = ctx.getSource().getSender();
        Player target = resolvePlayer(ctx);
        if (target == null) {
            sender.sendMessage(Component.text("Target player not found.", NamedTextColor.RED));
            return 0;
        }
        return applyRemove(
            sender,
            conditionManager,
            target.getUniqueId(),
            Component.text(target.getName(), NamedTextColor.YELLOW),
            target,
            rawConditionId,
            rawArgument
        );
    }

    private static int applyRemove(
        @NotNull CommandSender sender,
        @NotNull ConditionManager conditionManager,
        @NotNull UUID targetId,
        @NotNull Component targetLabel,
        @Nullable Player targetPlayer,
        @NotNull String rawConditionId,
        @Nullable String rawArgument
    ) {
        ConditionType<?> type = ConditionRegistry.findById(rawConditionId);
        if (type == null) {
            sender.sendMessage(Component.text(
                "Unknown condition '" + rawConditionId + "'. Valid conditions: " + String.join(", ", ConditionRegistry.allIds()) + ".",
                NamedTextColor.RED
            ));
            return Command.SINGLE_SUCCESS;
        }

        List<ConditionInstance<?>> removed;
        if (rawArgument != null) {
            ConditionInstance<?> exact = parseCondition(sender, rawConditionId, rawArgument);
            if (exact == null) {
                return Command.SINGLE_SUCCESS;
            }
            removed = conditionManager.removeExact(targetId, exact) ? List.of(exact) : List.of();
        } else {
            removed = conditionManager.removeByConditionId(targetId, type.id());
        }

        if (removed.isEmpty()) {
            sender.sendMessage(
                targetLabel
                    .append(Component.text(" does not have condition ", NamedTextColor.YELLOW))
                    .append(Component.text(rawArgument == null ? type.id() : type.id() + " " + rawArgument, type.color()))
                    .append(Component.text(".", NamedTextColor.YELLOW))
            );
            return Command.SINGLE_SUCCESS;
        }

        Component removedList = joinConditionComponents(removed);
        sender.sendMessage(
            Component.text("Removed ", NamedTextColor.YELLOW)
                .append(removedList)
                .append(Component.text(" from ", NamedTextColor.YELLOW))
                .append(targetLabel)
                .append(Component.text(".", NamedTextColor.YELLOW))
        );
        if (targetPlayer != null && !targetPlayer.equals(sender)) {
            targetPlayer.sendMessage(
                Component.text("Condition removed: ", NamedTextColor.GRAY)
                    .append(removedList)
                    .append(Component.text(".", NamedTextColor.GRAY))
            );
        }
        return Command.SINGLE_SUCCESS;
    }

    private static @Nullable ConditionInstance<?> parseCondition(
        @NotNull CommandSender sender,
        @NotNull String rawConditionId,
        @Nullable String rawArgument
    ) {
        ConditionType<?> type = ConditionRegistry.findById(rawConditionId);
        if (type == null) {
            sender.sendMessage(Component.text(
                "Unknown condition '" + rawConditionId + "'. Valid conditions: " + String.join(", ", ConditionRegistry.allIds()) + ".",
                NamedTextColor.RED
            ));
            return null;
        }
        try {
            return type.parseInstance(rawArgument);
        } catch (IllegalArgumentException e) {
            sender.sendMessage(Component.text(e.getMessage(), NamedTextColor.RED));
            return null;
        }
    }

    private static void sendChatConditionList(
        @NotNull CommandSender sender,
        @NotNull String targetName,
        @NotNull List<ConditionInstance<?>> conditions
    ) {
        if (conditions.isEmpty()) {
            sender.sendMessage(Component.text(targetName + " has no active conditions.", NamedTextColor.GRAY));
            return;
        }
        sender.sendMessage(
            Component.text(targetName + " conditions: ", NamedTextColor.GRAY)
                .append(joinConditionComponents(conditions))
        );
    }

    private static @NotNull Component joinConditionComponents(@NotNull List<ConditionInstance<?>> conditions) {
        TextComponent.Builder builder = Component.text();
        for (int i = 0; i < conditions.size(); i++) {
            if (i > 0) {
                builder.append(Component.text(", ", NamedTextColor.GRAY));
            }
            builder.append(conditions.get(i).displayComponent());
        }
        return builder.build();
    }

    private static @Nullable Player resolvePlayer(@NotNull CommandContext<CommandSourceStack> ctx) {
        try {
            PlayerSelectorArgumentResolver resolver = ctx.getArgument("player", PlayerSelectorArgumentResolver.class);
            List<Player> resolved = resolver.resolve(ctx.getSource());
            return resolved.isEmpty() ? null : resolved.getFirst();
        } catch (Exception ignored) {
            return null;
        }
    }

    private static @NotNull CompletableFuture<Suggestions> suggestDummies(
        @NotNull DummyManager dummyManager,
        @NotNull SuggestionsBuilder builder
    ) {
        String remaining = builder.getRemainingLowerCase();
        for (DummyNpc dummy : dummyManager.all()) {
            if (dummy.id().toLowerCase(Locale.ROOT).startsWith(remaining)) {
                builder.suggest(dummy.id());
            }
        }
        return builder.buildFuture();
    }

    private static @NotNull CompletableFuture<Suggestions> suggestAllConditionIds(@NotNull SuggestionsBuilder builder) {
        String remaining = builder.getRemainingLowerCase();
        for (String id : ConditionRegistry.allIds()) {
            if (id.startsWith(remaining)) {
                builder.suggest(id);
            }
        }
        return builder.buildFuture();
    }

    private static @NotNull CompletableFuture<Suggestions> suggestConditionArguments(
        @NotNull CommandContext<CommandSourceStack> ctx,
        @NotNull SuggestionsBuilder builder
    ) {
        String rawConditionId = StringArgumentType.getString(ctx, "condition-id");
        ConditionType<?> type = ConditionRegistry.findById(rawConditionId);
        if (type == null || type.argumentType() == null) {
            return builder.buildFuture();
        }
        String remaining = builder.getRemainingLowerCase();
        for (String validId : type.argumentType().validIds()) {
            if (validId.startsWith(remaining)) {
                builder.suggest(validId);
            }
        }
        return builder.buildFuture();
    }

    private static @NotNull CompletableFuture<Suggestions> suggestActiveConditionIdsForDummy(
        @NotNull CommandContext<CommandSourceStack> ctx,
        @NotNull ConditionManager conditionManager,
        @NotNull DummyManager dummyManager,
        @NotNull SuggestionsBuilder builder
    ) {
        DummyNpc dummy = dummyManager.findById(StringArgumentType.getString(ctx, "id"));
        if (dummy == null) {
            return suggestAllConditionIds(builder);
        }
        return suggestActiveConditionIds(conditionManager.conditionsOf(dummy.entityId()), builder);
    }

    private static @NotNull CompletableFuture<Suggestions> suggestActiveConditionIdsForPlayer(
        @NotNull CommandContext<CommandSourceStack> ctx,
        @NotNull ConditionManager conditionManager,
        @NotNull SuggestionsBuilder builder
    ) {
        Player target = resolvePlayer(ctx);
        if (target == null) {
            return suggestAllConditionIds(builder);
        }
        return suggestActiveConditionIds(conditionManager.conditionsOf(target.getUniqueId()), builder);
    }

    private static @NotNull CompletableFuture<Suggestions> suggestActiveConditionIds(
        @NotNull List<ConditionInstance<?>> active,
        @NotNull SuggestionsBuilder builder
    ) {
        String remaining = builder.getRemainingLowerCase();
        Set<String> ids = new LinkedHashSet<>();
        for (ConditionInstance<?> instance : active) {
            ids.add(instance.conditionId());
        }
        for (String id : ids) {
            if (id.startsWith(remaining)) {
                builder.suggest(id);
            }
        }
        return builder.buildFuture();
    }

    private static @NotNull CompletableFuture<Suggestions> suggestActiveConditionArgumentsForDummy(
        @NotNull CommandContext<CommandSourceStack> ctx,
        @NotNull ConditionManager conditionManager,
        @NotNull DummyManager dummyManager,
        @NotNull SuggestionsBuilder builder
    ) {
        DummyNpc dummy = dummyManager.findById(StringArgumentType.getString(ctx, "id"));
        if (dummy == null) {
            return suggestConditionArguments(ctx, builder);
        }
        return suggestActiveConditionArguments(
            conditionManager.conditionsOf(dummy.entityId()),
            StringArgumentType.getString(ctx, "condition-id"),
            builder
        );
    }

    private static @NotNull CompletableFuture<Suggestions> suggestActiveConditionArgumentsForPlayer(
        @NotNull CommandContext<CommandSourceStack> ctx,
        @NotNull ConditionManager conditionManager,
        @NotNull SuggestionsBuilder builder
    ) {
        Player target = resolvePlayer(ctx);
        if (target == null) {
            return suggestConditionArguments(ctx, builder);
        }
        return suggestActiveConditionArguments(
            conditionManager.conditionsOf(target.getUniqueId()),
            StringArgumentType.getString(ctx, "condition-id"),
            builder
        );
    }

    private static @NotNull CompletableFuture<Suggestions> suggestActiveConditionArguments(
        @NotNull List<ConditionInstance<?>> active,
        @NotNull String rawConditionId,
        @NotNull SuggestionsBuilder builder
    ) {
        String normalizedId = rawConditionId.trim().toLowerCase(Locale.ROOT);
        String remaining = builder.getRemainingLowerCase();
        Set<String> args = new LinkedHashSet<>();
        for (ConditionInstance<?> instance : active) {
            if (instance.conditionId().equals(normalizedId)) {
                String argId = instance.argumentId();
                if (argId != null) {
                    args.add(argId);
                }
            }
        }
        if (args.isEmpty()) {
            ConditionType<?> type = ConditionRegistry.findById(normalizedId);
            ConditionArgumentType<?> argType = type != null ? type.argumentType() : null;
            if (argType != null) {
                for (String validId : argType.validIds()) {
                    if (validId.startsWith(remaining)) {
                        builder.suggest(validId);
                    }
                }
            }
            return builder.buildFuture();
        }
        for (String arg : args) {
            if (arg.startsWith(remaining)) {
                builder.suggest(arg);
            }
        }
        return builder.buildFuture();
    }
}
