package com.zhigichan.cpumobs.parallel.core;

import com.mojang.datafixers.util.Pair;
import com.zhigichan.cpumobs.engine.EntityChairData;
import com.zhigichan.cpumobs.engine.PlayerSnapshot;
import com.zhigichan.cpumobs.engine.SpatialGrid;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.protocol.game.ClientboundExplodePacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.EventHooks;
import org.jctools.queues.MpmcArrayQueue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

public final class ParallelExplosionSolver {
    public static final MpmcArrayQueue<ExplosionResult> PENDING_EXPLOSIONS = new MpmcArrayQueue<>(4096);

    public record VanillaHit(int entityId, float damage, Vec3 knockback) {}

    public record ExplosionResult(
            int sourceEntityId,
            double x, double y, double z,
            float radius,
            List<BlockPos> toBlow,
            List<VanillaHit> vanillaHits
    ) {}

    private ParallelExplosionSolver() {}

    public static void detonateInThread(EntityChairData sourceChair, float radius) {
        double ex = sourceChair.pos.x;
        double ey = sourceChair.pos.y + 0.0625;
        double ez = sourceChair.pos.z;
        Vec3 center = new Vec3(ex, ey, ez);

        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        LongOpenHashSet blockSet = new LongOpenHashSet(128);

        for (int j = 0; j < 16; j++) {
            for (int k = 0; k < 16; k++) {
                for (int l = 0; l < 16; l++) {
                    if (j == 0 || j == 15 || k == 0 || k == 15 || l == 0 || l == 15) {
                        double dx = (j / 15.0F) * 2.0F - 1.0F;
                        double dy = (k / 15.0F) * 2.0F - 1.0F;
                        double dz = (l / 15.0F) * 2.0F - 1.0F;
                        double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
                        dx /= len;
                        dy /= len;
                        dz /= len;

                        float rayPower = radius * (0.7F + rnd.nextFloat() * 0.6F);
                        double rx = ex;
                        double ry = ey;
                        double rz = ez;

                        for (; rayPower > 0.0F; rayPower -= 0.22500001F) {
                            int bx = Mth.floor(rx);
                            int by = Mth.floor(ry);
                            int bz = Mth.floor(rz);
                            if (by < sourceChair.minBuildHeight || by >= sourceChair.maxBuildHeight) {
                                break;
                            }

                            BlockState state = ParallelWorldSensor.getBlockState(sourceChair, bx, by, bz);
                            FluidState fluid = ParallelWorldSensor.getFluidState(sourceChair, bx, by, bz);

                            if (!state.isAir() || !fluid.isEmpty()) {
                                float res = Math.max(state.getBlock().getExplosionResistance(), fluid.getExplosionResistance());
                                rayPower -= (res + 0.3F) * 0.3F;
                            }

                            if (rayPower > 0.0F && !state.isAir()) {
                                blockSet.add(BlockPos.asLong(bx, by, bz));
                            }

                            rx += dx * 0.3F;
                            ry += dy * 0.3F;
                            rz += dz * 0.3F;
                        }
                    }
                }
            }
        }
        List<BlockPos> toBlow = new ArrayList<>(blockSet.size());
        var it = blockSet.iterator();
        while (it.hasNext()) {
            toBlow.add(BlockPos.of(it.nextLong()));
        }

        float diameter = radius * 2.0F;
        double diameterSq = diameter * diameter;
        int minCx = SpatialGrid.minCell(ex - diameter - 1.0);
        int maxCx = SpatialGrid.maxCell(ex + diameter + 1.0);
        int minCy = SpatialGrid.minCell(ey - diameter - 1.0);
        int maxCy = SpatialGrid.maxCell(ey + diameter + 1.0);
        int minCz = SpatialGrid.minCell(ez - diameter - 1.0);
        int maxCz = SpatialGrid.maxCell(ez + diameter + 1.0);



        Set<EntityChairData> visitedChairs = new HashSet<>();
        for (int cy = minCy; cy <= maxCy; cy++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                for (int cx = minCx; cx <= maxCx; cx++) {
                    List<EntityChairData> cell = SpatialGrid.getCell(SpatialGrid.packKey(cx, cy, cz));
                    if (cell == null) continue;

                    for (EntityChairData target : cell) {
                        if (target == null || target.isDead || target.entityId == sourceChair.entityId || !visitedChairs.add(target)) {
                            continue;
                        }
                        double distSq = target.pos.distanceToSqr(center);
                        if (distSq > diameterSq) continue;

                        double distRatio = Math.sqrt(distSq) / diameter;
                        double vx = target.pos.x - ex;
                        double vy = (target.pos.y + 1.445) - ey;
                        double vz = target.pos.z - ez;
                        double vLen = Math.sqrt(vx * vx + vy * vy + vz * vz);
                        if (vLen > 1.0E-5) {
                            vx /= vLen;
                            vy /= vLen;
                            vz /= vLen;

                            float seen = getSeenPercentInThread(sourceChair, center, target.boundingBox);
                            double exposure = (1.0 - distRatio) * seen;
                            float dmg = (float) ((exposure * exposure + exposure) / 2.0 * 7.0 * diameter + 1.0);

                            target.pendingExplosionDamage += dmg;
                            target.lastExplosionSourceId = sourceChair.entityId;
                            target.knockbackX += vx * exposure;
                            target.knockbackY = Math.max(target.knockbackY, vy * exposure + 0.35);
                            target.knockbackZ += vz * exposure;
                        }
                    }
                }
            }
        }

        List<VanillaHit> vanillaHits = new ArrayList<>();
        AABB[] vBoxes = PlayerSnapshot.VANILLA_BOXES;
        double[] vCoords = PlayerSnapshot.VANILLA_COORDS;

        for (int i = 0, cIdx = 0; i < vBoxes.length && (cIdx + 3) < vCoords.length; i++, cIdx += 4) {
            double tx = vCoords[cIdx];
            double ty = vCoords[cIdx + 1];
            double tz = vCoords[cIdx + 2];
            int targetId = (int) vCoords[cIdx + 3];

            double dx = tx - ex;
            double dy = ty - ey;
            double dz = tz - ez;
            double distSq = dx * dx + dy * dy + dz * dz;
            if (distSq > diameterSq) continue;

            double distRatio = Math.sqrt(distSq) / diameter;
            AABB tBox = vBoxes[i];
            double eyeY = tBox.minY + (tBox.getYsize() * 0.85);
            double vx = tx - ex;
            double vy = eyeY - ey;
            double vz = tz - ez;
            double vLen = Math.sqrt(vx * vx + vy * vy + vz * vz);
            if (vLen > 1.0E-5) {
                vx /= vLen;
                vy /= vLen;
                vz /= vLen;

                float seen = getSeenPercentInThread(sourceChair, center, tBox);
                double exposure = (1.0 - distRatio) * seen;
                float dmg = (float) ((exposure * exposure + exposure) / 2.0 * 7.0 * diameter + 1.0);
                vanillaHits.add(new VanillaHit(targetId, dmg, new Vec3(vx * exposure, vy * exposure, vz * exposure)));
            }
        }

        PENDING_EXPLOSIONS.offer(new ExplosionResult(sourceChair.entityId, ex, ey, ez, radius, toBlow, vanillaHits));
    }
    private static float getSeenPercentInThread(EntityChairData sensorChair, Vec3 center, AABB aabb) {
        double d0 = 1.0 / ((aabb.maxX - aabb.minX) * 2.0 + 1.0);
        double d1 = 1.0 / ((aabb.maxY - aabb.minY) * 2.0 + 1.0);
        double d2 = 1.0 / ((aabb.maxZ - aabb.minZ) * 2.0 + 1.0);
        double d3 = (1.0 - Math.floor(1.0 / d0) * d0) / 2.0;
        double d4 = (1.0 - Math.floor(1.0 / d2) * d2) / 2.0;
        if (d0 < 0.0 || d1 < 0.0 || d2 < 0.0) return 0.0F;

        int clear = 0;
        int total = 0;
        for (double s0 = 0.0; s0 <= 1.0; s0 += d0) {
            for (double s1 = 0.0; s1 <= 1.0; s1 += d1) {
                for (double s2 = 0.0; s2 <= 1.0; s2 += d2) {
                    double px = Mth.lerp(s0, aabb.minX, aabb.maxX) + d3;
                    double py = Mth.lerp(s1, aabb.minY, aabb.maxY);
                    double pz = Mth.lerp(s2, aabb.minZ, aabb.maxZ) + d4;
                    if (ParallelWorldSensor.hasLineOfSight(sensorChair, new Vec3(px, py, pz), center)) {
                        clear++;
                    }
                    total++;
                }
            }
        }
        return total > 0 ? (float) clear / (float) total : 0.0F;
    }

    public static void flushExplosionsOnMainThread(ServerLevel level) {
        ExplosionResult res;
        while ((res = PENDING_EXPLOSIONS.poll()) != null) {
            Entity source = level.getEntity(res.sourceEntityId);
            boolean griefing = level.getGameRules().getBoolean(GameRules.RULE_MOBGRIEFING);
            Explosion.BlockInteraction interaction = griefing ? Explosion.BlockInteraction.DESTROY_WITH_DECAY : Explosion.BlockInteraction.KEEP;

            List<BlockPos> blocks = griefing ? new ArrayList<>(res.toBlow) : Collections.emptyList();
            Explosion dummyExplosion = new Explosion(
                    level, source, res.x, res.y, res.z, res.radius,
                    blocks, interaction, ParticleTypes.EXPLOSION, ParticleTypes.EXPLOSION_EMITTER, SoundEvents.GENERIC_EXPLODE
            );

            List<Entity> affectedEntities = new ArrayList<>(res.vanillaHits.size());
            for (VanillaHit hit : res.vanillaHits) {
                Entity e = level.getEntity(hit.entityId);
                if (e != null && e.isAlive()) affectedEntities.add(e);
            }
            EventHooks.onExplosionDetonate(level, dummyExplosion, affectedEntities, res.radius * 2.0F);

            DamageSource dmgSource = Explosion.getDefaultDamageSource(level, source);

            double diam = res.radius * 2.0F;
            AABB expBox = new AABB(res.x - diam, res.y - diam, res.z - diam, res.x + diam, res.y + diam, res.z + diam);
            for (Entity e : level.getEntities(source, expBox, ent -> !(ent instanceof LivingEntity) && !(ent instanceof com.zhigichan.cpumobs.engine.IParallelMob))) {
                if (!e.isAlive() || e.ignoreExplosion(dummyExplosion)) continue;
                double distRatio = Math.sqrt(e.distanceToSqr(res.x, res.y, res.z)) / diam;
                if (distRatio <= 1.0) {
                    double exposure = (1.0 - distRatio) * Explosion.getSeenPercent(new Vec3(res.x, res.y, res.z), e);
                    float dmg = (float) ((exposure * exposure + exposure) / 2.0 * 7.0 * diam + 1.0);
                    e.hurt(dmgSource, dmg);
                    Vec3 dir = e.position().subtract(res.x, res.y, res.z).normalize().scale(exposure);
                    e.setDeltaMovement(e.getDeltaMovement().add(dir));
                    e.onExplosionHit(source);
                }
            }
            for (VanillaHit hit : res.vanillaHits) {
                Entity e = level.getEntity(hit.entityId);
                if (e == null || !e.isAlive() || e.ignoreExplosion(dummyExplosion)) continue;

                e.hurt(dmgSource, hit.damage);

                double resist = 0.0;
                if (e instanceof LivingEntity living) {
                    resist = living.getAttributeValue(Attributes.EXPLOSION_KNOCKBACK_RESISTANCE);
                }
                Vec3 kb = hit.knockback.scale(1.0 - resist);
                kb = EventHooks.getExplosionKnockback(level, dummyExplosion, e, kb);
                e.setDeltaMovement(e.getDeltaMovement().add(kb));

                if (e instanceof ServerPlayer sp && !sp.isSpectator() && (!sp.isCreative() || !sp.getAbilities().flying)) {
                    dummyExplosion.getHitPlayers().put(sp, kb);
                }
                e.onExplosionHit(source);
            }

            if (interaction != Explosion.BlockInteraction.KEEP) {
                List<Pair<ItemStack, BlockPos>> drops = new ArrayList<>();
                Collections.shuffle(dummyExplosion.getToBlow());
                for (BlockPos pos : dummyExplosion.getToBlow()) {
                    BlockState state = level.getBlockState(pos);
                    if (!state.isAir()) {
                        state.onExplosionHit(level, pos, dummyExplosion, (stack, dropPos) -> {
                            if (!stack.isEmpty()) drops.add(Pair.of(stack, dropPos));
                        });
                    }
                }
                for (var pair : drops) {
                    Block.popResource(level, pair.getSecond(), pair.getFirst());
                }
            }

            for (ServerPlayer player : level.players()) {
                if (player.distanceToSqr(res.x, res.y, res.z) < 4096.0) {
                    Vec3 playerKb = dummyExplosion.getHitPlayers().get(player);
                    player.connection.send(new ClientboundExplodePacket(
                            res.x, res.y, res.z, res.radius,
                            dummyExplosion.getToBlow(), playerKb,
                            interaction, ParticleTypes.EXPLOSION, ParticleTypes.EXPLOSION_EMITTER, SoundEvents.GENERIC_EXPLODE
                    ));
                }
            }
        }
    }
}
