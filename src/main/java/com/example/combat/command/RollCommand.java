package com.example.combat.command;

import com.example.combat.command.DiceRollAnimator.CheckOutcome;
import com.example.combat.util.Xoroshiro128PlusPlus;
import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.tree.LiteralCommandNode;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

public final class RollCommand {

    private static final int[] DICE_SIDES = {4, 6, 8, 10, 12, 20};
    private static final int MIN_DIFFICULTY = 0;
    private static final int MAX_DIFFICULTY = 99;

    private RollCommand() {
    }

    public static @NotNull LiteralCommandNode<CommandSourceStack> create(
        @NotNull DiceRollAnimator animator,
        @NotNull Xoroshiro128PlusPlus diceRng
    ) {
        LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal("roll");
        for (int sides : DICE_SIDES) {
            root.then(createDieBranch(sides, animator, diceRng));
        }
        return root.build();
    }

    private static @NotNull LiteralArgumentBuilder<CommandSourceStack> createDieBranch(
        int sides,
        @NotNull DiceRollAnimator animator,
        @NotNull Xoroshiro128PlusPlus diceRng
    ) {
        RequiredArgumentBuilder<CommandSourceStack, Integer> modifierArg =
            Commands.argument("modifier", IntegerArgumentType.integer())
                .executes(ctx -> executeRoll(
                    ctx.getSource().getSender(),
                    sides,
                    IntegerArgumentType.getInteger(ctx, "modifier"),
                    0,
                    RollMode.NORMAL,
                    animator,
                    diceRng
                ));

        // Linear positional tree so Brigadier displays clean, non-misleading usage:
        //   d20: [<modifier>] [<difficulty>] [advantage|disadvantage]  (difficulty 0 = none, 1..99 = DC)
        //   d4..d12: [<modifier>] [advantage|disadvantage]
        if (sides == 20) {
            modifierArg.then(Commands.argument("difficulty", IntegerArgumentType.integer(MIN_DIFFICULTY, MAX_DIFFICULTY))
                .executes(ctx -> executeRoll(
                    ctx.getSource().getSender(),
                    sides,
                    IntegerArgumentType.getInteger(ctx, "modifier"),
                    IntegerArgumentType.getInteger(ctx, "difficulty"),
                    RollMode.NORMAL,
                    animator,
                    diceRng
                ))
                .then(Commands.literal("advantage")
                    .executes(ctx -> executeRoll(
                        ctx.getSource().getSender(),
                        sides,
                        IntegerArgumentType.getInteger(ctx, "modifier"),
                        IntegerArgumentType.getInteger(ctx, "difficulty"),
                        RollMode.ADVANTAGE,
                        animator,
                        diceRng
                    )))
                .then(Commands.literal("disadvantage")
                    .executes(ctx -> executeRoll(
                        ctx.getSource().getSender(),
                        sides,
                        IntegerArgumentType.getInteger(ctx, "modifier"),
                        IntegerArgumentType.getInteger(ctx, "difficulty"),
                        RollMode.DISADVANTAGE,
                        animator,
                        diceRng
                    )))
            );
        } else {
            modifierArg
                .then(Commands.literal("advantage")
                    .executes(ctx -> executeRoll(
                        ctx.getSource().getSender(),
                        sides,
                        IntegerArgumentType.getInteger(ctx, "modifier"),
                        0,
                        RollMode.ADVANTAGE,
                        animator,
                        diceRng
                    )))
                .then(Commands.literal("disadvantage")
                    .executes(ctx -> executeRoll(
                        ctx.getSource().getSender(),
                        sides,
                        IntegerArgumentType.getInteger(ctx, "modifier"),
                        0,
                        RollMode.DISADVANTAGE,
                        animator,
                        diceRng
                    )));
        }

        return Commands.literal("d" + sides)
            .executes(ctx -> executeRoll(ctx.getSource().getSender(), sides, 0, 0, RollMode.NORMAL, animator, diceRng))
            .then(modifierArg);
    }

    private static int executeRoll(
        @NotNull CommandSender sender,
        int sides,
        int modifier,
        int difficulty,
        @NotNull RollMode mode,
        @NotNull DiceRollAnimator animator,
        @NotNull Xoroshiro128PlusPlus diceRng
    ) {
        int activeDifficulty = sides == 20 ? difficulty : 0;

        if (mode == RollMode.NORMAL) {
            int base = diceRng.nextInt(1, sides + 1);
            long total = (long) base + modifier;
            CheckOutcome outcome = evaluateOutcome(sides, base, total, activeDifficulty);

            String expr = formatExpression(base, modifier);
            String hoverText = buildSingleHover(sides, base, modifier, total, expr, activeDifficulty, outcome);

            Component exprComp = Component.text(expr, NamedTextColor.WHITE)
                .hoverEvent(HoverEvent.showText(Component.text(hoverText, outcomeColorOrGray(outcome))));
            Component message = appendOutcomeSuffix(exprComp, activeDifficulty, outcome, false);

            if (sender instanceof Player player) {
                Component subtitle = appendOutcomeSuffix(
                    Component.text(expr, NamedTextColor.WHITE),
                    activeDifficulty,
                    outcome,
                    true
                );
                animator.playSingle(player, sides, base, activeDifficulty, outcome, subtitle, () -> player.sendMessage(message));
            } else {
                sender.sendMessage(message);
            }
            return Command.SINGLE_SUCCESS;
        }

        int firstBase = diceRng.nextInt(1, sides + 1);
        int secondBase = diceRng.nextInt(1, sides + 1);
        long firstTotal = (long) firstBase + modifier;
        long secondTotal = (long) secondBase + modifier;

        boolean firstKept;
        boolean secondKept;
        int effectiveBase;
        long effectiveTotal;
        if (mode == RollMode.ADVANTAGE) {
            firstKept = firstTotal >= secondTotal;
            secondKept = secondTotal >= firstTotal;
            effectiveBase = Math.max(firstBase, secondBase);
            effectiveTotal = Math.max(firstTotal, secondTotal);
        } else {
            firstKept = firstTotal <= secondTotal;
            secondKept = secondTotal <= firstTotal;
            effectiveBase = Math.min(firstBase, secondBase);
            effectiveTotal = Math.min(firstTotal, secondTotal);
        }

        CheckOutcome outcome = evaluateOutcome(sides, effectiveBase, effectiveTotal, activeDifficulty);

        NamedTextColor keptColor = mode == RollMode.ADVANTAGE ? NamedTextColor.GREEN : NamedTextColor.RED;
        String firstExpr = formatExpression(firstBase, modifier);
        String secondExpr = formatExpression(secondBase, modifier);

        Component firstPart = formatRollPart(firstExpr, firstTotal, sides, modifier, firstKept, keptColor);
        Component secondPart = formatRollPart(secondExpr, secondTotal, sides, modifier, secondKept, keptColor);

        Component pairComp = firstPart
            .append(Component.text(", ", NamedTextColor.GRAY))
            .append(secondPart);
        Component message = appendOutcomeSuffix(pairComp, activeDifficulty, outcome, false);

        if (sender instanceof Player player) {
            Component subtitle = appendOutcomeSuffix(pairComp, activeDifficulty, outcome, true);
            animator.playDual(
                player,
                sides,
                firstBase,
                secondBase,
                firstKept,
                secondKept,
                mode == RollMode.ADVANTAGE,
                activeDifficulty,
                outcome,
                subtitle,
                () -> player.sendMessage(message)
            );
        } else {
            sender.sendMessage(message);
        }
        return Command.SINGLE_SUCCESS;
    }

    /**
     * Evaluates d20 check outcome against a difficulty in [1, 99].
     * Natural 20 is always a Critical Success (even if difficulty > 20);
     * Natural 1 is always a Critical Failure (even if difficulty == 1 or 1 + modifier >= difficulty).
     */
    static @NotNull CheckOutcome evaluateOutcome(int sides, int naturalRoll, long total, int difficulty) {
        if (sides != 20 || difficulty <= 0) {
            return CheckOutcome.NONE;
        }
        if (naturalRoll == 20) {
            return CheckOutcome.CRITICAL_SUCCESS;
        }
        if (naturalRoll == 1) {
            return CheckOutcome.CRITICAL_FAILURE;
        }
        return total >= difficulty ? CheckOutcome.SUCCESS : CheckOutcome.FAILURE;
    }

    private static @NotNull Component appendOutcomeSuffix(
        @NotNull Component base,
        int difficulty,
        @NotNull CheckOutcome outcome,
        boolean titleStyle
    ) {
        if (outcome == CheckOutcome.NONE || difficulty <= 0) {
            return base;
        }
        String label = switch (outcome) {
            case CRITICAL_SUCCESS -> titleStyle ? "CRITICAL SUCCESS" : "Critical Success";
            case SUCCESS -> titleStyle ? "SUCCESS" : "Success";
            case FAILURE -> titleStyle ? "FAILURE" : "Failure";
            case CRITICAL_FAILURE -> titleStyle ? "CRITICAL FAILURE" : "Critical Failure";
            case NONE -> "";
        };
        NamedTextColor color = outcomeColor(outcome);
        Component badge = Component.text(label, color, TextDecoration.BOLD);
        Component separator = Component.text(titleStyle ? "  •  " : " — ", NamedTextColor.DARK_GRAY);
        Component dcSuffix = Component.text(" (DC " + difficulty + ")", NamedTextColor.GRAY);
        return base.append(separator).append(badge).append(dcSuffix);
    }

    private static @NotNull String buildSingleHover(
        int sides,
        int base,
        int modifier,
        long total,
        @NotNull String expr,
        int difficulty,
        @NotNull CheckOutcome outcome
    ) {
        String rollDesc = modifier == 0
            ? "d" + sides + ": " + base
            : "d" + sides + ": " + expr + " = " + total;
        if (outcome == CheckOutcome.NONE || difficulty <= 0) {
            return rollDesc;
        }
        String outcomeDesc = switch (outcome) {
            case CRITICAL_SUCCESS -> "Critical Success (Natural 20)";
            case SUCCESS -> "Success";
            case FAILURE -> "Failure";
            case CRITICAL_FAILURE -> "Critical Failure (Natural 1)";
            case NONE -> "";
        };
        return rollDesc + " vs DC " + difficulty + " — " + outcomeDesc;
    }

    private static @NotNull NamedTextColor outcomeColor(@NotNull CheckOutcome outcome) {
        return switch (outcome) {
            case CRITICAL_SUCCESS -> NamedTextColor.GOLD;
            case SUCCESS -> NamedTextColor.GREEN;
            case FAILURE -> NamedTextColor.RED;
            case CRITICAL_FAILURE -> NamedTextColor.DARK_RED;
            case NONE -> NamedTextColor.GRAY;
        };
    }

    private static @NotNull NamedTextColor outcomeColorOrGray(@NotNull CheckOutcome outcome) {
        return outcome == CheckOutcome.NONE ? NamedTextColor.GRAY : outcomeColor(outcome);
    }

    private static @NotNull Component formatRollPart(
        @NotNull String expr,
        long total,
        int sides,
        int modifier,
        boolean kept,
        @NotNull NamedTextColor keptColor
    ) {
        Component part = kept
            ? Component.text(expr, keptColor)
            : Component.text(expr, NamedTextColor.DARK_GRAY);

        String status = kept ? "Kept" : "Dropped";
        String hoverText = modifier == 0
            ? "d" + sides + " (" + status + "): " + total
            : "d" + sides + " (" + status + "): " + expr + " = " + total;
        return part.hoverEvent(HoverEvent.showText(
            Component.text(hoverText, kept ? keptColor : NamedTextColor.GRAY)
        ));
    }

    private static @NotNull String formatExpression(int baseRoll, int modifier) {
        if (modifier == 0) {
            return String.valueOf(baseRoll);
        }
        if (modifier < 0) {
            return baseRoll + " - " + Math.abs((long) modifier);
        }
        return baseRoll + " + " + modifier;
    }

    private enum RollMode {
        NORMAL,
        ADVANTAGE,
        DISADVANTAGE
    }
}
