package com.zhigichan.cpumobs.world;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.BaseRailBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.MagmaBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.pathfinder.BlockPathTypes;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.NodeEvaluator;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Set;

public final class ParallelPathFinder {
    public static volatile String LAST_DEBUG_REASON = "createPath ещё не вызывался";
    private static final double DEFAULT_MOB_JUMP_HEIGHT = 1.125;
    private static final ThreadLocal<Workspace> WORKSPACE = ThreadLocal.withInitial(Workspace::new);
    private static final BlockPathTypes[] PATH_TYPES = BlockPathTypes.values();

    private ParallelPathFinder() {}

    private static final class Workspace {
        static final int TABLE_SIZE = 4096;
        static final int TABLE_MASK = TABLE_SIZE - 1;
        static final int MAX_NODES = 1024;

        final long[] nodeKeys = new long[TABLE_SIZE];
        final int[] nodeIds = new int[TABLE_SIZE];
        final long[] typeKeys = new long[TABLE_SIZE];
        final byte[] typeVals = new byte[TABLE_SIZE];

        final int[] nx = new int[MAX_NODES];
        final int[] ny = new int[MAX_NODES];
        final int[] nz = new int[MAX_NODES];
        final byte[] nType = new byte[MAX_NODES];
        final float[] nMalus = new float[MAX_NODES];
        final float[] nWalked = new float[MAX_NODES];
        final float[] nG = new float[MAX_NODES];
        final float[] nH = new float[MAX_NODES];
        final float[] nF = new float[MAX_NODES];
        final int[] nParent = new int[MAX_NODES];
        final int[] nHeapIdx = new int[MAX_NODES];
        final boolean[] nClosed = new boolean[MAX_NODES];

        final int[] heap = new int[MAX_NODES];
        final int[] neighbors = new int[8];
        final int[] cardinalCache = new int[4];

        int nodeCount = 0;
        int heapSize = 0;

        void reset() {
            Arrays.fill(this.nodeKeys, Long.MIN_VALUE);
            Arrays.fill(this.typeKeys, Long.MIN_VALUE);
            this.nodeCount = 0;
            this.heapSize = 0;
        }

        int getOrCreateNode(int x, int y, int z) {
            long key = BlockPos.asLong(x, y, z);
            int slot = (int) (key ^ (key >>> 32)) & TABLE_MASK;
            while (true) {
                long k = this.nodeKeys[slot];
                if (k == key) return this.nodeIds[slot];
                if (k == Long.MIN_VALUE) {
                    if (MAX_NODES <= this.nodeCount) return -1;
                    int id = this.nodeCount++;
                    this.nodeKeys[slot] = key;
                    this.nodeIds[slot] = id;
                    this.nx[id] = x;
                    this.ny[id] = y;
                    this.nz[id] = z;
                    this.nType[id] = (byte) BlockPathTypes.BLOCKED.ordinal();
                    this.nMalus[id] = 0.0F;
                    this.nWalked[id] = Float.MAX_VALUE;
                    this.nG[id] = Float.MAX_VALUE;
                    this.nH[id] = 0.0F;
                    this.nF[id] = Float.MAX_VALUE;
                    this.nParent[id] = -1;
                    this.nHeapIdx[id] = -1;
                    this.nClosed[id] = false;
                    return id;
                }
                slot = (slot + 1) & TABLE_MASK;
            }
        }

        void heapPush(int id, float fVal) {
            this.nF[id] = fVal;
            int idx = this.heapSize++;
            this.heap[idx] = id;
            this.nHeapIdx[id] = idx;
            heapUp(idx);
        }

        void heapUpdate(int id, float newF) {
            this.nF[id] = newF;
            int idx = this.nHeapIdx[id];
            if (0 <= idx) {
                heapUp(idx);
            } else {
                heapPush(id, newF);
            }
        }

        int heapPop() {
            int top = this.heap[0];
            this.nHeapIdx[top] = -1;
            int last = this.heap[--this.heapSize];
            if (0 < this.heapSize) {
                this.heap[0] = last;
                this.nHeapIdx[last] = 0;
                heapDown(0);
            }
            return top;
        }

        void heapUp(int idx) {
            int id = this.heap[idx];
            float f = this.nF[id];
            while (0 < idx) {
                int pIdx = (idx - 1) >>> 1;
                int pId = this.heap[pIdx];
                if (this.nF[pId] <= f) break;
                this.heap[idx] = pId;
                this.nHeapIdx[pId] = idx;
                idx = pIdx;
            }
            this.heap[idx] = id;
            this.nHeapIdx[id] = idx;
        }

        void heapDown(int idx) {
            int id = this.heap[idx];
            float f = this.nF[id];
            int half = this.heapSize >>> 1;
            while (idx < half) {
                int cIdx = (idx << 1) + 1;
                int cId = this.heap[cIdx];
                int rIdx = cIdx + 1;
                if (rIdx < this.heapSize && this.nF[this.heap[rIdx]] < this.nF[cId]) {
                    cIdx = rIdx;
                    cId = this.heap[rIdx];
                }
                if (f <= this.nF[cId]) break;
                this.heap[idx] = cId;
                this.nHeapIdx[cId] = idx;
                idx = cIdx;
            }
            this.heap[idx] = id;
            this.nHeapIdx[id] = idx;
        }
    }

    @Nullable
    public static Path findPathFrom(
            Mob mob,
            @Nullable BlockPos explicitStart,
            NodeEvaluator evaluator,
            Set<BlockPos> targets,
            float followRange,
            int accuracy,
            float maxVisitedNodesMultiplier
    ) {
        return findPathInternal(mob, explicitStart, evaluator, targets, followRange, accuracy, maxVisitedNodesMultiplier);
    }

    @Nullable
    public static Path findPath(
            Mob mob,
            NodeEvaluator evaluator,
            Set<BlockPos> targets,
            float followRange,
            int accuracy,
            float maxVisitedNodesMultiplier
    ) {
        return findPathInternal(mob, null, evaluator, targets, followRange, accuracy, maxVisitedNodesMultiplier);
    }

    @Nullable
    private static Path findPathInternal(
            Mob mob,
            @Nullable BlockPos explicitStart,
            NodeEvaluator evaluator,
            Set<BlockPos> targets,
            float followRange,
            int accuracy,
            float maxVisitedNodesMultiplier
    ) {
        if (targets.isEmpty()) {
            LAST_DEBUG_REASON = "targets пуст";
            return null;
        }

        WorldBlockCache.DimensionCache cache = WorldBlockCache.getDimension(mob.level().dimension());
        if (cache == null) {
            LAST_DEBUG_REASON = "cache == NULL (мир не загружен в кэш)";
            return null;
        }

        double refX = explicitStart != null ? explicitStart.getX() + 0.5 : mob.getX();
        double refY = explicitStart != null ? explicitStart.getY() : mob.getY();
        double refZ = explicitStart != null ? explicitStart.getZ() + 0.5 : mob.getZ();

        BlockPos targetPos = null;
        double bestTargetDist = Double.MAX_VALUE;
        for (BlockPos pos : targets) {
            double dx = refX - (pos.getX() + 0.5);
            double dy = refY - pos.getY();
            double dz = refZ - (pos.getZ() + 0.5);
            double d = dx * dx + dy * dy + dz * dz;
            if (Double.compare(d, bestTargetDist) == -1) {
                bestTargetDist = d;
                targetPos = pos;
            }
        }
        if (targetPos == null) return null;

        boolean canPassDoors = evaluator.canPassDoors();
        boolean canOpenDoors = evaluator.canOpenDoors();
        boolean canFloat = evaluator.canFloat();
        boolean canWalkOverFences = evaluator.canWalkOverFences();

        int goalX = targetPos.getX();
        int goalY = targetPos.getY();
        int goalZ = targetPos.getZ();

        Workspace ws = WORKSPACE.get();
        ws.reset();

        int entityWidth = Mth.floor(mob.getBbWidth() + 1.0F);
        int entityHeight = Mth.floor(mob.getBbHeight() + 1.0F);
        int minBuildHeight = mob.level().getMinBuildHeight();

        while (minBuildHeight != goalY) {
            BlockPathTypes pt = getCachedPathType(mob, cache, ws, goalX, goalY, goalZ, entityWidth, entityHeight, canPassDoors, canOpenDoors, canWalkOverFences);
            if (pt != BlockPathTypes.OPEN) {
                break;
            }
            BlockPathTypes belowPt = getCachedPathType(mob, cache, ws, goalX, goalY - 1, goalZ, entityWidth, entityHeight, canPassDoors, canOpenDoors, canWalkOverFences);
            if (belowPt != BlockPathTypes.OPEN && 0.0F <= mob.getPathfindingMalus(belowPt)) {
                break;
            }
            goalY--;
        }

        int startId = getStartNode(mob, explicitStart, cache, ws, canFloat, canPassDoors, canOpenDoors, canWalkOverFences);
        if (startId == -1) {
            LAST_DEBUG_REASON = "startId == -1 на " + mob.blockPosition().toShortString();
            return null;
        }
        float startH = heuristic(ws.nx[startId], ws.ny[startId], ws.nz[startId], goalX, goalY, goalZ) * 1.5F;
        ws.nG[startId] = 0.0F;
        ws.nWalked[startId] = 0.0F;
        ws.nH[startId] = startH;
        ws.heapPush(startId, startH);
        int bestClosest = startId;
        float bestClosestH = startH;
        double bbWidth = mob.getBbWidth();
        double bbHeight = mob.getBbHeight();
        int baseMaxNodes = Mth.floor(Math.max(1.0F, followRange) * 16.0F);
        int limitNodes = Math.min(Workspace.MAX_NODES, (int) (baseMaxNodes * maxVisitedNodesMultiplier));
        if (mob.getTarget() == null && accuracy == 0 && Double.compare(bestTargetDist, 256.0) <= 0) {
            limitNodes = Math.min(limitNodes, 256);
        }
        int visited = 0;
        int stagnant = 0;
        while (0 != ws.heapSize && visited != limitNodes) {
            int current = ws.heapPop();
            if (ws.nClosed[current]) continue;
            ws.nClosed[current] = true;
            visited++;
            int cx = ws.nx[current], cy = ws.ny[current], cz = ws.nz[current];
            if (Math.abs(cx - goalX) <= accuracy && Math.abs(cy - goalY) <= accuracy && Math.abs(cz - goalZ) <= accuracy) {
                Path res = reconstructPath(ws, current, new BlockPos(goalX, goalY, goalZ), true);
                LAST_DEBUG_REASON = "OK (" + res.getNodeCount() + " узлов, цель достигнута)";
                return res;
            }
            if (ws.nH[current] + 0.05F < bestClosestH) {
                bestClosestH = ws.nH[current];
                bestClosest = current;
                stagnant = 0;
            } else if (++stagnant == 48) {
                break;
            }
            if (followRange <= ws.nWalked[current]) continue;
            int neighborCount = getNeighbors(
                    mob, cache, ws, current, entityWidth, entityHeight, bbWidth, bbHeight,
                    mob.getMaxFallDistance(), canFloat, canPassDoors, canOpenDoors, canWalkOverFences
            );
            for (int i = 0; i != neighborCount; i++) {
                int nb = ws.neighbors[i];
                float dx = ws.nx[nb] - cx, dy = ws.ny[nb] - cy, dz = ws.nz[nb] - cz;
                float stepCost = Mth.sqrt(dx * dx + dy * dy + dz * dz);
                float newWalked = ws.nWalked[current] + stepCost;
                float tentativeG = ws.nG[current] + stepCost + ws.nMalus[nb];
                if (newWalked < followRange && tentativeG < ws.nG[nb]) {
                    ws.nParent[nb] = current;
                    ws.nWalked[nb] = newWalked;
                    ws.nG[nb] = tentativeG;
                    float h = heuristic(ws.nx[nb], ws.ny[nb], ws.nz[nb], goalX, goalY, goalZ) * 1.5F;
                    ws.nH[nb] = h;
                    ws.heapUpdate(nb, tentativeG + h);
                }
            }
        }
        BlockPos semiFinalPos = new BlockPos(ws.nx[bestClosest], ws.ny[bestClosest], ws.nz[bestClosest]);
        Path res = reconstructPath(ws, bestClosest, semiFinalPos, false);
        LAST_DEBUG_REASON = "OK (" + res.getNodeCount() + " узлов, до полуфинала " + semiFinalPos.toShortString() + ")";
        return res;
    }
    private static int getStartNode(
            Mob mob, @Nullable BlockPos explicitStart, WorldBlockCache.DimensionCache cache, Workspace ws,
            boolean canFloat, boolean canPassDoors, boolean canOpenDoors, boolean canWalkOverFences
    ) {
        int entityWidth = Mth.floor(mob.getBbWidth() + 1.0F);
        int entityHeight = Mth.floor(mob.getBbHeight() + 1.0F);
        if (explicitStart != null) {
            int bx = explicitStart.getX();
            int y = explicitStart.getY();
            int bz = explicitStart.getZ();
            BlockPathTypes startType = getCachedPathType(mob, cache, ws, bx, y, bz, entityWidth, entityHeight, canPassDoors, canOpenDoors, canWalkOverFences);
            float startMalus = mob.getPathfindingMalus(startType);
            int id = ws.getOrCreateNode(bx, y, bz);
            if (0 <= id) {
                ws.nType[id] = (byte) startType.ordinal();
                ws.nMalus[id] = Math.max(0.0F, startMalus);
            }
            return id;
        }
        int y = Mth.floor(mob.getY());
        int bx = Mth.floor(mob.getX());
        int bz = Mth.floor(mob.getZ());
        int minBuildHeight = mob.level().getMinBuildHeight();
        if (canFloat && mob.isInWater()) {
            while (cache.getBlockState(bx, y, bz).getFluidState().is(FluidTags.WATER)) y++;
            y--;
        } else if (mob.onGround()) {
            y = Mth.floor(mob.getY() + 0.5);
        } else {
            int scanY = Mth.floor(mob.getY() + 1.0);
            while (minBuildHeight != scanY) {
                y = scanY--;
                if (!cache.getBlockState(bx, scanY, bz).isAir()) break;
            }
        }
        BlockPathTypes startType = getCachedPathType(mob, cache, ws, bx, y, bz, entityWidth, entityHeight, canPassDoors, canOpenDoors, canWalkOverFences);
        float startMalus = mob.getPathfindingMalus(startType);
        if (startType != BlockPathTypes.OPEN && 0.0F <= startMalus) {
            int id = ws.getOrCreateNode(bx, y, bz);
            if (0 <= id) { ws.nType[id] = (byte) startType.ordinal(); ws.nMalus[id] = startMalus; }
            return id;
        }
        AABB box = mob.getBoundingBox();
        int[][] corners = {
                {Mth.floor(box.minX), Mth.floor(box.minZ)}, {Mth.floor(box.minX), Mth.floor(box.maxZ)},
                {Mth.floor(box.maxX), Mth.floor(box.minZ)}, {Mth.floor(box.maxX), Mth.floor(box.maxZ)}
        };
        for (int[] c : corners) {
            BlockPathTypes ct = getCachedPathType(mob, cache, ws, c[0], y, c[1], entityWidth, entityHeight, canPassDoors, canOpenDoors, canWalkOverFences);
            float cm = mob.getPathfindingMalus(ct);
            if (ct != BlockPathTypes.OPEN && 0.0F <= cm) {
                int id = ws.getOrCreateNode(c[0], y, c[1]);
                if (0 <= id) { ws.nType[id] = (byte) ct.ordinal(); ws.nMalus[id] = cm; }
                return id;
            }
        }
        int fallback = ws.getOrCreateNode(bx, y, bz);
        if (0 <= fallback) {
            ws.nType[fallback] = (byte) startType.ordinal();
            ws.nMalus[fallback] = Math.max(0.0F, startMalus);
        }
        return fallback;
    }
    private static int getNeighbors(
            Mob mob, WorldBlockCache.DimensionCache cache, Workspace ws, int node,
            int entityWidth, int entityHeight, double bbWidth, double bbHeight, int maxFallDist,
            boolean canFloat, boolean canPassDoors, boolean canOpenDoors, boolean canWalkOverFences
    ) {
        int count = 0;
        int nx = ws.nx[node], ny = ws.ny[node], nz = ws.nz[node];
        BlockPathTypes aboveType = getCachedPathType(mob, cache, ws, nx, ny + 1, nz, entityWidth, entityHeight, canPassDoors, canOpenDoors, canWalkOverFences);
        BlockPathTypes currentType = getCachedPathType(mob, cache, ws, nx, ny, nz, entityWidth, entityHeight, canPassDoors, canOpenDoors, canWalkOverFences);
        int verticalDeltaLimit = (0.0F <= mob.getPathfindingMalus(aboveType) && currentType != BlockPathTypes.STICKY_HONEY)
                ? Mth.floor(Math.max(1.0F, mob.maxUpStep())) : 0;
        double floorLevel = (node == 0 && mob.onGround())
                ? Math.max((double) ny, getFloorLevel(cache, nx, ny, nz, canFloat))
                : getFloorLevel(cache, nx, ny, nz, canFloat);
        for (Direction dir : Direction.Plane.HORIZONTAL) {
            int next = findAcceptedNode(mob, cache, ws, nx + dir.getStepX(), ny, nz + dir.getStepZ(),
                    verticalDeltaLimit, floorLevel, dir, entityWidth, entityHeight, bbWidth, bbHeight, maxFallDist,
                    canFloat, canPassDoors, canOpenDoors, canWalkOverFences);
            ws.cardinalCache[dir.get2DDataValue()] = next;
            if (0 <= next && !ws.nClosed[next] && (0.0F <= ws.nMalus[next] || ws.nMalus[node] < 0.0F)) {
                ws.neighbors[count++] = next;
            }
        }
        for (Direction dir1 : Direction.Plane.HORIZONTAL) {
            Direction dir2 = dir1.getClockWise();
            int xNode = ws.cardinalCache[dir1.get2DDataValue()];
            int zNode = ws.cardinalCache[dir2.get2DDataValue()];
            if (isDiagonalValid(ws, ny, xNode, zNode)) {
                int diag = findAcceptedNode(mob, cache, ws, nx + dir1.getStepX() + dir2.getStepX(), ny, nz + dir1.getStepZ() + dir2.getStepZ(),
                        verticalDeltaLimit, floorLevel, dir1, entityWidth, entityHeight, bbWidth, bbHeight, maxFallDist,
                        canFloat, canPassDoors, canOpenDoors, canWalkOverFences);
                if (0 <= diag && !ws.nClosed[diag] && PATH_TYPES[ws.nType[diag]] != BlockPathTypes.WALKABLE_DOOR && 0.0F <= ws.nMalus[diag]) {
                    ws.neighbors[count++] = diag;
                }
            }
        }
        return count;
    }
    private static boolean isDiagonalValid(Workspace ws, int rootY, int xNode, int zNode) {
        if (zNode == -1 || xNode == -1 || rootY < ws.ny[zNode] || rootY < ws.ny[xNode]) return false;
        if (PATH_TYPES[ws.nType[xNode]] == BlockPathTypes.WALKABLE_DOOR || PATH_TYPES[ws.nType[zNode]] == BlockPathTypes.WALKABLE_DOOR) return false;
        return (ws.ny[zNode] < rootY || 0.0F <= ws.nMalus[zNode]) && (ws.ny[xNode] < rootY || 0.0F <= ws.nMalus[xNode]);
    }
    private static int findAcceptedNode(
            Mob mob, WorldBlockCache.DimensionCache cache, Workspace ws,
            int x, int y, int z, int verticalDeltaLimit, double nodeFloorLevel, Direction dir,
            int entityWidth, int entityHeight, double bbWidth, double bbHeight, int maxFallDist,
            boolean canFloat, boolean canPassDoors, boolean canOpenDoors, boolean canWalkOverFences
    ) {
        double targetFloor = getFloorLevel(cache, x, y, z, canFloat);
        double maxStepUp = Math.max(DEFAULT_MOB_JUMP_HEIGHT, mob.maxUpStep());
        if (canFloat && cache.getBlockState(x - dir.getStepX(), y, z - dir.getStepZ()).getFluidState().is(FluidTags.WATER)) {
            maxStepUp = Math.max(maxStepUp, 1.5);
        }
        if (maxStepUp < targetFloor - nodeFloorLevel) return -1;
        int result = -1;
        BlockPathTypes targetType = getCachedPathType(mob, cache, ws, x, y, z, entityWidth, entityHeight, canPassDoors, canOpenDoors, canWalkOverFences);
        float malus = mob.getPathfindingMalus(targetType);
        if (0.0F <= malus) {
            result = ws.getOrCreateNode(x, y, z);
            if (0 <= result) { ws.nType[result] = (byte) targetType.ordinal(); ws.nMalus[result] = Math.max(ws.nMalus[result], malus); }
        }
        if (targetType == BlockPathTypes.WALKABLE) return result;
        int minBuildHeight = mob.level().getMinBuildHeight();
        if ((result == -1 || ws.nMalus[result] < 0.0F) && 0 < verticalDeltaLimit
                && targetType != BlockPathTypes.FENCE && targetType != BlockPathTypes.UNPASSABLE_RAIL
                && targetType != BlockPathTypes.TRAPDOOR && targetType != BlockPathTypes.POWDER_SNOW) {
            int jumpNode = findAcceptedNode(mob, cache, ws, x, y + 1, z, verticalDeltaLimit - 1, nodeFloorLevel, dir,
                    entityWidth, entityHeight, bbWidth, bbHeight, maxFallDist,
                    canFloat, canPassDoors, canOpenDoors, canWalkOverFences);
            if (0 <= jumpNode && (PATH_TYPES[ws.nType[jumpNode]] == BlockPathTypes.OPEN || PATH_TYPES[ws.nType[jumpNode]] == BlockPathTypes.WALKABLE)) {
                double cx = (x - dir.getStepX()) + 0.5, cz = (z - dir.getStepZ()) + 0.5, halfW = bbWidth * 0.45;
                double stepFloor = getFloorLevel(cache, ws.nx[jumpNode], ws.ny[jumpNode], ws.nz[jumpNode], canFloat);
                AABB jumpBox = new AABB(cx - halfW, stepFloor + 0.01, cz - halfW, cx + halfW, stepFloor + bbHeight - 0.01, cz + halfW);
                if (isBoxFreeInCache(cache, jumpBox)) return jumpNode;
            }
        } else if (targetType == BlockPathTypes.WATER && !canFloat) {
            for (int scanY = y - 1; minBuildHeight < scanY; scanY--) {
                BlockPathTypes belowType = getCachedPathType(mob, cache, ws, x, scanY, z, entityWidth, entityHeight, canPassDoors, canOpenDoors, canWalkOverFences);
                if (belowType != BlockPathTypes.WATER) return result;
                result = ws.getOrCreateNode(x, scanY, z);
                if (0 <= result) { ws.nType[result] = (byte) belowType.ordinal(); ws.nMalus[result] = Math.max(ws.nMalus[result], mob.getPathfindingMalus(belowType)); }
            }
        } else if (targetType == BlockPathTypes.OPEN) {
            for (int dropY = y - 1; minBuildHeight <= dropY; dropY--) {
                if (maxFallDist < y - dropY) return -1;
                BlockPathTypes belowType = getCachedPathType(mob, cache, ws, x, dropY, z, entityWidth, entityHeight, canPassDoors, canOpenDoors, canWalkOverFences);
                if (belowType != BlockPathTypes.OPEN) {
                    float belowMalus = mob.getPathfindingMalus(belowType);
                    if (0.0F <= belowMalus) {
                        int fallNode = ws.getOrCreateNode(x, dropY, z);
                        if (0 <= fallNode) { ws.nType[fallNode] = (byte) belowType.ordinal(); ws.nMalus[fallNode] = Math.max(ws.nMalus[fallNode], belowMalus); }
                        return fallNode;
                    }
                    return -1;
                }
            }
        }
        return result;
    }
    private static boolean isBoxFreeInCache(WorldBlockCache.DimensionCache cache, AABB box) {
        int minX = Mth.floor(box.minX);
        int minY = Mth.floor(box.minY);
        int minZ = Mth.floor(box.minZ);
        int maxX = Mth.floor(box.maxX);
        int maxY = Mth.floor(box.maxY);
        int maxZ = Mth.floor(box.maxZ);
        for (int bx = minX; bx <= maxX; bx++) {
            for (int by = minY; by <= maxY; by++) {
                for (int bz = minZ; bz <= maxZ; bz++) {
                    BlockState state = cache.getBlockState(bx, by, bz);
                    if (state.isAir()) continue;
                    VoxelShape shape = state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
                    if (shape.isEmpty()) continue;
                    for (AABB part : shape.toAabbs()) {
                        if (part.move(bx, by, bz).intersects(box)) {
                            return false;
                        }
                    }
                }
            }
        }
        return true;
    }
    private static double getFloorLevel(WorldBlockCache.DimensionCache cache, int x, int y, int z, boolean canFloat) {
        if (canFloat && cache.getBlockState(x, y, z).getFluidState().is(FluidTags.WATER)) {
            return y + 0.5;
        }
        BlockState below = cache.getBlockState(x, y - 1, z);
        if (below.isAir()) return y - 1.0;
        VoxelShape shape = below.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
        return (y - 1.0) + (shape.isEmpty() ? 0.0 : shape.max(Direction.Axis.Y));
    }
    private static BlockPathTypes getCachedPathType(
            Mob mob, WorldBlockCache.DimensionCache cache, Workspace ws,
            int x, int y, int z, int entityWidth, int entityHeight,
            boolean canPassDoors, boolean canOpenDoors, boolean canWalkOverFences
    ) {
        long key = BlockPos.asLong(x, y, z);
        int slot = (int) (key ^ (key >>> 32)) & Workspace.TABLE_MASK;
        while (true) {
            long k = ws.typeKeys[slot];
            if (k == key) return PATH_TYPES[ws.typeVals[slot]];
            if (k == Long.MIN_VALUE) break;
            slot = (slot + 1) & Workspace.TABLE_MASK;
        }
        int minBuildHeight = mob.level().getMinBuildHeight();
        BlockPathTypes floorType = getPathTypeStatic(cache, minBuildHeight, x, y, z);
        if (floorType == BlockPathTypes.DOOR_WOOD_CLOSED && canOpenDoors && canPassDoors) {
            floorType = BlockPathTypes.WALKABLE_DOOR;
        }
        if (floorType == BlockPathTypes.DOOR_OPEN && !canPassDoors) {
            floorType = BlockPathTypes.BLOCKED;
        }
        if (floorType == BlockPathTypes.BLOCKED || floorType == BlockPathTypes.FENCE || floorType == BlockPathTypes.LAVA) {
            ws.typeKeys[slot] = key;
            ws.typeVals[slot] = (byte) floorType.ordinal();
            return floorType;
        }
        BlockPathTypes resolved = floorType;
        float bestMalus = mob.getPathfindingMalus(resolved);
        for (int dx = 0; dx < entityWidth; dx++) {
            for (int dy = 0; dy < entityHeight; dy++) {
                for (int dz = 0; dz < entityWidth; dz++) {
                    if (dx == 0 && dy == 0 && dz == 0) continue;
                    BlockPathTypes bodyPt = getPathTypeFromState(cache.getBlockState(x + dx, y + dy, z + dz));
                    if (bodyPt == BlockPathTypes.DOOR_WOOD_CLOSED && canOpenDoors && canPassDoors) {
                        bodyPt = BlockPathTypes.WALKABLE_DOOR;
                    }
                    if (bodyPt == BlockPathTypes.DOOR_OPEN && !canPassDoors) {
                        bodyPt = BlockPathTypes.BLOCKED;
                    }
                    if (bodyPt == BlockPathTypes.FENCE && !canWalkOverFences) {
                        resolved = BlockPathTypes.FENCE;
                        bestMalus = -1.0F;
                        break;
                    }
                    if (bodyPt != BlockPathTypes.OPEN && bodyPt != BlockPathTypes.WALKABLE_DOOR) {
                        float m = mob.getPathfindingMalus(bodyPt);
                        if (m < 0.0F) {
                            resolved = bodyPt;
                            bestMalus = m;
                            break;
                        }
                        if (bestMalus < m) {
                            bestMalus = m;
                            resolved = bodyPt;
                        }
                    }
                }
                if (bestMalus < 0.0F) break;
            }
            if (bestMalus < 0.0F) break;
        }
        ws.typeKeys[slot] = key;
        ws.typeVals[slot] = (byte) resolved.ordinal();
        return resolved;
    }
    private static BlockPathTypes getPathTypeStatic(WorldBlockCache.DimensionCache cache, int minBuildHeight, int x, int y, int z) {
        BlockPathTypes raw = getPathTypeFromState(cache.getBlockState(x, y, z));
        if (raw == BlockPathTypes.OPEN && minBuildHeight + 1 <= y) {
            return switch (getPathTypeFromState(cache.getBlockState(x, y - 1, z))) {
                case OPEN, WATER, LAVA, WALKABLE -> BlockPathTypes.OPEN;
                case DAMAGE_FIRE -> BlockPathTypes.DAMAGE_FIRE;
                case DAMAGE_OTHER -> BlockPathTypes.DAMAGE_OTHER;
                case STICKY_HONEY -> BlockPathTypes.STICKY_HONEY;
                case POWDER_SNOW -> BlockPathTypes.DANGER_POWDER_SNOW;
                case DAMAGE_CAUTIOUS -> BlockPathTypes.DAMAGE_CAUTIOUS;
                case TRAPDOOR -> BlockPathTypes.WALKABLE;
                default -> checkNeighbourBlocks(cache, x, y, z, BlockPathTypes.WALKABLE);
            };
        }
        return raw;
    }
    private static BlockPathTypes checkNeighbourBlocks(WorldBlockCache.DimensionCache cache, int x, int y, int z, BlockPathTypes fallback) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx != 0 || dz != 0) {
                        BlockPathTypes nb = getPathTypeFromState(cache.getBlockState(x + dx, y + dy, z + dz));
                        if (nb == BlockPathTypes.DAMAGE_OTHER) return BlockPathTypes.DANGER_OTHER;
                        if (nb == BlockPathTypes.DAMAGE_FIRE || nb == BlockPathTypes.LAVA) return BlockPathTypes.DANGER_FIRE;
                        if (nb == BlockPathTypes.WATER) return BlockPathTypes.WATER_BORDER;
                        if (nb == BlockPathTypes.DAMAGE_CAUTIOUS) return BlockPathTypes.DAMAGE_CAUTIOUS;
                    }
                }
            }
        }
        return fallback;
    }
    private static BlockPathTypes getPathTypeFromState(BlockState state) {
        Block block = state.getBlock();
        if (state.isAir()) return BlockPathTypes.OPEN;
        if (state.is(BlockTags.TRAPDOORS) || state.is(Blocks.LILY_PAD) || state.is(Blocks.BIG_DRIPLEAF)) return BlockPathTypes.TRAPDOOR;
        if (state.is(Blocks.POWDER_SNOW)) return BlockPathTypes.POWDER_SNOW;
        if (state.is(Blocks.CACTUS) || state.is(Blocks.SWEET_BERRY_BUSH)) return BlockPathTypes.DAMAGE_OTHER;
        if (state.is(Blocks.HONEY_BLOCK)) return BlockPathTypes.STICKY_HONEY;
        if (state.is(Blocks.COCOA)) return BlockPathTypes.COCOA;
        if (state.is(Blocks.WITHER_ROSE) || state.is(Blocks.POINTED_DRIPSTONE)) return BlockPathTypes.DAMAGE_CAUTIOUS;
        FluidState fluid = state.getFluidState();
        if (fluid.is(FluidTags.LAVA)) return BlockPathTypes.LAVA;
        if (state.is(BlockTags.FIRE) || state.is(Blocks.MAGMA_BLOCK) || CampfireBlock.isLitCampfire(state) || block instanceof MagmaBlock) {
            return BlockPathTypes.DAMAGE_FIRE;
        }
        if (block instanceof DoorBlock doorBlock) {
            if (state.getValue(DoorBlock.OPEN)) return BlockPathTypes.DOOR_OPEN;
            return doorBlock.type().canOpenByHand() ? BlockPathTypes.DOOR_WOOD_CLOSED : BlockPathTypes.DOOR_IRON_CLOSED;
        }
        if (block instanceof BaseRailBlock) return BlockPathTypes.RAIL;
        if (block instanceof LeavesBlock) return BlockPathTypes.LEAVES;
        if (state.is(BlockTags.FENCES) || state.is(BlockTags.WALLS) || (block instanceof FenceGateBlock && !state.getValue(FenceGateBlock.OPEN))) {
            return BlockPathTypes.FENCE;
        }
        if (!state.isPathfindable(EmptyBlockGetter.INSTANCE, BlockPos.ZERO, PathComputationType.LAND)) return BlockPathTypes.BLOCKED;
        return fluid.is(FluidTags.WATER) ? BlockPathTypes.WATER : BlockPathTypes.OPEN;
    }
    private static Path reconstructPath(Workspace ws, int endId, BlockPos targetPos, boolean reached) {
        ArrayList nodes = new ArrayList<>();
        for (int curr = endId; 0 <= curr; curr = ws.nParent[curr]) {
            Node pn = new Node(ws.nx[curr], ws.ny[curr], ws.nz[curr]);
            pn.type = PATH_TYPES[ws.nType[curr]];
            pn.costMalus = ws.nMalus[curr];
            nodes.add(pn);
        }
        Collections.reverse(nodes);
        return new Path(nodes, targetPos, reached);
    }
    private static float heuristic(int x1, int y1, int z1, int x2, int y2, int z2) {
        float dx = x1 - x2, dy = y1 - y2, dz = z1 - z2;
        return Mth.sqrt(dx * dx + dy * dy + dz * dz);
    }
}