package com.zhigichan.cpumobs.mixin.ai;

import com.zhigichan.cpumobs.ModConfig;
import com.zhigichan.cpumobs.api.IParallelEntity;
import com.zhigichan.cpumobs.api.IPathCacheHolder;
import com.zhigichan.cpumobs.world.ParallelPathFinder;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.pathfinder.NodeEvaluator;
import net.minecraft.world.level.pathfinder.Path;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import javax.annotation.Nullable;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

@Mixin(PathNavigation.class)
public abstract class PathNavigationMixin implements IPathCacheHolder {

    @Shadow @Final protected Mob mob;
    @Shadow protected NodeEvaluator nodeEvaluator;
    @Shadow public abstract boolean moveTo(@Nullable Path path, double speed);

    @Unique private int cpumobs$cachedTargetId = -1;
    @Unique private int cpumobs$cachedExactTick = -1;
    @Unique @Nullable private Path cpumobs$cachedSemiFinalPath = null;

    @Override
    @Nullable
    public Path cpumobs$getSharedEntityPath(Entity target, int nowTick) {
        if (target.getId() != this.cpumobs$cachedTargetId) {
            return null;
        }
        if (nowTick == this.cpumobs$cachedExactTick || nowTick == this.cpumobs$cachedExactTick + 1) {
            return this.cpumobs$cachedSemiFinalPath;
        }
        return null;
    }

    @Override
    public void cpumobs$putSharedEntityPath(Entity target, int nowTick, @Nullable Path path, boolean unreachable) {
        this.cpumobs$cachedTargetId = target.getId();
        this.cpumobs$cachedExactTick = nowTick;
        this.cpumobs$cachedSemiFinalPath = path;
    }

    @Unique
    private static boolean cpumobs$isManagedOrHasParallelRider(Mob m) {
        if (((IParallelEntity) m).cpumobs$isParallelManaged()) return true;
        if (m.isVehicle()) {
            for (Entity passenger : m.getPassengers()) {
                if (((IParallelEntity) passenger).cpumobs$isParallelManaged()) {
                    return true;
                }
            }
        }
        return false;
    }

    @Unique
    private boolean cpumobs$shouldUseFastPath() {
        if (!cpumobs$isManagedOrHasParallelRider(this.mob)
                || !((Object) this instanceof GroundPathNavigation)
                || !ModConfig.ENABLE_ASYNC_MOBS.get()
                || !ModConfig.ENABLE_PARALLEL_PATHFINDER.get()) {
            return false;
        }
        Level lvl = this.mob.level();
        if (lvl.isClientSide) return false;
        MinecraftServer server = lvl.getServer();
        if (com.zhigichan.cpumobs.compat.SableCompat.IS_LOADED
                && dev.ryanhcode.sable.Sable.HELPER.getTrackingSubLevel(this.mob) != null) {
            return false;
        }
        return server != null && Thread.currentThread() != server.getRunningThread();
    }

    @Inject(method = "moveTo(Lnet/minecraft/world/entity/Entity;D)Z", at = @At("HEAD"), cancellable = true)
    private void cpumobs$fastMoveToEntity(Entity target, double speed, CallbackInfoReturnable<Boolean> cir) {
        if (this.cpumobs$shouldUseFastPath()) {
            BlockPos tPos = target.blockPosition();
            int now = this.mob.tickCount;

            Path cached = this.cpumobs$getSharedEntityPath(target, now);
            if (cached != null) {
                if (!cached.isDone()) {
                    cir.setReturnValue(this.moveTo(cached, speed));
                } else {
                    cir.setReturnValue(true);
                }
                return;
            }

            float range = (float) this.mob.getAttributeValue(Attributes.FOLLOW_RANGE);
            Path fastPath = ParallelPathFinder.findPath(
                    this.mob,
                    this.nodeEvaluator,
                    Collections.singleton(tPos),
                    range,
                    0,
                    1.0F
            );

            this.cpumobs$putSharedEntityPath(target, now, fastPath, false);
            cir.setReturnValue(fastPath != null && this.moveTo(fastPath, speed));
        }
    }

    @Inject(method = "moveTo(DDDD)Z", at = @At("HEAD"), cancellable = true)
    private void cpumobs$fastMoveToCoords(double x, double y, double z, double speed, CallbackInfoReturnable<Boolean> cir) {
        if (this.cpumobs$shouldUseFastPath()) {
            BlockPos dest = BlockPos.containing(x, y, z);
            float range = (float) this.mob.getAttributeValue(Attributes.FOLLOW_RANGE);
            Path fastPath = ParallelPathFinder.findPath(
                    this.mob,
                    this.nodeEvaluator,
                    Collections.singleton(dest),
                    range,
                    0,
                    1.0F
            );
            cir.setReturnValue(fastPath != null && this.moveTo(fastPath, speed));
        }
    }

    @Inject(
            method = "createPath(Ljava/util/Set;IZI)Lnet/minecraft/world/level/pathfinder/Path;",
            at = @At("HEAD"),
            cancellable = true
    )
    private void cpumobs$fastCreatePathSet(
            Set<BlockPos> targets,
            int regionOffset,
            boolean offsetUpward,
            int accuracy,
            CallbackInfoReturnable<Path> cir
    ) {
        if (this.cpumobs$shouldUseFastPath()) {
            Set<BlockPos> resolvedTargets = targets;
            if (offsetUpward && !targets.isEmpty()) {
                HashSet<BlockPos> lifted = new HashSet<>(targets.size());
                for (BlockPos pos : targets) {
                    lifted.add(pos.above());
                }
                resolvedTargets = lifted;
            }
            float range = (float) this.mob.getAttributeValue(Attributes.FOLLOW_RANGE);
            Path fastPath = ParallelPathFinder.findPath(
                    this.mob,
                    this.nodeEvaluator,
                    resolvedTargets,
                    range,
                    accuracy,
                    1.0F
            );
            cir.setReturnValue(fastPath);
        }
    }
}
