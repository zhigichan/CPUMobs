package com.zhigichan.cpumobs.mixin.ai;

import com.zhigichan.cpumobs.ModConfig;
import com.zhigichan.cpumobs.api.IParallelEntity;
import it.unimi.dsi.fastutil.objects.Object2DoubleOpenHashMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.NearestVisibleLivingEntities;
import net.minecraft.world.entity.ai.sensing.NearestLivingEntitySensor;
import net.minecraft.world.entity.ai.sensing.Sensor;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Comparator;
import java.util.List;

@Mixin(NearestLivingEntitySensor.class)
public abstract class NearestLivingEntitySensorMixin<T extends LivingEntity> extends Sensor<T> {

    @Shadow
    protected abstract int radiusXZ();

    @Shadow
    protected abstract int radiusY();

    @Inject(method = "doTick", at = @At("HEAD"), cancellable = true)
    private void cpumobs$safeDoTick(ServerLevel level, T entity, CallbackInfo ci) {
        if (!ModConfig.ENABLE_ASYNC_MOBS.get()
                || !(entity instanceof IParallelEntity parallel)
                || !parallel.cpumobs$isParallelManaged()) {
            return;
        }

        AABB aabb = entity.getBoundingBox().inflate(this.radiusXZ(), this.radiusY(), this.radiusXZ());
        List<LivingEntity> list = level.getEntitiesOfClass(
                LivingEntity.class,
                aabb,
                target -> target != entity && target.isAlive()
        );

        int size = list.size();
        if (size > 1) {
            // Снимаем стабильный снимок дистанций до вызова TimSort,
            // чтобы движение мобов в соседних воркерах не нарушало контракт компаратора
            double ex = entity.getX();
            double ey = entity.getY();
            double ez = entity.getZ();

            Object2DoubleOpenHashMap<LivingEntity> distCache = new Object2DoubleOpenHashMap<>(size);
            distCache.defaultReturnValue(Double.MAX_VALUE);

            for (int i = 0; i < size; i++) {
                LivingEntity target = list.get(i);
                double dx = target.getX() - ex;
                double dy = target.getY() - ey;
                double dz = target.getZ() - ez;
                distCache.put(target, dx * dx + dy * dy + dz * dz);
            }

            list.sort(Comparator.comparingDouble(distCache::getDouble));
        }

        Brain<?> brain = entity.getBrain();
        brain.setMemory(MemoryModuleType.NEAREST_LIVING_ENTITIES, list);
        brain.setMemory(MemoryModuleType.NEAREST_VISIBLE_LIVING_ENTITIES, new NearestVisibleLivingEntities(entity, list));

        ci.cancel();
    }
}
