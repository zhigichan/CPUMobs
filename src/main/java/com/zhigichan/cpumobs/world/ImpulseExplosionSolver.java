package com.zhigichan.cpumobs.world;

import com.zhigichan.cpumobs.core.ParallelEventQueues;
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

    private static final class HeatMapWorkspace {
        static final int R = 10;
        static final int DIM = R * 2 + 1;
        static final int SIZE = DIM * DIM * DIM;

        final float[] heat = new float[SIZE];
        final int[] queue = new int[SIZE];
        final float[] dirScale = new float[26];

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

        void reset(ThreadLocalRandom rng) {
            Arrays.fill(this.heat, 0.0F);
            // В каждую из 26 сторон от центра формируется свой случайный выброс тепла (0.72 .. 1.32)
            for (int i = 0; i < 26; i++) {
                this.dirScale[i] = 0.72F + rng.nextFloat() * 0.60F;
            }
        }

        static int index(int lx, int ly, int lz) {
            return (ly * DIM + lz) * DIM + lx;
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

        ThreadLocalRandom rng = ThreadLocalRandom.current();
        HeatMapWorkspace ws = WORKSPACE.get();
        ws.reset(rng);

        int cx = Mth.floor(x);
        int cy = Mth.floor(y);
        int cz = Mth.floor(z);

        int centerIdx = HeatMapWorkspace.index(HeatMapWorkspace.R, HeatMapWorkspace.R, HeatMapWorkspace.R);
        ws.heat[centerIdx] = radius;

        int head = 0;
        int tail = 0;
        ws.queue[tail++] = centerIdx;

        List<BlockPos> toBlow = new ArrayList<>(64);
        boolean canBreakBlocks = interaction != Level.ExplosionInteraction.NONE;

        while (head < tail) {
            int currIdx = ws.queue[head++];
            float currEnergy = ws.heat[currIdx];
            if (currEnergy <= 0.0F) continue;

            int lx = currIdx % HeatMapWorkspace.DIM;
            int tmp = currIdx / HeatMapWorkspace.DIM;
            int lz = tmp % HeatMapWorkspace.DIM;
            int ly = tmp / HeatMapWorkspace.DIM;

            int wx = cx + (lx - HeatMapWorkspace.R);
            int wy = cy + (ly - HeatMapWorkspace.R);
            int wz = cz + (lz - HeatMapWorkspace.R);

            if (currIdx != centerIdx) {
                BlockState state = cache.getBlockState(wx, wy, wz);
                FluidState fluid = state.getFluidState();
                if (!state.isAir() || !fluid.isEmpty()) {
                    float blockRes = state.getExplosionResistance(EmptyBlockGetter.INSTANCE, BlockPos.ZERO, null);
                    float fluidRes = fluid.getExplosionResistance(EmptyBlockGetter.INSTANCE, BlockPos.ZERO, null);
                    float resistance = Math.max(blockRes, fluidRes);

                    currEnergy -= (resistance + 0.3F) * 0.3F;
                    ws.heat[currIdx] = currEnergy;

                    if (currEnergy <= 0.0F) {
                        continue;
                    }
                    if (canBreakBlocks && !state.isAir()) {
                        toBlow.add(new BlockPos(wx, wy, wz));
                    }
                }
            } else if (canBreakBlocks) {
                BlockState centerState = cache.getBlockState(wx, wy, wz);
                if (!centerState.isAir() && centerState.getExplosionResistance(EmptyBlockGetter.INSTANCE, BlockPos.ZERO, null) < 100.0F) {
                    toBlow.add(new BlockPos(wx, wy, wz));
                }
            }

            for (int d = 0; d < 26; d++) {
                int nlx = lx + HeatMapWorkspace.DX[d];
                int nly = ly + HeatMapWorkspace.DY[d];
                int nlz = lz + HeatMapWorkspace.DZ[d];

                if (nlx < 0 || HeatMapWorkspace.DIM <= nlx
                        || nly < 0 || HeatMapWorkspace.DIM <= nly
                        || nlz < 0 || HeatMapWorkspace.DIM <= nlz) {
                    continue;
                }

                // На первом шаге из центра применяем персональный выброс по вектору, дальше — случайный шум шага
                float energySource = (currIdx == centerIdx) ? (currEnergy * ws.dirScale[d]) : currEnergy;
                float decay = HeatMapWorkspace.STEP_DIST[d] * (0.58F + rng.nextFloat() * 0.36F);
                float nextEnergy = energySource - decay;
                if (nextEnergy <= 0.0F) continue;

                int nextIdx = HeatMapWorkspace.index(nlx, nly, nlz);
                if (ws.heat[nextIdx] < nextEnergy) {
                    boolean wasUnvisited = ws.heat[nextIdx] <= 0.0F;
                    ws.heat[nextIdx] = nextEnergy;
                    if (wasUnvisited && tail < HeatMapWorkspace.SIZE) {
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
                int lx = Mth.floor(px) - cx + HeatMapWorkspace.R;
                for (int iy = 0; iy < 5; iy++) {
                    double py = Mth.lerp(iy * 0.25, box.minY, box.maxY);
                    int ly = Mth.floor(py) - cy + HeatMapWorkspace.R;
                    for (int iz = 0; iz < 3; iz++) {
                        double pz = Mth.lerp(iz * 0.5, box.minZ, box.maxZ);
                        int lz = Mth.floor(pz) - cz + HeatMapWorkspace.R;
                        totalPoints++;

                        if (0 <= lx && lx < HeatMapWorkspace.DIM
                                && 0 <= ly && ly < HeatMapWorkspace.DIM
                                && 0 <= lz && lz < HeatMapWorkspace.DIM) {
                            if (0.0F < ws.heat[HeatMapWorkspace.index(lx, ly, lz)]) {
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
}
