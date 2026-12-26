package com.zhigichan.cpumobs.world;

import com.zhigichan.cpumobs.ModConfig;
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

public final class ParallelSpawner {
    private static final MobCategory[] CATEGORIES = MobCategory.values();
    private static final List<ChunkEntry> COLLECTING = new ArrayList<>(512);
    private static final ConcurrentHashMap<ResourceKey<Level>, ChunkEntry[]> ACTIVE_CHUNKS_BY_DIM = new ConcurrentHashMap<>();
    private static final MpscUnboundedArrayQueue<SpawnCandidate> READY_CANDIDATES = new MpscUnboundedArrayQueue<>(1024);

    private ParallelSpawner() {}

    public static void collectChunk(
            ServerLevel level,
            LevelChunk chunk,
            NaturalSpawner.SpawnState spawnState,
            boolean spawnFriendlies,
            boolean spawnMonsters,
            boolean forcedDespawn
    ) {
        WorldBlockCache.getOrCreateDimension(level).loadChunk(chunk);
        if (WorldBlockCache.PLAYERS.isEmpty()) return;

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

    public static void processAllChunks(int laneIndex, int threadCount, long tickNum) {
        int count = Math.max(1, threadCount);
        if ((tickNum % count) != laneIndex) {
            return;
        }
        if (ACTIVE_CHUNKS_BY_DIM.isEmpty()) {
            return;
        }
        List<WorldBlockCache.PlayerEntry> players = WorldBlockCache.PLAYERS;
        if (players.isEmpty()) {
            return;
        }

        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        for (ChunkEntry[] chunks : ACTIVE_CHUNKS_BY_DIM.values()) {
            for (ChunkEntry entry : chunks) {
                if (isChunkAssignedToLane(entry, players, laneIndex, count)) {
                    scanChunkInWorker(entry, rnd);
                }
            }
        }
    }

    private static boolean isChunkAssignedToLane(
            ChunkEntry task,
            List<WorldBlockCache.PlayerEntry> players,
            int laneIndex,
            int threadCount
    ) {
        double cx = task.chunk.getPos().getMiddleBlockX() + 0.5;
        double cz = task.chunk.getPos().getMiddleBlockZ() + 0.5;
        int nearestIdx = -1;
        double nearestDistSq = Double.MAX_VALUE;

        for (int i = 0; i != players.size(); i++) {
            WorldBlockCache.PlayerEntry p = players.get(i);
            if (!p.dimension().equals(task.dimension)) continue;
            double dx = p.pos().x - cx;
            double dz = p.pos().z - cz;
            double dSq = dx * dx + dz * dz;
            if (Double.compare(dSq, nearestDistSq) == -1) {
                nearestDistSq = dSq;
                nearestIdx = i;
            }
        }

        return nearestIdx != -1 && (nearestIdx % threadCount) == laneIndex;
    }

    private static void scanChunkInWorker(ChunkEntry task, ThreadLocalRandom rnd) {
        WorldBlockCache.DimensionCache dimCache = WorldBlockCache.getDimension(task.dimension);
        if (dimCache == null) return;

        LevelChunk chunk = task.chunk;
        ChunkPos chunkPos = chunk.getPos();

        for (MobCategory category : CATEGORIES) {
            if (category == MobCategory.MISC) continue;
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
            int lastAcceptedX = Integer.MIN_VALUE;
            int lastAcceptedZ = Integer.MIN_VALUE;
            MobSpawnSettings.SpawnerData chosenData = null;

            for (int attempt = 0; attempt < packTries; attempt++) {
                curX += rnd.nextInt(6) - rnd.nextInt(6);
                curZ += rnd.nextInt(6) - rnd.nextInt(6);

                // Не спавним двух мобов из одной стаи в одну и ту же или соседнюю вплотную клетку
                if (lastAcceptedX != Integer.MIN_VALUE
                        && Math.abs(curX - lastAcceptedX) <= 1
                        && Math.abs(curZ - lastAcceptedZ) <= 1) {
                    continue;
                }

                double wx = curX + 0.5;
                double wz = curZ + 0.5;

                double nearestDistSq = Double.MAX_VALUE;
                for (WorldBlockCache.PlayerEntry p : WorldBlockCache.PLAYERS) {
                    if (!p.dimension().equals(task.dimension)) continue;
                    double dSq = p.pos().distanceToSqr(wx, by, wz);
                    if (dSq < nearestDistSq) nearestDistSq = dSq;
                }
                if (nearestDistSq <= 576.0 || nearestDistSq > 16384.0) continue;
                if (task.sharedSpawnPos.closerToCenterThan(new Vec3(wx, by, wz), 24.0)) continue;

                BlockState atPos = dimCache.getBlockState(curX, by, curZ);
                boolean isWaterCat = (category == MobCategory.WATER_CREATURE || category == MobCategory.WATER_AMBIENT
                        || category == MobCategory.UNDERGROUND_WATER_CREATURE || category == MobCategory.AXOLOTLS);
                if (isWaterCat) {
                    if (atPos.getFluidState().isEmpty()) continue;
                } else {
                    if (!dimCache.isEmptyCollision(curX, by, curZ)) continue;
                    if (dimCache.isEmptyCollision(curX, by - 1, curZ)) continue;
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

                int heightBlocks = Math.max(1, Mth.ceil(type.getHeight()));
                boolean fitsHeight = true;
                for (int h = 1; h < heightBlocks; h++) {
                    if (!dimCache.isEmptyCollision(curX, by + h, curZ)) {
                        fitsHeight = false;
                        break;
                    }
                }
                if (!fitsHeight) continue;

                lastAcceptedX = curX;
                lastAcceptedZ = curZ;
                READY_CANDIDATES.offer(new SpawnCandidate(
                        task.dimension,
                        type,
                        category,
                        wx, by, wz,
                        rnd.nextFloat() * 360.0F,
                        ModConfig.isEntityAllowed(type)
                ));
            }
        }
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
            float yaw,
            boolean isParallelTarget
    ) {}
}