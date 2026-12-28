package com.zhigichan.cpumobs.mixin.entity;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.animal.Animal;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Animal.class)
public abstract class AnimalMixin {

    @Shadow public abstract boolean isInLove();
    @Shadow public abstract void resetLove();

    @Inject(method = "spawnChildFromBreeding", at = @At("HEAD"), cancellable = true)
    private void cpumobs$atomicPairBreeding(ServerLevel level, Animal mate, CallbackInfo ci) {
        Animal self = (Animal) (Object) this;
        if (self.level().isClientSide || self.level().getServer() == null
                || Thread.currentThread() == self.level().getServer().getRunningThread()) {
            return;
        }

        // Фиксированный порядок блокировки пары родителей исключает deadlock и гонку между потоками
        Animal first = Integer.compare(self.getId(), mate.getId()) == -1 ? self : mate;
        Animal second = (first == self) ? mate : self;

        synchronized (first) {
            synchronized (second) {
                if (!this.isInLove() || !mate.isInLove()) {
                    ci.cancel();
                    return;
                }
                this.resetLove();
                mate.resetLove();
            }
        }
    }
}
