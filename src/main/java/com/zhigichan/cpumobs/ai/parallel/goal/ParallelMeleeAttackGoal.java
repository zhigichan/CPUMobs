package com.zhigichan.cpumobs.ai.parallel.goal;

import com.zhigichan.cpumobs.ai.PlayerSnapshot;
import com.zhigichan.cpumobs.ai.parallel.brain.ParallelMobContext;
import com.zhigichan.cpumobs.ai.parallel.core.ParallelGoal;
import com.zhigichan.cpumobs.ai.parallel.core.ParallelPath;
import com.zhigichan.cpumobs.ai.parallel.core.ParallelWorldSensor;

import javax.annotation.Nullable;
import java.util.EnumSet;
import java.util.concurrent.ThreadLocalRandom;

public class ParallelMeleeAttackGoal extends ParallelGoal {
    private final ParallelMobContext ctx;
    private final double speedModifier;
    private final boolean followingTargetEvenIfNotSeen;

    @Nullable
    private ParallelPath path;
    private double pathedTargetX;
    private double pathedTargetY;
    private double pathedTargetZ;
    private int ticksUntilNextPathRecalculation;
    private int ticksUntilNextAttack;

    public ParallelMeleeAttackGoal(ParallelMobContext ctx, double speedModifier, boolean followingTargetEvenIfNotSeen) {
        this.ctx = ctx;
        this.speedModifier = speedModifier;
        this.followingTargetEvenIfNotSeen = followingTargetEvenIfNotSeen;
        this.setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        // Размазано на 10 шагов селектора (20 тиков) — теперь срабатывает у каждого стула
        if ((ctx.localTick % 20) != 0) {
            return false;
        }
        PlayerSnapshot.Entry target = ctx.targetPlayer;
        if (target == null || target.ignoreAggro) {
            return false;
        }
        this.path = ctx.navigation.createPath(target.pos.x, target.pos.y, target.pos.z, 0);
        return (this.path != null && this.path.getNodeCount() > 0) || ctx.isWithinMeleeAttackRange(target);
    }

    @Override
    public boolean canContinueToUse() {
        PlayerSnapshot.Entry target = ctx.targetPlayer;
        if (target == null || target.ignoreAggro) {
            return false;
        }
        if (!this.followingTargetEvenIfNotSeen) {
            return !ctx.navigation.isDone();
        }
        return true;
    }

    @Override
    public void start() {
        ctx.navigation.moveTo(this.path, this.speedModifier);
        this.ticksUntilNextPathRecalculation = 0;
        this.ticksUntilNextAttack = 0;
        this.pathedTargetX = 0.0;
        this.pathedTargetY = 0.0;
        this.pathedTargetZ = 0.0;
    }

    @Override
    public void stop() {
        PlayerSnapshot.Entry target = ctx.targetPlayer;
        if (target != null && target.ignoreAggro) {
            ctx.targetPlayer = null;
            ctx.chair.aggroTargetId = -1;
        }
        ctx.navigation.stop();
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        PlayerSnapshot.Entry target = ctx.targetPlayer;
        if (target == null) return;

        ctx.navigation.setLookAt(target.pos.x, target.pos.y + 1.62, target.pos.z, 30.0F);
        this.ticksUntilNextPathRecalculation = Math.max(this.ticksUntilNextPathRecalculation - 1, 0);

        boolean canSee = ParallelWorldSensor.hasLineOfSight(ctx.chair, ctx.getEyePosition(), ctx.getTargetEyePosition(target));
        ThreadLocalRandom rnd = ThreadLocalRandom.current();

        if ((this.followingTargetEvenIfNotSeen || canSee)
                && this.ticksUntilNextPathRecalculation <= 0
                && (this.pathedTargetX == 0.0 && this.pathedTargetY == 0.0 && this.pathedTargetZ == 0.0
                || target.pos.distanceToSqr(this.pathedTargetX, this.pathedTargetY, this.pathedTargetZ) >= 1.0
                || rnd.nextFloat() < 0.05F)) {
            this.pathedTargetX = target.pos.x;
            this.pathedTargetY = target.pos.y;
            this.pathedTargetZ = target.pos.z;
            this.ticksUntilNextPathRecalculation = 4 + rnd.nextInt(7);

            double distSq = ctx.chair.pos.distanceToSqr(target.pos);
            if (distSq > 1024.0) {
                this.ticksUntilNextPathRecalculation += 10;
            } else if (distSq > 256.0) {
                this.ticksUntilNextPathRecalculation += 5;
            }

            if (!ctx.navigation.moveTo(target.pos.x, target.pos.y, target.pos.z, this.speedModifier)) {
                this.ticksUntilNextPathRecalculation += 15;
            }
            this.ticksUntilNextPathRecalculation = this.adjustedTickDelay(this.ticksUntilNextPathRecalculation);
        }

        this.ticksUntilNextAttack = Math.max(this.ticksUntilNextAttack - 1, 0);
        if (this.ticksUntilNextAttack <= 0 && ctx.isWithinMeleeAttackRange(target) && canSee) {
            this.ticksUntilNextAttack = this.adjustedTickDelay(20);
            if (!(ctx instanceof com.zhigichan.cpumobs.ai.parallel.brain.ParallelCreeperContext)) {
                ctx.chair.attackTargetReadyId = target.entityId;
            }
        }
    }
}
