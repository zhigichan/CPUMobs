package com.zhigichan.cpumobs.world;

import com.zhigichan.cpumobs.CpuMobs;
import com.zhigichan.cpumobs.api.IParallelEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.ChunkEvent;
import org.jctools.maps.NonBlockingHashMapLong;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

@EventBusSubscriber(modid = CpuMobs.MODID)
public final class WorldBlockCache {
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final ConcurrentHashMap<ResourceKey<Level>, DimensionCache> DIMENSIONS = new ConcurrentHashMap<>();

    private WorldBlockCache() {}

    public record PlayerEntry(
            ResourceKey<Level> dimension,
            int entityId,
            Vec3 pos,
            double eyeY,
            AABB boundingBox,
            boolean ignoreTarget
    ) {}

    public record EntityEntry(
            ResourceKey<Level> dimension,
            int entityId,
            Class<?> entityClass,
            double x, double y, double z
    ) {}

    public record HardColliderEntry(
            ResourceKey<Level> dimension,
            int entityId,
            AABB boundingBox,
            VoxelShape shape
    ) {}

    public static volatile List<PlayerEntry> PLAYERS = Collections.emptyList();
    public static volatile List<EntityEntry> AVOID_TARGETS = Collections.emptyList();
    public static volatile List<EntityEntry> ATTACK_TARGETS = Collections.emptyList();
    public static volatile List<HardColliderEntry> HARD_COLLIDERS = Collections.emptyList();

    private static int captureTick = 0;

    public static void capturePlayers(List<ServerLevel> levels) {
        List<PlayerEntry> playerList = new ArrayList<>();
        int tick = captureTick++;
        boolean refreshAvoid = ((tick % 10) == 0);
        boolean refreshColliders = ((tick % 5) == 0);
        List<EntityEntry> avoidList = refreshAvoid ? new ArrayList<>() : null;
        List<EntityEntry> attackList = refreshAvoid ? new ArrayList<>() : null;
        List<HardColliderEntry> colliderList = refreshColliders ? new ArrayList<>() : null;

        for (ServerLevel level : levels) {
            ResourceKey<Level> dim = level.dimension();
            for (ServerPlayer player : level.players()) {
                if (!player.isAlive()) continue;
                com.zhigichan.cpumobs.compat.SableCompat.warmSubLevelAround(level, player);
                boolean ignore = player.isCreative() || player.isSpectator();
                playerList.add(new PlayerEntry(
                        dim,
                        player.getId(),
                        player.position(),
                        player.getEyeY(),
                        player.getBoundingBox(),
                        ignore
                ));
            }

            if (refreshAvoid || refreshColliders) {
                for (Entity entity : level.getAllEntities()) {
                    if (!entity.isAlive()) continue;

                    if (refreshColliders) {
                        com.zhigichan.cpumobs.compat.SableCompat.warmSubLevelAround(level, entity);
                    }

                    if (refreshColliders && entity.canBeCollidedWith()) {
                        AABB box = entity.getBoundingBox();
                        colliderList.add(new HardColliderEntry(dim, entity.getId(), box, Shapes.create(box)));
                    }

                    if (refreshAvoid
                            && entity instanceof LivingEntity living
                            && !(living instanceof ServerPlayer)
                            && !living.isSpectator()) {
                        EntityEntry entry = new EntityEntry(
                                dim,
                                living.getId(),
                                living.getClass(),
                                living.getX(),
                                living.getY(),
                                living.getZ()
                        );
                        attackList.add(entry);
                        if (!(living instanceof IParallelEntity pe && pe.cpumobs$isParallelManaged())) {
                            avoidList.add(entry);
                        }
                    }
                }
            }
        }

        PLAYERS = playerList.isEmpty() ? Collections.emptyList() : playerList;
        if (refreshAvoid) {
            AVOID_TARGETS = avoidList.isEmpty() ? Collections.emptyList() : avoidList;
            ATTACK_TARGETS = attackList.isEmpty() ? Collections.emptyList() : attackList;
        }
        if (refreshColliders) {
            HARD_COLLIDERS = colliderList.isEmpty() ? Collections.emptyList() : colliderList;
        }
    }

    public static List<VoxelShape> queryHardColliders(Entity self, AABB queryBox) {
        List<HardColliderEntry> colliders = HARD_COLLIDERS;
        ResourceKey<Level> dim = self.level().dimension();
        int selfId = self.getId();
        List<VoxelShape> result = null;

        for (int i = 0; i != colliders.size(); i++) {
            HardColliderEntry entry = colliders.get(i);
            if (entry.entityId() == selfId || !entry.dimension().equals(dim)) continue;
            if (entry.boundingBox().intersects(queryBox)) {
                if (result == null) result = new ArrayList<>(2);
                result.add(entry.shape());
            }
        }
        result = com.zhigichan.cpumobs.compat.CreateCompat.appendContraptionColliders(self, queryBox, result);
        return result != null ? result : Collections.emptyList();
    }

    @javax.annotation.Nullable
    public static PlayerEntry findPlayerById(int entityId) {
        for (PlayerEntry p : PLAYERS) {
            if (p.entityId() == entityId) {
                return p;
            }
        }
        return null;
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
        PLAYERS = Collections.emptyList();
        AVOID_TARGETS = Collections.emptyList();
        ATTACK_TARGETS = Collections.emptyList();
        HARD_COLLIDERS = Collections.emptyList();
    }

    @SubscribeEvent
    public static void onChunkLoad(ChunkEvent.Load event) {
        if (!event.getLevel().isClientSide() && event.getChunk() instanceof LevelChunk chunk) {
            getOrCreateDimension((Level) event.getLevel()).loadChunk(chunk);
        }
    }

    @SubscribeEvent
    public static void onChunkUnload(ChunkEvent.Unload event) {
        if (!event.getLevel().isClientSide()) {
            getOrCreateDimension((Level) event.getLevel()).unloadChunk(event.getChunk().getPos());
        }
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

        public BlockState getBlockState(int bx, int by, int bz) {
            if (by < minBuildHeight || by >= maxBuildHeight) return AIR;
            java.lang.invoke.VarHandle.acquireFence();
            LevelChunk chunk = chunks.get(ChunkPos.asLong(bx >> 4, bz >> 4));
            if (chunk == null) return AIR;

            int secIdx = (by - minBuildHeight) >> 4;
            LevelChunkSection[] sections = chunk.getSections();
            if (secIdx < 0 || secIdx >= sections.length) return AIR;

            LevelChunkSection section = sections[secIdx];
            if (section == null || section.hasOnlyAir()) return AIR;

            return section.getBlockState(bx & 15, by & 15, bz & 15);
        }

        public boolean isEmptyCollision(int bx, int by, int bz) {
            BlockState state = getBlockState(bx, by, bz);
            return state.isAir() || state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).isEmpty();
        }

        public boolean isChunkLoaded(int chunkX, int chunkZ) {
            return chunks.containsKey(ChunkPos.asLong(chunkX, chunkZ));
        }

        @javax.annotation.Nullable
        public LevelChunk getChunk(int chunkX, int chunkZ) {
            return chunks.get(ChunkPos.asLong(chunkX, chunkZ));
        }

        @javax.annotation.Nullable
        public net.minecraft.world.level.block.entity.BlockEntity getBlockEntity(BlockPos pos) {
            if (pos.getY() < minBuildHeight || pos.getY() >= maxBuildHeight) return null;
            LevelChunk chunk = chunks.get(ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4));
            if (chunk == null) return null;
            return chunk.getBlockEntity(pos, LevelChunk.EntityCreationType.CHECK);
        }
    }
}
