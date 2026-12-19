package com.zhigichan.cpumobs.ai.parallel.goal;

import com.zhigichan.cpumobs.ai.parallel.brain.ParallelMobContext;
import com.zhigichan.cpumobs.ai.parallel.brain.ParallelSkeletonContext;
import com.zhigichan.cpumobs.ai.parallel.brain.ParallelZombieContext;
import com.zhigichan.cpumobs.ai.parallel.core.ParallelGoal;
import com.zhigichan.cpumobs.ai.parallel.core.ParallelWorldSensor;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.state.BlockState;

import java.util.EnumSet;
import java.util.concurrent.ThreadLocalRandom;

public class ParallelFleeSunGoal extends ParallelGoal {
    private final ParallelMobContext ctx;
    private final double speedModifier;
    private double wantedX;
    private double wantedY;
    private double wantedZ;

    public ParallelFleeSunGoal(ParallelMobContext ctx, double speedModifier) {
        this.ctx = ctx;
        this.speedModifier = speedModifier;
        this.setFlags(EnumSet.of(Flag.MOVE));
    }

    @Override
    public boolean canUse() {
        if (ctx.targetPlayer != null || ctx.chair.aggroTargetId != -1) {
            return false;
        }
        long timeOfDay = ParallelWorldSensor.worldDayTime % 24000L;
        if (timeOfDay >= 12000L || ParallelWorldSensor.isRaining) {
            return false;
        }
        if (!ctx.isOnFire) {
            return false;
        }
        if (ctx instanceof ParallelZombieContext zCtx && zCtx.hasHelmet) {
            return false;
        }
        if (ctx instanceof ParallelSkeletonContext sCtx && sCtx.hasHelmet) {
            return false;
        }
        int bx = Mth.floor(ctx.chair.pos.x);
        int by = Mth.floor(ctx.chair.pos.y + 0.5);
        int bz = Mth.floor(ctx.chair.pos.z);
        if (ParallelWorldSensor.getSkyLight(ctx.chair, bx, by, bz) < 15) {
            return false;
        }
        return findHidePos(bx, Mth.floor(ctx.chair.pos.y), bz);
    }

    @Override
    public boolean canContinueToUse() {
        return !ctx.navigation.isDone();
    }

    @Override
    public void start() {
        ctx.navigation.moveTo(this.wantedX, this.wantedY, this.wantedZ, this.speedModifier, 256);
    }

    private boolean findHidePos(int originX, int originY, int originZ) {
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        for (int i = 0; i < 10; i++) {
            int tx = originX + rnd.nextInt(20) - 10;
            int ty = originY + rnd.nextInt(6) - 3;
            int tz = originZ + rnd.nextInt(20) - 10;

            BlockState at = ParallelWorldSensor.getBlockState(ctx.chair, tx, ty, tz);
            BlockState below = ParallelWorldSensor.getBlockState(ctx.chair, tx, ty - 1, tz);
            if (!at.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).isEmpty()) continue;
            if (below.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).isEmpty()) continue;
            if (ParallelWorldSensor.getSkyLight(ctx.chair, tx, ty + 1, tz) >= 15) continue;

            this.wantedX = tx + 0.5;
            this.wantedY = ty;
            this.wantedZ = tz + 0.5;
            return true;
        }
        return false;
    }
}
