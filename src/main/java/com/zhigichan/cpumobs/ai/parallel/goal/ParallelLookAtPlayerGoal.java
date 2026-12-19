package com.zhigichan.cpumobs.ai.parallel.goal;

import com.zhigichan.cpumobs.ai.PlayerSnapshot;
import com.zhigichan.cpumobs.ai.parallel.brain.ParallelMobContext;
import com.zhigichan.cpumobs.ai.parallel.core.ParallelGoal;

import javax.annotation.Nullable;
import java.util.EnumSet;
import java.util.concurrent.ThreadLocalRandom;

public class ParallelLookAtPlayerGoal extends ParallelGoal {
    private final ParallelMobContext ctx;
    private final float lookDistance;
    private final float probability;
    @Nullable
    private PlayerSnapshot.Entry lookAt;
    private int lookTime;

    public ParallelLookAtPlayerGoal(ParallelMobContext ctx, float lookDistance) {
        this(ctx, lookDistance, 0.02F);
    }

    public ParallelLookAtPlayerGoal(ParallelMobContext ctx, float lookDistance, float probability) {
        this.ctx = ctx;
        this.lookDistance = lookDistance;
        this.probability = probability;
        this.setFlags(EnumSet.of(Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        if (ThreadLocalRandom.current().nextFloat() >= this.probability) {
            return false;
        }
        if (ctx.targetPlayer != null) {
            this.lookAt = ctx.targetPlayer;
            return true;
        }

        PlayerSnapshot.Entry closest = null;
        double bestDistSq = (double) lookDistance * (double) lookDistance;
        for (PlayerSnapshot.Entry p : PlayerSnapshot.ACTIVE_PLAYERS) {
            double dSq = ctx.chair.pos.distanceToSqr(p.pos);
            if (dSq <= bestDistSq) {
                bestDistSq = dSq;
                closest = p;
            }
        }
        this.lookAt = closest;
        return this.lookAt != null;
    }

    @Override
    public boolean canContinueToUse() {
        if (this.lookAt == null || this.lookTime <= 0) {
            return false;
        }
        PlayerSnapshot.Entry fresh = findFreshPlayer(this.lookAt.entityId);
        if (fresh == null) {
            return false;
        }
        this.lookAt = fresh;
        return ctx.chair.pos.distanceToSqr(fresh.pos) <= (double) (lookDistance * lookDistance);
    }

    @Override
    public void start() {
        this.lookTime = this.adjustedTickDelay(40 + ThreadLocalRandom.current().nextInt(40));
    }

    @Override
    public void stop() {
        this.lookAt = null;
    }

    @Override
    public void tick() {
        if (this.lookAt != null) {
            ctx.navigation.setLookAt(this.lookAt.pos.x, this.lookAt.pos.y + 1.62, this.lookAt.pos.z, 10.0F);
            this.lookTime--;
        }
    }

    @Nullable
    private PlayerSnapshot.Entry findFreshPlayer(int entityId) {
        for (PlayerSnapshot.Entry p : PlayerSnapshot.ACTIVE_PLAYERS) {
            if (p.entityId == entityId) return p;
        }
        return null;
    }
}
