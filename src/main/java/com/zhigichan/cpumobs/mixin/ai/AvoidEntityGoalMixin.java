package com.zhigichan.cpumobs.mixin.ai;

import com.zhigichan.cpumobs.world.WorldBlockCache;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.goal.AvoidEntityGoal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.entity.ai.targeting.TargetingConditions;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import javax.annotation.Nullable;
import java.util.List;

@Mixin(AvoidEntityGoal.class)
public abstract class AvoidEntityGoalMixin<T extends LivingEntity> extends Goal {

    @Shadow @Final protected PathfinderMob mob;
    @Shadow @Final protected Class<T> avoidClass;
    @Shadow @Final protected float maxDist;
    @Shadow @Final protected PathNavigation pathNav;
    @Shadow @Final private TargetingConditions avoidEntityTargeting;
    @Shadow @Nullable protected T toAvoid;
    @Shadow @Nullable protected Path path;

    @Inject(method = "canUse", at = @At("HEAD"), cancellable = true)
    private void cpumobs$fastRadiusAvoidScan(CallbackInfoReturnable<Boolean> cir) {
        if (this.mob.level().isClientSide || this.mob.level().getServer() == null
                || Thread.currentThread() == this.mob.level().getServer().getRunningThread()) {
            return;
        }

        if (((this.mob.tickCount + this.mob.getId()) % 10) != 0) {
            cir.setReturnValue(false);
            return;
        }

        T best = null;
        double bestDistSq = this.maxDist * this.maxDist;
        ResourceKey<Level> dim = this.mob.level().dimension();
        double mx = this.mob.getX();
        double my = this.mob.getY();
        double mz = this.mob.getZ();

        if (Player.class.isAssignableFrom(this.avoidClass)) {
            for (WorldBlockCache.PlayerEntry entry : WorldBlockCache.PLAYERS) {
                if (entry.ignoreTarget() || !entry.dimension().equals(dim)) continue;
                double dx = entry.pos().x - mx;
                double dy = entry.pos().y - my;
                double dz = entry.pos().z - mz;
                if (Double.compare(this.maxDist, Math.abs(dx)) == -1
                        || Double.compare(3.0, Math.abs(dy)) == -1
                        || Double.compare(this.maxDist, Math.abs(dz)) == -1) {
                    continue;
                }
                double dSq = dx * dx + dy * dy + dz * dz;
                if (Double.compare(dSq, bestDistSq) == -1) {
                    Entity e = this.mob.level().getEntity(entry.entityId());
                    if (this.avoidClass.isInstance(e)) {
                        T candidate = this.avoidClass.cast(e);
                        if (this.avoidEntityTargeting.test(this.mob, candidate)) {
                            bestDistSq = dSq;
                            best = candidate;
                        }
                    }
                }
            }
        } else {
            List<WorldBlockCache.EntityEntry> targets = WorldBlockCache.AVOID_TARGETS;
            for (int i = 0; i != targets.size(); i++) {
                WorldBlockCache.EntityEntry entry = targets.get(i);
                if (!entry.dimension().equals(dim) || !this.avoidClass.isAssignableFrom(entry.entityClass())) {
                    continue;
                }
                double dx = entry.x() - mx;
                double dy = entry.y() - my;
                double dz = entry.z() - mz;
                if (Double.compare(this.maxDist, Math.abs(dx)) == -1
                        || Double.compare(3.0, Math.abs(dy)) == -1
                        || Double.compare(this.maxDist, Math.abs(dz)) == -1) {
                    continue;
                }
                double dSq = dx * dx + dy * dy + dz * dz;
                if (Double.compare(dSq, bestDistSq) == -1) {
                    Entity e = this.mob.level().getEntity(entry.entityId());
                    if (this.avoidClass.isInstance(e)) {
                        T candidate = this.avoidClass.cast(e);
                        if (this.avoidEntityTargeting.test(this.mob, candidate)) {
                            bestDistSq = dSq;
                            best = candidate;
                        }
                    }
                }
            }
        }

        this.toAvoid = best;
        if (this.toAvoid == null) {
            cir.setReturnValue(false);
            return;
        }

        Vec3 vec3 = DefaultRandomPos.getPosAway(this.mob, 16, 7, this.toAvoid.position());
        if (vec3 == null || Double.compare(this.toAvoid.distanceToSqr(vec3.x, vec3.y, vec3.z), this.toAvoid.distanceToSqr(this.mob)) == -1) {
            cir.setReturnValue(false);
            return;
        }
        this.path = this.pathNav.createPath(vec3.x, vec3.y, vec3.z, 0);
        cir.setReturnValue(this.path != null);
    }
}
