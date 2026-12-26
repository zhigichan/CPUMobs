package com.zhigichan.cpumobs.mixin.world;

import com.zhigichan.cpumobs.ModConfig;
import com.zhigichan.cpumobs.world.ParallelSpawner;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.NaturalSpawner;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerChunkCache.class)
public abstract class ServerChunkCacheMixin {
    @Shadow @Final public ServerLevel level;

    @Redirect(
            method = "tickChunks",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/NaturalSpawner;spawnForChunk(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/level/chunk/LevelChunk;Lnet/minecraft/world/level/NaturalSpawner$SpawnState;ZZZ)V"
            )
    )
    private void cpumobs$redirectNaturalSpawn(
            ServerLevel level,
            LevelChunk chunk,
            NaturalSpawner.SpawnState spawnState,
            boolean spawnFriendlies,
            boolean spawnMonsters,
            boolean forcedDespawn
    ) {
        if (ModConfig.ENABLE_PARALLEL_SPAWNER.get()) {
            ParallelSpawner.collectChunk(level, chunk, spawnState, spawnFriendlies, spawnMonsters, forcedDespawn);
        } else {
            NaturalSpawner.spawnForChunk(level, chunk, spawnState, spawnFriendlies, spawnMonsters, forcedDespawn);
        }
    }

    @Inject(method = "tickChunks", at = @At("RETURN"))
    private void cpumobs$publishFrameChunks(CallbackInfo ci) {
        if (ModConfig.ENABLE_PARALLEL_SPAWNER.get()) {
            ParallelSpawner.publishFrameChunks(this.level);
        }
    }
}
