package com.zhigichan.cpumobs.parallel.brain;

import com.zhigichan.cpumobs.engine.EntityChairData;
import com.zhigichan.cpumobs.engine.PlayerSnapshot;
import com.zhigichan.cpumobs.parallel.core.ParallelGroundNavigation;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.concurrent.ThreadLocalRandom;

public class ParallelMobContext {
    public float fallDistance = 0.0F;
    public int remainingFireTicks = 0;
    public int ticksFrozen = 0;
    public int airSupply = 300;
    public int lavaHurtCooldown = 0;
    public int inWallCooldown = 0;
    public volatile boolean isOnFire = false;
    public boolean inWaterOrSnow = false;

    public volatile float pendingDamageAmount = 0.0F;
    public volatile int pendingDamageType = 0;
    public volatile boolean extinguishSoundPending = false;
    public volatile boolean despawnPending = false;

    public final EntityChairData chair;
    public final ParallelGroundNavigation navigation;

    public double followRange = 16.0;
    public double eyeHeight = 1.445;

    @Nullable
    public PlayerSnapshot.Entry targetPlayer = null;
    public volatile int targetEntityId = -1;
    public int localTick = 0;
    public int noActionTime = 0;

    public volatile int lastHurtByPlayerId = -1;
    public volatile int lastHurtByTimestamp = 0;

    public ParallelMobContext(EntityChairData chair, double baseMovementSpeed) {
        this.chair = chair;
        this.eyeHeight = 1.74;
        chair.eyeHeight = 1.74;
        this.navigation = new ParallelGroundNavigation(chair, baseMovementSpeed);
        this.localTick = ThreadLocalRandom.current().nextInt(120);
    }

    public void onLanded(float fallDistance) {
    }

    public Vec3 getEyePosition() {
        return new Vec3(chair.pos.x, chair.pos.y + eyeHeight, chair.pos.z);
    }

    public Vec3 getTargetEyePosition(PlayerSnapshot.Entry target) {
        return new Vec3(target.pos.x, target.pos.y + 1.62, target.pos.z);
    }

    public boolean isWithinMeleeAttackRange(PlayerSnapshot.Entry target) {
        return chair.boundingBox.inflate(0.8, 0.0, 0.8).intersects(target.boundingBox);
    }
}
