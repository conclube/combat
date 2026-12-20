package com.example.combat.vote;

import com.example.combat.session.CombatRules;
import com.example.combat.session.Combatant;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Tracks an active vote inside a combat session (surrender or combat rule change).
 * The proposer cannot vote; every other participant in the combat session must vote Yes for it to pass.
 */
public final class CombatVote {

    private final UUID id;
    private final Proposal proposal;
    private final UUID proposerId;
    private final String proposerName;
    private final Map<UUID, Boolean> ballots = new LinkedHashMap<>();

    public CombatVote(@NotNull Proposal proposal, @NotNull Combatant proposer) {
        this.id = UUID.randomUUID();
        this.proposal = proposal;
        this.proposerId = proposer.id();
        this.proposerName = proposer.displayName();
    }

    public @NotNull UUID id() {
        return id;
    }

    public @NotNull Proposal proposal() {
        return proposal;
    }

    public @NotNull UUID proposerId() {
        return proposerId;
    }

    public @NotNull String proposerName() {
        return proposerName;
    }

    public boolean isProposer(@NotNull UUID combatantId) {
        return proposerId.equals(combatantId);
    }

    public boolean castVote(@NotNull UUID voterId, boolean approve) {
        if (isProposer(voterId)) {
            return false;
        }
        ballots.put(voterId, approve);
        return true;
    }

    public void removeVoter(@NotNull UUID voterId) {
        ballots.remove(voterId);
    }

    public @Nullable Boolean ballotOf(@NotNull UUID voterId) {
        return ballots.get(voterId);
    }

    public int yesCount() {
        int count = 0;
        for (Boolean vote : ballots.values()) {
            if (Boolean.TRUE.equals(vote)) {
                count++;
            }
        }
        return count;
    }

    public int noCount() {
        int count = 0;
        for (Boolean vote : ballots.values()) {
            if (Boolean.FALSE.equals(vote)) {
                count++;
            }
        }
        return count;
    }

    /**
     * Everyone except the proposer must vote Yes.
     */
    public static int requiredYes(int totalParticipants) {
        return Math.max(0, totalParticipants - 1);
    }

    public @NotNull Outcome evaluate(int totalParticipants) {
        int required = requiredYes(totalParticipants);
        if (required <= 0) {
            return Outcome.REJECTED;
        }
        if (noCount() > 0) {
            return Outcome.REJECTED;
        }
        if (yesCount() >= required) {
            return Outcome.PASSED;
        }
        return Outcome.OPEN;
    }

    public enum Outcome {
        OPEN,
        PASSED,
        REJECTED
    }

    public sealed interface Proposal permits Proposal.Surrender, Proposal.ChangeTimer, Proposal.ChangeFreeMovement, Proposal.ChangeLeaveTurns {

        @NotNull String shortTitle();

        @NotNull String description();

        record Surrender() implements Proposal {
            public static final Surrender INSTANCE = new Surrender();

            @Override
            public @NotNull String shortTitle() {
                return "Surrender";
            }

            @Override
            public @NotNull String description() {
                return "End combat by surrender";
            }
        }

        record ChangeTimer(int newTurnTimeLimitSeconds) implements Proposal {
            @Override
            public @NotNull String shortTitle() {
                return "Timer -> " + CombatRules.formatLimit(newTurnTimeLimitSeconds);
            }

            @Override
            public @NotNull String description() {
                return newTurnTimeLimitSeconds <= 0
                    ? "Disable the turn timer"
                    : "Change turn timer to " + CombatRules.formatLimit(newTurnTimeLimitSeconds);
            }
        }

        record ChangeFreeMovement(boolean allowFreeMovement) implements Proposal {
            @Override
            public @NotNull String shortTitle() {
                return "Free Movement -> " + CombatRules.formatFreeMovement(allowFreeMovement);
            }

            @Override
            public @NotNull String description() {
                return allowFreeMovement
                    ? "Allow everyone to move freely regardless of whose turn it is"
                    : "Restrict movement to the active turn only";
            }
        }

        record ChangeLeaveTurns(int newLeaveRequiredTurns) implements Proposal {
            public ChangeLeaveTurns {
                newLeaveRequiredTurns = CombatRules.clampLeaveTurns(newLeaveRequiredTurns);
            }

            @Override
            public @NotNull String shortTitle() {
                return "Leave Turns -> " + newLeaveRequiredTurns;
            }

            @Override
            public @NotNull String description() {
                return newLeaveRequiredTurns == 0
                    ? "Allow leaving combat after 0 turns (immediately on your turn)"
                    : "Change turns required before leaving combat to " + CombatRules.formatLeaveRequiredTurns(newLeaveRequiredTurns);
            }
        }
    }
}
