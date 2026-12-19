package com.zhigichan.cpumobs.ai.parallel.goal;

import com.zhigichan.cpumobs.ai.WorldEntityRegistry;
import com.zhigichan.cpumobs.ai.parallel.brain.ParallelCreeperContext;
import com.zhigichan.cpumobs.ai.parallel.core.ParallelGoal;
import com.zhigichan.cpumobs.ai.parallel.core.ParallelPath;
import com.zhigichan.cpumobs.ai.parallel.core.ParallelPathfinder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.EnumSet;


public class ParallelAvoidEntityGoal<T extends LivingEntity> extends ParallelGoal {
    private final ParallelCreeperContext ctx;
    private final Class<T> avoidClass;
    private final float maxDist;
    private final double walkSpeedModifier;
    private final double sprintSpeedModifier;

    @Nullable
    private T toAvoid;
    @Nullable
    private ParallelPath path;

    public ParallelAvoidEntityGoal(ParallelCreeperContext ctx, Class<T> avoidClass, float maxDist,
                                   double walkSpeedModifier, double sprintSpeedModifier) {
        this.ctx = ctx;
        this.avoidClass = avoidClass;
        this.maxDist = maxDist;
        this.walkSpeedModifier = walkSpeedModifier;
        this.sprintSpeedModifier = sprintSpeedModifier;
        this.setFlags(EnumSet.of(Flag.MOVE));
    }

    @Override
    @SuppressWarnings("unchecked")
    public boolean canUse() {
        if ((ctx.localTick % 10) != 0) return false;
        T nearest = null;
        double bestDistSq = (double) maxDist * (double) maxDist;
        double mx = ctx.chair.pos.x;
        double my = ctx.chair.pos.y;
        double mz = ctx.chair.pos.z;

        for (LivingEntity entity : WorldEntityRegistry.VANILLA_LIVING) {
            if (!avoidClass.isInstance(entity) || !entity.isAlive() || entity.isSpectator()) {
                continue;
            }
            double dx = entity.getX() - mx;
            double dy = entity.getY() - my;
            double dz = entity.getZ() - mz;
            if (Math.abs(dx) > maxDist || Math.abs(dy) > 3.0 || Math.abs(dz) > maxDist) {
                continue;
            }
            double dSq = dx * dx + dy * dy + dz * dz;
            if (dSq < bestDistSq) {
                bestDistSq = dSq;
                nearest = (T) entity;
            }
        }

        this.toAvoid = nearest;
        if (this.toAvoid == null) {
            return false;
        }

        Vec3 avoidPos = new Vec3(this.toAvoid.getX(), this.toAvoid.getY(), this.toAvoid.getZ());
        Vec3 awayTarget = ParallelPathfinder.findPosAway(ctx.chair, 16, 7, avoidPos);
        if (awayTarget == null) {
            return false;
        }
        if (avoidPos.distanceToSqr(awayTarget) < avoidPos.distanceToSqr(ctx.chair.pos)) {
            return false;
        }

        this.path = ctx.navigation.createPath(awayTarget.x, awayTarget.y, awayTarget.z, 0);
        return this.path != null && this.path.getNodeCount() > 0;
    }

    @Override
    public boolean canContinueToUse() {
        return !ctx.navigation.isDone();
    }

    @Override
    public void start() {
        ctx.navigation.moveTo(this.path, this.walkSpeedModifier);
    }

    @Override
    public void stop() {
        this.toAvoid = null;
    }

    @Override
    public void tick() {
        if (this.toAvoid != null && this.toAvoid.isAlive()) {
            double distSq = ctx.chair.pos.distanceToSqr(this.toAvoid.getX(), this.toAvoid.getY(), this.toAvoid.getZ());
            if (distSq < 49.0) {
                ctx.navigation.setSpeedModifier(this.sprintSpeedModifier);
            } else {
                ctx.navigation.setSpeedModifier(this.walkSpeedModifier);
            }
        }
    }
}
