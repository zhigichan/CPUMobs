package com.zhigichan.cpumobs.ai.parallel.goal;

import com.zhigichan.cpumobs.ai.parallel.brain.ParallelMobContext;
import com.zhigichan.cpumobs.ai.parallel.core.ParallelGoal;

import java.util.EnumSet;
import java.util.concurrent.ThreadLocalRandom;

public class ParallelRandomLookAroundGoal extends ParallelGoal {
    private final ParallelMobContext ctx;
    private double relX;
    private double relZ;
    private int lookTime;

    public ParallelRandomLookAroundGoal(ParallelMobContext ctx) {
        this.ctx = ctx;
        this.setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        return ThreadLocalRandom.current().nextFloat() < 0.02F;
    }

    @Override
    public boolean canContinueToUse() {
        return this.lookTime >= 0;
    }

    @Override
    public void start() {
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        double angle = (Math.PI * 2.0) * rnd.nextDouble();
        this.relX = Math.cos(angle);
        this.relZ = Math.sin(angle);
        this.lookTime = 20 + rnd.nextInt(20);
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        this.lookTime--;
        ctx.navigation.setLookAt(ctx.chair.pos.x + this.relX, ctx.chair.pos.y + ctx.eyeHeight, ctx.chair.pos.z + this.relZ, 10.0F);
    }
}
