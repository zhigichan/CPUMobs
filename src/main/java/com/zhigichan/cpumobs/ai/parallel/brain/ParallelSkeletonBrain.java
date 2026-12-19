package com.zhigichan.cpumobs.ai.parallel.brain;

import com.zhigichan.cpumobs.ai.EntityChairData;
import com.zhigichan.cpumobs.ai.PlayerSnapshot;
import com.zhigichan.cpumobs.ai.WorldEntityRegistry;
import com.zhigichan.cpumobs.ai.parallel.core.ParallelGoalSelector;
import com.zhigichan.cpumobs.ai.parallel.core.ParallelLivingTicker;
import com.zhigichan.cpumobs.ai.parallel.core.ParallelWorldSensor;
import com.zhigichan.cpumobs.ai.parallel.goal.*;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.IronGolem;
import net.minecraft.world.entity.animal.Turtle;
import net.minecraft.world.entity.animal.Wolf;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.concurrent.ThreadLocalRandom;

public class ParallelSkeletonBrain {
    public final ParallelSkeletonContext ctx;
    public final ParallelGoalSelector goalSelector = new ParallelGoalSelector();
    public final ParallelGoalSelector targetSelector = new ParallelGoalSelector();

    private int wolfAvoidCooldown = 0;

    public ParallelSkeletonBrain(EntityChairData chair, double baseMovementSpeed) {
        this.ctx = new ParallelSkeletonContext(chair, baseMovementSpeed);
        this.ctx.navigation.setCanFloat(false);
        registerGoals();
    }

    private void registerGoals() {
        this.goalSelector.addGoal(3, new ParallelFleeSunGoal(this.ctx, 1.0));
        this.goalSelector.addGoal(4, new ParallelRangedBowAttackGoal(this.ctx, 1.0, 15.0F));
        this.goalSelector.addGoal(5, new ParallelWaterAvoidingRandomStrollGoal(this.ctx, 1.0));
        this.goalSelector.addGoal(6, new ParallelLookAtPlayerGoal(this.ctx, 8.0F));
        this.goalSelector.addGoal(6, new ParallelRandomLookAroundGoal(this.ctx));

        this.targetSelector.addGoal(1, new ParallelHurtByTargetGoal(this.ctx));
        this.targetSelector.addGoal(2, new ParallelNearestAttackableTargetGoal(this.ctx, true));
    }

    public void tick() {
        ctx.localTick++;

        refreshTargets();
        if (ctx.targetPlayer == null && ctx.targetLiving == null && (ctx.localTick % 8) == 0) {
            findMobTarget();
        }

        boolean playerNearby = false;
        for (PlayerSnapshot.Entry p : PlayerSnapshot.ACTIVE_PLAYERS) {
            if (ctx.chair.pos.distanceToSqr(p.pos) < 1024.0) {
                playerNearby = true;
                break;
            }
        }

        if (playerNearby || ctx.targetPlayer != null || ctx.targetLiving != null
                || Math.abs(ctx.chair.velX) > 0.01 || Math.abs(ctx.chair.velZ) > 0.01) {
            ctx.noActionTime = 0;
        } else {
            ctx.noActionTime++;
        }

        this.targetSelector.tick(ctx.localTick);
        this.goalSelector.tick(ctx.localTick);

        tickAvoidWolves();
        tickMeleeFallback();
        this.ctx.navigation.tick();

        tickSunBurn();
        ParallelLivingTicker.tickEnvironment(this.ctx);
        tickStrayConversion();
    }

    private void refreshTargets() {
        PlayerSnapshot.Entry current = ctx.targetPlayer;
        if (current != null) {
            boolean found = false;
            for (PlayerSnapshot.Entry p : PlayerSnapshot.ACTIVE_PLAYERS) {
                if (p.entityId == current.entityId) {
                    if (p.ignoreAggro) {
                        ctx.targetPlayer = null;
                        ctx.chair.aggroTargetId = -1;
                    } else {
                        ctx.targetPlayer = p;
                        ctx.targetLiving = null;
                        found = true;
                    }
                    break;
                }
            }
            if (!found) {
                ctx.targetPlayer = null;
                ctx.chair.aggroTargetId = -1;
            }
        }

        LivingEntity living = ctx.targetLiving;
        if (living != null) {
            if (!living.isAlive() || living.isRemoved()
                    || ctx.chair.pos.distanceToSqr(living.position()) > ctx.followRange * ctx.followRange) {
                ctx.targetLiving = null;
                ctx.chair.aggroTargetId = -1;
            }
        }
    }

    private void findMobTarget() {
        LivingEntity best = null;
        double bestDistSq = ctx.followRange * ctx.followRange;

        for (LivingEntity e : WorldEntityRegistry.VANILLA_LIVING) {
            if (!e.isAlive() || e.isRemoved()) continue;
            boolean validType = (e instanceof IronGolem)
                    || (e instanceof Turtle t && t.isBaby() && t.onGround());
            if (!validType) continue;

            double dSq = ctx.chair.pos.distanceToSqr(e.position());
            if (dSq < bestDistSq) {
                if (ParallelWorldSensor.hasLineOfSight(ctx.chair, ctx.getEyePosition(), ctx.getEntityEyePos(e))) {
                    bestDistSq = dSq;
                    best = e;
                }
            }
        }
        if (best != null) {
            ctx.targetLiving = best;
            ctx.chair.aggroTargetId = best.getId();
        }
    }

    // Аналог AvoidEntityGoal<>(this, Wolf.class, 6.0F, 1.0, 1.2)
    private void tickAvoidWolves() {
        if (wolfAvoidCooldown > 0) {
            wolfAvoidCooldown--;
            return;
        }
        if ((ctx.localTick % 8) != 0) return;

        Wolf nearestWolf = null;
        double bestDistSq = 36.0; // 6.0F * 6.0F
        for (LivingEntity e : WorldEntityRegistry.VANILLA_LIVING) {
            if (e instanceof Wolf wolf && wolf.isAlive() && !wolf.isRemoved()) {
                double dSq = ctx.chair.pos.distanceToSqr(wolf.position());
                if (dSq < bestDistSq) {
                    bestDistSq = dSq;
                    nearestWolf = wolf;
                }
            }
        }

        if (nearestWolf != null) {
            Vec3 away = ctx.chair.pos.subtract(nearestWolf.position());
            if (away.lengthSqr() > 0.001) {
                Vec3 runTo = ctx.chair.pos.add(away.normalize().scale(8.0));
                double speed = bestDistSq < 49.0 ? 1.2 : 1.0;
                ctx.navigation.moveTo(runTo.x, ctx.chair.pos.y, runTo.z, speed, 128);
                wolfAvoidCooldown = 15;
            }
        }
    }

    // Если лук у скелета отобрали (или дали меч) — переключается на рукопашную атаку
    private void tickMeleeFallback() {
        if (ctx.chair.attackCooldown > 0) ctx.chair.attackCooldown--;
        if (ctx.hasBow) return;

        Vec3 targetPos = null;
        AABB targetBox = null;
        int targetId = -1;

        if (ctx.targetPlayer != null) {
            targetPos = ctx.targetPlayer.pos;
            targetBox = ctx.targetPlayer.boundingBox;
            targetId = ctx.targetPlayer.entityId;
        } else if (ctx.targetLiving != null && ctx.targetLiving.isAlive()) {
            targetPos = ctx.targetLiving.position();
            targetBox = ctx.targetLiving.getBoundingBox();
            targetId = ctx.targetLiving.getId();
        }

        if (targetPos != null && targetBox != null) {
            ctx.navigation.lookControl.setLookAt(targetPos.x, targetPos.y + 1.5, targetPos.z, 30.0F, 30.0F);
            if ((ctx.localTick % 5) == 0) {
                ctx.navigation.moveTo(targetPos.x, targetPos.y, targetPos.z, 1.2, 512);
            }
            if (ctx.chair.boundingBox.inflate(0.8, 0.0, 0.8).intersects(targetBox) && ctx.chair.attackCooldown <= 0) {
                ctx.chair.attackCooldown = 20;
                ctx.chair.attackTargetReadyId = targetId;
            }
        }
    }

    private void tickSunBurn() {
        if (ctx.inWaterOrSnow || ParallelWorldSensor.isRaining) return;
        long timeOfDay = ParallelWorldSensor.worldDayTime % 24000L;
        if (timeOfDay >= 12000L) return;

        int bx = Mth.floor(ctx.chair.pos.x);
        int by = Mth.floor(ctx.chair.pos.y + ctx.eyeHeight);
        int bz = Mth.floor(ctx.chair.pos.z);

        for (int y = by + 1; y < ctx.chair.maxBuildHeight; y++) {
            if (ParallelWorldSensor.getBlockState(ctx.chair, bx, y, bz).canOcclude()) {
                return;
            }
        }

        if (ctx.hasHelmet) {
            if (ThreadLocalRandom.current().nextInt(20) == 0) {
                ctx.helmetDamagePending = ctx.helmetDamagePending + 1;
            }
            return;
        }

        if (ctx.remainingFireTicks <= 20) {
            ctx.remainingFireTicks = 160;
        }
    }

    // Аналог Skeleton.tick() — конвертация в зимогора (Stray) в рыхлом снегу
    private void tickStrayConversion() {
        boolean inSnow = false;
        AABB box = ctx.chair.boundingBox.deflate(0.001);
        int minX = Mth.floor(box.minX), maxX = Mth.floor(box.maxX);
        int minY = Mth.floor(box.minY), maxY = Mth.floor(box.maxY);
        int minZ = Mth.floor(box.minZ), maxZ = Mth.floor(box.maxZ);

        for (int y = minY; y <= maxY && !inSnow; y++) {
            for (int z = minZ; z <= maxZ && !inSnow; z++) {
                for (int x = minX; x <= maxX; x++) {
                    if (ParallelWorldSensor.getBlockState(ctx.chair, x, y, z).is(Blocks.POWDER_SNOW)) {
                        inSnow = true;
                        break;
                    }
                }
            }
        }

        if (inSnow) {
            if (ctx.isFreezeConverting) {
                ctx.conversionTime--;
                if (ctx.conversionTime < 0) {
                    ctx.convertStrayPending = true;
                }
            } else {
                ctx.inPowderSnowTime++;
                if (ctx.inPowderSnowTime >= 140) {
                    ctx.isFreezeConverting = true;
                    ctx.conversionTime = 300;
                }
            }
        } else {
            ctx.inPowderSnowTime = -1;
            ctx.isFreezeConverting = false;
        }
    }
}
