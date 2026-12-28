package com.zhigichan.cpumobs.mixin.world;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.zhigichan.cpumobs.ModConfig;
import com.zhigichan.cpumobs.api.IParallelEntity;
import com.zhigichan.cpumobs.api.IParallelWorld;
import com.zhigichan.cpumobs.core.MobTable;
import com.zhigichan.cpumobs.core.ParallelEventQueues;
import com.zhigichan.cpumobs.engine.SpatialGrid;
import com.zhigichan.cpumobs.thread.CpuEngine;
import com.zhigichan.cpumobs.world.ImpulseExplosionSolver;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.ExplosionDamageCalculator;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import javax.annotation.Nullable;

@Mixin(value = ServerLevel.class, priority = 2000)
public abstract class ServerLevelMixin implements IParallelWorld {

    @Unique
    private final MobTable cpumobs$mobTable = new MobTable();

    @Override
    public MobTable cpumobs$getMobTable() {
        return this.cpumobs$mobTable;
    }

    @Inject(method = "close", at = @At("TAIL"))
    private void cpumobs$onClose(CallbackInfo ci) {
        this.cpumobs$mobTable.clearAll();
        SpatialGrid.clear();
        com.zhigichan.cpumobs.compat.CompatBridge.clearAll();
    }

    @Inject(method = "save", at = @At("HEAD"))
    private void cpumobs$pauseWorkersBeforeSave(CallbackInfo ci) {
        CpuEngine.pauseAndWaitForWorkers();
    }

    @Inject(method = "save", at = @At("RETURN"))
    private void cpumobs$resumeWorkersAfterSave(CallbackInfo ci) {
        CpuEngine.isServerPaused = false;
    }

    @Inject(method = "tickNonPassenger", at = @At("HEAD"), cancellable = true)
    private void cpumobs$skipVanillaTick(Entity entity, CallbackInfo ci) {
        if (((IParallelEntity) entity).cpumobs$isParallelManaged()) {
            if (entity.isVehicle() || entity.isPassenger()) {
                return;
            }
            if (com.zhigichan.cpumobs.compat.CompatBridge.needsMainThreadPhysics(entity)) {
                com.zhigichan.cpumobs.compat.CompatBridge.stepMainThreadPhysics(entity);
            }
            ci.cancel();
        }
    }

    @Inject(method = "addFreshEntity", at = @At("HEAD"), cancellable = true)
    private void cpumobs$queueAsyncAddFreshEntity(Entity entity, CallbackInfoReturnable<Boolean> cir) {
        ServerLevel self = (ServerLevel) (Object) this;
        if (self.getServer() != null
                && Thread.currentThread() != self.getServer().getRunningThread()) {
            if (entity instanceof net.minecraft.world.entity.monster.Slime) {
                cir.setReturnValue(true);
                return;
            }
            ParallelEventQueues.SPAWNS.offer(
                    new ParallelEventQueues.SpawnEntityTask(self.dimension(), entity)
            );
            cir.setReturnValue(true);
        }
    }

    @Inject(
            method = "explode(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/damagesource/DamageSource;Lnet/minecraft/world/level/ExplosionDamageCalculator;DDDFZLnet/minecraft/world/level/Level$ExplosionInteraction;Lnet/minecraft/core/particles/ParticleOptions;Lnet/minecraft/core/particles/ParticleOptions;Lnet/minecraft/core/Holder;)Lnet/minecraft/world/level/Explosion;",
            at = @At("HEAD"),
            cancellable = true
    )
    private void cpumobs$queueServerLevelExplode(
            @Nullable Entity source,
            @Nullable DamageSource damageSource,
            @Nullable ExplosionDamageCalculator damageCalculator,
            double x, double y, double z,
            float radius, boolean fire,
            Level.ExplosionInteraction interaction,
            ParticleOptions smallParticles,
            ParticleOptions largeParticles,
            Holder<SoundEvent> sound,
            CallbackInfoReturnable<Explosion> cir
    ) {
        ServerLevel self = (ServerLevel) (Object) this;
        if (self.getServer() != null
                && Thread.currentThread() != self.getServer().getRunningThread()
                && ModConfig.ENABLE_ASYNC_MOBS.get()) {
            int sourceId = -1;
            if (source instanceof IParallelEntity pe) {
                sourceId = source.getId();
                if (pe.cpumobs$isParallelManaged()) {
                    int slot = pe.cpumobs$getSlotId();
                    if (slot >= 0) {
                        this.cpumobs$mobTable.free(slot);
                    }
                    pe.cpumobs$setParallelManaged(false);
                    pe.cpumobs$setSlotId(-1);
                }
            }

            ParallelEventQueues.EXPLOSIONS.offer(
                    ImpulseExplosionSolver.solve(self.dimension(), sourceId, x, y, z, radius, fire, interaction)
            );
            cir.setReturnValue(null);
        }
    }
}
