package com.zhigichan.cpumobs.ai.parallel.goal;

import com.zhigichan.cpumobs.ai.parallel.brain.ParallelMobContext;
import com.zhigichan.cpumobs.ai.parallel.core.ParallelGoal;
import com.zhigichan.cpumobs.ai.parallel.core.ParallelWorldSensor;

import java.util.EnumSet;
import java.util.concurrent.ThreadLocalRandom;

public class ParallelFloatGoal extends ParallelGoal {
    private static final double FLUID_JUMP_THRESHOLD = 0.4;
    private final ParallelMobContext ctx;

    public ParallelFloatGoal(ParallelMobContext ctx) {
        this.ctx = ctx;
        this.setFlags(EnumSet.of(Flag.JUMP));
        ctx.navigation.setCanFloat(true);
    }

    @Override
    public boolean canUse() {
        return (ParallelWorldSensor.isInWater(ctx.chair) && ParallelWorldSensor.getFluidHeight(ctx.chair) > FLUID_JUMP_THRESHOLD)
                || ParallelWorldSensor.isInLava(ctx.chair);
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        if (ThreadLocalRandom.current().nextFloat() < 0.8F) {
            ctx.chair.velY = 0.42;
            ctx.chair.onGroundFlag = false;
        }
    }
}
