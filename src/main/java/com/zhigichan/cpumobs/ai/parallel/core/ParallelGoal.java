package com.zhigichan.cpumobs.ai.parallel.core;

import java.util.EnumSet;

public abstract class ParallelGoal {
    private final EnumSet<Flag> flags = EnumSet.noneOf(Flag.class);

    public abstract boolean canUse();

    public boolean canContinueToUse() {
        return this.canUse();
    }

    public boolean isInterruptable() {
        return true;
    }

    public void start() {
    }

    public void stop() {
    }

    public boolean requiresUpdateEveryTick() {
        return false;
    }

    public void tick() {
    }

    public void setFlags(EnumSet<Flag> flagSet) {
        this.flags.clear();
        this.flags.addAll(flagSet);
    }

    public EnumSet<Flag> getFlags() {
        return this.flags;
    }

    protected int adjustedTickDelay(int adjustment) {
        return this.requiresUpdateEveryTick() ? adjustment : reducedTickDelay(adjustment);
    }

    protected static int reducedTickDelay(int reduction) {
        return Math.max(1, (reduction + 1) / 2);
    }

    public enum Flag {
        MOVE,
        LOOK,
        JUMP,
        TARGET
    }
}
