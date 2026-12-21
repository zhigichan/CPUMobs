package com.zhigichan.cpumobs.ai.parallel.core;

import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jctools.maps.NonBlockingHashMapLong;

import java.util.concurrent.ConcurrentHashMap;

public final class ParallelWorldCache {
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final ConcurrentHashMap<ResourceKey<Level>, DimensionCache> DIMENSIONS = new ConcurrentHashMap<>();

    private ParallelWorldCache() {
    }

    public static DimensionCache getOrCreateDimension(Level level) {
        return DIMENSIONS.computeIfAbsent(level.dimension(),
                k -> new DimensionCache(level.getMinBuildHeight(), level.getMaxBuildHeight()));
    }

    public static DimensionCache getDimension(ResourceKey<Level> dimension) {
        return DIMENSIONS.get(dimension);
    }

    public static void clearAll() {
        DIMENSIONS.clear();
    }

    public static final class DimensionCache {
        public final int minBuildHeight;
        public final int maxBuildHeight;
        private final NonBlockingHashMapLong<LevelChunk> chunks = new NonBlockingHashMapLong<>();

        public DimensionCache(int minBuildHeight, int maxBuildHeight) {
            this.minBuildHeight = minBuildHeight;
            this.maxBuildHeight = maxBuildHeight;
        }

        public void loadChunk(LevelChunk chunk) {
            chunks.put(chunk.getPos().toLong(), chunk);
        }

        public void unloadChunk(ChunkPos pos) {
            chunks.remove(pos.toLong());
        }

        public boolean hasChunk(int bx, int bz) {
            return chunks.containsKey(ChunkPos.asLong(bx >> 4, bz >> 4));
        }

        public BlockState getBlockState(int bx, int by, int bz) {
            if (by < minBuildHeight || by >= maxBuildHeight) return AIR;
            LevelChunk chunk = chunks.get(ChunkPos.asLong(bx >> 4, bz >> 4));
            if (chunk == null) return AIR;

            int secIdx = (by - minBuildHeight) >> 4;
            LevelChunkSection[] sections = chunk.getSections();
            if (secIdx < 0 || secIdx >= sections.length) return AIR;

            LevelChunkSection section = sections[secIdx];
            if (section == null || section.hasOnlyAir()) return AIR;

            return section.getBlockState(bx & 15, by & 15, bz & 15);
        }

        public VoxelShape getCollisionShape(int bx, int by, int bz) {
            if (by < minBuildHeight || by >= maxBuildHeight) return Shapes.empty();
            LevelChunk chunk = chunks.get(ChunkPos.asLong(bx >> 4, bz >> 4));
            if (chunk == null) return Shapes.block();

            int secIdx = (by - minBuildHeight) >> 4;
            LevelChunkSection[] sections = chunk.getSections();
            if (secIdx < 0 || secIdx >= sections.length) return Shapes.empty();

            LevelChunkSection section = sections[secIdx];
            if (section == null || section.hasOnlyAir()) return Shapes.empty();

            BlockState state = section.getBlockState(bx & 15, by & 15, bz & 15);
            return state.isAir() ? Shapes.empty() : state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
        }

        public int getSkyLight(int bx, int by, int bz) {
            if (by < minBuildHeight || by >= maxBuildHeight) return 15;
            LevelChunk chunk = chunks.get(ChunkPos.asLong(bx >> 4, bz >> 4));
            if (chunk == null) return 15;

            Level level = chunk.getLevel();
            if (!level.dimensionType().hasSkyLight()) return 0;

            DataLayer skyLayer = level.getLightEngine()
                    .getLayerListener(LightLayer.SKY)
                    .getDataLayerData(SectionPos.of(bx >> 4, by >> 4, bz >> 4));
            return skyLayer != null ? skyLayer.get(bx & 15, by & 15, bz & 15) : 0;
        }

        public int getRawBrightness(int bx, int by, int bz) {
            if (by < minBuildHeight || by >= maxBuildHeight) return 15;
            LevelChunk chunk = chunks.get(ChunkPos.asLong(bx >> 4, bz >> 4));
            if (chunk == null) return 0;

            Level level = chunk.getLevel();
            LevelLightEngine lightEngine = level.getLightEngine();
            SectionPos secPos = SectionPos.of(bx >> 4, by >> 4, bz >> 4);
            int lx = bx & 15;
            int ly = by & 15;
            int lz = bz & 15;

            int blockLight = 0;
            DataLayer blockLayer = lightEngine.getLayerListener(LightLayer.BLOCK).getDataLayerData(secPos);
            if (blockLayer != null) {
                blockLight = blockLayer.get(lx, ly, lz);
            }

            if (!level.dimensionType().hasSkyLight()) {
                return blockLight;
            }

            int skyLight = 0;
            DataLayer skyLayer = lightEngine.getLayerListener(LightLayer.SKY).getDataLayerData(secPos);
            if (skyLayer != null) {
                skyLight = Math.max(0, skyLayer.get(lx, ly, lz) - level.getSkyDarken());
            }

            return Math.max(skyLight, blockLight);
        }
    }
}
