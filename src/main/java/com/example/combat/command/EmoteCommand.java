package com.example.combat.command;

import com.example.combat.session.CombatManager;
import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.tree.LiteralCommandNode;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

public final class EmoteCommand {

    private static final double EMOTE_RADIUS = 15.0;
    private static final double EMOTE_RADIUS_SQUARED = EMOTE_RADIUS * EMOTE_RADIUS;

    private EmoteCommand() {
    }

    public static @NotNull LiteralCommandNode<CommandSourceStack> create(@NotNull CombatManager combatManager) {
        return Commands.literal("emote")
            .then(Commands.argument("message", StringArgumentType.greedyString())
                .executes(ctx -> {
                    CommandSender sender = ctx.getSource().getSender();
                    if (!(sender instanceof Player player)) {
                        sender.sendMessage(Component.text("Only players can execute /emote.", NamedTextColor.RED));
                        return 0;
                    }

                    String message = StringArgumentType.getString(ctx, "message").trim();
                    if (message.isEmpty()) {
                        player.sendMessage(Component.text("Emote message cannot be empty.", NamedTextColor.RED));
                        return 0;
                    }

                    if (combatManager.promptJoinCombatViaEmote(player, message, () -> broadcastEmote(player, message))) {
                        return Command.SINGLE_SUCCESS;
                    }

                    broadcastEmote(player, message);
                    return Command.SINGLE_SUCCESS;
                })
            )
            .build();
    }

    public static @NotNull String formatEmoteText(@NotNull String senderName, @NotNull String message) {
        return senderName + " " + message;
    }

    public static @NotNull Component formatEmote(@NotNull String senderName, @NotNull String message) {
        return Component.text(formatEmoteText(senderName, message));
    }

    public static void broadcastEmote(@NotNull Player player, @NotNull String message) {
        broadcastEmote(player.getName(), player.getLocation(), message);
    }

    public static void broadcastEmote(@NotNull String senderName, @NotNull Location origin, @NotNull String message) {
        if (origin.getWorld() == null) {
            return;
        }
        Component formatted = formatEmote(senderName, message);
        for (Player recipient : origin.getWorld().getPlayers()) {
            if (recipient.getLocation().distanceSquared(origin) <= EMOTE_RADIUS_SQUARED) {
                recipient.sendMessage(formatted);
            }
        }
    }
}
