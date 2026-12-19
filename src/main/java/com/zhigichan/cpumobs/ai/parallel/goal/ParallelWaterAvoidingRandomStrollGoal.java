package com.zhigichan.cpumobs.ai.parallel.goal;

import com.zhigichan.cpumobs.ai.parallel.brain.ParallelMobContext;
import com.zhigichan.cpumobs.ai.parallel.brain.ParallelSkeletonContext;
import com.zhigichan.cpumobs.ai.parallel.core.ParallelGoal;
import com.zhigichan.cpumobs.ai.parallel.core.ParallelPathfinder;
import com.zhigichan.cpumobs.ai.parallel.core.ParallelWorldSensor;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.EnumSet;
import java.util.concurrent.ThreadLocalRandom;

public class ParallelWaterAvoidingRandomStrollGoal extends ParallelGoal {
    public static final float PROBABILITY = 0.001F;
    private final ParallelMobContext ctx;
    private final double speedModifier;
    private final int interval;
    private final float probability;

    private double wantedX;
    private double wantedY;
    private double wantedZ;

    public ParallelWaterAvoidingRandomStrollGoal(ParallelMobContext ctx, double speedModifier) {
        this(ctx, speedModifier, 120, PROBABILITY);
    }

    public ParallelWaterAvoidingRandomStrollGoal(ParallelMobContext ctx, double speedModifier, int interval, float probability) {
        this.ctx = ctx;
        this.speedModifier = speedModifier;
        this.interval = interval;
        this.probability = probability;
        this.setFlags(EnumSet.of(Flag.MOVE));
    }

    @Override
    public boolean canUse() {
        if (ctx.noActionTime >= 100) {
            return false;
        }
        if ((ctx.localTick % 60) != 0) {
            return false;
        }

        Vec3 target = getPosition(ThreadLocalRandom.current());
        if (target == null) {
            return false;
        }

        // Если скелет без шлема днём уже в тени (Небо < 15), прогулка не выводит его обратно на солнце
        if (ctx instanceof ParallelSkeletonContext sCtx && !sCtx.hasHelmet) {
            long timeOfDay = ParallelWorldSensor.worldDayTime % 24000L;
            if (timeOfDay < 12000L && !ParallelWorldSensor.isRaining) {
                int curSky = ParallelWorldSensor.getSkyLight(ctx.chair, Mth.floor(ctx.chair.pos.x), Mth.floor(ctx.chair.pos.y + 0.5), Mth.floor(ctx.chair.pos.z));
                int dstSky = ParallelWorldSensor.getSkyLight(ctx.chair, Mth.floor(target.x), Mth.floor(target.y + 0.5), Mth.floor(target.z));
                if (curSky < 15 && dstSky >= 15) {
                    return false;
                }
            }
        }

        this.wantedX = target.x;
        this.wantedY = target.y;
        this.wantedZ = target.z;
        return true;
    }

    @Nullable
    private Vec3 getPosition(ThreadLocalRandom rnd) {
        if (ParallelWorldSensor.isInWater(ctx.chair)) {
            Vec3 land = ParallelPathfinder.findRandomLandPos(ctx.chair, 15, 7, true);
            return land != null ? land : ParallelPathfinder.findRandomLandPos(ctx.chair, 10, 7, false);
        }
        return rnd.nextFloat() >= this.probability
                ? ParallelPathfinder.findRandomLandPos(ctx.chair, 10, 7, true)
                : ParallelPathfinder.findRandomLandPos(ctx.chair, 10, 7, false);
    }

    @Override
    public boolean canContinueToUse() {
        return !ctx.navigation.isDone();
    }

    @Override
    public void start() {
        ctx.navigation.moveTo(this.wantedX, this.wantedY, this.wantedZ, this.speedModifier, 256);
    }

    @Override
    public void stop() {
        ctx.navigation.stop();
    }
}
