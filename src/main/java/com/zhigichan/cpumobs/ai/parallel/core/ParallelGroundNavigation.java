package com.zhigichan.cpumobs.ai.parallel.core;

import com.zhigichan.cpumobs.ai.EntityChairData;
import com.zhigichan.cpumobs.ai.parallel.control.ParallelJumpControl;
import com.zhigichan.cpumobs.ai.parallel.control.ParallelLookControl;
import com.zhigichan.cpumobs.ai.parallel.control.ParallelMoveControl;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.phys.Vec3;
import com.zhigichan.cpumobs.ModConfig;


import javax.annotation.Nullable;

public class ParallelGroundNavigation {
    private static final int MAX_TIME_RECOMPUTE = 20;
    private static final int STUCK_CHECK_INTERVAL = 100;

    private final EntityChairData chair;
    private final double baseMovementSpeed;
    public final ParallelJumpControl jumpControl;
    public final ParallelMoveControl moveControl;
    public final ParallelLookControl lookControl;

    @Nullable
    private ParallelPath path;
    private double speedModifier = 1.0;
    private boolean canFloat = true;

    private int tick = 0;
    private int lastStuckCheck = 0;
    private Vec3 lastStuckCheckPos = Vec3.ZERO;
    private int timeoutCachedX = Integer.MIN_VALUE;
    private int timeoutCachedY = Integer.MIN_VALUE;
    private int timeoutCachedZ = Integer.MIN_VALUE;
    private int timeoutTimer = 0;
    private double timeoutLimit = 0.0;
    private boolean isStuck = false;

    private boolean hasDelayedRecomputation = false;
    private int timeLastRecompute = -100;
    @Nullable
    private BlockPos targetPos;
    private int reachRange = 1;
    @Nullable
    private BlockPos failedTargetPos;
    private int failedTargetTick = -100;

    public ParallelGroundNavigation(EntityChairData chair, double baseMovementSpeed) {
        this.chair = chair;
        this.baseMovementSpeed = baseMovementSpeed;
        this.jumpControl = new ParallelJumpControl(chair);
        this.moveControl = new ParallelMoveControl(chair, this.jumpControl, baseMovementSpeed);
        this.lookControl = new ParallelLookControl(chair);
    }

    public void setCanFloat(boolean canFloat) {
        this.canFloat = canFloat;
    }

    public boolean canFloat() {
        return this.canFloat;
    }

    public void setSpeedModifier(double speedModifier) {
        this.speedModifier = speedModifier;
    }

    public boolean isDone() {
        return this.path == null || this.path.isDone();
    }

    public void stop() {
        this.path = null;
        this.targetPos = null;
    }

    @Nullable
    public ParallelPathfinder.PathNode getEndNode() {
        return this.path != null ? this.path.getEndNode() : null;
    }

    public boolean hasPath() {
        return this.path != null;
    }

    @Nullable
    public ParallelPath getCurrentPath() {
        return this.path;
    }

    public boolean isStuck() {
        return this.isStuck;
    }


    @Nullable
    public ParallelPath createPath(double x, double y, double z, int accuracy) {
        return createPath(x, y, z, accuracy, 1024);
    }

    @Nullable
    public ParallelPath createPath(double x, double y, double z, int accuracy, int maxNodes) {
        if (Double.compare(this.chair.pos.y, this.chair.minBuildHeight) < 0) {
            return null;
        }

        BlockPos target = BlockPos.containing(x, y, z);
        if (this.path != null && !this.path.isDone() && target.equals(this.targetPos)) {
            return this.path;
        }

        if (target.equals(this.failedTargetPos)) {
            if (!ModConfig.RETRY_NULL_PATH.get()) {
                return null;
            }
            if (Integer.compare(this.tick - this.failedTargetTick, MAX_TIME_RECOMPUTE) < 0) {
                return null;
            }
        }

        ParallelPath found = ParallelPathfinder.findPath(this.chair, x, y, z, accuracy, this.canFloat, maxNodes);
        if (found == null || found.getNodeCount() == 0) {
            if (ModConfig.RETRY_NULL_PATH.get() && !target.equals(this.failedTargetPos)) {
                this.failedTargetPos = target;
                this.failedTargetTick = this.tick;
            } else {
                this.failedTargetPos = null;
                this.targetPos = null;
            }
            return null;
        }

        this.failedTargetPos = null;
        ParallelPathfinder.PathNode last = found.getEndNode();
        if (last != null) {
            this.targetPos = new BlockPos(last.x, last.y, last.z);
        }
        this.reachRange = accuracy;
        resetStuckTimeout();
        return found;
    }

    public boolean moveTo(double x, double y, double z, double speed) {
        return moveTo(createPath(x, y, z, 1, 1024), speed);
    }

    public boolean moveTo(double x, double y, double z, double speed, int maxNodes) {
        return moveTo(createPath(x, y, z, 1, maxNodes), speed);
    }

    public boolean moveTo(@Nullable ParallelPath newPath, double speed) {
        if (newPath == null || newPath.getNodeCount() == 0) {
            this.path = null;
            return false;
        }

        if (!newPath.sameAs(this.path)) {
            this.path = newPath;
            if (this.path.getNodeCount() > 1) {
                ParallelPathfinder.PathNode first = this.path.getNode(0);
                int mobBx = Mth.floor(this.chair.pos.x);
                int mobBz = Mth.floor(this.chair.pos.z);
                if (first.x == mobBx && first.z == mobBz && Math.abs(first.y - Mth.floor(this.chair.pos.y)) <= 1) {
                    this.path.setNextNodeIndex(1);
                }
            }
        }

        if (isDone()) {
            return false;
        }

        this.speedModifier = speed;
        this.lastStuckCheck = this.tick;
        this.lastStuckCheckPos = getTempMobPos();
        return true;
    }

    public void recomputePath() {
        if (this.tick - this.timeLastRecompute > MAX_TIME_RECOMPUTE) {
            if (this.targetPos != null) {
                this.path = null;
                this.path = createPath(this.targetPos.getX() + 0.5, this.targetPos.getY(), this.targetPos.getZ() + 0.5, this.reachRange);
                this.timeLastRecompute = this.tick;
                this.hasDelayedRecomputation = false;
            }
        } else {
            this.hasDelayedRecomputation = true;
        }
    }

    public void tick() {
        this.tick++;
        if (this.hasDelayedRecomputation) {
            recomputePath();
        }

        if (!isDone() && this.path != null) {
            if (canUpdatePath()) {
                followThePath();
            } else if (!isDone()) {
                Vec3 mobPos = getTempMobPos();
                Vec3 nextPos = this.path.getNextEntityPos(this.chair);
                if (mobPos.y > nextPos.y && !this.chair.onGroundFlag
                        && Mth.floor(mobPos.x) == Mth.floor(nextPos.x)
                        && Mth.floor(mobPos.z) == Mth.floor(nextPos.z)) {
                    this.path.advance();
                }
            }

            if (!isDone()) {
                Vec3 nextPos = this.path.getNextEntityPos(this.chair);
                double groundY = getGroundY(nextPos);
                this.moveControl.setWantedPosition(nextPos.x, groundY, nextPos.z, this.speedModifier);
            }
        }

        this.moveControl.tick();
        this.lookControl.tick(isDone(), this.chair.eyeHeight);
        this.jumpControl.tick();
    }

    private void followThePath() {
        if (this.path == null) return;
        Vec3 mobPos = getTempMobPos();
        double bbWidth = this.chair.boundingBox.getXsize();
        float maxDistToWaypoint = bbWidth > 0.75F ? (float) (bbWidth / 2.0) : (float) (0.75 - bbWidth / 2.0);

        ParallelPathfinder.PathNode nextNode = this.path.getNextNode();
        double offset = ((int) (bbWidth + 1.0)) * 0.5;
        double dx = Math.abs(this.chair.pos.x - (nextNode.x + offset));
        double dy = Math.abs(this.chair.pos.y - nextNode.y);
        double dz = Math.abs(this.chair.pos.z - (nextNode.z + offset));

        boolean reached = dx <= maxDistToWaypoint && dz <= maxDistToWaypoint && dy < 1.0;
        if (reached || (canCutCorner(nextNode.type) && shouldTargetNextNodeInDirection(mobPos))) {
            this.path.advance();
        }

        doStuckDetection(mobPos);
    }

    private boolean shouldTargetNextNodeInDirection(Vec3 mobPos) {
        if (this.path == null || this.path.getNextNodeIndex() + 1 >= this.path.getNodeCount()) {
            return false;
        }
        ParallelPathfinder.PathNode next = this.path.getNextNode();
        Vec3 nextCenter = new Vec3(next.x + 0.5, next.y, next.z + 0.5);
        if (!mobPos.closerThan(nextCenter, 2.0)) {
            return false;
        }
        ParallelPathfinder.PathNode after = this.path.getNode(this.path.getNextNodeIndex() + 1);
        Vec3 afterCenter = new Vec3(after.x + 0.5, after.y, after.z + 0.5);
        Vec3 toNext = nextCenter.subtract(mobPos);
        Vec3 toAfter = afterCenter.subtract(mobPos);
        double d0 = toNext.lengthSqr();
        double d1 = toAfter.lengthSqr();
        if (d1 >= d0 && d0 >= 0.5) {
            return false;
        }
        return toAfter.normalize().dot(toNext.normalize()) < 0.0;
    }

    private void doStuckDetection(Vec3 mobPos) {
        if (this.path == null) return;
        double effectiveSpeed = this.baseMovementSpeed * this.speedModifier;
        if (this.tick - this.lastStuckCheck > STUCK_CHECK_INTERVAL) {
            double f = effectiveSpeed >= 1.0 ? effectiveSpeed : effectiveSpeed * effectiveSpeed;
            double threshold = f * 100.0 * 0.25;
            if (mobPos.distanceToSqr(this.lastStuckCheckPos) < threshold * threshold) {
                this.isStuck = true;
                stop();
            } else {
                this.isStuck = false;
            }
            this.lastStuckCheck = this.tick;
            this.lastStuckCheckPos = mobPos;
        }

        if (!isDone()) {
            ParallelPathfinder.PathNode next = this.path.getNextNode();
            if (next.x == this.timeoutCachedX && next.y == this.timeoutCachedY && next.z == this.timeoutCachedZ) {
                this.timeoutTimer++;
            } else {
                this.timeoutCachedX = next.x;
                this.timeoutCachedY = next.y;
                this.timeoutCachedZ = next.z;
                this.timeoutTimer = 0;
                double dist = mobPos.distanceTo(new Vec3(next.x + 0.5, next.y, next.z + 0.5));
                this.timeoutLimit = effectiveSpeed > 0.0 ? (dist / effectiveSpeed) * 20.0 : 0.0;
            }

            if (this.timeoutLimit > 0.0 && this.timeoutTimer > this.timeoutLimit * 3.0) {
                resetStuckTimeout();
                stop();
            }
        }
    }

    private void resetStuckTimeout() {
        this.timeoutCachedX = Integer.MIN_VALUE;
        this.timeoutCachedY = Integer.MIN_VALUE;
        this.timeoutCachedZ = Integer.MIN_VALUE;
        this.timeoutTimer = 0;
        this.timeoutLimit = 0.0;
        this.isStuck = false;
    }

    public void setLookAt(double targetX, double targetY, double targetZ, float maxYawChange) {
        this.lookControl.setLookAt(targetX, targetY, targetZ, maxYawChange, 40.0F);
    }
    private boolean canUpdatePath() {
        return this.chair.onGroundFlag || ParallelWorldSensor.isInWater(this.chair) || ParallelWorldSensor.isInLava(this.chair);
    }
    private Vec3 getTempMobPos() {
        return new Vec3(this.chair.pos.x, getSurfaceY(), this.chair.pos.z);
    }
    private int getSurfaceY() {
        if (ParallelWorldSensor.isInWater(this.chair) && this.canFloat) {
            int y = Mth.floor(this.chair.pos.y);
            int bx = Mth.floor(this.chair.pos.x);
            int bz = Mth.floor(this.chair.pos.z);
            int steps = 0;
            while (ParallelWorldSensor.getBlockState(this.chair, bx, y, bz).is(Blocks.WATER)) {
                y++;
                if (++steps > 16) {
                    return Mth.floor(this.chair.pos.y);
                }
            }
            return y;
        }
        return Mth.floor(this.chair.pos.y + 0.5);
    }
    private double getGroundY(Vec3 pos) {
        int bx = Mth.floor(pos.x);
        int by = Mth.floor(pos.y);
        int bz = Mth.floor(pos.z);
        if (ParallelWorldSensor.getBlockState(this.chair, bx, by - 1, bz).isAir()) {
            return pos.y;
        }
        return ParallelWorldSensor.getFloorLevel(this.chair, bx, by, bz);
    }
    private boolean canCutCorner(PathType type) {
        return type != PathType.DANGER_FIRE && type != PathType.DANGER_OTHER && type != PathType.WALKABLE_DOOR;
    }
}