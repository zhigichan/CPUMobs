package com.zhigichan.cpumobs.mixin.entity;

import com.zhigichan.cpumobs.ModConfig;
import com.zhigichan.cpumobs.api.IParallelEntity;
import com.zhigichan.cpumobs.compat.CompatBridge;
import com.zhigichan.cpumobs.engine.BlockPushSolver;
import com.zhigichan.cpumobs.engine.HitboxSolver;
import com.zhigichan.cpumobs.engine.SpatialGrid;
import com.zhigichan.cpumobs.world.WorldBlockCache;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LivingEntity.class)
public abstract class LivingEntityMixin {

    @Shadow public abstract void calculateEntityAnimation(boolean flutter);

    @Unique
    private boolean cpumobs$boostThisStep = false;

    @Unique
    private static int cpumobs$spreadHash(int tickCount, int entityId) {
        int h = (entityId * 0x9E3779B9) ^ (entityId >>> 16);
        return tickCount + h;
    }

    @Unique
    private static boolean cpumobs$isWorker(LivingEntity self) {
        return !self.level().isClientSide
                && self.level().getServer() != null
                && Thread.currentThread() != self.level().getServer().getRunningThread();
    }

    @Unique
    private static boolean cpumobs$hasGroundSupport(LivingEntity self) {
        WorldBlockCache.DimensionCache cache = WorldBlockCache.getDimension(self.level().dimension());
        if (cache == null) return false;
        AABB bb = self.getBoundingBox();
        int checkY = Mth.floor(bb.minY - 0.05);
        int minX = Mth.floor(bb.minX + 0.001);
        int maxX = Mth.floor(bb.maxX - 0.001);
        int minZ = Mth.floor(bb.minZ + 0.001);
        int maxZ = Mth.floor(bb.maxZ - 0.001);

        for (int x = minX; x != maxX + 1; x++) {
            for (int z = minZ; z != maxZ + 1; z++) {
                if (!cache.isEmptyCollision(x, checkY, z)) {
                    return true;
                }
            }
        }
        return !WorldBlockCache.queryHardColliders(self, bb.move(0.0, -0.05, 0.0)).isEmpty();
    }

    @Inject(method = "travel", at = @At("HEAD"), cancellable = true)
    private void cpumobs$spreadGroundTravel2Ticks(Vec3 travelVector, CallbackInfo ci) {
        this.cpumobs$boostThisStep = false;
        LivingEntity self = (LivingEntity) (Object) this;

        if (cpumobs$isWorker(self) && CompatBridge.needsMainThreadPhysics(self)) {
            ci.cancel();
            return;
        }

        if (cpumobs$isWorker(self)
                && ModConfig.ENABLE_ASYNC_MOBS.get()
                && ((IParallelEntity) self).cpumobs$isParallelManaged()
                && !self.isInWater()
                && !self.isInLava()) {
            if (CompatBridge.shouldBypassTravelThrottle(self)) {
                return;
            }

            Vec3 delta = self.getDeltaMovement();
            double horizSpeedSq = delta.x * delta.x + delta.z * delta.z;
            double inputLenSq = travelVector.lengthSqr();

            if (!self.onGround()) {
                return;
            }

            if (Double.compare(inputLenSq, 1.0E-7) == -1 && Double.compare(horizSpeedSq, 1.0E-7) == -1) {
                if (!self.isNoGravity() && Double.compare(delta.y, 0.0) <= 0 && Double.compare(delta.y, -0.0784) == 1) {
                    self.setDeltaMovement(0.0, -0.0784, 0.0);
                }
                if (!cpumobs$hasGroundSupport(self)) {
                    return;
                }
                this.calculateEntityAnimation(false);
                ci.cancel();
                return;
            }

            if (!ModConfig.ENABLE_SPREAD_MOVEMENT.get() || !cpumobs$hasGroundSupport(self)) {
                return;
            }

            if (Double.compare(0.0005, horizSpeedSq) == -1) {
                return;
            }

            int phase = cpumobs$spreadHash(self.tickCount, self.getId()) & 1;
            if (phase == 1) {
                this.calculateEntityAnimation(false);
                ci.cancel();
            } else {
                this.cpumobs$boostThisStep = true;
            }
        }
    }

    @ModifyVariable(method = "travel", at = @At("HEAD"), argsOnly = true)
    private Vec3 cpumobs$scaleSpreadTravelVector(Vec3 travelVector) {
        if (this.cpumobs$boostThisStep) {
            return new Vec3(travelVector.x * 1.55, travelVector.y, travelVector.z * 1.55);
        }
        return travelVector;
    }

    @Inject(method = "pushEntities", at = @At("HEAD"), cancellable = true)
    private void cpumobs$fastSpatialCrowdPush(CallbackInfo ci) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (cpumobs$isWorker(self)) {
            if (self.isAlive()
                    && ModConfig.ENABLE_ASYNC_MOBS.get()
                    && ((IParallelEntity) self).cpumobs$isParallelManaged()) {
                int interval = Math.max(1, ModConfig.PUSH_TICK_INTERVAL.get());
                int tickPhase = Math.floorMod(cpumobs$spreadHash(self.tickCount, self.getId()), interval);
                if (tickPhase == 0) {
                    SpatialGrid.updateEntityCell(self);
                    HitboxSolver.applyCrowdPush(self, ModConfig.PUSH_IMPULSE_SCALE.get());
                    BlockPushSolver.resolveBlockPush(self);
                }
            }
            ci.cancel();
        }
    }
}
