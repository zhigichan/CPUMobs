package com.zhigichan.cpumobs.ai;

import com.zhigichan.cpumobs.ai.parallel.brain.ParallelCreeperBrain;
import com.zhigichan.cpumobs.ai.parallel.core.ParallelWorldCache;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.concurrent.ThreadLocalRandom;

public class EntityChairData {
    public float stepHeight = 0.6F;
    public double eyeHeight = 1.445;

    public volatile double movementSpeed;
    public VoxelShape[] shapeGrid;
    public int gridMinX, gridMinY, gridMinZ;
    public int gridSizeX, gridSizeY, gridSizeZ;
    public boolean wasStationary = true;
    public volatile boolean hasActiveEffects = false;
    public volatile boolean tickEffectsPending = false;

    public int aliveTicks = 0;
    public long gridKey = Long.MIN_VALUE;

    public volatile ParallelWorldCache.DimensionCache worldCache;

    // Параметры физики (по умолчанию для живых существ; для TNT задаются при посадке на стул)
    public double gravity = 0.08;
    public double airDrag = 0.98;
    public double groundFriction = 0.546;
    public double airFriction = 0.91;
    public double bounceFactor = 0.0;

    public double blockSpeedFactor = 1.0;

    public final int entityId;
    public int seatIndex = 0;
    public volatile Vec3 pos;
    public volatile AABB boundingBox;

    public volatile int minBuildHeight = -64;
    public volatile int maxBuildHeight = 320;

    public int cachedBlockX = Integer.MIN_VALUE;
    public int cachedBlockY = Integer.MIN_VALUE;
    public int cachedBlockZ = Integer.MIN_VALUE;

    public double velX = 0.0;
    public double velY = 0.0;
    public double velZ = 0.0;
    public volatile Vec3 nextPos;

    public Vec3 lastSyncedPos;
    public volatile boolean needsPosSync = true;

    public volatile double knockbackX = 0.0;
    public volatile double knockbackY = 0.0;
    public volatile double knockbackZ = 0.0;

    public volatile int aggroTargetId = -1;
    public int attackCooldown = 0;
    public volatile int attackTargetReadyId = -1;

    public int actionTimer;
    public int directionChangeTimer;
    public volatile float targetYaw = 0.0F;
    public volatile float targetPitch = 0.0F;
    public volatile float headYaw = 0.0F;
    public volatile float bodyYaw = 0.0F;

    public boolean onGroundFlag = true;
    public boolean hitWallFlag = false;
    public volatile boolean isDead = false;
    public boolean inWaterFlag = false;
    public boolean inLavaFlag = false;

    public volatile boolean isColliding = false;
    public volatile int collidedWithId = -1;

    public volatile ParallelCreeperBrain creeperBrain;
    public volatile com.zhigichan.cpumobs.ai.parallel.brain.ParallelZombieBrain zombieBrain;
    public volatile com.zhigichan.cpumobs.ai.parallel.brain.ParallelSkeletonBrain skeletonBrain;

    public volatile float pendingExplosionDamage = 0.0F;
    public volatile int lastExplosionSourceId = -1;

    public boolean isTnt = false;
    public volatile int tntFuse = 80;
    public volatile boolean tntExplodePending = false;
    public boolean resetFallDistanceFlag = false;

    public int ambientSoundTime = -80;
    public volatile boolean ambientSoundPending = false;
    public float moveDist = 0.0F;
    public float nextStep = 1.0F;
    public volatile boolean stepSoundPending = false;

    public EntityChairData(int entityId, Vec3 pos, AABB boundingBox) {
        this.entityId = entityId;
        this.pos = pos;
        this.nextPos = pos;
        this.lastSyncedPos = pos;
        this.boundingBox = boundingBox;

        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        this.targetYaw = rnd.nextFloat(0.0F, 360.0F);
    }
}
