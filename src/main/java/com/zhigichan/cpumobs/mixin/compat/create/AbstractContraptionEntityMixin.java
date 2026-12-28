package com.zhigichan.cpumobs.mixin.compat.create;

import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.zhigichan.cpumobs.compat.CreateCompat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = AbstractContraptionEntity.class, remap = false)
public abstract class AbstractContraptionEntityMixin {

    @Inject(method = "tick", at = @At("RETURN"), remap = true)
    private void cpumobs$trackContraption(CallbackInfo ci) {
        CreateCompat.trackContraption(this);
        CreateCompat.syncContraptionRidersPostCollide(this);
    }

    @Inject(method = "onRemovedFromLevel", at = @At("HEAD"), remap = true)
    private void cpumobs$untrackContraption(CallbackInfo ci) {
        CreateCompat.trackContraption(this);
    }
}
