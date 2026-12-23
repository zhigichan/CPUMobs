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
import net.minecraft.world.level.Level;
import net.minecraft.world.level.pathfinder.Path;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Collections;

@Mixin(GroundPathNavigation.class)
public abstract class GroundPathNavigationMixin extends PathNavigation {

    protected GroundPathNavigationMixin(Mob mob, Level level) {
        super(mob, level);
    }

    @Inject(
            method = "createPath(Lnet/minecraft/world/entity/Entity;I)Lnet/minecraft/world/level/pathfinder/Path;",
            at = @At("HEAD"),
            cancellable = true
    )
    private void cpumobs$groundCreatePathEntity(Entity target, int accuracy, CallbackInfoReturnable<Path> cir) {
        if (ModConfig.ENABLE_ASYNC_MOBS.get()
                && ((IParallelEntity) this.mob).cpumobs$isParallelManaged()) {
            float range = (float) this.mob.getAttributeValue(Attributes.FOLLOW_RANGE);
            BlockPos targetPos = BlockPos.containing(target.getX(), target.getY() + 0.5, target.getZ());
            Path fastPath = ParallelPathFinder.findPath(
                    this.mob,
                    this.nodeEvaluator,
                    Collections.singleton(targetPos),
                    range,
                    accuracy,
                    1.0F
            );
            cir.setReturnValue(fastPath);
        }
    }

    @Inject(
            method = "createPath(Lnet/minecraft/core/BlockPos;I)Lnet/minecraft/world/level/pathfinder/Path;",
            at = @At("HEAD"),
            cancellable = true
    )
    private void cpumobs$groundCreatePathPos(BlockPos pos, int accuracy, CallbackInfoReturnable<Path> cir) {
        if (ModConfig.ENABLE_ASYNC_MOBS.get()
                && ((IParallelEntity) this.mob).cpumobs$isParallelManaged()) {
            float range = (float) this.mob.getAttributeValue(Attributes.FOLLOW_RANGE);
            Path fastPath = ParallelPathFinder.findPath(
                    this.mob,
                    this.nodeEvaluator,
                    Collections.singleton(pos),
                    range,
                    accuracy,
                    1.0F
            );
            cir.setReturnValue(fastPath);
        }
    }
}
