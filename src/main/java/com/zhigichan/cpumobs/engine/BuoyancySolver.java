package com.zhigichan.cpumobs.engine;

import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.phys.Vec3;

public final class BuoyancySolver {

    private BuoyancySolver() {}

    public static boolean handleSurfaceGravity(ItemEntity item, boolean enableCalmBuoyancy) {
        Vec3 vel = item.getDeltaMovement();

        if (item.noPhysics) {
            if (vel.y < 0.0) {
                item.setDeltaMovement(vel.x, 0.0, vel.z);
            }
            return true;
        }

        if (enableCalmBuoyancy && item.isInWater() && vel.y > -0.15) {
            double dampedVy = Math.abs(vel.y) < 0.004 ? 0.0 : vel.y * 0.45;
            item.setDeltaMovement(vel.x * 0.92, dampedVy, vel.z * 0.92);
            return true;
        }

        return false;
    }
}
