package com.zhigichan.cpumobs.parallel.control;

import com.zhigichan.cpumobs.engine.EntityChairData;
import net.minecraft.util.Mth;

public class ParallelLookControl {
    private final EntityChairData chair;
    private float yMaxRotSpeed;
    private float xMaxRotAngle;
    private int lookAtCooldown;
    private double wantedX;
    private double wantedY;
    private double wantedZ;

    private double lastX;
    private double lastZ;
    private boolean hasLastPos = false;

    public boolean isLooking() { return this.lookAtCooldown > 0; }
    public double getWantedX() { return this.wantedX; }
    public double getWantedY() { return this.wantedY; }
    public double getWantedZ() { return this.wantedZ; }


    public ParallelLookControl(EntityChairData chair) {
        this.chair = chair;
    }

    public void setLookAt(double x, double y, double z, float deltaYaw, float deltaPitch) {
        this.wantedX = x;
        this.wantedY = y;
        this.wantedZ = z;
        this.yMaxRotSpeed = deltaYaw;
        this.xMaxRotAngle = deltaPitch;
        this.lookAtCooldown = 2;
    }

    public void tick(boolean isNavigationDone, double eyeHeight) {
        this.chair.targetPitch = 0.0F;

        if (this.lookAtCooldown > 0) {
            this.lookAtCooldown--;

            double dx = this.wantedX - this.chair.pos.x;
            double dz = this.wantedZ - this.chair.pos.z;
            if (Math.abs(dz) > 1.0E-5 || Math.abs(dx) > 1.0E-5) {
                float wantedYaw = (float) (Mth.atan2(dz, dx) * (180.0 / Math.PI)) - 90.0F;
                this.chair.headYaw = rotateTowards(this.chair.headYaw, wantedYaw, this.yMaxRotSpeed);
            }

            double dy = this.wantedY - (this.chair.pos.y + eyeHeight);
            double distXZ = Math.sqrt(dx * dx + dz * dz);
            if (Math.abs(dy) > 1.0E-5 || Math.abs(distXZ) > 1.0E-5) {
                float wantedPitch = (float) (-(Mth.atan2(dy, distXZ) * (180.0 / Math.PI)));
                this.chair.targetPitch = rotateTowards(this.chair.targetPitch, wantedPitch, this.xMaxRotAngle);
            }
        } else {
            // Когда ни на кого не смотрим — голова плавно возвращается к направлению тела (targetYaw)
            this.chair.headYaw = rotateTowards(this.chair.headYaw, this.chair.targetYaw, 10.0F);
        }

        // Если крипер стоит на месте и хочет посмотреть за спину (> 75°) — плавно доворачиваем весь корпус (targetYaw)
        if (isNavigationDone) {
            float diff = Mth.wrapDegrees(this.chair.headYaw - this.chair.targetYaw);
            if (Math.abs(diff) > 75.0F) {
                this.chair.targetYaw = rotateTowards(this.chair.targetYaw, this.chair.headYaw, 10.0F);
            }
        }

        // Жёсткий ограничитель шеи: голова никогда не повернётся больше чем на ±75° от угла корпуса (targetYaw)
        this.chair.headYaw = Mth.rotateIfNecessary(this.chair.headYaw, this.chair.targetYaw, 75.0F);
        this.chair.bodyYaw = this.chair.targetYaw;
    }

    private static float rotateTowards(float from, float to, float maxDelta) {
        float diff = Mth.degreesDifference(from, to);
        float clamped = Mth.clamp(diff, -maxDelta, maxDelta);
        return from + clamped;
    }
}
