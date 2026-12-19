package com.zhigichan.cpumobs.ai.parallel.goal;

import com.zhigichan.cpumobs.ai.PlayerSnapshot;
import com.zhigichan.cpumobs.ai.parallel.brain.ParallelMobContext;
import com.zhigichan.cpumobs.ai.parallel.core.ParallelGoal;

import java.util.EnumSet;

public class ParallelHurtByTargetGoal extends ParallelGoal {
    private final ParallelMobContext ctx;
    private int timestamp;

    public ParallelHurtByTargetGoal(ParallelMobContext ctx) {
        this.ctx = ctx;
        this.setFlags(EnumSet.of(Flag.TARGET));
    }

    @Override
    public boolean canUse() {
        int hurtTime = ctx.lastHurtByTimestamp;
        int attackerId = ctx.lastHurtByPlayerId;
        boolean ignoreGoat = (ctx instanceof com.zhigichan.cpumobs.ai.parallel.brain.ParallelCreeperContext creeperCtx) && creeperCtx.lastHurtByIsGoat;
        if (hurtTime == this.timestamp || attackerId == -1 || ignoreGoat) {
            return false;
        }
        for (PlayerSnapshot.Entry p : PlayerSnapshot.ACTIVE_PLAYERS) {
            if (p.entityId == attackerId && !p.ignoreAggro) {
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean canContinueToUse() {
        PlayerSnapshot.Entry current = ctx.targetPlayer;
        if (current == null || current.ignoreAggro) {
            return false;
        }
        double maxDist = ctx.followRange;
        return ctx.chair.pos.distanceToSqr(current.pos) <= maxDist * maxDist;
    }

    @Override
    public void start() {
        int attackerId = ctx.lastHurtByPlayerId;
        for (PlayerSnapshot.Entry p : PlayerSnapshot.ACTIVE_PLAYERS) {
            if (p.entityId == attackerId && !p.ignoreAggro) {
                ctx.targetPlayer = p;
                ctx.chair.aggroTargetId = p.entityId;
                break;
            }
        }
        this.timestamp = ctx.lastHurtByTimestamp;
    }

    @Override
    public void stop() {
        ctx.targetPlayer = null;
        ctx.chair.aggroTargetId = -1;
    }
}
