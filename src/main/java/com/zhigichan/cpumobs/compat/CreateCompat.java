package com.zhigichan.cpumobs.compat;

import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.simibubi.create.content.contraptions.Contraption;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.fml.loading.LoadingModList;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class CreateCompat {

    public static final boolean IS_LOADED = LoadingModList.get().getModFileById("create") != null;
    private static final Map<Integer, AbstractContraptionEntity> ACTIVE_CONTRAPTIONS = new ConcurrentHashMap<>();

    private CreateCompat() {}

    public static void trackContraption(Object contraptionObj) {
        if (!IS_LOADED) return;
        AbstractContraptionEntity ce = (AbstractContraptionEntity) contraptionObj;
        if (ce.level().isClientSide) return;

        if (!ce.isAlive() || ce.isRemoved() || ce.getContraption() == null) {
            ACTIVE_CONTRAPTIONS.remove(ce.getId());
        } else {
            ACTIVE_CONTRAPTIONS.put(ce.getId(), ce);
        }
    }

    public static boolean isOnMovingContraption(Entity self) {
        if (!IS_LOADED || ACTIVE_CONTRAPTIONS.isEmpty()) return false;
        AABB footBox = self.getBoundingBox().inflate(0.05).expandTowards(0.0, -0.2, 0.0);
        for (AbstractContraptionEntity ce : ACTIVE_CONTRAPTIONS.values()) {
            if (!ce.isAlive() || ce.isRemoved() || ce.level() != self.level()) continue;
            if (ce.collidingEntities.containsKey(self)) return true;

            AABB cBounds = ce.getBoundingBox();
            if (cBounds != null && cBounds.inflate(1.5).intersects(footBox)) {
                return true;
            }
        }
        return false;
    }

    public static List<VoxelShape> appendContraptionColliders(Entity self, AABB queryBox, List<VoxelShape> existing) {
        if (!IS_LOADED || ACTIVE_CONTRAPTIONS.isEmpty()) return existing;
        if (self instanceof net.minecraft.world.entity.decoration.ArmorStand
                || self instanceof net.minecraft.world.entity.item.ItemEntity) {
            return existing;
        }


        // Проверяем только опору непосредственно под ступнями моба, чтобы не создавать раздутых боковых AABB при повороте
        if (queryBox.minY >= self.getY()) return existing;

        List<VoxelShape> result = existing;
        Vec3 footPoint = new Vec3(self.getX(), self.getY() - 0.05, self.getZ());

        for (AbstractContraptionEntity ce : ACTIVE_CONTRAPTIONS.values()) {
            if (!ce.isAlive() || ce.isRemoved() || ce.level() != self.level()) continue;

            AABB cBounds = ce.getBoundingBox();
            if (cBounds == null || !cBounds.inflate(1.5).intersects(queryBox)) continue;

            Contraption contraption = ce.getContraption();
            if (contraption == null) continue;

            Map<BlockPos, StructureTemplate.StructureBlockInfo> blocks = contraption.getBlocks();
            if (blocks == null || blocks.isEmpty()) continue;

            Vec3 localFoot = ce.toLocalVector(footPoint, 0.0F);
            BlockPos localPos = BlockPos.containing(localFoot);
            StructureTemplate.StructureBlockInfo info = blocks.get(localPos);
            if (info == null) continue;

            BlockState state = info.state();
            VoxelShape localShape = state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
            if (localShape.isEmpty()) continue;

            // Переводим верхнюю грань опорного блока в мировые координаты по Y и строим ровный пол строго под хитбоксом моба
            double localTopY = localPos.getY() + localShape.max(net.minecraft.core.Direction.Axis.Y);
            Vec3 worldTop = ce.toGlobalVector(new Vec3(localFoot.x, localTopY, localFoot.z), 0.0F);

            if (worldTop.y >= queryBox.minY && worldTop.y <= self.getY() + 0.1) {
                AABB bb = self.getBoundingBox();
                AABB floorPlate = new AABB(bb.minX, worldTop.y - 0.05, bb.minZ, bb.maxX, worldTop.y, bb.maxZ);
                if (result == null || result.isEmpty()) {
                    result = new ArrayList<>(2);
                }
                result.add(Shapes.create(floorPlate));
            }
        }
        return result;
    }

    public static void syncContraptionRidersPostCollide(Object contraptionObj) {
        if (!IS_LOADED) return;
        AbstractContraptionEntity ce = (AbstractContraptionEntity) contraptionObj;
        if (ce.level().isClientSide) return;

        AABB box = ce.getBoundingBox();
        if (box == null) return;

        for (net.minecraft.world.entity.LivingEntity living : ce.level().getEntitiesOfClass(
                net.minecraft.world.entity.LivingEntity.class, box.inflate(1.5))) {
            if (!(living instanceof com.zhigichan.cpumobs.api.IParallelEntity pe) || !pe.cpumobs$isParallelManaged()) {
                continue;
            }
            if (!ce.collidingEntities.containsKey(living) && !isOnMovingContraption(living)) {
                continue;
            }
            Vec3 dm = living.getDeltaMovement();
            if (living.xxa == 0.0F && living.zza == 0.0F && dm.x == 0.0 && dm.z == 0.0 && Double.compare(dm.y, 0.0) <= 0) {
                living.setOnGround(false);
                living.setDeltaMovement(0.0, -0.0784, 0.0);
            }
        }
    }


    public static void clear() {
    ACTIVE_CONTRAPTIONS.clear();
}
}
