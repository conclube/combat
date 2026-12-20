package com.example.combat.session;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Mutable per-session combat rules:
 * <ul>
 *     <li>Turn timer (default 5 minutes / 300s)</li>
 *     <li>Free movement regardless of active turn (default Off)</li>
 *     <li>Consecutive peaceful turns required before leaving combat (0-10, default 3)</li>
 * </ul>
 */
public final class CombatRules {

    public static final int DEFAULT_TURN_TIME_LIMIT_SECONDS = 300;
    public static final int MAX_TURN_TIME_LIMIT_SECONDS = 24 * 3600;
    public static final boolean DEFAULT_FREE_MOVEMENT = false;
    public static final int DEFAULT_LEAVE_REQUIRED_TURNS = 3;
    public static final int MIN_LEAVE_REQUIRED_TURNS = 0;
    public static final int MAX_LEAVE_REQUIRED_TURNS = 10;

    private static final Pattern DURATION_TOKEN = Pattern.compile("(\\d+)\\s*([hms])");

    private int turnTimeLimitSeconds;
    private boolean freeMovement;
    private int leaveRequiredTurns;

    public CombatRules(int initialTurnTimeLimitSeconds) {
        this(initialTurnTimeLimitSeconds, DEFAULT_FREE_MOVEMENT, DEFAULT_LEAVE_REQUIRED_TURNS);
    }

    public CombatRules(int initialTurnTimeLimitSeconds, boolean initialFreeMovement, int initialLeaveRequiredTurns) {
        this.turnTimeLimitSeconds = clampSeconds(initialTurnTimeLimitSeconds);
        this.freeMovement = initialFreeMovement;
        this.leaveRequiredTurns = clampLeaveTurns(initialLeaveRequiredTurns);
    }

    public int turnTimeLimitSeconds() {
        return turnTimeLimitSeconds;
    }

    public void setTurnTimeLimitSeconds(int seconds) {
        this.turnTimeLimitSeconds = clampSeconds(seconds);
    }

    public boolean freeMovement() {
        return freeMovement;
    }

    public void setFreeMovement(boolean freeMovement) {
        this.freeMovement = freeMovement;
    }

    public int leaveRequiredTurns() {
        return leaveRequiredTurns;
    }

    public void setLeaveRequiredTurns(int turns) {
        this.leaveRequiredTurns = clampLeaveTurns(turns);
    }

    public @NotNull String formattedTurnTimeLimit() {
        return formatLimit(turnTimeLimitSeconds);
    }

    public @NotNull String formattedFreeMovement() {
        return formatFreeMovement(freeMovement);
    }

    public @NotNull String formattedLeaveRequiredTurns() {
        return formatLeaveRequiredTurns(leaveRequiredTurns);
    }

    public static @NotNull String formatLimit(int seconds) {
        return seconds <= 0 ? "Disabled" : TurnQueueBossBar.formatDuration(seconds);
    }

    public static @NotNull String formatFreeMovement(boolean freeMovement) {
        return freeMovement ? "On" : "Off";
    }

    public static @NotNull String formatLeaveRequiredTurns(int turns) {
        int clamped = clampLeaveTurns(turns);
        if (clamped == 0) {
            return "0 turns (Instant)";
        }
        return clamped == 1 ? "1 turn" : clamped + " turns";
    }

    public static int clampLeaveTurns(int turns) {
        return Math.max(MIN_LEAVE_REQUIRED_TURNS, Math.min(MAX_LEAVE_REQUIRED_TURNS, turns));
    }

    /**
     * Parses a human-readable duration string into seconds.
     * Accepts formats like {@code "5m"}, {@code "30s"}, {@code "1h 30m"}, {@code "2m 15s"},
     * plain integer seconds like {@code "120"}, or {@code "0"} / {@code "off"} / {@code "none"} to disable.
     *
     * @return parsed seconds in {@code [0, MAX_TURN_TIME_LIMIT_SECONDS]}, or {@code null} if invalid
     */
    public static @Nullable Integer parseDurationSeconds(@Nullable String rawInput) {
        if (rawInput == null) {
            return null;
        }
        String trimmed = rawInput.trim().toLowerCase(Locale.ROOT);
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.equals("off") || trimmed.equals("none") || trimmed.equals("disable") || trimmed.equals("disabled")) {
            return 0;
        }

        // Plain integer seconds
        if (trimmed.chars().allMatch(Character::isDigit)) {
            try {
                long parsed = Long.parseLong(trimmed);
                if (parsed < 0 || parsed > MAX_TURN_TIME_LIMIT_SECONDS) {
                    return null;
                }
                return (int) parsed;
            } catch (NumberFormatException e) {
                return null;
            }
        }

        // Tokenized h/m/s format (e.g. "1h 5m 30s", "2m30s", "45s")
        Matcher matcher = DURATION_TOKEN.matcher(trimmed);
        long total = 0;
        int cursor = 0;
        boolean matchedAny = false;

        while (matcher.find()) {
            String between = trimmed.substring(cursor, matcher.start()).trim();
            if (!between.isEmpty()) {
                return null;
            }
            matchedAny = true;
            long value;
            try {
                value = Long.parseLong(matcher.group(1));
            } catch (NumberFormatException e) {
                return null;
            }
            long multiplier = switch (matcher.group(2)) {
                case "h" -> 3600L;
                case "m" -> 60L;
                case "s" -> 1L;
                default -> 0L;
            };
            total += value * multiplier;
            if (total > MAX_TURN_TIME_LIMIT_SECONDS) {
                return null;
            }
            cursor = matcher.end();
        }

        if (!matchedAny || !trimmed.substring(cursor).trim().isEmpty()) {
            return null;
        }
        return (int) total;
    }

    private static int clampSeconds(int seconds) {
        if (seconds <= 0) {
            return 0;
        }
        return Math.min(seconds, MAX_TURN_TIME_LIMIT_SECONDS);
    }
}
