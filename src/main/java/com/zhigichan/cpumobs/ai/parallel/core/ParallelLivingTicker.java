package com.zhigichan.cpumobs.ai.parallel.core;

import com.zhigichan.cpumobs.ai.EntityChairData;
import com.zhigichan.cpumobs.ai.PlayerSnapshot;
import com.zhigichan.cpumobs.ai.parallel.brain.ParallelMobContext;
import com.zhigichan.cpumobs.ai.parallel.brain.ParallelSkeletonContext;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;

import java.util.concurrent.ThreadLocalRandom;

public final class ParallelLivingTicker {
    public static final int DMG_NONE = 0;
    public static final int DMG_ON_FIRE = 1;
    public static final int DMG_LAVA = 2;
    public static final int DMG_DROWN = 3;
    public static final int DMG_IN_WALL = 4;
    public static final int DMG_FREEZE = 5;
    public static final int DMG_FALL = 6;
    public static final int DMG_OUT_OF_WORLD = 7;

    private ParallelLivingTicker() {
    }

    public static void tickEnvironment(ParallelMobContext ctx) {
        EntityChairData chair = ctx.chair;
        ThreadLocalRandom rnd = ThreadLocalRandom.current();

        // 1. Проверка воды, лавы, огня и рыхлого снега в хитбоксе
        boolean inWater = false;
        boolean inLava = false;
        boolean inFireBlock = false;
        boolean inPowderSnow = false;

        AABB box = chair.boundingBox.deflate(0.001);
        int minX = Mth.floor(box.minX);
        int maxX = Mth.floor(box.maxX);
        int minY = Mth.floor(box.minY);
        int maxY = Mth.floor(box.maxY);
        int minZ = Mth.floor(box.minZ);
        int maxZ = Mth.floor(box.maxZ);

        for (int y = minY; y <= maxY; y++) {
            for (int z = minZ; z <= maxZ; z++) {
                for (int x = minX; x <= maxX; x++) {
                    BlockState state = ParallelWorldSensor.getBlockState(chair, x, y, z);
                    if (state.isAir()) continue;

                    if (state.is(Blocks.POWDER_SNOW)) {
                        inPowderSnow = true;
                    }
                    if (state.is(BlockTags.FIRE) || state.is(Blocks.MAGMA_BLOCK)) {
                        inFireBlock = true;
                    }

                    FluidState fluid = state.getFluidState();
                    if (!fluid.isEmpty()) {
                        double top = y + fluid.getOwnHeight();
                        if (top >= box.minY) {
                            if (fluid.is(FluidTags.WATER)) {
                                inWater = true;
                            } else if (fluid.is(FluidTags.LAVA)) {
                                inLava = true;
                            }
                        }
                    }
                }
            }
        }

        ctx.inWaterOrSnow = inWater || inPowderSnow;

        if (chair.resetFallDistanceFlag) {
            chair.resetFallDistanceFlag = false;
            ctx.fallDistance = 0.0F;
        }

        // 2. Урон от падения
        if (inWater) {
            ctx.fallDistance = 0.0F;
        } else if (inLava) {
            ctx.fallDistance *= 0.5F;
        }

        if (chair.onGroundFlag) {
            if (ctx.fallDistance > 0.0F) {
                float dist = ctx.fallDistance;
                ctx.fallDistance = 0.0F;

                if (dist > 3.0F) {
                    int fallDmg = Mth.ceil(dist - 3.0F);
                    queueDamage(ctx, DMG_FALL, (float) fallDmg);
                }

                ctx.onLanded(dist);
            }
        } else if (chair.velY < 0.0 && !inWater) {
            ctx.fallDistance -= (float) chair.velY;
        }

        // 3. Огонь и лава (с учётом дождя под открытым небом, как в ванили)
        boolean inRain = false;
        if (ParallelWorldSensor.isRaining && ctx.remainingFireTicks > 0) {
            int rbx = Mth.floor(chair.pos.x);
            int rby = Mth.floor(chair.pos.y);
            int rbz = Mth.floor(chair.pos.z);
            inRain = true;
            for (int y = rby + 1; y < chair.maxBuildHeight; y++) {
                if (ParallelWorldSensor.getBlockState(chair, rbx, y, rbz).canOcclude()) {
                    inRain = false;
                    break;
                }
            }
        }

        if (inFireBlock) {
            if (ctx.remainingFireTicks < 160) {
                ctx.remainingFireTicks = 160;
            }
        }

        if (inLava) {
            if (ctx.remainingFireTicks < 300) {
                ctx.remainingFireTicks = 300;
            }
            ctx.fallDistance *= 0.5F;
            if (ctx.lavaHurtCooldown <= 0) {
                ctx.lavaHurtCooldown = 10;
                queueDamage(ctx, DMG_LAVA, 4.0F);
            }
        }
        if (ctx.lavaHurtCooldown > 0) {
            ctx.lavaHurtCooldown--;
        }

        if (ctx.remainingFireTicks > 0) {
            if (inWater || inPowderSnow || inRain) {
                ctx.remainingFireTicks = 0;
                if (!inRain) {
                    ctx.extinguishSoundPending = true;
                }
            } else {
                if (ctx.remainingFireTicks % 20 == 0 && !inLava) {
                    queueDamage(ctx, DMG_ON_FIRE, 1.0F);
                }
                ctx.remainingFireTicks--;
                if (ctx.ticksFrozen > 0) {
                    ctx.ticksFrozen = 0;
                }
            }
        }
        ctx.isOnFire = ctx.remainingFireTicks > 0;

        // 4. Замерзание в рыхлом снегу (обычный скелет не получает урон от холода — canFreeze() == false)
        if (inPowderSnow) {
            ctx.ticksFrozen = Math.min(140, ctx.ticksFrozen + 1);
        } else {
            ctx.ticksFrozen = Math.max(0, ctx.ticksFrozen - 2);
        }
        if (ctx.ticksFrozen >= 140 && ctx.localTick % 40 == 0 && !(ctx instanceof ParallelSkeletonContext)) {
            queueDamage(ctx, DMG_FREEZE, 1.0F);
        }

        // 5. Воздух и утопление (нежить — Зомби и Скелет — не задыхается под водой в ванили)
        boolean isUndead = (ctx instanceof com.zhigichan.cpumobs.ai.parallel.brain.ParallelZombieContext)
                || (ctx instanceof ParallelSkeletonContext);
        int eyeBx = Mth.floor(chair.pos.x);
        int eyeBy = Mth.floor(chair.pos.y + ctx.eyeHeight);
        int eyeBz = Mth.floor(chair.pos.z);
        FluidState eyeFluid = ParallelWorldSensor.getFluidState(chair, eyeBx, eyeBy, eyeBz);
        boolean eyeInWater = eyeFluid.is(FluidTags.WATER) && (eyeBy + eyeFluid.getOwnHeight()) > (chair.pos.y + ctx.eyeHeight);

        if (!isUndead && eyeInWater && !ParallelWorldSensor.getBlockState(chair, eyeBx, eyeBy, eyeBz).is(Blocks.BUBBLE_COLUMN)) {
            ctx.airSupply--;
            if (ctx.airSupply <= -20) {
                ctx.airSupply = 0;
                queueDamage(ctx, DMG_DROWN, 2.0F);
            }
        } else if (ctx.airSupply < 300) {
            ctx.airSupply = Math.min(300, ctx.airSupply + 4);
        }

        // 6. Удушье в твёрдом блоке на уровне глаз
        if (ctx.localTick % 10 == 0) {
            BlockState eyeBlock = ParallelWorldSensor.getBlockState(chair, eyeBx, eyeBy, eyeBz);
            if (!eyeBlock.isAir() && eyeBlock.canOcclude() && eyeBlock.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO)) {
                if (ctx.inWallCooldown <= 0) {
                    ctx.inWallCooldown = 20;
                    queueDamage(ctx, DMG_IN_WALL, 1.0F);
                }
            }
        }
        if (ctx.inWallCooldown > 0) {
            ctx.inWallCooldown--;
        }

        // 7. Проверка бездны
        if (chair.pos.y < (chair.minBuildHeight - 64) && ctx.localTick % 10 == 0) {
            queueDamage(ctx, DMG_OUT_OF_WORLD, 4.0F);
        }

        // 8. Проверка дистанции деспавна по PlayerSnapshot
        if (ctx.localTick % 20 == 0 && !PlayerSnapshot.ACTIVE_PLAYERS.isEmpty()) {
            double nearestDistSq = Double.MAX_VALUE;
            for (PlayerSnapshot.Entry p : PlayerSnapshot.ACTIVE_PLAYERS) {
                double dSq = chair.pos.distanceToSqr(p.pos);
                if (dSq < nearestDistSq) {
                    nearestDistSq = dSq;
                }
            }
            if (nearestDistSq > 16384.0) {
                ctx.despawnPending = true;
            } else if (nearestDistSq > 1024.0 && ctx.noActionTime > 600 && rnd.nextInt(40) == 0) {
                ctx.despawnPending = true;
            }
        }
        if (chair.hasActiveEffects) {
            chair.tickEffectsPending = true;
        }

        // 9. Таймер случайных звуков (рычание/ворчание, как в Mob.baseTick)
        if (rnd.nextInt(1000) < chair.ambientSoundTime++) {
            chair.ambientSoundTime = -80;
            chair.ambientSoundPending = true;
        }

        // 10. Звуки шагов при ходьбе по земле (как в Entity.move)
        if (chair.onGroundFlag && !inWater) {
            double horizStep = Math.sqrt(chair.velX * chair.velX + chair.velZ * chair.velZ);
            if (horizStep > 0.005) {
                chair.moveDist += (float) (horizStep * 0.6);
                if (chair.moveDist > chair.nextStep) {
                    chair.nextStep = (int) chair.moveDist + 1.0F;
                    chair.stepSoundPending = true;
                }
            }
        }
    }

    private static void queueDamage(ParallelMobContext ctx, int type, float amount) {
        if (amount <= 0.0F) return;
        ctx.pendingDamageAmount += amount;
        ctx.pendingDamageType = type;
    }
}
