package com.zhigichan.cpumobs.ai.parallel.core;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

public class ParallelGoalSelector {
    public static class WrappedGoal extends ParallelGoal {
        private final ParallelGoal goal;
        private final int priority;
        private boolean isRunning;

        public WrappedGoal(int priority, ParallelGoal goal) {
            this.priority = priority;
            this.goal = goal;
        }

        public boolean canBeReplacedBy(WrappedGoal other) {
            return this.isInterruptable() && Integer.compare(other.getPriority(), this.getPriority()) == -1;
        }

        @Override
        public boolean canUse() {
            return this.goal.canUse();
        }

        @Override
        public boolean canContinueToUse() {
            return this.goal.canContinueToUse();
        }

        @Override
        public boolean isInterruptable() {
            return this.goal.isInterruptable();
        }

        @Override
        public void start() {
            if (!this.isRunning) {
                this.isRunning = true;
                this.goal.start();
            }
        }

        @Override
        public void stop() {
            if (this.isRunning) {
                this.isRunning = false;
                this.goal.stop();
            }
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return this.goal.requiresUpdateEveryTick();
        }

        @Override
        public void tick() {
            this.goal.tick();
        }

        @Override
        public EnumSet<Flag> getFlags() {
            return this.goal.getFlags();
        }

        public int getPriority() {
            return this.priority;
        }

        public boolean isRunning() {
            return this.isRunning;
        }
    }

    private static final WrappedGoal NO_GOAL = new WrappedGoal(Integer.MAX_VALUE, new ParallelGoal() {
        @Override
        public boolean canUse() {
            return false;
        }
    }) {
        @Override
        public boolean isRunning() {
            return false;
        }
    };

    private static final int TICK_RATE = 2;
    private final Map<ParallelGoal.Flag, WrappedGoal> lockedFlags = new EnumMap<>(ParallelGoal.Flag.class);
    private final List<WrappedGoal> availableGoals = new ArrayList<>();
    private final EnumSet<ParallelGoal.Flag> disabledFlags = EnumSet.noneOf(ParallelGoal.Flag.class);

    public void addGoal(int priority, ParallelGoal goal) {
        this.availableGoals.add(new WrappedGoal(priority, goal));
    }

    public String getRunningGoalNames() {
        StringBuilder sb = new StringBuilder();
        for (WrappedGoal goal : this.availableGoals) {
            if (goal.isRunning()) {
                if (!sb.isEmpty()) sb.append(" + ");
                String name = goal.goal.getClass().getSimpleName()
                        .replace("Parallel", "")
                        .replace("Goal", "");
                sb.append(name);
            }
        }
        return sb.isEmpty() ? "IDLE" : sb.toString();
    }

    public void tick(int localTick) {
        if ((localTick & 1) == 0) {
            for (WrappedGoal goal : this.availableGoals) {
                if (goal.isRunning() && (goalContainsAnyFlags(goal, this.disabledFlags) || !goal.canContinueToUse())) {
                    goal.stop();
                }
            }

            this.lockedFlags.entrySet().removeIf(entry -> !entry.getValue().isRunning());

            for (WrappedGoal goal : this.availableGoals) {
                if (!goal.isRunning()
                        && !goalContainsAnyFlags(goal, this.disabledFlags)
                        && goalCanBeReplacedForAllFlags(goal, this.lockedFlags)
                        && goal.canUse()) {
                    for (ParallelGoal.Flag flag : goal.getFlags()) {
                        WrappedGoal current = this.lockedFlags.getOrDefault(flag, NO_GOAL);
                        current.stop();
                        this.lockedFlags.put(flag, goal);
                    }
                    goal.start();
                }
            }

            for (WrappedGoal goal : this.availableGoals) {
                if (goal.isRunning()) {
                    goal.tick();
                }
            }
        } else {
            for (WrappedGoal goal : this.availableGoals) {
                if (goal.isRunning() && (goal.requiresUpdateEveryTick() || (localTick % TICK_RATE == 0))) {
                    goal.tick();
                }
            }
        }
    }

    private boolean goalContainsAnyFlags(WrappedGoal goal, EnumSet<ParallelGoal.Flag> disabled) {
        for (ParallelGoal.Flag flag : goal.getFlags()) {
            if (disabled.contains(flag)) {
                return true;
            }
        }
        return false;
    }

    private boolean goalCanBeReplacedForAllFlags(WrappedGoal goal, Map<ParallelGoal.Flag, WrappedGoal> flagMap) {
        for (ParallelGoal.Flag flag : goal.getFlags()) {
            if (!flagMap.getOrDefault(flag, NO_GOAL).canBeReplacedBy(goal)) {
                return false;
            }
        }
        return true;
    }
}
