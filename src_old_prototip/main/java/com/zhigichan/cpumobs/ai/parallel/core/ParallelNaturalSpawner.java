package com.zhigichan.cpumobs.parallel.core;

import com.zhigichan.cpumobs.engine.EntityChairData;
import com.zhigichan.cpumobs.engine.PlayerSnapshot;
import com.zhigichan.cpumobs.engine.SpatialGrid;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.util.Mth;
import net.minecraft.util.random.WeightedRandomList;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.SpawnPlacements;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.NaturalSpawner;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.MobSpawnSettings;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.EventHooks;
import org.jctools.queues.MpscUnboundedArrayQueue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

public final class ParallelNaturalSpawner {
    private static final MobCategory[] CATEGORIES = new MobCategory[]{
            MobCategory.MONSTER,
            MobCategory.CREATURE,
            MobCategory.AMBIENT,
            MobCategory.AXOLOTLS,
            MobCategory.UNDERGROUND_WATER_CREATURE,
            MobCategory.WATER_CREATURE,
            MobCategory.WATER_AMBIENT
    };

    private static final List<ChunkEntry> COLLECTING = new ArrayList<>(512);
    private static final ConcurrentHashMap<ResourceKey<Level>, ChunkEntry[]> ACTIVE_CHUNKS_BY_DIM = new ConcurrentHashMap<>();
    private static final MpscUnboundedArrayQueue<SpawnCandidate> READY_CANDIDATES = new MpscUnboundedArrayQueue<>(1024);

    private ParallelNaturalSpawner() {
    }

    public static void collectChunk(
            ServerLevel level,
            LevelChunk chunk,
            NaturalSpawner.SpawnState spawnState,
            boolean spawnFriendlies,
            boolean spawnMonsters,
            boolean forcedDespawn
    ) {
        ParallelWorldCache.getOrCreateDimension(level).loadChunk(chunk);
        if (PlayerSnapshot.ACTIVE_PLAYERS.isEmpty()) return;
        COLLECTING.add(new ChunkEntry(
                level.dimension(),
                chunk,
                spawnState,
                spawnFriendlies,
                spawnMonsters,
                forcedDespawn,
                level.getMinBuildHeight(),
                level.getSharedSpawnPos()
        ));
    }

    public static void publishFrameChunks(ServerLevel level) {
        if (COLLECTING.isEmpty()) {
            ACTIVE_CHUNKS_BY_DIM.remove(level.dimension());
        } else {
            ACTIVE_CHUNKS_BY_DIM.put(level.dimension(), COLLECTING.toArray(new ChunkEntry[0]));
            COLLECTING.clear();
        }
    }

    public static void processAllChunks() {
        if (ACTIVE_CHUNKS_BY_DIM.isEmpty()) return;
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        for (ChunkEntry[] chunks : ACTIVE_CHUNKS_BY_DIM.values()) {
            for (ChunkEntry entry : chunks) {
                scanChunkInWorker(entry, rnd);
            }
        }
    }
    private static void scanChunkInWorker(ChunkEntry task, ThreadLocalRandom rnd) {
        ParallelWorldCache.DimensionCache dimCache = ParallelWorldCache.getDimension(task.dimension);
        if (dimCache == null) return;

        LevelChunk chunk = task.chunk;
        ChunkPos chunkPos = chunk.getPos();

        for (MobCategory category : CATEGORIES) {
            if (!task.spawnFriendlies && category.isFriendly()) continue;
            if (!task.spawnMonsters && !category.isFriendly()) continue;
            if (!task.forcedDespawn && category.isPersistent()) continue;

            int maxCap = category.getMaxInstancesPerChunk() * task.spawnState.getSpawnableChunkCount() / 289;
            if (task.spawnState.getMobCategoryCounts().getInt(category) >= maxCap) continue;

            int bx = chunkPos.getMinBlockX() + rnd.nextInt(16);
            int bz = chunkPos.getMinBlockZ() + rnd.nextInt(16);
            int topY = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, bx, bz) + 1;
            if (topY <= task.minBuildHeight + 1) continue;

            int by = rnd.nextInt(task.minBuildHeight, topY + 1);
            BlockState state = dimCache.getBlockState(bx, by, bz);
            if (state.isSolidRender(EmptyBlockGetter.INSTANCE, BlockPos.ZERO)) continue;

            int packTries = Mth.ceil(rnd.nextFloat() * 4.0F);
            int curX = bx;
            int curZ = bz;
            MobSpawnSettings.SpawnerData chosenData = null;

            for (int attempt = 0; attempt < packTries; attempt++) {
                curX += rnd.nextInt(6) - rnd.nextInt(6);
                curZ += rnd.nextInt(6) - rnd.nextInt(6);
                double wx = curX + 0.5;
                double wz = curZ + 0.5;

                double nearestDistSq = Double.MAX_VALUE;
                for (PlayerSnapshot.Entry p : PlayerSnapshot.ACTIVE_PLAYERS) {
                    double dSq = p.pos.distanceToSqr(wx, by, wz);
                    if (dSq < nearestDistSq) nearestDistSq = dSq;
                }
                if (nearestDistSq <= 576.0 || nearestDistSq > 16384.0) continue;
                if (task.sharedSpawnPos.closerToCenterThan(new Vec3(wx, by, wz), 24.0)) continue;

                BlockState atPos = dimCache.getBlockState(curX, by, curZ);
                BlockState belowPos = dimCache.getBlockState(curX, by - 1, curZ);
                boolean isWaterCat = (category == MobCategory.WATER_CREATURE || category == MobCategory.WATER_AMBIENT
                        || category == MobCategory.UNDERGROUND_WATER_CREATURE || category == MobCategory.AXOLOTLS);
                if (isWaterCat) {
                    if (atPos.getFluidState().isEmpty()) continue;
                } else {
                    if (!atPos.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).isEmpty()) continue;
                    if (belowPos.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).isEmpty()) continue;
                }

                if (chosenData == null) {
                    Holder<Biome> biome = chunk.getNoiseBiome(QuartPos.fromBlock(curX), QuartPos.fromBlock(by), QuartPos.fromBlock(curZ));
                    if (category == MobCategory.WATER_AMBIENT && biome.is(BiomeTags.REDUCED_WATER_AMBIENT_SPAWNS) && rnd.nextFloat() < 0.98F) {
                        break;
                    }
                    WeightedRandomList<MobSpawnSettings.SpawnerData> mobs = biome.value().getMobSettings().getMobs(category);
                    if (mobs.isEmpty()) break;

                    int totalWeight = 0;
                    for (MobSpawnSettings.SpawnerData d : mobs.unwrap()) {
                        totalWeight += d.getWeight().asInt();
                    }
                    if (totalWeight <= 0) break;
                    int roll = rnd.nextInt(totalWeight);
                    for (MobSpawnSettings.SpawnerData d : mobs.unwrap()) {
                        roll -= d.getWeight().asInt();
                        if (roll < 0) {
                            chosenData = d;
                            break;
                        }
                    }
                    if (chosenData == null) break;
                    packTries = chosenData.minCount + rnd.nextInt(1 + chosenData.maxCount - chosenData.minCount);
                }

                EntityType<?> type = chosenData.type;
                if (!type.canSummon()) continue;

                AABB spawnBox = type.getSpawnAABB(wx, by, wz);
                if (isOccupiedInSpatialGrid(spawnBox)) continue;

                READY_CANDIDATES.offer(new SpawnCandidate(
                        task.dimension,
                        type,
                        category,
                        wx, by, wz,
                        rnd.nextFloat() * 360.0F
                ));
            }
        }
    }

    private static boolean isOccupiedInSpatialGrid(AABB box) {
        int minCx = SpatialGrid.minCell(box.minX);
        int maxCx = SpatialGrid.maxCell(box.maxX);
        int minCy = SpatialGrid.minCell(box.minY);
        int maxCy = SpatialGrid.maxCell(box.maxY);
        int minCz = SpatialGrid.minCell(box.minZ);
        int maxCz = SpatialGrid.maxCell(box.maxZ);

        for (int cy = minCy; cy <= maxCy; cy++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                for (int cx = minCx; cx <= maxCx; cx++) {
                    List<EntityChairData> cell = SpatialGrid.getCell(SpatialGrid.packKey(cx, cy, cz));
                    if (cell == null) continue;
                    for (EntityChairData other : cell) {
                        if (other != null && !other.isDead && box.intersects(other.boundingBox)) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    public static void flushSpawnsOnMainThread(ServerLevel level, int maxPerTick) {
        ResourceKey<Level> dim = level.dimension();
        NaturalSpawner.SpawnState state = level.getChunkSource().getLastSpawnState();
        int spawned = 0;

        while (spawned < maxPerTick) {
            SpawnCandidate cand = READY_CANDIDATES.poll();
            if (cand == null) break;
            if (!cand.dimension.equals(dim)) continue;

            if (state != null) {
                int maxCap = cand.category.getMaxInstancesPerChunk() * state.getSpawnableChunkCount() / 289;
                if (state.getMobCategoryCounts().getInt(cand.category) >= maxCap) continue;
            }

            BlockPos pos = BlockPos.containing(cand.x, cand.y, cand.z);
            if (!level.isLoaded(pos)) continue;
            if (!SpawnPlacements.isSpawnPositionOk(cand.type, level, pos)) continue;
            if (!SpawnPlacements.checkSpawnRules(cand.type, level, MobSpawnType.NATURAL, pos, level.random)) continue;
            if (!level.noCollision(cand.type.getSpawnAABB(cand.x, cand.y, cand.z))) continue;

            if (cand.type.create(level) instanceof Mob mob) {
                mob.moveTo(cand.x, cand.y, cand.z, cand.yaw, 0.0F);
                if (EventHooks.checkSpawnPosition(mob, level, MobSpawnType.NATURAL)) {
                    EventHooks.finalizeMobSpawn(mob, level, level.getCurrentDifficultyAt(pos), MobSpawnType.NATURAL, null);
                    level.addFreshEntityWithPassengers(mob);
                    spawned++;
                }
            }
        }
    }

    public static void clear() {
        COLLECTING.clear();
        ACTIVE_CHUNKS_BY_DIM.clear();
        READY_CANDIDATES.clear();
    }

    private record ChunkEntry(
            ResourceKey<Level> dimension,
            LevelChunk chunk,
            NaturalSpawner.SpawnState spawnState,
            boolean spawnFriendlies,
            boolean spawnMonsters,
            boolean forcedDespawn,
            int minBuildHeight,
            BlockPos sharedSpawnPos
    ) {}

    private record SpawnCandidate(
            ResourceKey<Level> dimension,
            EntityType<?> type,
            MobCategory category,
            double x, double y, double z,
            float yaw
    ) {}
}
