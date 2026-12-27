package com.zhigichan.cpumobs.mixin.world;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.zhigichan.cpumobs.ModConfig;
import com.zhigichan.cpumobs.api.IParallelEntity;
import com.zhigichan.cpumobs.api.IParallelWorld;
import com.zhigichan.cpumobs.core.FastThreadSafeRandom;
import com.zhigichan.cpumobs.core.ParallelEventQueues;
import com.zhigichan.cpumobs.world.ImpulseExplosionSolver;
import com.zhigichan.cpumobs.world.WorldBlockCache;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.ExplosionDamageCalculator;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import javax.annotation.Nullable;

@Mixin(value = Level.class, priority = 2000)
public abstract class LevelMixin {

    @Shadow @Final @Mutable public RandomSource random;
    @Shadow @Final @Mutable private RandomSource threadSafeRandom;
    @Shadow @Final public boolean isClientSide;
    @Shadow @Final private Thread thread;
    @Shadow public abstract ResourceKey<Level> dimension();
    @Shadow public abstract LevelLightEngine getLightEngine();
    @Shadow public abstract int getSkyDarken();
    @Shadow @Nullable public abstract Entity getEntity(int id);

    @Inject(method = "<init>", at = @At("TAIL"))
    private void cpumobs$replaceCheckedRandom(CallbackInfo ci) {
        if (!this.isClientSide) {
            this.random = FastThreadSafeRandom.INSTANCE;
            this.threadSafeRandom = FastThreadSafeRandom.INSTANCE;
        }
    }

    @Unique
    private boolean cpumobs$isWorkerThread() {
        return !this.isClientSide
                && Thread.currentThread() != this.thread
                && ModConfig.ENABLE_ASYNC_MOBS.get();
    }

    @WrapMethod(method = "playSound(Lnet/minecraft/world/entity/player/Player;DDDLnet/minecraft/sounds/SoundEvent;Lnet/minecraft/sounds/SoundSource;FF)V")
    private void cpumobs$queuePlaySound(
            @Nullable Player player,
            double x, double y, double z,
            SoundEvent sound, SoundSource source,
            float volume, float pitch,
            Operation<Void> original
    ) {
        if (this.cpumobs$isWorkerThread()) {
            ParallelEventQueues.SOUNDS.offer(new ParallelEventQueues.SoundTask(
                    this.dimension(), x, y, z, sound, source, volume, pitch
            ));
            return;
        }
        original.call(player, x, y, z, sound, source, volume, pitch);
    }

    @WrapMethod(method = "getRandom")
    private RandomSource cpumobs$safeGetRandom(Operation<RandomSource> original) {
        if (this.cpumobs$isWorkerThread()) {
            return FastThreadSafeRandom.INSTANCE;
        }
        return original.call();
    }

    @WrapMethod(method = "getBlockState")
    private BlockState cpumobs$safeGetBlockState(BlockPos pos, Operation<BlockState> original) {
        if (this.cpumobs$isWorkerThread()) {
            WorldBlockCache.DimensionCache cache = WorldBlockCache.getDimension(this.dimension());
            if (cache != null) {
                return cache.getBlockState(pos.getX(), pos.getY(), pos.getZ());
            }
        }
        return original.call(pos);
    }

    @WrapMethod(method = "getFluidState")
    private FluidState cpumobs$safeGetFluidState(BlockPos pos, Operation<FluidState> original) {
        if (this.cpumobs$isWorkerThread()) {
            WorldBlockCache.DimensionCache cache = WorldBlockCache.getDimension(this.dimension());
            if (cache != null) {
                return cache.getBlockState(pos.getX(), pos.getY(), pos.getZ()).getFluidState();
            }
        }
        return original.call(pos);
    }

    @WrapMethod(method = "getBlockEntity")
    private BlockEntity cpumobs$safeGetBlockEntity(BlockPos pos, Operation<BlockEntity> original) {
        if (this.cpumobs$isWorkerThread()) {
            WorldBlockCache.DimensionCache cache = WorldBlockCache.getDimension(this.dimension());
            if (cache != null) {
                return cache.getBlockEntity(pos);
            }
        }
        return original.call(pos);
    }

    @WrapMethod(method = "isLoaded")
    private boolean cpumobs$safeIsLoaded(BlockPos pos, Operation<Boolean> original) {
        if (this.cpumobs$isWorkerThread()) {
            WorldBlockCache.DimensionCache cache = WorldBlockCache.getDimension(this.dimension());
            if (cache != null) {
                return cache.isChunkLoaded(pos.getX() >> 4, pos.getZ() >> 4);
            }
        }
        return original.call(pos);
    }

    @Inject(
            method = "setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;II)Z",
            at = @At("HEAD"),
            cancellable = true
    )
    private void cpumobs$queueAsyncSetBlock(BlockPos pos, BlockState state, int flags, int recursionLeft, CallbackInfoReturnable<Boolean> cir) {
        if (this.cpumobs$isWorkerThread()) {
            ParallelEventQueues.BLOCK_CHANGES.offer(new ParallelEventQueues.BlockChangeTask(
                    this.dimension(), pos.immutable(), state, flags
            ));
            cir.setReturnValue(true);
        }
    }

    @Inject(
            method = "playSound(Lnet/minecraft/world/entity/player/Player;DDDLnet/minecraft/sounds/SoundEvent;Lnet/minecraft/sounds/SoundSource;FF)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private void cpumobs$queuePlaySound(
            @Nullable Player player,
            double x, double y, double z,
            SoundEvent sound, SoundSource source,
            float volume, float pitch,
            CallbackInfo ci
    ) {
        if (this.cpumobs$isWorkerThread()) {
            ParallelEventQueues.SOUNDS.offer(new ParallelEventQueues.SoundTask(
                    this.dimension(), x, y, z, sound, source, volume, pitch
            ));
            ci.cancel();
        }
    }

    @Inject(
            method = "explode(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/damagesource/DamageSource;Lnet/minecraft/world/level/ExplosionDamageCalculator;DDDFZLnet/minecraft/world/level/Level$ExplosionInteraction;)Lnet/minecraft/world/level/Explosion;",
            at = @At("HEAD"),
            cancellable = true
    )
    private void cpumobs$queueExplode(
            @Nullable Entity source,
            @Nullable DamageSource damageSource,
            @Nullable ExplosionDamageCalculator damageCalculator,
            double x, double y, double z,
            float radius, boolean fire,
            Level.ExplosionInteraction interaction,
            CallbackInfoReturnable<Explosion> cir
    ) {
        if (this.cpumobs$isWorkerThread()) {
            int sourceId = -1;
            if (source instanceof IParallelEntity pe) {
                sourceId = source.getId();
                if (pe.cpumobs$isParallelManaged()) {
                    int slot = pe.cpumobs$getSlotId();
                    if (0 <= slot && (Object) this instanceof IParallelWorld pw) {
                        pw.cpumobs$getMobTable().free(slot);
                    }
                    pe.cpumobs$setParallelManaged(false);
                    pe.cpumobs$setSlotId(-1);
                }
            }

            ParallelEventQueues.EXPLOSIONS.offer(
                    ImpulseExplosionSolver.solve(this.dimension(), sourceId, x, y, z, radius, fire, interaction)
            );
            cir.setReturnValue(null);
        }
    }
}
