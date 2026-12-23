package com.zhigichan.cpumobs.mixin;

import com.zhigichan.cpumobs.engine.IParallelMob;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.Consumer;

@Mixin(Level.class)
public abstract class LevelMixin {
    @Shadow @Final public boolean isClientSide;

    @Inject(method = "guardEntityTick", at = @At("HEAD"), cancellable = true)
    private void cpumobs$fastParallelBridge(Consumer<Entity> consumerEntity, Entity entity, CallbackInfo ci) {
        if (!this.isClientSide && entity instanceof IParallelMob parallelMob) {
            if (parallelMob.cpumobs$getChair() != null) {
                parallelMob.cpumobs$serverBridgeTick();
            }
            ci.cancel();
        }
    }
}
