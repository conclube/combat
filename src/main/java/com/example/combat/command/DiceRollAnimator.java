package com.example.combat.command;

import com.example.combat.pack.DiceHudContributor;
import com.example.combat.pack.DiceSoundContributor;
import com.example.combat.pack.TurnQueueHudContributor;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.sound.SoundStop;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.NotNull;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.jetbrains.annotations.Nullable;

/**
 * Plays a 20 FPS pixel-art 3D rolling animation for all supported polyhedral dice
 * (d4, d6, d8, d10, d12, d20) using Minecraft Titles and custom BG3-referenced
 * resource-pack audio ({@code combat:dice.roll_d*}, {@code combat:dice.reveal*},
 * and {@code combat:dice.check_*}).
 */
public final class DiceRollAnimator {

    public enum CheckOutcome {
        NONE,
        CRITICAL_SUCCESS,
        SUCCESS,
        FAILURE,
        CRITICAL_FAILURE
    }

    public record SequenceStep(
        int sides,
        int finalBase,
        int difficulty,
        @Nullable Component rollingSubtitle,
        @NotNull CheckOutcome outcome,
        @NotNull Component resultSubtitle,
        int holdTicksAfterLand
    ) {
    }

    private static final int TOTAL_FRAMES = DiceHudContributor.FRAMES_PER_OUTCOME; // 48
    private static final int LAST_FRAME = TOTAL_FRAMES - 1;
    private static final int DUAL_SECOND_DIE_DELAY = 4;

    private static final Title.Times ANIMATION_FRAME_TIMES = Title.Times.times(
        Duration.ZERO,
        Duration.ofMillis(500),
        Duration.ZERO
    );
    private static final Title.Times FINAL_HOLD_TIMES = Title.Times.times(
        Duration.ZERO,
        Duration.ofMillis(1800),
        Duration.ofMillis(400)
    );
    private static final Title.Times CHECK_HOLD_TIMES = Title.Times.times(
        Duration.ZERO,
        Duration.ofMillis(2200),
        Duration.ofMillis(450)
    );

    private static final TextColor DROPPED_DIE_TINT = TextColor.color(0x5C5C66);
    private static final Component DUAL_DICE_GAP = TurnQueueHudContributor.space(4);

    private static final float ROLL_VOLUME = 0.88f;
    private static final float REVEAL_VOLUME = 0.68f;
    private static final float CHECK_VOLUME = 0.82f;
    private static final float CRIT_VOLUME = 0.88f;

    private final JavaPlugin plugin;
    private final Map<UUID, ActiveRoll> activeRolls = new HashMap<>();
    private final Map<UUID, Key> lastOutcomeSound = new HashMap<>();

    public DiceRollAnimator(@NotNull JavaPlugin plugin) {
        this.plugin = plugin;
    }

    public void playSingle(
        @NotNull Player player,
        int sides,
        int finalBase,
        int difficulty,
        @NotNull CheckOutcome outcome,
        @NotNull Component resultSubtitle,
        @NotNull Runnable onReveal
    ) {
        Key fontKey = DiceHudContributor.fontKey(sides);
        Key rollSound = DiceSoundContributor.rollSoundKey(sides);
        float rollPitch = randomPitch(0.990f, 1.010f);
        String label = "d" + sides;
        Key revealKey = resolveRevealSound(outcome, false, false);
        float revealVolume = resolveRevealVolume(outcome);
        Title.Times holdTimes = outcome == CheckOutcome.NONE ? FINAL_HOLD_TIMES : CHECK_HOLD_TIMES;

        startTickLoop(player, TOTAL_FRAMES, rollSound, null, tick -> {
            if (tick == 0) {
                playCustomSound(player, rollSound, ROLL_VOLUME, rollPitch);
            }

            Component title = dieGlyph(fontKey, DiceHudContributor.frameGlyph(sides, finalBase, tick), NamedTextColor.WHITE);
            if (tick < LAST_FRAME) {
                Component subtitle = statusSubtitle(tick, label, difficulty);
                player.showTitle(Title.title(title, subtitle, ANIMATION_FRAME_TIMES));
                return;
            }

            player.showTitle(Title.title(title, resultSubtitle, holdTimes));
            playCustomSound(player, revealKey, revealVolume, 1.0f);
            lastOutcomeSound.put(player.getUniqueId(), revealKey);
            onReveal.run();
        });
    }

    public void playDual(
        @NotNull Player player,
        int sides,
        int firstBase,
        int secondBase,
        boolean firstKept,
        boolean secondKept,
        boolean advantage,
        int difficulty,
        @NotNull CheckOutcome outcome,
        @NotNull Component resultSubtitle,
        @NotNull Runnable onReveal
    ) {
        Key fontKey = DiceHudContributor.fontKey(sides);
        Key rollSound = DiceSoundContributor.rollSoundKey(sides);
        float firstPitch = randomPitch(0.995f, 1.012f);
        float secondPitch = randomPitch(0.978f, 0.995f);
        int totalTicks = TOTAL_FRAMES + DUAL_SECOND_DIE_DELAY;
        int finalTick = totalTicks - 1;
        String modeLabel = "d" + sides + (advantage ? " (Advantage)" : " (Disadvantage)");
        Key revealKey = resolveRevealSound(outcome, true, advantage);
        float revealVolume = resolveRevealVolume(outcome);
        Title.Times holdTimes = outcome == CheckOutcome.NONE ? FINAL_HOLD_TIMES : CHECK_HOLD_TIMES;

        startTickLoop(player, totalTicks, rollSound, null, tick -> {
            int frame1 = Math.min(LAST_FRAME, tick);
            int frame2 = Math.max(0, Math.min(LAST_FRAME, tick - DUAL_SECOND_DIE_DELAY));

            if (tick == 0) {
                playCustomSound(player, rollSound, ROLL_VOLUME, firstPitch);
            } else if (tick == DUAL_SECOND_DIE_DELAY) {
                playCustomSound(player, rollSound, ROLL_VOLUME * 0.85f, secondPitch);
            }

            if (tick < finalTick) {
                Component die1 = dieGlyph(fontKey, DiceHudContributor.frameGlyph(sides, firstBase, frame1), NamedTextColor.WHITE);
                Component die2 = dieGlyph(fontKey, DiceHudContributor.frameGlyph(sides, secondBase, frame2), NamedTextColor.WHITE);
                Component subtitle = statusSubtitle(frame2, modeLabel, difficulty);
                player.showTitle(Title.title(die1.append(DUAL_DICE_GAP).append(die2), subtitle, ANIMATION_FRAME_TIMES));
                return;
            }

            Component die1 = dieGlyph(
                fontKey,
                DiceHudContributor.frameGlyph(sides, firstBase, LAST_FRAME),
                firstKept ? NamedTextColor.WHITE : DROPPED_DIE_TINT
            );
            Component die2 = dieGlyph(
                fontKey,
                DiceHudContributor.frameGlyph(sides, secondBase, LAST_FRAME),
                secondKept ? NamedTextColor.WHITE : DROPPED_DIE_TINT
            );
            player.showTitle(Title.title(die1.append(DUAL_DICE_GAP).append(die2), resultSubtitle, holdTimes));
            playCustomSound(player, revealKey, revealVolume, 1.0f);
            lastOutcomeSound.put(player.getUniqueId(), revealKey);
            onReveal.run();
        });
    }

    /**
     * Plays a back-to-back sequence of polyhedral dice rolls (e.g. {@code d20 -> d10 -> d10})
     * on {@code player}'s screen, invoking {@code onComplete} once the final roll finishes
     * holding (or {@code onAbort} if the player disconnects or the sequence is cancelled early).
     */
    public void playSequence(
        @NotNull Player player,
        @NotNull List<SequenceStep> steps,
        @NotNull Runnable onComplete,
        @NotNull Runnable onAbort
    ) {
        if (steps.isEmpty()) {
            onComplete.run();
            return;
        }

        List<SequenceStep> immutableSteps = List.copyOf(steps);
        int totalTicks = 0;
        for (SequenceStep step : immutableSteps) {
            totalTicks += TOTAL_FRAMES + Math.max(0, step.holdTicksAfterLand());
        }
        int finalTick = totalTicks - 1;
        boolean[] completed = {false};

        Runnable safeAbort = () -> {
            if (!completed[0]) {
                completed[0] = true;
                onAbort.run();
            }
        };

        Key initialSound = DiceSoundContributor.rollSoundKey(immutableSteps.getFirst().sides());
        startTickLoop(player, totalTicks, initialSound, safeAbort, tick -> {
            int remaining = tick;
            SequenceStep activeStep = immutableSteps.getFirst();
            for (SequenceStep step : immutableSteps) {
                int stepLength = TOTAL_FRAMES + Math.max(0, step.holdTicksAfterLand());
                if (remaining < stepLength) {
                    activeStep = step;
                    break;
                }
                remaining -= stepLength;
            }

            int sides = activeStep.sides();
            Key fontKey = DiceHudContributor.fontKey(sides);
            Key rollSound = DiceSoundContributor.rollSoundKey(sides);

            if (remaining == 0) {
                stopTrackedSounds(player);
                updateTrackedRollSound(player.getUniqueId(), rollSound);
                playCustomSound(player, rollSound, ROLL_VOLUME, randomPitch(0.990f, 1.010f));
            }

            if (remaining < LAST_FRAME) {
                Component title = dieGlyph(
                    fontKey,
                    DiceHudContributor.frameGlyph(sides, activeStep.finalBase(), remaining),
                    NamedTextColor.WHITE
                );
                Component subtitle = activeStep.rollingSubtitle() != null
                    ? activeStep.rollingSubtitle()
                    : statusSubtitle(remaining, "d" + sides, activeStep.difficulty());
                player.showTitle(Title.title(title, subtitle, ANIMATION_FRAME_TIMES));
            } else if (remaining == LAST_FRAME) {
                Component title = dieGlyph(
                    fontKey,
                    DiceHudContributor.frameGlyph(sides, activeStep.finalBase(), LAST_FRAME),
                    NamedTextColor.WHITE
                );
                long holdMs = Math.max(700L, Math.max(1, activeStep.holdTicksAfterLand()) * 50L + 250L);
                Title.Times stepHoldTimes = Title.Times.times(Duration.ZERO, Duration.ofMillis(holdMs), Duration.ZERO);
                player.showTitle(Title.title(title, activeStep.resultSubtitle(), stepHoldTimes));

                Key revealKey = resolveRevealSound(activeStep.outcome(), false, false);
                float revealVolume = resolveRevealVolume(activeStep.outcome());
                playCustomSound(player, revealKey, revealVolume, 1.0f);
                lastOutcomeSound.put(player.getUniqueId(), revealKey);
            }

            if (tick >= finalTick) {
                completed[0] = true;
                player.clearTitle();
                onComplete.run();
            }
        });
    }

    public void cancel(@NotNull UUID playerId) {
        ActiveRoll existing = activeRolls.remove(playerId);
        if (existing != null) {
            existing.task().cancel();
            if (existing.onAbort() != null) {
                existing.onAbort().run();
            }
        }
    }

    public void cancelAll() {
        List<ActiveRoll> snapshot = List.copyOf(activeRolls.values());
        activeRolls.clear();
        lastOutcomeSound.clear();
        for (ActiveRoll roll : snapshot) {
            roll.task().cancel();
            if (roll.onAbort() != null) {
                roll.onAbort().run();
            }
        }
    }

    private void startTickLoop(
        @NotNull Player player,
        int totalTicks,
        @NotNull Key rollSoundKey,
        @Nullable Runnable onAbort,
        @NotNull TickRenderer renderer
    ) {
        UUID playerId = player.getUniqueId();
        ActiveRoll previous = activeRolls.remove(playerId);
        if (previous != null) {
            previous.task().cancel();
            player.stopSound(SoundStop.named(previous.rollSoundKey()));
            if (previous.onAbort() != null) {
                previous.onAbort().run();
            }
        }
        Key prevOutcome = lastOutcomeSound.remove(playerId);
        if (prevOutcome != null) {
            player.stopSound(SoundStop.named(prevOutcome));
        }

        final int[] tick = {0};
        BukkitTask task = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (!player.isOnline()) {
                lastOutcomeSound.remove(playerId);
                cancel(playerId);
                return;
            }
            int currentTick = tick[0]++;
            if (currentTick >= totalTicks - 1) {
                ActiveRoll finished = activeRolls.remove(playerId);
                if (finished != null) {
                    finished.task().cancel();
                }
            }
            renderer.render(currentTick);
        }, 0L, 1L);

        activeRolls.put(playerId, new ActiveRoll(task, rollSoundKey, onAbort));
    }

    private void stopTrackedSounds(@NotNull Player player) {
        UUID playerId = player.getUniqueId();
        ActiveRoll active = activeRolls.get(playerId);
        if (active != null) {
            player.stopSound(SoundStop.named(active.rollSoundKey()));
        }
        Key prevOutcome = lastOutcomeSound.remove(playerId);
        if (prevOutcome != null) {
            player.stopSound(SoundStop.named(prevOutcome));
        }
    }

    private void updateTrackedRollSound(@NotNull UUID playerId, @NotNull Key rollSoundKey) {
        ActiveRoll active = activeRolls.get(playerId);
        if (active != null) {
            activeRolls.put(playerId, new ActiveRoll(active.task(), rollSoundKey, active.onAbort()));
        }
    }

    private static @NotNull Key resolveRevealSound(@NotNull CheckOutcome outcome, boolean dual, boolean advantage) {
        return switch (outcome) {
            case CRITICAL_SUCCESS -> DiceSoundContributor.CHECK_CRIT_SUCCESS;
            case SUCCESS -> DiceSoundContributor.CHECK_SUCCESS;
            case FAILURE -> DiceSoundContributor.CHECK_FAILURE;
            case CRITICAL_FAILURE -> DiceSoundContributor.CHECK_CRIT_FAILURE;
            case NONE -> {
                if (!dual) {
                    yield DiceSoundContributor.REVEAL_NORMAL;
                }
                yield advantage ? DiceSoundContributor.REVEAL_ADVANTAGE : DiceSoundContributor.REVEAL_DISADVANTAGE;
            }
        };
    }

    private static float resolveRevealVolume(@NotNull CheckOutcome outcome) {
        return switch (outcome) {
            case CRITICAL_SUCCESS, CRITICAL_FAILURE -> CRIT_VOLUME;
            case SUCCESS, FAILURE -> CHECK_VOLUME;
            case NONE -> REVEAL_VOLUME;
        };
    }

    private static void playCustomSound(@NotNull Player player, @NotNull Key key, float volume, float pitch) {
        player.playSound(Sound.sound(key, Sound.Source.MASTER, volume, pitch));
    }

    private static float randomPitch(float min, float max) {
        return (float) ThreadLocalRandom.current().nextDouble(min, max);
    }

    private static @NotNull Component statusSubtitle(int frame, @NotNull String label, int difficulty) {
        Component base;
        if (frame < 30) {
            base = Component.text("Rolling " + label + "...", NamedTextColor.GRAY);
        } else if (frame < 40) {
            base = Component.text("Landing...", NamedTextColor.DARK_GRAY);
        } else {
            base = Component.text("Settling...", NamedTextColor.DARK_GRAY);
        }

        if (difficulty > 0) {
            return base
                .append(Component.text("  •  ", NamedTextColor.DARK_GRAY))
                .append(Component.text("DC " + difficulty, NamedTextColor.GOLD));
        }
        return base;
    }

    private static @NotNull Component dieGlyph(@NotNull Key fontKey, @NotNull String glyph, @NotNull TextColor color) {
        return Component.text(glyph, color)
            .font(fontKey)
            .shadowColor(ShadowColor.none())
            .decoration(TextDecoration.BOLD, false)
            .decoration(TextDecoration.ITALIC, false);
    }

    private record ActiveRoll(
        @NotNull BukkitTask task,
        @NotNull Key rollSoundKey,
        @Nullable Runnable onAbort
    ) {
    }

    @FunctionalInterface
    private interface TickRenderer {
        void render(int tick);
    }
}
