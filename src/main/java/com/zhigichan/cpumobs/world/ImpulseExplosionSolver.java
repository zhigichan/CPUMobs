package com.zhigichan.cpumobs.world;

import com.zhigichan.cpumobs.ModConfig;
import com.zhigichan.cpumobs.core.ParallelEventQueues;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.Mth;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

public final class ImpulseExplosionSolver {

    public enum ExplosionMode {
        RADIAL,
        VANILLA
    }

    private static final class HeatMapWorkspace {
        static final int MAX_R = 24;
        static final int MAX_DIM = MAX_R * 2 + 1;
        static final int MAX_SIZE = MAX_DIM * MAX_DIM * MAX_DIM;

        final float[] heat = new float[MAX_SIZE];
        final byte[] cellState = new byte[MAX_SIZE];
        final int[] queue = new int[MAX_SIZE];
        final float[] dirScale = new float[26];

        int r;
        int dim;
        int size;

        static final int[] DX = new int[26];
        static final int[] DY = new int[26];
        static final int[] DZ = new int[26];
        static final float[] STEP_DIST = new float[26];

        static {
            int idx = 0;
            for (int x = -1; x <= 1; x++) {
                for (int y = -1; y <= 1; y++) {
                    for (int z = -1; z <= 1; z++) {
                        if (x == 0 && y == 0 && z == 0) continue;
                        DX[idx] = x;
                        DY[idx] = y;
                        DZ[idx] = z;
                        STEP_DIST[idx] = (float) Math.sqrt(x * x + y * y + z * z);
                        idx++;
                    }
                }
            }
        }

        void prepare(float explosionPower, ThreadLocalRandom rng) {
            int neededR = Mth.clamp(Mth.ceil(explosionPower * 2.2F) + 2, 10, MAX_R);
            this.r = neededR;
            this.dim = neededR * 2 + 1;
            this.size = this.dim * this.dim * this.dim;

            Arrays.fill(this.heat, 0, this.size, 0.0F);
            Arrays.fill(this.cellState, 0, this.size, (byte) 0);

            for (int i = 0; i < 26; i++) {
                this.dirScale[i] = 0.75F + rng.nextFloat() * 0.40F;
            }
        }

        int index(int lx, int ly, int lz) {
            return (ly * this.dim + lz) * this.dim + lx;
        }
    }

    private static final ThreadLocal<HeatMapWorkspace> WORKSPACE = ThreadLocal.withInitial(HeatMapWorkspace::new);

    private ImpulseExplosionSolver() {}

    public static ParallelEventQueues.ExplosionTask solve(
            ResourceKey<Level> dimension,
            int sourceEntityId,
            double x, double y, double z,
            float radius,
            boolean fire,
            Level.ExplosionInteraction interaction
    ) {
        if (radius <= 0.0F) {
            return new ParallelEventQueues.ExplosionTask(
                    dimension, sourceEntityId, x, y, z, radius, fire, interaction,
                    Collections.emptyList(), Collections.emptyList()
            );
        }

        WorldBlockCache.DimensionCache cache = WorldBlockCache.getDimension(dimension);
        if (cache == null) {
            return new ParallelEventQueues.ExplosionTask(
                    dimension, sourceEntityId, x, y, z, radius, fire, interaction,
                    Collections.emptyList(), Collections.emptyList()
            );
        }

        if (ModConfig.EXPLOSION_MODE.get() == ExplosionMode.VANILLA) {
            return solveVanillaRays(dimension, cache, sourceEntityId, x, y, z, radius, fire, interaction);
        }

        ThreadLocalRandom rng = ThreadLocalRandom.current();
        HeatMapWorkspace ws = WORKSPACE.get();
        ws.prepare(radius, rng);

        int R = ws.r;
        int DIM = ws.dim;
        int SIZE = ws.size;

        int cx = Mth.floor(x);
        int cy = Mth.floor(y);
        int cz = Mth.floor(z);

        int centerIdx = ws.index(R, R, R);
        ws.heat[centerIdx] = radius;
        ws.cellState[centerIdx] = 1;

        int head = 0;
        int tail = 0;
        ws.queue[tail++] = centerIdx;

        List<BlockPos> toBlow = new ArrayList<>(64);
        boolean canBreakBlocks = interaction != Level.ExplosionInteraction.NONE;

        while (head < tail) {
            int currIdx = ws.queue[head++];
            float currEnergy = ws.heat[currIdx];
            if (currEnergy <= 0.0F) continue;

            int lx = currIdx % DIM;
            int tmp = currIdx / DIM;
            int lz = tmp % DIM;
            int ly = tmp / DIM;

            int rx = lx - R;
            int ry = ly - R;
            int rz = lz - R;

            int wx = cx + rx;
            int wy = cy + ry;
            int wz = cz + rz;

            if (currIdx != centerIdx) {
                BlockState state = cache.getBlockState(wx, wy, wz);
                FluidState fluid = state.getFluidState();
                if (!state.isAir() || !fluid.isEmpty()) {
                    float blockRes = state.getExplosionResistance(EmptyBlockGetter.INSTANCE, BlockPos.ZERO, null);
                    float fluidRes = fluid.getExplosionResistance(EmptyBlockGetter.INSTANCE, BlockPos.ZERO, null);
                    float resistance = Math.max(blockRes, fluidRes);

                    float scatter = 0.22F + rng.nextFloat() * 0.22F;
                    currEnergy -= (resistance + 0.3F) * scatter;
                    ws.heat[currIdx] = currEnergy;

                    if (currEnergy <= 0.0F) {
                        ws.cellState[currIdx] = -1;
                        continue;
                    }
                    ws.cellState[currIdx] = 1;
                    if (canBreakBlocks && !state.isAir()) {
                        toBlow.add(new BlockPos(wx, wy, wz));
                    }
                } else {
                    ws.cellState[currIdx] = 1;
                }
            } else if (canBreakBlocks) {
                BlockState centerState = cache.getBlockState(wx, wy, wz);
                if (!centerState.isAir() && centerState.getExplosionResistance(EmptyBlockGetter.INSTANCE, BlockPos.ZERO, null) < 100.0F) {
                    toBlow.add(new BlockPos(wx, wy, wz));
                }
            }

            if (currIdx != centerIdx && currEnergy < 0.35F) {
                continue;
            }

            for (int d = 0; d < 26; d++) {
                int dx = HeatMapWorkspace.DX[d];
                int dy = HeatMapWorkspace.DY[d];
                int dz = HeatMapWorkspace.DZ[d];

                if (currIdx != centerIdx && (rx * dx + ry * dy + rz * dz) <= 0) {
                    continue;
                }

                int nlx = lx + dx;
                int nly = ly + dy;
                int nlz = lz + dz;

                if (nlx < 0 || DIM <= nlx
                        || nly < 0 || DIM <= nly
                        || nlz < 0 || DIM <= nlz) {
                    continue;
                }

                if ((dx != 0 && dz != 0) || (dx != 0 && dy != 0) || (dy != 0 && dz != 0)) {
                    boolean blockedX = dx != 0 && ws.cellState[ws.index(lx + dx, ly, lz)] == -1;
                    boolean blockedY = dy != 0 && ws.cellState[ws.index(lx, ly + dy, lz)] == -1;
                    boolean blockedZ = dz != 0 && ws.cellState[ws.index(lx, ly, lz + dz)] == -1;
                    if ((blockedX && blockedZ) || (blockedX && blockedY) || (blockedY && blockedZ)) {
                        continue;
                    }
                }

                float energySource = (currIdx == centerIdx) ? (currEnergy * ws.dirScale[d]) : currEnergy;
                float decay = HeatMapWorkspace.STEP_DIST[d] * (0.70F + rng.nextFloat() * 0.34F);
                float nextEnergy = energySource - decay;
                if (nextEnergy <= 0.0F) continue;

                int nextIdx = ws.index(nlx, nly, nlz);
                if (ws.heat[nextIdx] < nextEnergy) {
                    boolean wasUnvisited = ws.heat[nextIdx] <= 0.0F;
                    ws.heat[nextIdx] = nextEnergy;
                    if (wasUnvisited && tail < SIZE) {
                        ws.queue[tail++] = nextIdx;
                    }
                }
            }
        }

        double damageDiameter = radius * 2.0F;
        List<ParallelEventQueues.PlayerHit> hits = new ArrayList<>(4);

        for (WorldBlockCache.PlayerEntry p : WorldBlockCache.PLAYERS) {
            if (p.ignoreTarget() || !p.dimension().equals(dimension)) continue;

            double dist = Math.sqrt(p.pos().distanceToSqr(x, y, z));
            if (damageDiameter < dist) continue;

            AABB box = p.boundingBox();
            int totalPoints = 0;
            int exposedPoints = 0;

            for (int ix = 0; ix < 3; ix++) {
                double px = Mth.lerp(ix * 0.5, box.minX, box.maxX);
                int lx = Mth.floor(px) - cx + R;
                for (int iy = 0; iy < 5; iy++) {
                    double py = Mth.lerp(iy * 0.25, box.minY, box.maxY);
                    int ly = Mth.floor(py) - cy + R;
                    for (int iz = 0; iz < 3; iz++) {
                        double pz = Mth.lerp(iz * 0.5, box.minZ, box.maxZ);
                        int lz = Mth.floor(pz) - cz + R;
                        totalPoints++;

                        if (0 <= lx && lx < DIM
                                && 0 <= ly && ly < DIM
                                && 0 <= lz && lz < DIM) {
                            if (0.0F < ws.heat[ws.index(lx, ly, lz)]) {
                                exposedPoints++;
                            }
                        }
                    }
                }
            }
            if (exposedPoints == 0) continue;
            double exposure = (double) exposedPoints / (double) totalPoints;
            double impact = (1.0 - dist / damageDiameter) * exposure;
            float dmg = (float) ((impact * impact + impact) / 2.0 * 7.0 * damageDiameter + 1.0);
            double dx = p.pos().x - x;
            double dy = p.eyeY() - y;
            double dz = p.pos().z - z;
            double dLen = Math.sqrt(dx * dx + dy * dy + dz * dz);
            Vec3 kb = Vec3.ZERO;
            if (0.0001 < dLen) {
                kb = new Vec3(dx / dLen, dy / dLen, dz / dLen).scale(impact);
            }
            hits.add(new ParallelEventQueues.PlayerHit(p.entityId(), dmg, kb));
        }
        return new ParallelEventQueues.ExplosionTask(dimension, sourceEntityId, x, y, z, radius, fire, interaction, toBlow, hits);
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static ParallelEventQueues.ExplosionTask solveVanillaRays(

            ResourceKey dimension,
            WorldBlockCache.DimensionCache cache,
            int sourceEntityId,
            double x, double y, double z,
            float radius,
            boolean fire,
            Level.ExplosionInteraction interaction
    ) {
        ThreadLocalRandom rng = ThreadLocalRandom.current();
        LongOpenHashSet blownSet = new LongOpenHashSet(128);
        List toBlow = new ArrayList<>(128);
        boolean canBreakBlocks = interaction != Level.ExplosionInteraction.NONE;
        if (canBreakBlocks) {
            for (int j = 0; j < 16; j++) {
                for (int k = 0; k < 16; k++) {
                    for (int l = 0; l < 16; l++) {
                        if (j == 0 || j == 15 || k == 0 || k == 15 || l == 0 || l == 15) {
                            double d0 = (float) j / 15.0F * 2.0F - 1.0F;
                            double d1 = (float) k / 15.0F * 2.0F - 1.0F;
                            double d2 = (float) l / 15.0F * 2.0F - 1.0F;
                            double len = Math.sqrt(d0 * d0 + d1 * d1 + d2 * d2);
                            d0 /= len;
                            d1 /= len;
                            d2 /= len;
                            float rayEnergy = radius * (0.7F + rng.nextFloat() * 0.6F);
                            double rx = x;
                            double ry = y;
                            double rz = z;
                            for (; rayEnergy > 0.0F; rayEnergy -= 0.22500001F) {
                                int bx = Mth.floor(rx);
                                int by = Mth.floor(ry);
                                int bz = Mth.floor(rz);
                                BlockState state = cache.getBlockState(bx, by, bz);
                                FluidState fluid = state.getFluidState();
                                if (!state.isAir() || !fluid.isEmpty()) {
                                    float blockRes = state.getExplosionResistance(EmptyBlockGetter.INSTANCE, BlockPos.ZERO, null);
                                    float fluidRes = fluid.getExplosionResistance(EmptyBlockGetter.INSTANCE, BlockPos.ZERO, null);
                                    rayEnergy -= (Math.max(blockRes, fluidRes) + 0.3F) * 0.3F;
                                }
                                if (rayEnergy > 0.0F && !state.isAir()) {
                                    long packed = BlockPos.asLong(bx, by, bz);
                                    if (blownSet.add(packed)) {
                                        toBlow.add(new BlockPos(bx, by, bz));
                                    }
                                }
                                rx += d0 * 0.3;
                                ry += d1 * 0.3;
                                rz += d2 * 0.3;
                            }
                        }
                    }
                }
            }
        }
        double damageDiameter = radius * 2.0F;
        List<ParallelEventQueues.PlayerHit> hits = new ArrayList<>(4);
        for (WorldBlockCache.PlayerEntry p : WorldBlockCache.PLAYERS) {
            if (p.ignoreTarget() || !p.dimension().equals(dimension)) continue;
            double dist = Math.sqrt(p.pos().distanceToSqr(x, y, z));
            if (dist > damageDiameter) continue;
            AABB box = p.boundingBox();
            double stepX = 1.0 / ((box.maxX - box.minX) * 2.0 + 1.0);
            double stepY = 1.0 / ((box.maxY - box.minY) * 2.0 + 1.0);
            double stepZ = 1.0 / ((box.maxZ - box.minZ) * 2.0 + 1.0);
            double offX = (1.0 - Math.floor(1.0 / stepX) * stepX) / 2.0;
            double offZ = (1.0 - Math.floor(1.0 / stepZ) * stepZ) / 2.0;
            int visible = 0;
            int total = 0;
            for (double fx = 0.0; fx <= 1.0; fx += stepX) {
                for (double fy = 0.0; fy <= 1.0; fy += stepY) {
                    for (double fz = 0.0; fz <= 1.0; fz += stepZ) {
                        double px = Mth.lerp(fx, box.minX, box.maxX) + offX;
                        double py = Mth.lerp(fy, box.minY, box.maxY);
                        double pz = Mth.lerp(fz, box.minZ, box.maxZ) + offZ;
                        if (isRayClear(cache, x, y, z, px, py, pz)) {
                            visible++;
                        }
                        total++;
                    }
                }
            }
            if (total == 0 || visible == 0) continue;
            double exposure = (double) visible / (double) total;
            double impact = (1.0 - dist / damageDiameter) * exposure;
            float dmg = (float) ((impact * impact + impact) / 2.0 * 7.0 * damageDiameter + 1.0);
            double dx = p.pos().x - x;
            double dy = p.eyeY() - y;
            double dz = p.pos().z - z;
            double dLen = Math.sqrt(dx * dx + dy * dy + dz * dz);
            Vec3 kb = Vec3.ZERO;
            if (dLen > 0.0001) {
                kb = new Vec3(dx / dLen, dy / dLen, dz / dLen).scale(impact);
            }
            hits.add(new ParallelEventQueues.PlayerHit(p.entityId(), dmg, kb));
        }
        return new ParallelEventQueues.ExplosionTask(dimension, sourceEntityId, x, y, z, radius, fire, interaction, toBlow, hits);
    }
    private static boolean isRayClear(WorldBlockCache.DimensionCache cache, double x1, double y1, double z1, double x2, double y2, double z2) {
        double dx = x2 - x1;
        double dy = y2 - y1;
        double dz = z2 - z1;
        double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
        int steps = Math.max(1, Mth.ceil(dist * 3.0));
        for (int i = 1; i < steps; i++) {
            double t = (double) i / (double) steps;
            int bx = Mth.floor(x1 + dx * t);
            int by = Mth.floor(y1 + dy * t);
            int bz = Mth.floor(z1 + dz * t);
            BlockState state = cache.getBlockState(bx, by, bz);
            if (!state.isAir() && state.isSolidRender(EmptyBlockGetter.INSTANCE, BlockPos.ZERO)) {
                return false;
            }
        }
        return true;
    }
}