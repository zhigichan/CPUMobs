package com.zhigichan.cpumobs.ai.parallel.brain;

import com.zhigichan.cpumobs.ai.EntityChairData;
import com.zhigichan.cpumobs.ai.PlayerSnapshot;
import com.zhigichan.cpumobs.ai.WorldEntityRegistry;
import com.zhigichan.cpumobs.ai.parallel.core.ParallelGoalSelector;
import com.zhigichan.cpumobs.ai.parallel.core.ParallelLivingTicker;
import com.zhigichan.cpumobs.ai.parallel.core.ParallelWorldSensor;
import com.zhigichan.cpumobs.ai.parallel.goal.*;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.IronGolem;
import net.minecraft.world.entity.animal.Turtle;
import net.minecraft.world.entity.npc.AbstractVillager;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;

import java.util.concurrent.ThreadLocalRandom;

public class ParallelZombieBrain {
    public final ParallelZombieContext ctx;
    public final ParallelGoalSelector goalSelector = new ParallelGoalSelector();
    public final ParallelGoalSelector targetSelector = new ParallelGoalSelector();

    public ParallelZombieBrain(EntityChairData chair, double baseMovementSpeed) {
        this.ctx = new ParallelZombieContext(chair, baseMovementSpeed);
        this.ctx.navigation.setCanFloat(false);
        registerGoals();
    }

    private void registerGoals() {
        this.goalSelector.addGoal(3, new ParallelMeleeAttackGoal(this.ctx, 1.0, false));
        this.goalSelector.addGoal(7, new ParallelWaterAvoidingRandomStrollGoal(this.ctx, 1.0));
        this.goalSelector.addGoal(8, new ParallelLookAtPlayerGoal(this.ctx, 8.0F));
        this.goalSelector.addGoal(8, new ParallelRandomLookAroundGoal(this.ctx));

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

        tickMobChaseAndEggs();
        this.ctx.navigation.tick();

        tickSunBurn();
        ParallelLivingTicker.tickEnvironment(this.ctx);
        tickDrownedConversion();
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
            boolean validType = (e instanceof AbstractVillager)
                    || (e instanceof IronGolem)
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

    private void tickMobChaseAndEggs() {
        if (ctx.chair.attackCooldown > 0) ctx.chair.attackCooldown--;

        // 1. Погоня и атака по не-игровым целям (жители, големы, черепашки)
        LivingEntity target = ctx.targetLiving;
        if (target != null) {
            Vec3 tPos = target.position();
            ctx.navigation.lookControl.setLookAt(tPos.x, target.getEyeY(), tPos.z, 10.0F, 40.0F);
            if ((ctx.localTick % 4) == 0) {
                ctx.navigation.moveTo(tPos.x, tPos.y, tPos.z, 1.0, 512);
            }
            if (ctx.chair.boundingBox.inflate(0.8, 0.0, 0.8).intersects(target.getBoundingBox()) && ctx.chair.attackCooldown <= 0) {
                ctx.chair.attackCooldown = 20;
                ctx.chair.attackTargetReadyId = target.getId();
            }
            return;
        }

        // 2. Поиск и топтание черепашьих яиц (если нет врагов)
        if (ctx.targetPlayer == null && ctx.targetEggPos == null && (ctx.localTick % 40) == 0) {
            int bx = Mth.floor(ctx.chair.pos.x);
            int by = Mth.floor(ctx.chair.pos.y);
            int bz = Mth.floor(ctx.chair.pos.z);
            for (int dy = -2; dy <= 2; dy++) {
                for (int dz = -10; dz <= 10; dz += 2) {
                    for (int dx = -10; dx <= 10; dx += 2) {
                        if (ParallelWorldSensor.getBlockState(ctx.chair, bx + dx, by + dy, bz + dz).is(Blocks.TURTLE_EGG)) {
                            ctx.targetEggPos = new BlockPos(bx + dx, by + dy, bz + dz);
                            break;
                        }
                    }
                    if (ctx.targetEggPos != null) break;
                }
                if (ctx.targetEggPos != null) break;
            }
        }

        BlockPos eggPos = ctx.targetEggPos;
        if (eggPos != null) {
            if (!ParallelWorldSensor.getBlockState(ctx.chair, eggPos.getX(), eggPos.getY(), eggPos.getZ()).is(Blocks.TURTLE_EGG)) {
                ctx.targetEggPos = null;
                ctx.eggBreakTicks = 0;
                return;
            }
            double distSq = ctx.chair.pos.distanceToSqr(eggPos.getX() + 0.5, eggPos.getY(), eggPos.getZ() + 0.5);
            if (distSq > 2.25) {
                if ((ctx.localTick % 10) == 0) {
                    ctx.navigation.moveTo(eggPos.getX() + 0.5, eggPos.getY(), eggPos.getZ() + 0.5, 1.0, 128);
                }
            } else {
                ctx.eggBreakTicks++;
                if (ctx.eggBreakTicks % 10 == 0) {
                    ctx.breakEggSoundPending = true;
                }
                if (ctx.eggBreakTicks > 60) {
                    ctx.destroyEggPendingPos = eggPos;
                    ctx.targetEggPos = null;
                    ctx.eggBreakTicks = 0;
                }
            }
        }
    }

    private void tickSunBurn() {
        if (ctx.inWaterOrSnow || !ctx.isSunSensitive || ParallelWorldSensor.isRaining) return;
        long timeOfDay = ParallelWorldSensor.worldDayTime % 24000L;
        if (timeOfDay >= 12000L) return; // Ночь — солнце не жжёт

        int bx = Mth.floor(ctx.chair.pos.x);
        int by = Mth.floor(ctx.chair.pos.y + ctx.eyeHeight);
        int bz = Mth.floor(ctx.chair.pos.z);

        // В тени блока над головой зомби не горит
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

    private void tickDrownedConversion() {
        if (ctx.isUnderWaterConverting) {
            ctx.conversionTime--;
            if (ctx.conversionTime < 0) {
                ctx.convertDrownedPending = true;
            }
            return;
        }

        int eyeBx = Mth.floor(ctx.chair.pos.x);
        int eyeBy = Mth.floor(ctx.chair.pos.y + ctx.eyeHeight);
        int eyeBz = Mth.floor(ctx.chair.pos.z);
        FluidState eyeFluid = ParallelWorldSensor.getFluidState(ctx.chair, eyeBx, eyeBy, eyeBz);
        boolean eyeInWater = eyeFluid.is(FluidTags.WATER) && (eyeBy + eyeFluid.getOwnHeight()) > (ctx.chair.pos.y + ctx.eyeHeight);

        if (eyeInWater) {
            ctx.inWaterTime++;
            if (ctx.inWaterTime >= 600) {
                ctx.isUnderWaterConverting = true;
                ctx.conversionTime = 300;
            }
        } else {
            ctx.inWaterTime = -1;
        }
    }
}
