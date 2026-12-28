package com.zhigichan.cpumobs.mixin.ai;

import com.zhigichan.cpumobs.ModConfig;
import com.zhigichan.cpumobs.api.IParallelEntity;
import com.zhigichan.cpumobs.world.WorldBlockCache;
import it.unimi.dsi.fastutil.ints.IntSet;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.sensing.Sensing;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Sensing.class)
public abstract class SensingMixin {

    @Shadow @Final private Mob mob;
    @Shadow @Final private IntSet seen;
    @Shadow @Final private IntSet unseen;

    @Inject(method = "hasLineOfSight", at = @At("HEAD"), cancellable = true)
    private void cpumobs$parallelLineOfSight(Entity target, CallbackInfoReturnable<Boolean> cir) {
        if (!ModConfig.ENABLE_ASYNC_MOBS.get() || !((IParallelEntity) this.mob).cpumobs$isParallelManaged()) {
            return;
        }

        int id = target.getId();
        if (this.seen.contains(id)) {
            cir.setReturnValue(true);
            return;
        }
        if (this.unseen.contains(id)) {
            cir.setReturnValue(false);
            return;
        }

        boolean visible = false;
        WorldBlockCache.DimensionCache cache = WorldBlockCache.getDimension(this.mob.level().dimension());
        if (cache != null) {
            Vec3 fromEyes = this.mob.getEyePosition();
            Vec3 toEyes = target.getEyePosition();
            Vec3 delta = toEyes.subtract(fromEyes);
            double dist = delta.length();

            if (dist <= 128.0) {
                if (dist < 0.05) {
                    visible = true;
                } else {
                    visible = true;
                    int steps = Mth.ceil(dist * 3.0);
                    double stepX = delta.x / steps;
                    double stepY = delta.y / steps;
                    double stepZ = delta.z / steps;

                    double x = fromEyes.x;
                    double y = fromEyes.y;
                    double z = fromEyes.z;
                    int lastBx = Integer.MIN_VALUE, lastBy = Integer.MIN_VALUE, lastBz = Integer.MIN_VALUE;

                    for (int i = 1; i < steps; i++) {
                        x += stepX;
                        y += stepY;
                        z += stepZ;
                        int bx = Mth.floor(x);
                        int by = Mth.floor(y);
                        int bz = Mth.floor(z);
                        if (bx == lastBx && by == lastBy && bz == lastBz) continue;
                        lastBx = bx;
                        lastBy = by;
                        lastBz = bz;

                        BlockState state = cache.getBlockState(bx, by, bz);
                        if (state.isAir() || !state.canOcclude()) continue;

                        VoxelShape shape = state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
                        if (shape.isEmpty()) continue;

                        AABB pointBox = new AABB(x - 0.02, y - 0.02, z - 0.02, x + 0.02, y + 0.02, z + 0.02);
                        for (AABB part : shape.toAabbs()) {
                            if (part.move(bx, by, bz).intersects(pointBox)) {
                                visible = false;
                                break;
                            }
                        }
                        if (!visible) break;
                    }
                }
            }
        }

        if (visible) {
            this.seen.add(id);
        } else {
            this.unseen.add(id);
        }
        cir.setReturnValue(visible);
    }
}
