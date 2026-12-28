package com.zhigichan.cpumobs.mixin.entity;

import com.zhigichan.cpumobs.ModConfig;
import com.zhigichan.cpumobs.api.IParallelEntity;
import com.zhigichan.cpumobs.compat.CompatBridge;
import com.zhigichan.cpumobs.engine.BlockPushSolver;
import com.zhigichan.cpumobs.engine.HitboxSolver;
import com.zhigichan.cpumobs.engine.SpatialGrid;
import net.minecraft.core.BlockPos;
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

@Mixin(value = LivingEntity.class, priority = 1500)
public abstract class LivingEntityMixin {

    @Shadow public abstract void calculateEntityAnimation(boolean flutter);

    @Unique
    private static boolean cpumobs$isWorker(LivingEntity self) {
        return !self.level().isClientSide
                && self.level().getServer() != null
                && Thread.currentThread() != self.level().getServer().getRunningThread();
    }

    @Unique
    private static int cpumobs$spreadHash(int id, int tick) {
        int h = id * 0x9E3779B9 ^ tick;
        h ^= (h >>> 16);
        h *= 0x85EBCA6B;
        h ^= (h >>> 13);
        return h;
    }

    @Unique
    private static boolean cpumobs$hasGroundSupport(LivingEntity self) {
        AABB box = self.getBoundingBox();
        int minX = Mth.floor(box.minX + 0.001);
        int maxX = Mth.floor(box.maxX - 0.001);
        int minZ = Mth.floor(box.minZ + 0.001);
        int maxZ = Mth.floor(box.maxZ - 0.001);
        int footY = Mth.floor(box.minY - 0.05);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                pos.set(x, footY, z);
                if (!self.level().getBlockState(pos).getCollisionShape(self.level(), pos).isEmpty()) {
                    return true;
                }
            }
        }
        return false;
    }

    @Inject(method = "pushEntities", at = @At("HEAD"), cancellable = true)
    private void cpumobs$fastSpatialCrowdPush(CallbackInfo ci) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (cpumobs$isWorker(self)
                && ModConfig.ENABLE_ASYNC_MOBS.get()
                && ((IParallelEntity) self).cpumobs$isParallelManaged()) {
            SpatialGrid.updateEntityCell(self);
            int interval = ModConfig.PUSH_TICK_INTERVAL.get();
            if (interval <= 1 || ((self.tickCount + self.getId()) % interval == 0)) {
                HitboxSolver.applyCrowdPush(self, ModConfig.PUSH_IMPULSE_SCALE.get());
            }
            BlockPushSolver.resolveBlockPush(self);
            ci.cancel();
        }
    }

    @Inject(method = "travel", at = @At("HEAD"), cancellable = true)
    private void cpumobs$spreadGroundTravel2Ticks(Vec3 travelVector, CallbackInfo ci) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (!ModConfig.ENABLE_SPREAD_MOVEMENT.get()) return;
        if (cpumobs$isWorker(self)
                && ModConfig.ENABLE_ASYNC_MOBS.get()
                && ((IParallelEntity) self).cpumobs$isParallelManaged()
                && !self.isInWater()
                && !self.isInLava()
                && !self.isFallFlying()
                && !self.onClimbable()
                && !self.isPassenger()
                && !self.isVehicle()) {

            Vec3 delta = self.getDeltaMovement();
            if (!self.onGround() || Double.compare(delta.y, 0.0) == 1) return;

            double horizSpeedSq = delta.x * delta.x + delta.z * delta.z;
            double inputLenSq = travelVector.lengthSqr();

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

            if (CompatBridge.shouldBypassTravelThrottle(self) || CompatBridge.isOnMovingContraption(self)) {
                return;
            }

            if (Double.compare(0.0005, horizSpeedSq) == -1) return;

            int phase = cpumobs$spreadHash(self.getId(), self.tickCount) & 1;
            if (phase == 1) {
                this.calculateEntityAnimation(false);
                ci.cancel();
            }
        }
    }

    @ModifyVariable(method = "travel", at = @At("HEAD"), argsOnly = true)
    private Vec3 cpumobs$scaleSpreadTravelVector(Vec3 travelVector) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (!ModConfig.ENABLE_SPREAD_MOVEMENT.get()) return travelVector;
        if (cpumobs$isWorker(self)
                && ModConfig.ENABLE_ASYNC_MOBS.get()
                && ((IParallelEntity) self).cpumobs$isParallelManaged()
                && self.onGround()
                && !self.isInWater()
                && !self.isInLava()
                && !self.isFallFlying()
                && !self.onClimbable()
                && !self.isPassenger()
                && !self.isVehicle()) {

            if (CompatBridge.shouldBypassTravelThrottle(self) || CompatBridge.isOnMovingContraption(self)) {
                return travelVector;
            }

            Vec3 delta = self.getDeltaMovement();
            double horizSpeedSq = delta.x * delta.x + delta.z * delta.z;
            if (Double.compare(0.0005, horizSpeedSq) == -1) return travelVector;

            double inputLenSq = travelVector.lengthSqr();
            if (Double.compare(inputLenSq, 1.0E-7) == 1 && (cpumobs$spreadHash(self.getId(), self.tickCount) & 1) == 0) {
                return travelVector.scale(1.55);
            }
        }
        return travelVector;
    }
}
