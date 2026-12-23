package com.zhigichan.cpumobs.core;

import com.zhigichan.cpumobs.api.IParallelEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.protocol.game.ClientboundExplodePacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jctools.queues.MpscUnboundedArrayQueue;

import java.util.List;

public final class ParallelEventQueues {

    public record SoundTask(
            ResourceKey<Level> dimension,
            double x, double y, double z,
            SoundEvent sound,
            SoundSource source,
            float volume,
            float pitch
    ) {}

    public record AttackTask(
            ResourceKey<Level> dimension,
            int attackerId,
            int targetId
    ) {}

    public record RemovalTask(
            ResourceKey<Level> dimension,
            int entityId
    ) {}

    public record MoveTask(
            ResourceKey<Level> dimension,
            int entityId,
            double x, double y, double z
    ) {}

    public record SpawnEntityTask(
            ResourceKey<Level> dimension,
            Entity entity
    ) {}

    public record PlayerHit(
            int entityId,
            float damage,
            Vec3 knockback
    ) {}

    public record ExplosionTask(
            ResourceKey<Level> dimension,
            int sourceEntityId,
            double x, double y, double z,
            float radius,
            boolean fire,
            Level.ExplosionInteraction interaction,
            List<BlockPos> toBlow,
            List<PlayerHit> playerHits
    ) {}

    public record BlockChangeTask(
            ResourceKey<Level> dimension,
            BlockPos pos,
            BlockState newState,
            int flags
    ) {}

    public static final MpscUnboundedArrayQueue<BlockChangeTask> BLOCK_CHANGES = new MpscUnboundedArrayQueue<>(2048);
    public static final MpscUnboundedArrayQueue<SoundTask> SOUNDS = new MpscUnboundedArrayQueue<>(2048);
    public static final MpscUnboundedArrayQueue<AttackTask> ATTACKS = new MpscUnboundedArrayQueue<>(2048);
    public static final MpscUnboundedArrayQueue<RemovalTask> REMOVALS = new MpscUnboundedArrayQueue<>(2048);
    public static final MpscUnboundedArrayQueue<MoveTask> MOVES = new MpscUnboundedArrayQueue<>(4096);
    public static final MpscUnboundedArrayQueue<SpawnEntityTask> SPAWNS = new MpscUnboundedArrayQueue<>(1024);
    public static final MpscUnboundedArrayQueue<ExplosionTask> EXPLOSIONS = new MpscUnboundedArrayQueue<>(512);

    private ParallelEventQueues() {}

    public static void flushForLevel(ServerLevel level) {
        ResourceKey<Level> dim = level.dimension();

        BlockChangeTask bct;
        int blockGuard = 0;
        while (blockGuard != 1024 && (bct = BLOCK_CHANGES.poll()) != null) {
            blockGuard++;
            if (!bct.dimension().equals(dim)) {
                BLOCK_CHANGES.offer(bct);
                continue;
            }
            if (level.isLoaded(bct.pos())) {
                level.setBlock(bct.pos(), bct.newState(), bct.flags());
            }
        }

        MoveTask mv;
        int mvGuard = 0;
        while (mvGuard != 2048 && (mv = MOVES.poll()) != null) {
            mvGuard++;
            if (!mv.dimension().equals(dim)) {
                MOVES.offer(mv);
                continue;
            }
            Entity moved = level.getEntity(mv.entityId());
            if (moved != null && !moved.isRemoved()) {
                if (moved instanceof IParallelEntity pe) {
                    pe.cpumobs$clearSectionDirty();
                }
                double curX = moved.getX();
                double curY = moved.getY();
                double curZ = moved.getZ();
                moved.setPosRaw(curX + 1.0E-7, curY, curZ);
                moved.setPos(curX, curY, curZ);
            }
        }

        SpawnEntityTask spt;
        int spawnGuard = 0;
        while (spawnGuard != 512 && (spt = SPAWNS.poll()) != null) {
            spawnGuard++;
            if (!spt.dimension().equals(dim)) {
                SPAWNS.offer(spt);
                continue;
            }
            if (!spt.entity().isRemoved()) {
                level.addFreshEntity(spt.entity());
            }
        }

        SoundTask st;
        int soundGuard = 0;
        while (soundGuard != 512 && (st = SOUNDS.poll()) != null) {
            soundGuard++;
            if (!st.dimension().equals(dim)) {
                SOUNDS.offer(st);
                continue;
            }
            level.playSound(null, st.x(), st.y(), st.z(), st.sound(), st.source(), st.volume(), st.pitch());
        }

        AttackTask at;
        int attackGuard = 0;
        while (attackGuard != 512 && (at = ATTACKS.poll()) != null) {
            attackGuard++;
            if (!at.dimension().equals(dim)) {
                ATTACKS.offer(at);
                continue;
            }
            Entity attacker = level.getEntity(at.attackerId());
            Entity target = level.getEntity(at.targetId());
            if (attacker instanceof LivingEntity livingAttacker && target != null && !attacker.isRemoved() && !target.isRemoved()) {
                livingAttacker.doHurtTarget(target);
            }
        }

        ExplosionTask et;
        int expGuard = 0;
        while (expGuard != 128 && (et = EXPLOSIONS.poll()) != null) {
            expGuard++;
            if (!et.dimension().equals(dim)) {
                EXPLOSIONS.offer(et);
                continue;
            }
            applyExplosionOnMainThread(level, et);
        }

        RemovalTask rt;
        int remGuard = 0;
        while (remGuard != 1024 && (rt = REMOVALS.poll()) != null) {
            remGuard++;
            if (!rt.dimension().equals(dim)) {
                REMOVALS.offer(rt);
                continue;
            }
            Entity target = level.getEntity(rt.entityId());
            if (target != null && !target.isRemoved()) {
                target.discard();
            }
        }
    }

    private static void applyExplosionOnMainThread(ServerLevel level, ExplosionTask et) {
        Entity source = (et.sourceEntityId() != -1) ? level.getEntity(et.sourceEntityId()) : null;
        Explosion dummyExplosion = new Explosion(
                level, source, null, null,
                et.x(), et.y(), et.z(),
                et.radius(), et.fire(),
                et.interaction() == Level.ExplosionInteraction.NONE ? Explosion.BlockInteraction.KEEP : Explosion.BlockInteraction.DESTROY,
                ParticleTypes.EXPLOSION, ParticleTypes.EXPLOSION_EMITTER, SoundEvents.GENERIC_EXPLODE
        );

        for (PlayerHit hit : et.playerHits()) {
            Entity target = level.getEntity(hit.entityId());
            if (target instanceof LivingEntity living && !living.isRemoved()) {
                living.hurt(level.damageSources().explosion(dummyExplosion), hit.damage());
                living.setDeltaMovement(living.getDeltaMovement().add(hit.knockback()));
                living.hurtMarked = true;
            }
        }

        if (et.interaction() != Level.ExplosionInteraction.NONE && !et.toBlow().isEmpty()) {
            for (BlockPos pos : et.toBlow()) {
                BlockState state = level.getBlockState(pos);
                if (!state.isAir()) {
                    Block.dropResources(state, level, pos, level.getBlockEntity(pos), source, net.minecraft.world.item.ItemStack.EMPTY);
                    level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
                }
            }
        }

        if (et.fire()) {
            for (BlockPos pos : et.toBlow()) {
                if (level.getRandom().nextInt(3) == 0 && level.getBlockState(pos).isAir()
                        && level.getBlockState(pos.below()).isSolidRender(level, pos.below())) {
                    level.setBlockAndUpdate(pos, BaseFireBlock.getState(level, pos));
                }
            }
        }

        for (ServerPlayer player : level.players()) {
            if (Double.compare(player.distanceToSqr(et.x(), et.y(), et.z()), 4096.0) == -1) {
                player.connection.send(new ClientboundExplodePacket(
                        et.x(), et.y(), et.z(), et.radius(), et.toBlow(), Vec3.ZERO,
                        et.interaction() == Level.ExplosionInteraction.NONE ? Explosion.BlockInteraction.KEEP : Explosion.BlockInteraction.DESTROY,
                        ParticleTypes.EXPLOSION, ParticleTypes.EXPLOSION_EMITTER, SoundEvents.GENERIC_EXPLODE
                ));
            }
        }
    }

    public static void clearAll() {
        SOUNDS.clear();
        ATTACKS.clear();
        REMOVALS.clear();
        MOVES.clear();
        SPAWNS.clear();
        EXPLOSIONS.clear();
        BLOCK_CHANGES.clear();
    }
}
