package com.zhigichan.cpumobs.mixin;

import com.zhigichan.cpumobs.engine.IParallelMob;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Mob.class)
public abstract class MobMixin {
    @Inject(method = "checkDespawn", at = @At("HEAD"), cancellable = true)
    private void cpumobs$skipVanillaDespawn(CallbackInfo ci) {
        if (this instanceof IParallelMob parallelMob && parallelMob.cpumobs$getChair() != null) {
            ci.cancel();
        }
    }
}
