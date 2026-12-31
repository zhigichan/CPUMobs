package com.zhigichan.cpumobs.mixin.compat.sable;

import com.zhigichan.cpumobs.compat.SableCompat;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import com.zhigichan.cpumobs.ModConfig;

import javax.annotation.Nullable;

@Mixin(value = ServerLevel.class, priority = 1100)
public abstract class SableCollisionSoundMixin {

    @Unique
    private static final int CPUMOBS$RING_SIZE = 32;

    @Unique
    private static final double CPUMOBS$DEDUPE_RADIUS_SQ = 20.25; // 4.5 блока радиус подавления дублей

    @Unique
    private static final long CPUMOBS$COOLDOWN_TICKS = 4L; // 200 мс анти-отскок

    @Unique
    private final double[] cpumobs$recentX = new double[CPUMOBS$RING_SIZE];

    @Unique
    private final double[] cpumobs$recentY = new double[CPUMOBS$RING_SIZE];

    @Unique
    private final double[] cpumobs$recentZ = new double[CPUMOBS$RING_SIZE];

    @Unique
    private final long[] cpumobs$recentTick = new long[CPUMOBS$RING_SIZE];

    @Unique
    private int cpumobs$ringCursor = 0;

    @ModifyVariable(
            method = "playSeededSound(Lnet/minecraft/world/entity/player/Player;DDDLnet/minecraft/core/Holder;Lnet/minecraft/sounds/SoundSource;FFJ)V",
            at = @At("HEAD"),
            argsOnly = true,
            ordinal = 0
    )
    private Holder<SoundEvent> cpumobs$resolveActualHitSound(
            Holder<SoundEvent> sound,
            @Nullable Player except,
            double x,
            double y,
            double z,
            Holder<SoundEvent> ignoredSound,
            SoundSource source,
            float volume,
            float pitch,
            long seed
    ) {
        if (!ModConfig.isSableSoundDedupeEnabled()
                || source != SoundSource.BLOCKS
                || except != null
                || !SableCompat.isSteppingPhysics()) {
            return sound;
        }
        if (!"block.stone.hit".equals(sound.value().getLocation().getPath())) {
            return sound;
        }

        ServerLevel self = (ServerLevel) (Object) this;
        BlockPos pos = BlockPos.containing(x, y, z);
        BlockState state = self.getBlockState(pos);
        if (state.isAir()) {
            state = self.getBlockState(BlockPos.containing(x, y - 0.5, z));
        }
        if (state.isAir()) {
            state = self.getBlockState(BlockPos.containing(x, y + 0.5, z));
        }

        if (!state.isAir()) {
            SoundType realType = state.getSoundType(self, pos, null);
            if (realType != SoundType.STONE) {
                return Holder.direct(realType.getHitSound());
            }
        }
        return sound;
    }

    @Inject(
            method = "playSeededSound(Lnet/minecraft/world/entity/player/Player;DDDLnet/minecraft/core/Holder;Lnet/minecraft/sounds/SoundSource;FFJ)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private void cpumobs$filterSubLevelCollisionSounds(
            @Nullable Player except,
            double x,
            double y,
            double z,
            Holder<SoundEvent> sound,
            SoundSource source,
            float volume,
            float pitch,
            long seed,
            CallbackInfo ci
    ) {

        if (!ModConfig.isSableSoundDedupeEnabled()
                || source != SoundSource.BLOCKS
                || except != null
                || !SableCompat.isSteppingPhysics()) {
            return;
        }

        String path = sound.value().getLocation().getPath();
        if (path.endsWith(".step") || path.endsWith(".place")) {
            ci.cancel();
            return;
        }

        ServerLevel self = (ServerLevel) (Object) this;
        long now = self.getGameTime();

        // Проверяем без аллокаций в кольцевом буфере: был ли удар в радиусе 4.5 блоков за последние 4 тика
        for (int i = 0; i < CPUMOBS$RING_SIZE; i++) {
            long age = now - this.cpumobs$recentTick[i];
            if (age >= 0L && age < CPUMOBS$COOLDOWN_TICKS) {
                double dx = x - this.cpumobs$recentX[i];
                double dy = y - this.cpumobs$recentY[i];
                double dz = z - this.cpumobs$recentZ[i];
                if (dx * dx + dy * dy + dz * dz < CPUMOBS$DEDUPE_RADIUS_SQ) {
                    ci.cancel();
                    return;
                }
            }
        }

        int idx = this.cpumobs$ringCursor;
        this.cpumobs$recentX[idx] = x;
        this.cpumobs$recentY[idx] = y;
        this.cpumobs$recentZ[idx] = z;
        this.cpumobs$recentTick[idx] = now;
        this.cpumobs$ringCursor = (idx + 1) & (CPUMOBS$RING_SIZE - 1);
    }
}
