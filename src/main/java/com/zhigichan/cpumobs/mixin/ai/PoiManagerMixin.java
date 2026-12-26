package com.zhigichan.cpumobs.mixin.ai;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.datafixers.util.Pair;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.ai.village.poi.PoiType;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.spongepowered.asm.mixin.Mixin;

import java.util.List;
import java.util.Optional;
import java.util.function.BiPredicate;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.stream.Stream;

@Mixin(PoiManager.class)
public abstract class PoiManagerMixin {

    @WrapMethod(method = "add")
    private synchronized void cpumobs$wrapAdd(BlockPos pos, Holder<PoiType> type, Operation<Void> original) {
        original.call(pos, type);
    }

    @WrapMethod(method = "remove")
    private synchronized void cpumobs$wrapRemove(BlockPos pos, Operation<Void> original) {
        original.call(pos);
    }

    @WrapMethod(method = "release")
    private synchronized boolean cpumobs$wrapRelease(BlockPos pos, Operation<Boolean> original) {
        return original.call(pos);
    }

    @WrapMethod(method = "exists")
    private synchronized boolean cpumobs$wrapExists(BlockPos pos, Predicate<Holder<PoiType>> typePredicate, Operation<Boolean> original) {
        return original.call(pos, typePredicate);
    }

    @WrapMethod(method = "getType")
    private synchronized Optional<Holder<PoiType>> cpumobs$wrapGetType(BlockPos pos, Operation<Optional<Holder<PoiType>>> original) {
        return original.call(pos);
    }

    @WrapMethod(method = "sectionsToVillage")
    private synchronized int cpumobs$wrapSectionsToVillage(SectionPos sectionPos, Operation<Integer> original) {
        return original.call(sectionPos);
    }

    @WrapMethod(method = "tick")
    private synchronized void cpumobs$wrapTick(BooleanSupplier aheadOfTime, Operation<Void> original) {
        original.call(aheadOfTime);
    }

    @WrapMethod(method = "checkConsistencyWithBlocks")
    private synchronized void cpumobs$wrapCheckConsistency(SectionPos sectionPos, LevelChunkSection section, Operation<Void> original) {
        original.call(sectionPos, section);
    }

    @WrapMethod(method = "take")
    private synchronized Optional<BlockPos> cpumobs$wrapTake(
            Predicate<Holder<PoiType>> typePredicate,
            BiPredicate<Holder<PoiType>, BlockPos> combinedTypePosPredicate,
            BlockPos pos, int distance,
            Operation<Optional<BlockPos>> original
    ) {
        return original.call(typePredicate, combinedTypePosPredicate, pos, distance);
    }

    @WrapMethod(method = "getRandom")
    private synchronized Optional<BlockPos> cpumobs$wrapGetRandom(
            Predicate<Holder<PoiType>> typePredicate,
            Predicate<BlockPos> posPredicate,
            PoiManager.Occupancy status,
            BlockPos pos, int distance, RandomSource random,
            Operation<Optional<BlockPos>> original
    ) {
        return original.call(typePredicate, posPredicate, status, pos, distance, random);
    }

    @WrapMethod(method = "findAllWithType")
    private synchronized Stream<Pair<Holder<PoiType>, BlockPos>> cpumobs$wrapFindAllWithType(
            Predicate<Holder<PoiType>> typePredicate,
            Predicate<BlockPos> posPredicate,
            BlockPos pos, int distance, PoiManager.Occupancy status,
            Operation<Stream<Pair<Holder<PoiType>, BlockPos>>> original
    ) {
        List<Pair<Holder<PoiType>, BlockPos>> list = original.call(typePredicate, posPredicate, pos, distance, status).toList();
        return list.stream();
    }

    @WrapMethod(method = "findAllClosestFirstWithType")
    private synchronized Stream<Pair<Holder<PoiType>, BlockPos>> cpumobs$wrapFindAllClosestFirstWithType(
            Predicate<Holder<PoiType>> typePredicate,
            Predicate<BlockPos> posPredicate,
            BlockPos pos, int distance, PoiManager.Occupancy status,
            Operation<Stream<Pair<Holder<PoiType>, BlockPos>>> original
    ) {
        List<Pair<Holder<PoiType>, BlockPos>> list = original.call(typePredicate, posPredicate, pos, distance, status).toList();
        return list.stream();
    }

    @WrapMethod(method = "findAll")
    private synchronized Stream<BlockPos> cpumobs$wrapFindAll(
            Predicate<Holder<PoiType>> typePredicate,
            Predicate<BlockPos> posPredicate,
            BlockPos pos, int distance, PoiManager.Occupancy status,
            Operation<Stream<BlockPos>> original
    ) {
        List<BlockPos> list = original.call(typePredicate, posPredicate, pos, distance, status).toList();
        return list.stream();
    }

    @WrapMethod(method = "ensureLoadedAndValid")
    private void cpumobs$wrapEnsureLoadedAndValid(LevelReader levelReader, BlockPos pos, int coordinateOffset, Operation<Void> original) {
        if (levelReader instanceof ServerLevel sl && sl.getServer() != null
                && Thread.currentThread() != sl.getServer().getRunningThread()) {
            return;
        }
        original.call(levelReader, pos, coordinateOffset);
    }
}
