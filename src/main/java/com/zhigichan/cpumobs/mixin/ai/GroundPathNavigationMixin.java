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
import net.minecraft.world.level.pathfinder.Path;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Collections;

@Mixin(GroundPathNavigation.class)
public abstract class GroundPathNavigationMixin extends PathNavigation {

    protected GroundPathNavigationMixin(Mob mob, Level level) {
        super(mob, level);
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
    private boolean cpumobs$isWorker() {
        if (!cpumobs$isManagedOrHasParallelRider(this.mob)
                || !ModConfig.ENABLE_ASYNC_MOBS.get()
                || !ModConfig.ENABLE_PARALLEL_PATHFINDER.get()) {
            return false;
        }
        Level lvl = this.mob.level();
        if (lvl.isClientSide) return false;
        MinecraftServer server = lvl.getServer();
        return server != null && Thread.currentThread() != server.getRunningThread();
    }

    @Inject(method = "createPath(Lnet/minecraft/core/BlockPos;I)Lnet/minecraft/world/level/pathfinder/Path;", at = @At("HEAD"), cancellable = true)
    private void cpumobs$groundCreatePathBlock(BlockPos pos, int accuracy, CallbackInfoReturnable<Path> cir) {
        if (this.cpumobs$isWorker()) {
            float range = (float) this.mob.getAttributeValue(Attributes.FOLLOW_RANGE);
            Path path = ParallelPathFinder.findPath(this.mob, this.nodeEvaluator, Collections.singleton(pos), range, accuracy, 1.0F);
            cir.setReturnValue(path);
        }
    }

    @Inject(method = "createPath(Lnet/minecraft/world/entity/Entity;I)Lnet/minecraft/world/level/pathfinder/Path;", at = @At("HEAD"), cancellable = true)
    private void cpumobs$groundCreatePathEntity(Entity entity, int accuracy, CallbackInfoReturnable<Path> cir) {
        if (this.cpumobs$isWorker()) {
            BlockPos tPos = entity.blockPosition();
            int now = this.mob.tickCount;
            IPathCacheHolder holder = (IPathCacheHolder) this;

            Path cached = holder.cpumobs$getSharedEntityPath(entity, now);
            if (cached != null) {
               cir.setReturnValue(cached);
                return;
            }

            float range = (float) this.mob.getAttributeValue(Attributes.FOLLOW_RANGE);
            Path path = ParallelPathFinder.findPath(this.mob, this.nodeEvaluator, Collections.singleton(tPos), range, accuracy, 1.0F);

            boolean unreachable = path != null && !path.getTarget().equals(tPos);
            holder.cpumobs$putSharedEntityPath(entity, now, path, unreachable);
            cir.setReturnValue(path);
        }
    }
}
