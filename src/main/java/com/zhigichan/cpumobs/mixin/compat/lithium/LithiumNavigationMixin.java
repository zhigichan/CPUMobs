package com.zhigichan.cpumobs.mixin.compat.lithium;

import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;
import net.caffeinemc.mods.lithium.common.world.LithiumData;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = LithiumData.Data.class, remap = false)
public abstract class LithiumNavigationMixin {

    @Redirect(
            method = "<init>(Lnet/minecraft/core/HolderLookup$Provider;)V",
            at = @At(
                    value = "NEW",
                    target = "()Lit/unimi/dsi/fastutil/objects/ReferenceOpenHashSet;"
            )
    )
    private static ReferenceOpenHashSet<PathNavigation> cpumobs$createThreadSafeNavSet() {
        return new ReferenceOpenHashSet<>() {
            @Override
            public synchronized boolean add(PathNavigation k) {
                return super.add(k);
            }

            @Override
            public synchronized boolean remove(Object k) {
                return super.remove(k);
            }

            @Override
            public synchronized boolean contains(Object k) {
                return super.contains(k);
            }

            @Override
            public synchronized void clear() {
                super.clear();
            }

            @Override
            public synchronized int size() {
                return super.size();
            }
        };
    }
}
