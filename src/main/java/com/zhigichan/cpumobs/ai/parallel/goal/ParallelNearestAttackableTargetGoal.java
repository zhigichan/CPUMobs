package com.zhigichan.cpumobs.ai.parallel.goal;

import com.zhigichan.cpumobs.ai.PlayerSnapshot;
import com.zhigichan.cpumobs.ai.parallel.brain.ParallelMobContext;
import com.zhigichan.cpumobs.ai.parallel.core.ParallelGoal;
import com.zhigichan.cpumobs.ai.parallel.core.ParallelWorldSensor;

import javax.annotation.Nullable;
import java.util.EnumSet;
import java.util.concurrent.ThreadLocalRandom;

public class ParallelNearestAttackableTargetGoal extends ParallelGoal {
    private final ParallelMobContext ctx;
    private final int randomInterval;
    private final boolean mustSee;
    private int unseenTicks = 0;

    @Nullable
    private PlayerSnapshot.Entry candidate;

    public ParallelNearestAttackableTargetGoal(ParallelMobContext ctx, boolean mustSee) {
        this.ctx = ctx;
        this.mustSee = mustSee;
        this.randomInterval = reducedTickDelay(10);
        this.setFlags(EnumSet.of(Flag.TARGET));
    }

    @Override
    public boolean canUse() {
        // Размазано на 3 шага селектора (6 тиков)
        if (this.randomInterval > 0 && (ctx.localTick % 6) != 0) {
            return false;
        }
        findTarget();
        return this.candidate != null;
    }

    @Override
    public boolean canContinueToUse() {
        PlayerSnapshot.Entry current = ctx.targetPlayer;
        if (current == null || current.ignoreAggro) {
            return false;
        }
        double maxDist = ctx.followRange;
        if (ctx.chair.pos.distanceToSqr(current.pos) > maxDist * maxDist) {
            return false;
        }
        if (this.mustSee) {
            if (ParallelWorldSensor.hasLineOfSight(ctx.chair, ctx.getEyePosition(), ctx.getTargetEyePosition(current))) {
                this.unseenTicks = 0;
            } else if (++this.unseenTicks > reducedTickDelay(60)) {
                return false;
            }
        }
        return true;
    }

    @Override
    public void start() {
        ctx.targetPlayer = this.candidate;
        ctx.chair.aggroTargetId = this.candidate != null ? this.candidate.entityId : -1;
        this.unseenTicks = 0;
    }

    @Override
    public void stop() {
        ctx.targetPlayer = null;
        ctx.chair.aggroTargetId = -1;
        this.candidate = null;
    }

    private void findTarget() {
        PlayerSnapshot.Entry closest = null;
        double bestDistSq = ctx.followRange * ctx.followRange;

        for (PlayerSnapshot.Entry p : PlayerSnapshot.ACTIVE_PLAYERS) {
            if (p.ignoreAggro) continue;
            if (Math.abs(p.pos.y - ctx.chair.pos.y) > ctx.followRange) continue;

            double dSq = ctx.chair.pos.distanceToSqr(p.pos);
            if (Double.compare(dSq, bestDistSq) == -1) {
                if (!mustSee || ParallelWorldSensor.hasLineOfSight(ctx.chair, ctx.getEyePosition(), ctx.getTargetEyePosition(p))) {
                    bestDistSq = dSq;
                    closest = p;
                }
            }
        }
        this.candidate = closest;
    }
}
