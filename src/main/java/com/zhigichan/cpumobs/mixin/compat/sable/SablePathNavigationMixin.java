package com.zhigichan.cpumobs.mixin.compat.sable;

import com.zhigichan.cpumobs.ModConfig;
import com.zhigichan.cpumobs.api.IPathCacheHolder;
import com.zhigichan.cpumobs.compat.SableCompat;
import com.zhigichan.cpumobs.compat.sable.SablePathfinderAddon;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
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

@Mixin(value = PathNavigation.class, priority = 900)
public abstract class SablePathNavigationMixin {

    @Shadow @Final protected Mob mob;
    @Shadow protected NodeEvaluator nodeEvaluator;
    @Shadow public abstract boolean moveTo(@Nullable Path path, double speed);

    @Unique
    private static boolean cpumobs$isGroundNav(Object nav) {
        return nav instanceof GroundPathNavigation;
    }

    @Unique
    private boolean cpumobs$skipSablePath() {
        return !SableCompat.IS_LOADED
                || !ModConfig.isSablePathfinderFixEnabled()
                || !cpumobs$isGroundNav(this)
                || !ModConfig.ENABLE_ASYNC_MOBS.get()
                || !ModConfig.ENABLE_PARALLEL_PATHFINDER.get()
                || this.mob.level().isClientSide;
    }


    @Inject(method = "moveTo(Lnet/minecraft/world/entity/Entity;D)Z", at = @At("HEAD"), cancellable = true)
    private void cpumobs$sableMoveToEntity(Entity target, double speed, CallbackInfoReturnable<Boolean> cir) {
        if (this.cpumobs$skipSablePath()) return;
        BlockPos tPos = target.blockPosition();
        int now = this.mob.tickCount;
        IPathCacheHolder holder = (IPathCacheHolder) this;
        Path cached = holder.cpumobs$getSharedEntityPath(target, now);
        if (cached != null) {
            cir.setReturnValue(cached.isDone() || this.moveTo(cached, speed));
            return;
        }
        float range = (float) this.mob.getAttributeValue(Attributes.FOLLOW_RANGE);
        Path sablePath = SablePathfinderAddon.tryFindSubLevelPath(this.mob, this.nodeEvaluator, Collections.singleton(tPos), range, 0, 1.0F);
        if (sablePath != null) {
            holder.cpumobs$putSharedEntityPath(target, now, sablePath, false);
            cir.setReturnValue(this.moveTo(sablePath, speed));
        }
    }

    @Inject(method = "moveTo(DDDD)Z", at = @At("HEAD"), cancellable = true)
    private void cpumobs$sableMoveToCoords(double x, double y, double z, double speed, CallbackInfoReturnable<Boolean> cir) {
        if (this.cpumobs$skipSablePath()) return;
        BlockPos dest = BlockPos.containing(x, y, z);
        float range = (float) this.mob.getAttributeValue(Attributes.FOLLOW_RANGE);
        Path sablePath = SablePathfinderAddon.tryFindSubLevelPath(this.mob, this.nodeEvaluator, Collections.singleton(dest), range, 0, 1.0F);
        if (sablePath != null) {
            cir.setReturnValue(this.moveTo(sablePath, speed));
        }
    }

    @Inject(method = "createPath(Lnet/minecraft/core/BlockPos;I)Lnet/minecraft/world/level/pathfinder/Path;", at = @At("HEAD"), cancellable = true)
    private void cpumobs$sableCreatePathBlockPos(BlockPos pos, int accuracy, CallbackInfoReturnable<Path> cir) {
        if (this.cpumobs$skipSablePath()) return;
        float range = (float) this.mob.getAttributeValue(Attributes.FOLLOW_RANGE);
        Path sablePath = SablePathfinderAddon.tryFindSubLevelPath(this.mob, this.nodeEvaluator, Collections.singleton(pos), range, accuracy, 1.0F);
        if (sablePath != null) {
            cir.setReturnValue(sablePath);
        }
    }

    @Inject(method = "createPath(Ljava/util/Set;IZI)Lnet/minecraft/world/level/pathfinder/Path;", at = @At("HEAD"), cancellable = true)
    private void cpumobs$sableCreatePathSet(Set<BlockPos> targets, int regionOffset, boolean offsetUpward, int accuracy, CallbackInfoReturnable<Path> cir) {
        if (this.cpumobs$skipSablePath()) return;
        Set<BlockPos> resolvedTargets = targets;
        if (offsetUpward && !targets.isEmpty()) {
            HashSet<BlockPos> lifted = new HashSet<>(targets.size());
            for (BlockPos pos : targets) {
                lifted.add(pos.above());
            }
            resolvedTargets = lifted;
        }
        float range = (float) this.mob.getAttributeValue(Attributes.FOLLOW_RANGE);
        Path sablePath = SablePathfinderAddon.tryFindSubLevelPath(this.mob, this.nodeEvaluator, resolvedTargets, range, accuracy, 1.0F);
        if (sablePath != null) {
            cir.setReturnValue(sablePath);
        }
    }
}
