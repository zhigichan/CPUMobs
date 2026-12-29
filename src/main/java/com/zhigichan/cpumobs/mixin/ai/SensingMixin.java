package com.zhigichan.cpumobs.mixin.ai;

import com.zhigichan.cpumobs.ModConfig;
import com.zhigichan.cpumobs.api.IParallelEntity;
import com.zhigichan.cpumobs.world.WorldBlockCache;
import it.unimi.dsi.fastutil.ints.IntSet;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.sensing.Sensing;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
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
        if (cache != null && target.level() == this.mob.level()) {
            Vec3 fromEyes = new Vec3(this.mob.getX(), this.mob.getEyeY(), this.mob.getZ());
            Vec3 toEyes = new Vec3(target.getX(), target.getEyeY(), target.getZ());

            if (toEyes.distanceToSqr(fromEyes) <= 128.0 * 128.0) {
                BlockHitResult hit = BlockGetter.traverseBlocks(
                        fromEyes,
                        toEyes,
                        cache,
                        (dimCache, pos) -> {
                            BlockState state = dimCache.getBlockState(pos.getX(), pos.getY(), pos.getZ());
                            if (state.isAir()) return null;
                            VoxelShape shape = state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
                            if (shape.isEmpty()) return null;
                            return shape.clip(fromEyes, toEyes, pos);
                        },
                        dimCache -> null
                );
                visible = (hit == null || hit.getType() == HitResult.Type.MISS);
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
