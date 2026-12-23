package com.zhigichan.cpumobs.mixin;

import com.zhigichan.cpumobs.ModConfig;
import com.zhigichan.cpumobs.api.IParallelEntity;
import com.zhigichan.cpumobs.world.ParallelPathFinder;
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
import java.util.Set;

@Mixin(PathNavigation.class)
public abstract class PathNavigationMixin {

    @Shadow @Final protected Mob mob;
    @Shadow protected NodeEvaluator nodeEvaluator;
    @Shadow public abstract boolean moveTo(@Nullable Path path, double speed);

    @Unique
    private boolean cpumobs$shouldUseFastPath() {
        return (Object) this instanceof GroundPathNavigation
                && ModConfig.ENABLE_ASYNC_MOBS.get()
                && ModConfig.ENABLE_PARALLEL_PATHFINDER.get()
                && ((IParallelEntity) this.mob).cpumobs$isParallelManaged();
    }

    @Unique
    private static BlockPos cpumobs$entityTargetBlock(Entity target) {
        return BlockPos.containing(target.getX(), target.getY() + 0.5, target.getZ());
    }

    @Inject(
            method = "moveTo(Lnet/minecraft/world/entity/Entity;D)Z",
            at = @At("HEAD"),
            cancellable = true
    )
    private void cpumobs$fastMoveToEntity(Entity target, double speed, CallbackInfoReturnable<Boolean> cir) {
        if (this.cpumobs$shouldUseFastPath()) {
            float range = (float) this.mob.getAttributeValue(Attributes.FOLLOW_RANGE);
            Path fastPath = ParallelPathFinder.findPath(
                    this.mob,
                    this.nodeEvaluator,
                    Collections.singleton(cpumobs$entityTargetBlock(target)),
                    range,
                    0,
                    1.0F
            );
            cir.setReturnValue(fastPath != null && this.moveTo(fastPath, speed));
        }
    }

    @Inject(
            method = "moveTo(DDDD)Z",
            at = @At("HEAD"),
            cancellable = true
    )
    private void cpumobs$fastMoveToXYZ(double x, double y, double z, double speed, CallbackInfoReturnable<Boolean> cir) {
        if (this.cpumobs$shouldUseFastPath()) {
            float range = (float) this.mob.getAttributeValue(Attributes.FOLLOW_RANGE);
            Path fastPath = ParallelPathFinder.findPath(
                    this.mob,
                    this.nodeEvaluator,
                    Collections.singleton(BlockPos.containing(x, y, z)),
                    range,
                    0,
                    1.0F
            );
            cir.setReturnValue(fastPath != null && this.moveTo(fastPath, speed));
        }
    }

    @Inject(
            method = "createPath(Lnet/minecraft/world/entity/Entity;I)Lnet/minecraft/world/level/pathfinder/Path;",
            at = @At("HEAD"),
            cancellable = true
    )
    private void cpumobs$fastCreatePathEntity(Entity target, int accuracy, CallbackInfoReturnable<Path> cir) {
        if (this.cpumobs$shouldUseFastPath()) {
            float range = (float) this.mob.getAttributeValue(Attributes.FOLLOW_RANGE);
            Path fastPath = ParallelPathFinder.findPath(
                    this.mob,
                    this.nodeEvaluator,
                    Collections.singleton(cpumobs$entityTargetBlock(target)),
                    range,
                    accuracy,
                    1.0F
            );
            cir.setReturnValue(fastPath);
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
            float range = (float) this.mob.getAttributeValue(Attributes.FOLLOW_RANGE);
            Path fastPath = ParallelPathFinder.findPath(
                    this.mob,
                    this.nodeEvaluator,
                    targets,
                    range,
                    accuracy,
                    1.0F
            );
            cir.setReturnValue(fastPath);
        }
    }
}
