package com.zhigichan.cpumobs.compat;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.phys.Vec3;

public final class CompatBridge {

    private CompatBridge() {}

    public static boolean needsMainThreadPhysics(Entity entity) {
        return com.zhigichan.cpumobs.ModConfig.FORCE_MAIN_THREAD_PHYSICS.get();
    }

    public static boolean isTrackingSubLevel(Entity entity) {
        return SableCompat.IS_LOADED && SableCompat.isTrackingSubLevel(entity);
    }

    public static void stepMainThreadPhysics(Entity entity) {
        entity.setOldPosAndRot();
        if (entity instanceof LivingEntity living) {
            living.travel(new Vec3(living.xxa, living.yya, living.zza));
        } else {
            entity.move(MoverType.SELF, entity.getDeltaMovement());
        }
    }

    public static boolean isOnMovingContraption(Entity entity) {
        return CreateCompat.isOnMovingContraption(entity);
    }

    public static boolean shouldBypassTravelThrottle(Entity entity) {
        return SableCompat.getActiveSubLevel(entity) != null;
    }

    public static void clearAll() {
        CreateCompat.clear();
    }
}
