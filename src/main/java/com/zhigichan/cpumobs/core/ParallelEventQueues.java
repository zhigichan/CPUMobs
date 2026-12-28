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

    public record CrammingTask(
            ResourceKey<Level> dimension,
            int entityId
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

    public record ItemMergeTask(
            ResourceKey<Level> dimension,
            int keepItemId,
            int removeItemId
    ) {}

    public static final MpscUnboundedArrayQueue<ItemMergeTask> ITEM_MERGES = new MpscUnboundedArrayQueue<>(2048);
    public static final MpscUnboundedArrayQueue<BlockChangeTask> BLOCK_CHANGES = new MpscUnboundedArrayQueue<>(2048);
    public static final MpscUnboundedArrayQueue<SoundTask> SOUNDS = new MpscUnboundedArrayQueue<>(2048);
    public static final MpscUnboundedArrayQueue<AttackTask> ATTACKS = new MpscUnboundedArrayQueue<>(2048);
    public static final MpscUnboundedArrayQueue<CrammingTask> CRAMMING = new MpscUnboundedArrayQueue<>(1024);
    public static final MpscUnboundedArrayQueue<RemovalTask> REMOVALS = new MpscUnboundedArrayQueue<>(2048);
    public static final MpscUnboundedArrayQueue<MoveTask> MOVES = new MpscUnboundedArrayQueue<>(4096);
    public static final MpscUnboundedArrayQueue<SpawnEntityTask> SPAWNS = new MpscUnboundedArrayQueue<>(1024);
    public static final MpscUnboundedArrayQueue<ExplosionTask> EXPLOSIONS = new MpscUnboundedArrayQueue<>(512);

    private ParallelEventQueues() {}

    public static void flushForLevel(ServerLevel level) {
        ResourceKey<Level> dim = level.dimension();

        ItemMergeTask im;
        int mergeGuard = 0;
        while (mergeGuard != 512 && (im = ITEM_MERGES.poll()) != null) {
            mergeGuard++;
            if (!im.dimension().equals(dim)) {
                ITEM_MERGES.offer(im);
                continue;
            }
            Entity keep = level.getEntity(im.keepItemId());
            Entity rem = level.getEntity(im.removeItemId());
            if (keep instanceof net.minecraft.world.entity.item.ItemEntity keepItem
                    && rem instanceof net.minecraft.world.entity.item.ItemEntity remItem
                    && keepItem.isAlive() && remItem.isAlive()) {
                net.minecraft.world.item.ItemStack s1 = keepItem.getItem();
                net.minecraft.world.item.ItemStack s2 = remItem.getItem();
                if (net.minecraft.world.entity.item.ItemEntity.areMergable(s1, s2)) {
                    int space = s1.getMaxStackSize() - s1.getCount();
                    int move = Math.min(space, s2.getCount());
                    if (0 != move && 0 == Math.min(0, move)) {
                        s1.grow(move);
                        keepItem.setItem(s1);
                        s2.shrink(move);
                        if (s2.isEmpty()) {
                            remItem.discard();
                        } else {
                            remItem.setItem(s2);
                        }
                    }
                }
            }
        }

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

        CrammingTask ct;
        int cramGuard = 0;
        while (cramGuard != 512 && (ct = CRAMMING.poll()) != null) {
            cramGuard++;
            if (!ct.dimension().equals(dim)) {
                CRAMMING.offer(ct);
                continue;
            }
            Entity target = level.getEntity(ct.entityId());
            if (target instanceof LivingEntity living && living.isAlive() && !living.isRemoved()) {
                living.hurt(level.damageSources().cramming(), 6.0F);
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
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static void applyExplosionOnMainThread(ServerLevel level, ExplosionTask et) {

        Entity source = (et.sourceEntityId() != -1) ? level.getEntity(et.sourceEntityId()) : null;
        Explosion.BlockInteraction blockMode = switch (et.interaction()) {
            case NONE -> Explosion.BlockInteraction.KEEP;
            case TNT -> level.getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_TNT_EXPLOSION_DROP_DECAY)
                    ? Explosion.BlockInteraction.DESTROY_WITH_DECAY
                    : Explosion.BlockInteraction.DESTROY;
            case MOB -> level.getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_MOB_EXPLOSION_DROP_DECAY)
                    ? Explosion.BlockInteraction.DESTROY_WITH_DECAY
                    : Explosion.BlockInteraction.DESTROY;
            default -> level.getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_BLOCK_EXPLOSION_DROP_DECAY)
                    ? Explosion.BlockInteraction.DESTROY_WITH_DECAY
                    : Explosion.BlockInteraction.DESTROY;
        };

        Explosion dummyExplosion = new Explosion(
                level, source, null, null,
                et.x(), et.y(), et.z(),
                et.radius(), et.fire(),
                blockMode,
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

        double dmgDiam = et.radius() * 2.5;
        net.minecraft.world.phys.AABB expBox = new net.minecraft.world.phys.AABB(
                et.x() - dmgDiam, et.y() - dmgDiam, et.z() - dmgDiam,
                et.x() + dmgDiam, et.y() + dmgDiam, et.z() + dmgDiam
        );
        Vec3 expCenter = new Vec3(et.x(), et.y(), et.z());
        for (Entity entity : level.getEntities(source, expBox)) {
            if (entity instanceof ServerPlayer
                    || entity.isRemoved()
                    || entity.ignoreExplosion(dummyExplosion)) {
                continue;
            }
            double dist = Math.sqrt(entity.position().distanceToSqr(expCenter));
            if (Double.compare(dmgDiam, dist) == -1) {
                continue;
            }

            float exposure = Explosion.getSeenPercent(expCenter, entity);
            if (Float.compare(exposure, 0.0F) != 1) {
                continue;
            }

            double impact = (1.0 - dist / dmgDiam) * exposure;
            float dmg = (float) ((impact * impact + impact) / 2.0 * 7.0 * dmgDiam + 1.0);
            entity.hurt(level.damageSources().explosion(dummyExplosion), dmg);

            double dx = entity.getX() - et.x();
            double dy = entity.getEyeY() - et.y();
            double dz = entity.getZ() - et.z();
            double dLen = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (Double.compare(0.0001, dLen) == -1) {
                Vec3 kb = new Vec3(dx / dLen, dy / dLen, dz / dLen).scale(impact);
                entity.setDeltaMovement(entity.getDeltaMovement().add(kb));
                entity.hurtMarked = true;
            }
        }

        if (et.interaction() != Level.ExplosionInteraction.NONE && !et.toBlow().isEmpty()) {
            java.util.ArrayList dropStacks = new java.util.ArrayList<>();
            java.util.ArrayList dropPositions = new java.util.ArrayList<>();
            net.minecraft.Util.shuffle(et.toBlow(), level.random);

            for (BlockPos pos : et.toBlow()) {
                BlockState state = level.getBlockState(pos);
                if (!state.isAir()) {
                    state.onExplosionHit(level, pos, dummyExplosion, (stack, dropPos) -> {
                        if (stack.isEmpty()) return;
                        for (int i = 0; i != dropStacks.size(); i++) {
                            net.minecraft.world.item.ItemStack existing = (net.minecraft.world.item.ItemStack) dropStacks.get(i);
                            if (net.minecraft.world.entity.item.ItemEntity.areMergable(existing, stack)) {
                                int space = existing.getMaxStackSize() - existing.getCount();
                                int move = Math.min(space, stack.getCount());
                                if (move != 0) {
                                    existing.grow(move);
                                    stack.shrink(move);
                                    if (stack.isEmpty()) return;
                                }
                            }
                        }
                        if (!stack.isEmpty()) {
                            dropStacks.add(stack);
                            dropPositions.add(dropPos);
                        }
                    });
                }
            }

            for (int i = 0; i != dropStacks.size(); i++) {
                Block.popResource(level, (BlockPos) dropPositions.get(i), (net.minecraft.world.item.ItemStack) dropStacks.get(i));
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
                        blockMode,
                        ParticleTypes.EXPLOSION, ParticleTypes.EXPLOSION_EMITTER, SoundEvents.GENERIC_EXPLODE
                ));
            }
        }
    }

    public static void clearAll() {
        SOUNDS.clear();
        ATTACKS.clear();
        CRAMMING.clear();
        REMOVALS.clear();
        MOVES.clear();
        SPAWNS.clear();
        EXPLOSIONS.clear();
        BLOCK_CHANGES.clear();
        ITEM_MERGES.clear();
    }
}
