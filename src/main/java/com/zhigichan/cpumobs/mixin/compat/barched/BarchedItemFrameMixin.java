package com.zhigichan.cpumobs.mixin.compat.barched;

import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = ItemFrame.class, priority = 2000)
public abstract class BarchedItemFrameMixin {

    @Shadow public abstract ItemStack getItem();

    @Unique
    private long cpumobs$lastPopTick = Long.MIN_VALUE;

    @Inject(method = "hurt", at = @At("HEAD"), cancellable = true)
    private void cpumobs$preventSameTickDoubleBreak(DamageSource source, float amount, CallbackInfoReturnable<Boolean> cir) {
        ItemFrame self = (ItemFrame) (Object) this;
        if (self.level().isClientSide) return;

        long now = self.level().getGameTime();
        if (!this.getItem().isEmpty()) {
            this.cpumobs$lastPopTick = now;
        } else if (this.cpumobs$lastPopTick == now) {
            cir.setReturnValue(false);
        }
    }
}
