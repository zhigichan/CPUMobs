package com.zhigichan.cpumobs.ai.parallel.control;

import com.zhigichan.cpumobs.ai.EntityChairData;
import com.zhigichan.cpumobs.ai.parallel.core.ParallelWorldSensor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;

public class ParallelMoveControl {
    private enum Operation {
        WAIT,
        MOVE_TO,
        STRAFE,
        JUMPING
    }

    private final EntityChairData chair;
    private final ParallelJumpControl jumpControl;

    private double wantedX;
    private double wantedY;
    private double wantedZ;
    private double speedModifier;
    private float strafeForwards;
    private float strafeRight;
    private Operation operation = Operation.WAIT;

    // Точные аналоги LivingEntity.xxa и LivingEntity.zza (сохраняют инерцию стрейфа)
    private float xxa = 0.0F;
    private float zza = 0.0F;

    public ParallelMoveControl(EntityChairData chair, ParallelJumpControl jumpControl, double ignoredBaseSpeed) {
        this.chair = chair;
        this.jumpControl = jumpControl;
    }

    public boolean hasWanted() {
        return this.operation == Operation.MOVE_TO;
    }

    public void setWantedPosition(double x, double y, double z, double speed) {
        this.wantedX = x;
        this.wantedY = y;
        this.wantedZ = z;
        this.speedModifier = speed;
        if (this.operation != Operation.JUMPING) {
            this.operation = Operation.MOVE_TO;
        }
    }

    public void strafe(float forward, float strafe) {
        this.operation = Operation.STRAFE;
        this.strafeForwards = forward;
        this.strafeRight = strafe;
        this.speedModifier = 0.25;
    }

    public void tick() {
        if (this.operation == Operation.STRAFE) {
            float fwd = this.strafeForwards;
            float str = this.strafeRight;
            float len = Mth.sqrt(fwd * fwd + str * str);
            if (len < 1.0F) {
                len = 1.0F;
            }
            double stepDist = this.chair.movementSpeed * this.speedModifier;
            double normFwd = (fwd / len) * stepDist;
            double normStr = (str / len) * stepDist;

            double rad = Math.toRadians(this.chair.targetYaw);
            double sin = Math.sin(rad);
            double cos = Math.cos(rad);
            double worldStepX = normStr * cos - normFwd * sin;
            double worldStepZ = normFwd * cos + normStr * sin;

            if (!isWalkable(worldStepX, worldStepZ)) {
                this.strafeForwards = 1.0F;
                this.strafeRight = 0.0F;
            }

            this.zza = this.strafeForwards;
            this.xxa = this.strafeRight;
            this.operation = Operation.WAIT;
            applyDirectionalSpeed(this.zza, this.xxa);
        } else if (this.operation == Operation.MOVE_TO) {
            this.operation = Operation.WAIT;
            double dx = this.wantedX - this.chair.pos.x;
            double dz = this.wantedZ - this.chair.pos.z;
            double dy = this.wantedY - this.chair.pos.y;
            double distSq = dx * dx + dy * dy + dz * dz;

            if (Double.compare(distSq, 2.5000003E-7) == -1) {
                this.zza = 0.0F;
                applyResidualStrafe();
                return;
            }

            float targetYaw = (float) (Mth.atan2(dz, dx) * (180.0 / Math.PI)) - 90.0F;
            this.chair.targetYaw = rotlerp(this.chair.targetYaw, targetYaw, 90.0F);
            // Как в MoveControl.java: setSpeed ставит только zza, оставляя остаточный xxa от стрейфа!
            this.zza = 1.0F;
            applyForwardSpeed();
            applyResidualStrafe();

            int bx = Mth.floor(this.chair.pos.x);
            int by = Mth.floor(this.chair.pos.y);
            int bz = Mth.floor(this.chair.pos.z);
            BlockState blockState = ParallelWorldSensor.getBlockState(this.chair, bx, by, bz);
            VoxelShape shape = blockState.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);

            double bbWidth = this.chair.boundingBox.getXsize();
            boolean stepUpNeeded = Double.compare(dy, this.chair.stepHeight) == 1
                    && Double.compare(dx * dx + dz * dz, Math.max(1.0, bbWidth)) == -1;
            boolean partialBlockAhead = !shape.isEmpty()
                    && Double.compare(dy, 0.05) == 1
                    && Double.compare(this.chair.pos.y + 0.05, shape.max(Direction.Axis.Y) + by) == -1
                    && !blockState.is(BlockTags.DOORS)
                    && !blockState.is(BlockTags.FENCES);

            if (stepUpNeeded || partialBlockAhead) {
                this.jumpControl.jump();
                this.operation = Operation.JUMPING;
            }
        } else if (this.operation == Operation.JUMPING) {
            this.zza = 1.0F;
            applyForwardSpeed();
            applyResidualStrafe();
            if (this.chair.onGroundFlag) {
                this.operation = Operation.WAIT;
            }
        } else {
            // В оригинале MoveControl.java строка 119: в WAIT сбрасывается только zza, а xxa затухает сам!
            this.zza = 0.0F;
            applyResidualStrafe();
        }

        // Как в LivingEntity.aiStep (строка 2088): затухание входных импульсов каждый тик
        this.xxa *= 0.98F;
        this.zza *= 0.98F;
    }

    private void applyResidualStrafe() {
        if (Math.abs(this.xxa) < 1.0E-4F) {
            this.xxa = 0.0F;
            return;
        }
        applyDirectionalSpeed(0.0F, this.xxa * 0.98F);
    }

    private boolean isWalkable(double relativeStrafe, double relativeForward) {
        int bx = Mth.floor(this.chair.pos.x + relativeStrafe);
        int by = Mth.floor(this.chair.pos.y);
        int bz = Mth.floor(this.chair.pos.z + relativeForward);
        BlockState at = ParallelWorldSensor.getBlockState(this.chair, bx, by, bz);
        BlockState below = ParallelWorldSensor.getBlockState(this.chair, bx, by - 1, bz);
        return at.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).isEmpty()
                && !below.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).isEmpty();
    }

    private void applyDirectionalSpeed(float forward, float strafe) {
        double lenSq = forward * forward + strafe * strafe;
        if (lenSq < 1.0E-7) return;
        if (lenSq > 1.0) {
            double invLen = 1.0 / Math.sqrt(lenSq);
            forward *= invLen;
            strafe *= invLen;
        }

        double motionScaler;
        if (this.chair.inWaterFlag || this.chair.inLavaFlag) {
            motionScaler = 0.02 * this.speedModifier;
        } else if (this.chair.onGroundFlag) {
            double speed = this.chair.movementSpeed * this.speedModifier;
            double blockFriction = this.chair.groundFriction / 0.91;
            motionScaler = speed * (0.21600002 / (blockFriction * blockFriction * blockFriction))
                    * this.chair.blockSpeedFactor;
        } else {
            motionScaler = 0.02;
        }

        double scaledStrafe = strafe * motionScaler;
        double scaledForward = forward * motionScaler;

        double rad = Math.toRadians(this.chair.targetYaw);
        double sin = Math.sin(rad);
        double cos = Math.cos(rad);
        this.chair.velX += scaledStrafe * cos - scaledForward * sin;
        this.chair.velZ += scaledForward * cos + scaledStrafe * sin;
    }

    private void applyForwardSpeed() {
        double rad = Math.toRadians(this.chair.targetYaw);
        double dirX = -Math.sin(rad);
        double dirZ = Math.cos(rad);

        double moveFactor;
        if (this.chair.inWaterFlag || this.chair.inLavaFlag) {
            moveFactor = 0.02 * this.speedModifier;
        } else if (this.chair.onGroundFlag) {
            double effectiveSpeed = this.chair.movementSpeed * this.speedModifier * 0.49;
            double blockFriction = this.chair.groundFriction / 0.91;
            moveFactor = effectiveSpeed * (1.0 - this.chair.groundFriction)
                    * (0.21600002 / (blockFriction * blockFriction * blockFriction))
                    * this.chair.blockSpeedFactor;
        } else {
            moveFactor = 0.02 * this.speedModifier;
        }

        this.chair.velX += dirX * moveFactor;
        this.chair.velZ += dirZ * moveFactor;
    }

    private static float rotlerp(float sourceAngle, float targetAngle, float maximumChange) {
        float diff = Mth.wrapDegrees(targetAngle - sourceAngle);
        if (diff > maximumChange) diff = maximumChange;
        if (diff < -maximumChange) diff = -maximumChange;

        float res = sourceAngle + diff;
        if (res < 0.0F) res += 360.0F;
        else if (res > 360.0F) res -= 360.0F;
        return res;
    }
}
