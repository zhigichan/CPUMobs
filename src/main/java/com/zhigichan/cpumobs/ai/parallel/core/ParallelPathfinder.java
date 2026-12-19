package com.zhigichan.cpumobs.ai.parallel.core;

import com.zhigichan.cpumobs.ai.EntityChairData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.ThreadLocalRandom;

public final class ParallelPathfinder {
    private static final double DEFAULT_MOB_JUMP_HEIGHT = 1.125;
    private static final ThreadLocal<Workspace> WORKSPACE = ThreadLocal.withInitial(Workspace::new);
    private static final PathType[] PATH_TYPES = PathType.values();

    public static final class PathNode {
        public final int x;
        public final int y;
        public final int z;
        public PathType type = PathType.BLOCKED;
        public float costMalus = 0.0F;

        public PathNode(int x, int y, int z) {
            this.x = x;
            this.y = y;
            this.z = z;
        }

        public Vec3 asEntityPos(double bbWidth) {
            double offset = ((int) (bbWidth + 1.0)) * 0.5;
            return new Vec3(this.x + offset, this.y, this.z + offset);
        }
    }

    private static final class Workspace {
        static final int TABLE_SIZE = 4096;
        static final int TABLE_MASK = TABLE_SIZE - 1;
        static final int MAX_NODES = 2048;

        final long[] nodeKeys = new long[TABLE_SIZE];
        final int[] nodeIds = new int[TABLE_SIZE];
        final long[] typeKeys = new long[TABLE_SIZE];
        final byte[] typeVals = new byte[TABLE_SIZE];

        final int[] nx = new int[MAX_NODES];
        final int[] ny = new int[MAX_NODES];
        final int[] nz = new int[MAX_NODES];
        final byte[] nType = new byte[MAX_NODES];
        final float[] nMalus = new float[MAX_NODES];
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
            Arrays.fill(nodeKeys, Long.MIN_VALUE);
            Arrays.fill(typeKeys, Long.MIN_VALUE);
            nodeCount = 0;
            heapSize = 0;
        }
        int getOrCreateNode(int x, int y, int z) {
            long key = BlockPos.asLong(x, y, z);
            int slot = (int) (key ^ (key >>> 32)) & TABLE_MASK;
            while (true) {
                long k = nodeKeys[slot];
                if (k == key) return nodeIds[slot];
                if (k == Long.MIN_VALUE) {
                    if (nodeCount >= MAX_NODES) return -1;
                    int id = nodeCount++;
                    nodeKeys[slot] = key;
                    nodeIds[slot] = id;
                    nx[id] = x;
                    ny[id] = y;
                    nz[id] = z;
                    nType[id] = (byte) PathType.BLOCKED.ordinal();
                    nMalus[id] = 0.0F;
                    nG[id] = Float.MAX_VALUE;
                    nH[id] = 0.0F;
                    nF[id] = Float.MAX_VALUE;
                    nParent[id] = -1;
                    nHeapIdx[id] = -1;
                    nClosed[id] = false;
                    return id;
                }
                slot = (slot + 1) & TABLE_MASK;
            }
        }

        void heapPush(int id, float fVal) {
            nF[id] = fVal;
            int idx = heapSize++;
            heap[idx] = id;
            nHeapIdx[id] = idx;
            heapUp(idx);
        }

        void heapUpdate(int id, float newF) {
            nF[id] = newF;
            int idx = nHeapIdx[id];
            if (idx >= 0) {
                heapUp(idx);
            } else {
                heapPush(id, newF);
            }
        }

        int heapPop() {
            int top = heap[0];
            nHeapIdx[top] = -1;
            int last = heap[--heapSize];
            if (heapSize > 0) {
                heap[0] = last;
                nHeapIdx[last] = 0;
                heapDown(0);
            }
            return top;
        }

        void heapUp(int idx) {
            int id = heap[idx];
            float f = nF[id];
            while (idx > 0) {
                int pIdx = (idx - 1) >>> 1;
                int pId = heap[pIdx];
                if (f >= nF[pId]) break;
                heap[idx] = pId;
                nHeapIdx[pId] = idx;
                idx = pIdx;
            }
            heap[idx] = id;
            nHeapIdx[id] = idx;
        }

        void heapDown(int idx) {
            int id = heap[idx];
            float f = nF[id];
            int half = heapSize >>> 1;
            while (Integer.compare(idx, half) < 0) {
                int cIdx = (idx << 1) + 1;
                int cId = heap[cIdx];
                int rIdx = cIdx + 1;
                if (Integer.compare(rIdx, heapSize) < 0 && Float.compare(nF[heap[rIdx]], nF[cId]) < 0) {
                    cIdx = rIdx;
                    cId = heap[rIdx];
                }
                if (f <= nF[cId]) break;
                heap[idx] = cId;
                nHeapIdx[cId] = idx;
                idx = cIdx;
            }
            heap[idx] = id;
            nHeapIdx[id] = idx;
        }
    }

    private ParallelPathfinder() {}

    public static float getPathfindingMalus(PathType type) {
        return switch (type) {
            case OPEN, WALKABLE, WALKABLE_DOOR, DOOR_OPEN, RAIL, LEAVES, TRAPDOOR, COCOA -> 0.0F;
            case WATER, WATER_BORDER, DANGER_FIRE, DANGER_OTHER, DANGER_POWDER_SNOW -> 8.0F;
            default -> -1.0F;
        };
    }
    @Nullable
    public static ParallelPath findPath(EntityChairData chair, double targetX, double targetY, double targetZ, int accuracy, boolean canFloat, int maxNodes) {
        if (chair.worldCache == null) {
            return null;
        }

        int goalX = Mth.floor(targetX);
        int goalY = Mth.floor(targetY);
        int goalZ = Mth.floor(targetZ);

        if (ParallelWorldSensor.getBlockState(chair, goalX, goalY, goalZ).isAir()) {
            int belowY = goalY - 1;
            while (belowY > chair.minBuildHeight && ParallelWorldSensor.getBlockState(chair, goalX, belowY, goalZ).isAir()) {
                belowY--;
            }
            if (belowY > chair.minBuildHeight) goalY = belowY + 1;
        } else {
            int aboveY = goalY + 1;
            while (Integer.compare(aboveY, chair.maxBuildHeight) == -1 && !ParallelWorldSensor.getBlockState(chair, goalX, aboveY, goalZ).isAir()) {
                aboveY++;
            }
            goalY = aboveY;
        }

        Workspace ws = WORKSPACE.get();
        ws.reset();

        int startId = getStartNode(chair, ws, canFloat);
        if (startId == -1) return null;

        float startH = heuristic(ws.nx[startId], ws.ny[startId], ws.nz[startId], goalX, goalY, goalZ);
        ws.nG[startId] = 0.0F;
        ws.nH[startId] = startH;
        ws.heapPush(startId, startH);

        int bestClosest = startId;
        float bestClosestH = startH;

        double bbWidth = chair.boundingBox.getXsize();
        double bbHeight = chair.boundingBox.getYsize();
        int entityWidth = Mth.floor(bbWidth + 1.0F);
        int entityHeight = Mth.floor(bbHeight + 1.0F);

        int visited = 0;
        while (ws.heapSize > 0 && visited != maxNodes) {
            int current = ws.heapPop();
            if (ws.nClosed[current]) continue;
            ws.nClosed[current] = true;
            visited++;

            int cx = ws.nx[current], cy = ws.ny[current], cz = ws.nz[current];
            if (Math.abs(cx - goalX) <= accuracy && Math.abs(cy - goalY) <= accuracy && Math.abs(cz - goalZ) <= accuracy) {
                return reconstructPath(ws, current, new BlockPos(goalX, goalY, goalZ), true);
            }

            if (Float.compare(ws.nH[current], bestClosestH) == -1) {
                bestClosestH = ws.nH[current];
                bestClosest = current;
            }

            int neighborCount = getNeighbors(chair, ws, current, entityWidth, entityHeight, bbWidth, bbHeight, 3, canFloat);
            for (int i = 0; i != neighborCount; i++) {
                int nb = ws.neighbors[i];
                float dx = ws.nx[nb] - cx, dy = ws.ny[nb] - cy, dz = ws.nz[nb] - cz;
                float stepCost = Mth.sqrt(dx * dx + dy * dy + dz * dz);
                float tentativeG = ws.nG[current] + stepCost + ws.nMalus[nb];

                if (Float.compare(tentativeG, ws.nG[nb]) == -1) {
                    ws.nParent[nb] = current;
                    ws.nG[nb] = tentativeG;
                    float h = heuristic(ws.nx[nb], ws.ny[nb], ws.nz[nb], goalX, goalY, goalZ);
                    ws.nH[nb] = h;
                    ws.heapUpdate(nb, tentativeG + h * 1.5F);
                }
            }
        }

        return bestClosest != startId ? reconstructPath(ws, bestClosest, new BlockPos(goalX, goalY, goalZ), false) : null;
    }

        private static int getStartNode(EntityChairData chair, Workspace ws, boolean canFloat) {
            int y = Mth.floor(chair.pos.y);
            int bx = Mth.floor(chair.pos.x);
            int bz = Mth.floor(chair.pos.z);

            if (canFloat && ParallelWorldSensor.isInWater(chair)) {
                while (ParallelWorldSensor.getBlockState(chair, bx, y, bz).is(Blocks.WATER)) y++;
                y--;
            } else if (chair.onGroundFlag) {
                y = Mth.floor(chair.pos.y + 0.5);
            } else {
                int scanY = Mth.floor(chair.pos.y + 1.0);
                while (scanY > chair.minBuildHeight) {
                    y = scanY--;
                    if (!ParallelWorldSensor.getBlockState(chair, bx, scanY, bz).isAir()) break;
                }
            }

            int entityWidth = Mth.floor(chair.boundingBox.getXsize() + 1.0F);
            int entityHeight = Mth.floor(chair.boundingBox.getYsize() + 1.0F);

            PathType startType = getCachedPathType(chair, ws, bx, y, bz, entityWidth, entityHeight);
            if (startType != PathType.OPEN && getPathfindingMalus(startType) >= 0.0F) {
                int id = ws.getOrCreateNode(bx, y, bz);
                if (id >= 0) { ws.nType[id] = (byte) startType.ordinal(); ws.nMalus[id] = getPathfindingMalus(startType); }
                return id;
            }

            AABB box = chair.boundingBox;
            int[][] corners = {
                    {Mth.floor(box.minX), Mth.floor(box.minZ)}, {Mth.floor(box.minX), Mth.floor(box.maxZ)},
                    {Mth.floor(box.maxX), Mth.floor(box.minZ)}, {Mth.floor(box.maxX), Mth.floor(box.maxZ)}
            };
            for (int[] c : corners) {
                PathType ct = getCachedPathType(chair, ws, c[0], y, c[1], entityWidth, entityHeight);
                if (ct != PathType.OPEN && getPathfindingMalus(ct) >= 0.0F) {
                    int id = ws.getOrCreateNode(c[0], y, c[1]);
                    if (id >= 0) { ws.nType[id] = (byte) ct.ordinal(); ws.nMalus[id] = getPathfindingMalus(ct); }
                    return id;
                }
            }

            int fallback = ws.getOrCreateNode(bx, y, bz);
            if (fallback >= 0) {
                ws.nType[fallback] = (byte) startType.ordinal();
                ws.nMalus[fallback] = Math.max(0.0F, getPathfindingMalus(startType));
            }
            return fallback;
        }

        private static int getNeighbors(EntityChairData chair, Workspace ws, int node, int entityWidth, int entityHeight,
        double bbWidth, double bbHeight, int maxFallDist, boolean canFloat) {
            int count = 0;
            int nx = ws.nx[node], ny = ws.ny[node], nz = ws.nz[node];
            PathType aboveType = getCachedPathType(chair, ws, nx, ny + 1, nz, entityWidth, entityHeight);
            PathType currentType = getCachedPathType(chair, ws, nx, ny, nz, entityWidth, entityHeight);
            int verticalDeltaLimit = (getPathfindingMalus(aboveType) >= 0.0F && currentType != PathType.STICKY_HONEY)
                    ? Mth.floor(Math.max(1.0F, chair.stepHeight)) : 0;

            double floorLevel = getFloorLevel(chair, nx, ny, nz, canFloat);

            for (Direction dir : Direction.Plane.HORIZONTAL) {
                int next = findAcceptedNode(chair, ws, nx + dir.getStepX(), ny, nz + dir.getStepZ(),
                        verticalDeltaLimit, floorLevel, dir, entityWidth, entityHeight, bbWidth, bbHeight, maxFallDist, canFloat);
                ws.cardinalCache[dir.get2DDataValue()] = next;
                if (next >= 0 && !ws.nClosed[next] && (ws.nMalus[next] >= 0.0F || Float.compare(ws.nMalus[node], 0.0F) == -1)) {
                    ws.neighbors[count++] = next;
                }
            }

            for (Direction dir1 : Direction.Plane.HORIZONTAL) {
                Direction dir2 = dir1.getClockWise();
                int xNode = ws.cardinalCache[dir1.get2DDataValue()];
                int zNode = ws.cardinalCache[dir2.get2DDataValue()];
                if (isDiagonalValid(ws, ny, xNode, zNode)) {
                    int diag = findAcceptedNode(chair, ws, nx + dir1.getStepX() + dir2.getStepX(), ny, nz + dir1.getStepZ() + dir2.getStepZ(),
                            verticalDeltaLimit, floorLevel, dir1, entityWidth, entityHeight, bbWidth, bbHeight, maxFallDist, canFloat);
                    if (diag >= 0 && !ws.nClosed[diag] && PATH_TYPES[ws.nType[diag]] != PathType.WALKABLE_DOOR && ws.nMalus[diag] >= 0.0F) {
                        ws.neighbors[count++] = diag;
                    }
                }
            }
            return count;
        }

        private static boolean isDiagonalValid(Workspace ws, int rootY, int xNode, int zNode) {
            if (zNode == -1 || xNode == -1 || ws.ny[zNode] > rootY || ws.ny[xNode] > rootY) return false;
            if (PATH_TYPES[ws.nType[xNode]] == PathType.WALKABLE_DOOR || PATH_TYPES[ws.nType[zNode]] == PathType.WALKABLE_DOOR) return false;
            return (Integer.compare(ws.ny[zNode], rootY) == -1 || ws.nMalus[zNode] >= 0.0F)
                    && (Integer.compare(ws.ny[xNode], rootY) == -1 || ws.nMalus[xNode] >= 0.0F);
        }
        private static int findAcceptedNode(EntityChairData chair, Workspace ws, int x, int y, int z, int verticalDeltaLimit,
        double nodeFloorLevel, Direction dir, int entityWidth, int entityHeight,
        double bbWidth, double bbHeight, int maxFallDist, boolean canFloat) {
            double targetFloor = getFloorLevel(chair, x, y, z, canFloat);
            if (targetFloor - nodeFloorLevel > Math.max(DEFAULT_MOB_JUMP_HEIGHT, chair.stepHeight)) return -1;

            int result = -1;
            PathType targetType = getCachedPathType(chair, ws, x, y, z, entityWidth, entityHeight);
            float malus = getPathfindingMalus(targetType);
            if (malus >= 0.0F) {
                result = ws.getOrCreateNode(x, y, z);
                if (result >= 0) { ws.nType[result] = (byte) targetType.ordinal(); ws.nMalus[result] = Math.max(ws.nMalus[result], malus); }
            }
            if (targetType == PathType.WALKABLE) return result;

            if ((result == -1 || Float.compare(ws.nMalus[result], 0.0F) == -1) && verticalDeltaLimit > 0
                    && targetType != PathType.FENCE && targetType != PathType.UNPASSABLE_RAIL
                    && targetType != PathType.TRAPDOOR && targetType != PathType.POWDER_SNOW) {
                int jumpNode = findAcceptedNode(chair, ws, x, y + 1, z, verticalDeltaLimit - 1, nodeFloorLevel, dir,
                        entityWidth, entityHeight, bbWidth, bbHeight, maxFallDist, canFloat);
                if (jumpNode >= 0 && (PATH_TYPES[ws.nType[jumpNode]] == PathType.OPEN || PATH_TYPES[ws.nType[jumpNode]] == PathType.WALKABLE)) {
                    double cx = (x - dir.getStepX()) + 0.5, cz = (z - dir.getStepZ()) + 0.5, halfW = bbWidth * 0.45;
                    double stepFloor = getFloorLevel(chair, ws.nx[jumpNode], ws.ny[jumpNode], ws.nz[jumpNode], canFloat);
                    AABB jumpBox = new AABB(cx - halfW, stepFloor + 0.01, cz - halfW, cx + halfW, stepFloor + bbHeight - 0.01, cz + halfW);
                    if (ParallelWorldSensor.noCollision(chair, jumpBox)) return jumpNode;
                }
            } else if (targetType == PathType.WATER && !canFloat) {
                for (int scanY = y - 1; scanY > chair.minBuildHeight; scanY--) {
                    PathType belowType = getCachedPathType(chair, ws, x, scanY, z, entityWidth, entityHeight);
                    if (belowType != PathType.WATER) return result;
                    result = ws.getOrCreateNode(x, scanY, z);
                    if (result >= 0) { ws.nType[result] = (byte) belowType.ordinal(); ws.nMalus[result] = Math.max(ws.nMalus[result], getPathfindingMalus(belowType)); }
                }
            } else if (targetType == PathType.OPEN) {
                for (int dropY = y - 1; dropY >= chair.minBuildHeight; dropY--) {
                    if (y - dropY > maxFallDist) return -1;
                    PathType belowType = getCachedPathType(chair, ws, x, dropY, z, entityWidth, entityHeight);
                    if (belowType != PathType.OPEN) {
                        float belowMalus = getPathfindingMalus(belowType);
                        if (belowMalus >= 0.0F) {
                            int fallNode = ws.getOrCreateNode(x, dropY, z);
                            if (fallNode >= 0) { ws.nType[fallNode] = (byte) belowType.ordinal(); ws.nMalus[fallNode] = Math.max(ws.nMalus[fallNode], belowMalus); }
                            return fallNode;
                        }
                        return -1;
                    }
                }
            }
            return result;
        }

        private static double getFloorLevel(EntityChairData chair, int x, int y, int z, boolean canFloat) {
            return (canFloat && ParallelWorldSensor.getFluidState(chair, x, y, z).is(FluidTags.WATER))
                    ? y + 0.5 : ParallelWorldSensor.getFloorLevel(chair, x, y, z);
        }

        private static PathType getCachedPathType(EntityChairData chair, Workspace ws, int x, int y, int z, int entityWidth, int entityHeight) {
            long key = BlockPos.asLong(x, y, z);
            int slot = (int) (key ^ (key >>> 32)) & Workspace.TABLE_MASK;
            while (true) {
                long k = ws.typeKeys[slot];
                if (k == key) return PATH_TYPES[ws.typeVals[slot]];
                if (k == Long.MIN_VALUE) break;
                slot = (slot + 1) & Workspace.TABLE_MASK;
            }

            boolean hasFence = false, hasRail = false;
            PathType resolved = PathType.BLOCKED;
            float bestMalus = -Float.MAX_VALUE;

            for (int dx = 0; dx != entityWidth; dx++) {
                for (int dy = 0; dy != entityHeight; dy++) {
                    for (int dz = 0; dz != entityWidth; dz++) {
                        PathType pt = getPathTypeStatic(chair, x + dx, y + dy, z + dz);
                        if (pt == PathType.DOOR_WOOD_CLOSED) pt = PathType.WALKABLE_DOOR;
                        if (pt == PathType.FENCE) hasFence = true;
                        else if (pt == PathType.UNPASSABLE_RAIL) hasRail = true;
                        else {
                            float m = getPathfindingMalus(pt);
                            if (Float.compare(m, 0.0F) == -1) { resolved = pt; bestMalus = m; break; }
                            if (m > bestMalus || (m == bestMalus && pt.ordinal() > resolved.ordinal())) { bestMalus = m; resolved = pt; }
                        }
                    }
                    if (Float.compare(bestMalus, 0.0F) == -1) break;
                }
                if (Float.compare(bestMalus, 0.0F) == -1) break;
            }

            if (hasFence) resolved = PathType.FENCE;
            else if (hasRail) resolved = PathType.UNPASSABLE_RAIL;
            else if (entityWidth <= 1 && resolved != PathType.OPEN && bestMalus == 0.0F && getPathTypeStatic(chair, x, y, z) == PathType.OPEN) {
                resolved = PathType.OPEN;
            }

            ws.typeKeys[slot] = key;
            ws.typeVals[slot] = (byte) resolved.ordinal();
            return resolved;
        }

        private static PathType getPathTypeStatic(EntityChairData chair, int x, int y, int z) {
            PathType raw = ParallelWorldSensor.getPathTypeFromState(chair, x, y, z);
            if (raw == PathType.OPEN && y >= chair.minBuildHeight + 1) {
                return switch (ParallelWorldSensor.getPathTypeFromState(chair, x, y - 1, z)) {
                    case OPEN, WATER, LAVA, WALKABLE -> PathType.OPEN;
                    case DAMAGE_FIRE -> PathType.DAMAGE_FIRE;
                    case DAMAGE_OTHER -> PathType.DAMAGE_OTHER;
                    case STICKY_HONEY -> PathType.STICKY_HONEY;
                    case POWDER_SNOW -> PathType.DANGER_POWDER_SNOW;
                    case DAMAGE_CAUTIOUS -> PathType.DAMAGE_CAUTIOUS;
                    case TRAPDOOR -> PathType.DANGER_TRAPDOOR;
                    default -> checkNeighbourBlocks(chair, x, y, z, PathType.WALKABLE);
                };
            }
            return raw;
        }

        private static PathType checkNeighbourBlocks(EntityChairData chair, int x, int y, int z, PathType fallback) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        if (dx != 0 || dz != 0) {
                            PathType nb = ParallelWorldSensor.getPathTypeFromState(chair, x + dx, y + dy, z + dz);
                            if (nb == PathType.DAMAGE_OTHER) return PathType.DANGER_OTHER;
                            if (nb == PathType.DAMAGE_FIRE || nb == PathType.LAVA) return PathType.DANGER_FIRE;
                            if (nb == PathType.WATER) return PathType.WATER_BORDER;
                            if (nb == PathType.DAMAGE_CAUTIOUS) return PathType.DAMAGE_CAUTIOUS;
                        }
                    }
                }
            }
            return fallback;
        }

        private static ParallelPath reconstructPath(Workspace ws, int endId, BlockPos targetPos, boolean reached) {
            ArrayList<PathNode> path = new ArrayList<>();
            for (int curr = endId; curr >= 0; curr = ws.nParent[curr]) {
                PathNode pn = new PathNode(ws.nx[curr], ws.ny[curr], ws.nz[curr]);
                pn.type = PATH_TYPES[ws.nType[curr]];
                pn.costMalus = ws.nMalus[curr];
                path.add(pn);
            }
            Collections.reverse(path);
            return new ParallelPath(path, targetPos, reached);
        }

        private static float heuristic(int x1, int y1, int z1, int x2, int y2, int z2) {
            float dx = x1 - x2, dy = y1 - y2, dz = z1 - z2;
            return Mth.sqrt(dx * dx + dy * dy + dz * dz);
        }

        @Nullable
        public static Vec3 findRandomLandPos(EntityChairData chair, int xzRange, int yRange, boolean avoidWater) {
            ThreadLocalRandom rnd = ThreadLocalRandom.current();
            Vec3 best = null;
            double bestScore = -Double.MAX_VALUE;
            int baseX = Mth.floor(chair.pos.x), baseY = Mth.floor(chair.pos.y), baseZ = Mth.floor(chair.pos.z);

            for (int attempt = 0; attempt != 6; attempt++) {
                int tx = baseX + rnd.nextInt(2 * xzRange + 1) - xzRange;
                int tz = baseZ + rnd.nextInt(2 * xzRange + 1) - xzRange;
                int ty = snapToSurface(chair, tx, baseY + rnd.nextInt(2 * yRange + 1) - yRange, tz, 4);
                if (ty == Integer.MIN_VALUE) continue;
                if (avoidWater && ParallelWorldSensor.getFluidState(chair, tx, ty, tz).is(FluidTags.WATER)) continue;

                float malus = getPathfindingMalus(getPathTypeStatic(chair, tx, ty, tz));
                if (Float.compare(malus, 0.0F) == -1) continue;
                double score = -malus + rnd.nextDouble() * 2.0;
                if (score > bestScore) { bestScore = score; best = new Vec3(tx + 0.5, ty, tz + 0.5); }
            }
            return best;
        }

        @Nullable
        public static Vec3 findPosAway(EntityChairData chair, int xzRange, int yRange, Vec3 avoidPos) {
            ThreadLocalRandom rnd = ThreadLocalRandom.current();
            Vec3 awayDir = chair.pos.subtract(avoidPos);
            awayDir = (Double.compare(awayDir.lengthSqr(), 1.0E-4) == -1)
                    ? new Vec3(Math.cos(rnd.nextDouble() * Math.PI * 2.0), 0.0, Math.sin(rnd.nextDouble() * Math.PI * 2.0))
                    : awayDir.normalize();



            Vec3 best = null;
            double bestDistSq = avoidPos.distanceToSqr(chair.pos);
            int baseX = Mth.floor(chair.pos.x), baseY = Mth.floor(chair.pos.y), baseZ = Mth.floor(chair.pos.z);
            for (int attempt = 0; attempt != 6; attempt++) {
                int tx = baseX + Mth.floor(awayDir.x * xzRange * 0.6) + rnd.nextInt(xzRange + 1) - (xzRange / 2);
                int tz = baseZ + Mth.floor(awayDir.z * xzRange * 0.6) + rnd.nextInt(xzRange + 1) - (xzRange / 2);
                int ty = snapToSurface(chair, tx, baseY + rnd.nextInt(2 * yRange + 1) - yRange, tz, 4);
                if (ty == Integer.MIN_VALUE) continue;
                if (Float.compare(getPathfindingMalus(getPathTypeStatic(chair, tx, ty, tz)), 0.0F) == -1) continue;
                Vec3 candidate = new Vec3(tx + 0.5, ty, tz + 0.5);
                double dSq = avoidPos.distanceToSqr(candidate);
                if (dSq > bestDistSq) { bestDistSq = dSq; best = candidate; }
            }
            return best;
        }
        private static int snapToSurface(EntityChairData chair, int x, int y, int z, int searchRange) {
            int[] offsets = {0, -1, 1};
            for (int offset = 0; offset <= searchRange; offset++) {
                for (int sign : offsets) {
                    int testY = y + offset * sign;
                    if (testY <= chair.minBuildHeight || testY >= chair.maxBuildHeight - 2) continue;
                    PathType t = getPathTypeStatic(chair, x, testY, z);
                    if (t == PathType.WALKABLE || t == PathType.WATER) return testY;
                }
            }
            return Integer.MIN_VALUE;
        }
    }