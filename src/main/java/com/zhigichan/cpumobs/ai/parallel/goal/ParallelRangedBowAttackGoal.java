package com.zhigichan.cpumobs.ai.parallel.goal;

import com.zhigichan.cpumobs.ai.PlayerSnapshot;
import com.zhigichan.cpumobs.ai.parallel.brain.ParallelSkeletonContext;
import com.zhigichan.cpumobs.ai.parallel.core.ParallelGoal;
import com.zhigichan.cpumobs.ai.parallel.core.ParallelWorldSensor;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.phys.Vec3;

import java.util.EnumSet;
import java.util.concurrent.ThreadLocalRandom;

public class ParallelRangedBowAttackGoal extends ParallelGoal {
    private final ParallelSkeletonContext ctx;
    private final double speedModifier;
    private final float attackRadiusSqr;

    private int attackTime = -1;
    private int seeTime;
    private boolean strafingClockwise;
    private boolean strafingBackwards;
    private int strafingTime = -1;

    public ParallelRangedBowAttackGoal(ParallelSkeletonContext ctx, double speedModifier, float attackRadius) {
        this.ctx = ctx;
        this.speedModifier = speedModifier;
        this.attackRadiusSqr = attackRadius * attackRadius;
        this.setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        return ctx.hasBow && (ctx.targetPlayer != null || ctx.targetLiving != null);
    }

    @Override
    public boolean canContinueToUse() {
        return (canUse() || !ctx.navigation.isDone()) && ctx.hasBow;
    }

    @Override
    public void start() {
        ctx.chair.aggroTargetId = ctx.targetPlayer != null ? ctx.targetPlayer.entityId : (ctx.targetLiving != null ? ctx.targetLiving.getId() : -1);
    }

    @Override
    public void stop() {
        this.seeTime = 0;
        this.attackTime = -1;
        ctx.isUsingBow = false;
        ctx.bowUseTicks = 0;
        ctx.chair.aggroTargetId = -1;
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        Vec3 targetPos;
        Vec3 targetEyePos;
        int targetId;

        PlayerSnapshot.Entry p = ctx.targetPlayer;
        LivingEntity mob = ctx.targetLiving;
        if (p != null) {
            targetPos = p.pos;
            targetEyePos = ctx.getTargetEyePosition(p);
            targetId = p.entityId;
        } else if (mob != null && mob.isAlive() && !mob.isRemoved()) {
            targetPos = mob.position();
            targetEyePos = ctx.getEntityEyePos(mob);
            targetId = mob.getId();
        } else {
            return;
        }

        double distSq = ctx.chair.pos.distanceToSqr(targetPos);
        boolean canSee = ParallelWorldSensor.hasLineOfSight(ctx.chair, ctx.getEyePosition(), targetEyePos);
        boolean hadSight = this.seeTime > 0;

        if (canSee != hadSight) {
            this.seeTime = 0;
        }
        if (canSee) {
            this.seeTime++;
        } else {
            this.seeTime--;
        }

        if (distSq <= (double) this.attackRadiusSqr && this.seeTime >= 20) {
            ctx.navigation.stop();
            this.strafingTime++;
        } else {
            ctx.navigation.moveTo(targetPos.x, targetPos.y, targetPos.z, this.speedModifier, 512);
            this.strafingTime = -1;
        }


        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        if (this.strafingTime >= 20) {
            if (rnd.nextFloat() < 0.3F) {
                this.strafingClockwise = !this.strafingClockwise;
            }
            if (rnd.nextFloat() < 0.3F) {
                this.strafingBackwards = !this.strafingBackwards;
            }
            this.strafingTime = 0;
        }

        if (this.strafingTime > -1) {
            if (distSq > (double) (this.attackRadiusSqr * 0.75F)) {
                this.strafingBackwards = false;
            } else if (distSq < (double) (this.attackRadiusSqr * 0.25F)) {
                this.strafingBackwards = true;
            }

            ctx.navigation.moveControl.strafe(this.strafingBackwards ? -0.5F : 0.5F, this.strafingClockwise ? 0.5F : -0.5F);
            ctx.navigation.lookControl.setLookAt(targetEyePos.x, targetEyePos.y, targetEyePos.z, 30.0F, 30.0F);
        } else {
            ctx.navigation.lookControl.setLookAt(targetEyePos.x, targetEyePos.y, targetEyePos.z, 30.0F, 30.0F);
        }

        if (ctx.isUsingBow) {
            ctx.bowUseTicks++;
            if (!canSee && this.seeTime < -60) {
                ctx.isUsingBow = false;
                ctx.bowUseTicks = 0;
            } else if (canSee && ctx.bowUseTicks >= 20) {
                int used = ctx.bowUseTicks;
                ctx.isUsingBow = false;
                ctx.bowUseTicks = 0;
                ctx.shootTargetId = targetId;
                ctx.shootArrowPower = BowItem.getPowerForTime(used);
                this.attackTime = ctx.attackIntervalMin;
            }
        } else if (--this.attackTime <= 0 && this.seeTime >= -60) {
            ctx.isUsingBow = true;
            ctx.bowUseTicks = 0;
        }
    }
}
