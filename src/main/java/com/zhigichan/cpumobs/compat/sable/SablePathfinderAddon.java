package com.zhigichan.cpumobs.compat.sable;

import com.zhigichan.cpumobs.compat.SableCompat;
import com.zhigichan.cpumobs.world.ParallelPathFinder;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.pathfinder.NodeEvaluator;
import net.minecraft.world.level.pathfinder.Path;

import javax.annotation.Nullable;
import java.util.Collections;
import java.util.Set;

public final class SablePathfinderAddon {

    private SablePathfinderAddon() {}

    @Nullable
    public static Path tryFindSubLevelPath(
            Mob mob,
            NodeEvaluator evaluator,
            Set<BlockPos> globalTargets,
            float followRange,
            int accuracy,
            float maxVisitedNodesMultiplier
    ) {
        if (!SableCompat.IS_LOADED || globalTargets.isEmpty()) {
            return null;
        }
        Level lvl = mob.level();
        if (lvl.isClientSide) return null;

        // Если сам моб стоит на палубе конструкции Sable — не мешаем его локальному передвижению по палубе
        if (Sable.HELPER.getTrackingSubLevel(mob) != null) {
            return null;
        }

        // Если моб на земле, а в цели прилетела локальная координата верфи Sable (30 000 000) или игрок стоит на платформе —
        // подменяем цель на реальную мировую позицию игрока, чтобы моб шёл прямо к борту платформы без лагов
        LivingEntity activeTarget = mob.getTarget();
        if (activeTarget != null && Sable.HELPER.getTrackingSubLevel(activeTarget) != null) {
            BlockPos realWorldTarget = activeTarget.blockPosition();
            return ParallelPathFinder.findPath(
                    mob,
                    evaluator,
                    Collections.singleton(realWorldTarget),
                    followRange,
                    accuracy,
                    maxVisitedNodesMultiplier
            );
        }

        for (BlockPos pos : globalTargets) {
            SubLevel sub = Sable.HELPER.getContaining(lvl, pos);
            if (sub != null) {
                BlockPos projectedWorld = BlockPos.containing(sub.logicalPose().transformPosition(pos.getCenter()));
                return ParallelPathFinder.findPath(
                        mob,
                        evaluator,
                        Collections.singleton(projectedWorld),
                        followRange,
                        accuracy,
                        maxVisitedNodesMultiplier
                );
            }
        }

        return null;
    }
}
