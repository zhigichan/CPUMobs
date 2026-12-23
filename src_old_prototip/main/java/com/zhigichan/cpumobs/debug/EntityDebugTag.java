package com.zhigichan.cpumobs.debug;

import com.zhigichan.cpumobs.engine.EntityChairData;
import com.zhigichan.cpumobs.parallel.core.ParallelWorldSensor;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;

public class EntityDebugTag {
    public static void update(LivingEntity entity, int coreId, int chairIndex, EntityChairData chair) {
        String status = (chair != null && chair.isColliding)
                ? "§c[HIT #" + chair.collidedWithId + "]"
                : "§a[OK]";

        int skyLight = 15;
        if (chair != null) {
            skyLight = ParallelWorldSensor.getSkyLight(
                    chair,
                    Mth.floor(chair.pos.x),
                    Mth.floor(chair.pos.y + 0.5),
                    Mth.floor(chair.pos.z)
            );
        }

        String text = String.format("§eЯдро:%d §7| §bСтул:%d §7| §dНебо:%d %s", coreId, chairIndex, skyLight, status);
        entity.setCustomName(Component.literal(text));
        entity.setCustomNameVisible(true);
    }
}
