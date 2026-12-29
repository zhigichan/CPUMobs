package com.zhigichan.cpumobs.mixin.compat.BeforeTheFall;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "ru.artem.radiation.radiation.ItemContamination")
public abstract class ItemContaminationMixin {

    @Inject(method = "stripDoseTags", at = @At("HEAD"), cancellable = true, remap = false)
    private static void cpumobs$guardNullTag(CompoundTag tag, CallbackInfo ci) {
        if (tag == null) {
            ci.cancel();
        }
    }

    @Inject(method = "withoutDose", at = @At("HEAD"), cancellable = true, remap = false)
    private static void cpumobs$guardWithoutDose(ItemStack stack, CallbackInfoReturnable<ItemStack> cir) {
        if (stack == null || stack.isEmpty() || !stack.hasTag() || stack.getTag() == null) {
            cir.setReturnValue(stack);
        }
    }
}
