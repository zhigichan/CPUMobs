package com.zhigichan.cpumobs.parallel.brain;

import com.zhigichan.cpumobs.engine.EntityChairData;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;

public class ParallelZombieContext extends ParallelMobContext {
    public boolean isBaby = false;
    public boolean canBreakDoors = false;
    public boolean hasHelmet = false;
    public boolean isSunSensitive = true;

    public int inWaterTime = -1;
    public int conversionTime = -1;
    public volatile boolean isUnderWaterConverting = false;
    public volatile boolean convertDrownedPending = false;
    public volatile int helmetDamagePending = 0;

    // Не-игровая цель (житель, железный голем, черепашка) из WorldEntityRegistry
    @Nullable
    public LivingEntity targetLiving = null;

    // Поиск и топтание черепашьих яиц (Blocks.TURTLE_EGG)
    @Nullable
    public BlockPos targetEggPos = null;
    public int eggBreakTicks = 0;
    public volatile boolean breakEggSoundPending = false;
    @Nullable
    public volatile BlockPos destroyEggPendingPos = null;

    public ParallelZombieContext(EntityChairData chair, double baseMovementSpeed) {
        super(chair, baseMovementSpeed);
        this.followRange = 35.0;
        this.eyeHeight = 1.74;
    }

    public void setBabyState(boolean baby) {
        this.isBaby = baby;
        this.eyeHeight = baby ? 0.93 : 1.74;
        chair.eyeHeight = this.eyeHeight;
    }


    public Vec3 getEntityEyePos(LivingEntity target) {
        return new Vec3(target.getX(), target.getEyeY(), target.getZ());
    }
}
