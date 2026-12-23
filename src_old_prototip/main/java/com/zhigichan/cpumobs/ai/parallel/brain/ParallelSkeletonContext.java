package com.zhigichan.cpumobs.parallel.brain;

import com.zhigichan.cpumobs.engine.EntityChairData;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;

public class ParallelSkeletonContext extends ParallelMobContext {
    public volatile boolean hasBow = true;
    public volatile boolean hasHelmet = false;
    public volatile int attackIntervalMin = 20;

    // Состояние натяжения лука и выстрела
    public volatile boolean isUsingBow = false;
    public int bowUseTicks = 0;
    public volatile float shootArrowPower = -1.0F;
    public volatile int shootTargetId = -1;

    // Износ шлема от солнца
    public volatile int helmetDamagePending = 0;

    // Конвертация в зимогора (Stray) в рыхлом снегу
    public int inPowderSnowTime = -1;
    public int conversionTime = -1;
    public volatile boolean isFreezeConverting = false;
    public volatile boolean convertStrayPending = false;

    // Не-игровая цель (IronGolem, Turtle)
    @Nullable
    public LivingEntity targetLiving = null;

    public ParallelSkeletonContext(EntityChairData chair, double baseMovementSpeed) {
        super(chair, baseMovementSpeed);
        this.followRange = 16.0;
        this.eyeHeight = 1.74;
    }

    public Vec3 getEntityEyePos(LivingEntity target) {
        return new Vec3(target.getX(), target.getEyeY(), target.getZ());
    }
}
