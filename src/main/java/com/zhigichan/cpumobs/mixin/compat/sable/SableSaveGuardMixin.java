package com.zhigichan.cpumobs.mixin.compat.sable;

import com.zhigichan.cpumobs.thread.CpuEngine;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = ServerLevel.class, priority = 500)
public abstract class SableSaveGuardMixin {

    @Inject(method = "save", at = @At("HEAD"))
    private void cpumobs$pauseBeforeSableSave(CallbackInfo ci) {
        CpuEngine.pauseAndWaitForWorkers();
    }
}
