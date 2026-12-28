package com.zhigichan.cpumobs.api;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.pathfinder.Path;

import javax.annotation.Nullable;

public interface IPathCacheHolder {
    @Nullable
    Path cpumobs$getSharedEntityPath(Entity target, int nowTick);

    void cpumobs$putSharedEntityPath(Entity target, int nowTick, @Nullable Path path, boolean unreachable);
}
