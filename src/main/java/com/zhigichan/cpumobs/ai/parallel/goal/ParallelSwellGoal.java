package com.zhigichan.cpumobs.ai.parallel.goal;

import com.zhigichan.cpumobs.ai.PlayerSnapshot;
import com.zhigichan.cpumobs.ai.parallel.brain.ParallelCreeperContext;
import com.zhigichan.cpumobs.ai.parallel.core.ParallelGoal;
import com.zhigichan.cpumobs.ai.parallel.core.ParallelWorldSensor;

import javax.annotation.Nullable;
import java.util.EnumSet;

public class ParallelSwellGoal extends ParallelGoal {
    private final ParallelCreeperContext ctx;
    @Nullable
    private PlayerSnapshot.Entry target;

    public ParallelSwellGoal(ParallelCreeperContext ctx) {
        this.ctx = ctx;
        this.setFlags(EnumSet.of(Flag.MOVE));
    }

    @Override
    public boolean canUse() {
        PlayerSnapshot.Entry living = ctx.targetPlayer;
        if (ctx.swellDir == 1) {
            return true;
        }
        return living != null && Double.compare(ctx.chair.pos.distanceToSqr(living.pos), 9.0) == -1;
    }

    @Override
    public void start() {
        ctx.navigation.stop();
        this.target = ctx.targetPlayer;
    }

    @Override
    public void stop() {
        this.target = null;
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        if (this.target == null) {
            ctx.swellDir = -1;
            return;
        }

        PlayerSnapshot.Entry fresh = findFreshPlayer(this.target.entityId);
        if (fresh == null || fresh.ignoreAggro) {
            ctx.swellDir = -1;
            return;
        }
        this.target = fresh;

        if (Double.compare(ctx.chair.pos.distanceToSqr(this.target.pos), 49.0) == 1) {
            ctx.swellDir = -1;
        } else if (!ParallelWorldSensor.hasLineOfSight(ctx.chair, ctx.getEyePosition(), ctx.getTargetEyePosition(this.target))) {
            ctx.swellDir = -1;
        } else {
            ctx.swellDir = 1;
        }
    }

    @Nullable
    private PlayerSnapshot.Entry findFreshPlayer(int entityId) {
        for (PlayerSnapshot.Entry p : PlayerSnapshot.ACTIVE_PLAYERS) {
            if (p.entityId == entityId) {
                return p;
            }
        }
        return null;
    }
}
