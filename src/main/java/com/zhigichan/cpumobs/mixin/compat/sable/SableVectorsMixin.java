package com.zhigichan.cpumobs.mixin.compat.sable;

import dev.ryanhcode.sable.api.math.LevelReusedVectors;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Dynamic;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = Level.class, priority = 2000)
public abstract class SableVectorsMixin {

    @Unique
    private static final ThreadLocal<LevelReusedVectors> CPUMOBS$WORKER_SINK =
            ThreadLocal.withInitial(LevelReusedVectors::new);

    @Dynamic
    @Inject(method = "sable$getJOMLSink", at = @At("HEAD"), cancellable = true, remap = false)
    private void cpumobs$isolateWorkerJomlSink(CallbackInfoReturnable<LevelReusedVectors> cir) {
        Level self = (Level) (Object) this;
        if (!self.isClientSide) {
            MinecraftServer server = self.getServer();
            if (server != null && Thread.currentThread() != server.getRunningThread()) {
                cir.setReturnValue(CPUMOBS$WORKER_SINK.get());
            }
        }
    }
}

