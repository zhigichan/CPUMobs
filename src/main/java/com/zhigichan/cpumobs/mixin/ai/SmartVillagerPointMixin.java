package com.zhigichan.cpumobs.mixin.ai;

import com.zhigichan.cpumobs.ModConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.behavior.BehaviorUtils;
import net.minecraft.world.entity.ai.behavior.BlockPosTracker;
import net.minecraft.world.entity.ai.behavior.PositionTracker;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Optional;

@Mixin(BehaviorUtils.class)
public abstract class SmartVillagerPointMixin {

    @Inject(
            method = "setWalkAndLookTargetMemories(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/ai/behavior/PositionTracker;FI)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private static void cpumobs$smartVillagerJobPoint(
            LivingEntity entity,
            PositionTracker targetTracker,
            float speed,
            int closeEnoughDist,
            CallbackInfo ci
    ) {
        if (!ModConfig.SERVER_SPEC.isLoaded() || !ModConfig.SMART_VILLAGER_POINT.get()) return;
        if (!(entity instanceof Villager villager)) return;

        BlockPos targetPos = targetTracker.currentBlockPosition();
        if (!cpumobs$isJobTarget(villager, targetPos)) return;

        BlockPos smartSpot = cpumobs$findBestStandSpot(villager.level(), villager.blockPosition(), targetPos);
        if (smartSpot != null) {
            villager.getBrain().setMemory(MemoryModuleType.LOOK_TARGET, new BlockPosTracker(targetPos));
            villager.getBrain().setMemory(MemoryModuleType.WALK_TARGET, new WalkTarget(smartSpot, speed, 0));
            ci.cancel();
        }
    }

    @Unique
    private static boolean cpumobs$isJobTarget(Villager villager, BlockPos targetPos) {
        Optional<GlobalPos> job = villager.getBrain().getMemory(MemoryModuleType.JOB_SITE);
        if (job.isPresent() && job.get().dimension() == villager.level().dimension() && job.get().pos().equals(targetPos)) {
            return true;
        }
        Optional<GlobalPos> potentialJob = villager.getBrain().getMemory(MemoryModuleType.POTENTIAL_JOB_SITE);
        return potentialJob.isPresent()
                && potentialJob.get().dimension() == villager.level().dimension()
                && potentialJob.get().pos().equals(targetPos);
    }

    @Unique
    private static BlockPos cpumobs$findBestStandSpot(Level level, BlockPos villagerPos, BlockPos jobPos) {
        BlockPos bestPos = null;
        double bestDistSq = Double.MAX_VALUE;

        for (Direction dir : Direction.Plane.HORIZONTAL) {
            BlockPos side = jobPos.relative(dir);
            if (cpumobs$canStandAt(level, side)) {
                double distSq = side.distSqr(villagerPos);
                if (distSq < bestDistSq) {
                    bestDistSq = distSq;
                    bestPos = side;
                }
            }
        }
        return bestPos;
    }

    @Unique
    private static boolean cpumobs$canStandAt(Level level, BlockPos pos) {
        if (!level.getBlockState(pos).getCollisionShape(level, pos).isEmpty()) return false;
        if (!level.getBlockState(pos.above()).getCollisionShape(level, pos.above()).isEmpty()) return false;
        BlockPos below = pos.below();
        return !level.getBlockState(below).getCollisionShape(level, below).isEmpty();
    }
}
