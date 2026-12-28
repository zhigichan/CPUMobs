package com.zhigichan.cpumobs.mixin.world;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.zhigichan.cpumobs.ModConfig;
import com.zhigichan.cpumobs.world.WorldBlockCache;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.EmptyLevelChunk;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

import java.util.WeakHashMap;

@Mixin(value = PathNavigationRegion.class, priority = 2000)
public abstract class PathNavigationRegionMixin {

    @Shadow @Final protected int centerX;
    @Shadow @Final protected int centerZ;
    @Shadow @Final protected ChunkAccess[][] chunks;
    @Shadow @Final protected Level level;

    @Unique
    private static final WeakHashMap<Level, EmptyLevelChunk> SHARED_EMPTY_CHUNKS = new WeakHashMap<>();

    @Unique
    private static EmptyLevelChunk cpumobs$getSharedEmptyChunk(Level level) {
        synchronized (SHARED_EMPTY_CHUNKS) {
            return SHARED_EMPTY_CHUNKS.computeIfAbsent(level, lvl ->
                    new EmptyLevelChunk(lvl, ChunkPos.ZERO, lvl.registryAccess().registryOrThrow(Registries.BIOME).getHolderOrThrow(Biomes.PLAINS))
            );
        }
    }

    @WrapMethod(method = "getChunk(II)Lnet/minecraft/world/level/chunk/ChunkAccess;")
    private ChunkAccess cpumobs$avoidEmptyChunkAllocation(int x, int z, Operation<ChunkAccess> original) {
        if (!this.level.isClientSide
                && ModConfig.ENABLE_ASYNC_MOBS.get()
                && this.level.getServer() != null
                && Thread.currentThread() != this.level.getServer().getRunningThread()) {
            int i = x - this.centerX;
            int j = z - this.centerZ;
            if (0 <= i && i < this.chunks.length && 0 <= j && j < this.chunks[i].length) {
                ChunkAccess chunk = this.chunks[i][j];
                if (chunk != null) return chunk;
            }
            WorldBlockCache.DimensionCache cache = WorldBlockCache.getDimension(this.level.dimension());
            if (cache != null) {
                LevelChunk realChunk = cache.getChunk(x, z);
                if (realChunk != null) return realChunk;
            }
            return cpumobs$getSharedEmptyChunk(this.level);
        }
        return original.call(x, z);
    }
}
