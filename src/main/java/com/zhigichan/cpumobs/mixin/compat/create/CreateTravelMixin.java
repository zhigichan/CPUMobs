package com.zhigichan.cpumobs.mixin.compat.create;

import com.zhigichan.cpumobs.ModConfig;
import com.zhigichan.cpumobs.api.IParallelEntity;
import com.zhigichan.cpumobs.compat.CreateCompat;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = LivingEntity.class, priority = 900)
public abstract class CreateTravelMixin {

    @Shadow public abstract void calculateEntityAnimation(boolean flutter);

    @Inject(method = "travel", at = @At("HEAD"), cancellable = true)
    private void cpumobs$stabilizeOnCreateContraption(Vec3 travelVector, CallbackInfo ci) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (!self.level().isClientSide
                && self.level().getServer() != null
                && Thread.currentThread() != self.level().getServer().getRunningThread()
                && ModConfig.ENABLE_ASYNC_MOBS.get()
                && ((IParallelEntity) self).cpumobs$isParallelManaged()
                && !self.isInWater()
                && !self.isInLava()) {
            Vec3 delta = self.getDeltaMovement();
            double horizSpeedSq = delta.x * delta.x + delta.z * delta.z;
            double inputLenSq = travelVector.lengthSqr();
            if (Double.compare(inputLenSq, 1.0E-7) == -1
                    && Double.compare(horizSpeedSq, 1.0E-7) == -1
                    && CreateCompat.isOnMovingContraption(self)) {
                this.calculateEntityAnimation(false);
                ci.cancel();
            }
        }
    }
}
