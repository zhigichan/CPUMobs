package com.zhigichan.cpumobs.mixin.entity;

import com.zhigichan.cpumobs.ModConfig;
import com.zhigichan.cpumobs.api.IParallelEntity;
import com.zhigichan.cpumobs.core.ParallelEventQueues;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Mob.class)
public abstract class MobMixin {

    @Inject(method = "doHurtTarget", at = @At("HEAD"), cancellable = true)
    private void cpumobs$queueDoHurtTarget(Entity target, CallbackInfoReturnable<Boolean> cir) {
        Mob self = (Mob) (Object) this;
        if (!self.level().isClientSide
                && self.level().getServer() != null
                && Thread.currentThread() != self.level().getServer().getRunningThread()
                && ModConfig.ENABLE_ASYNC_MOBS.get()
                && ((IParallelEntity) self).cpumobs$isParallelManaged()) {
            ParallelEventQueues.ATTACKS.offer(new ParallelEventQueues.AttackTask(
                    self.level().dimension(), self.getId(), target.getId()
            ));
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "checkDespawn", at = @At("HEAD"), cancellable = true)
    private void cpumobs$skipAsyncDespawn(CallbackInfo ci) {
        Mob self = (Mob) (Object) this;
        if (!self.level().isClientSide
                && self.level().getServer() != null
                && Thread.currentThread() != self.level().getServer().getRunningThread()) {
            ci.cancel();
        }
    }
}
