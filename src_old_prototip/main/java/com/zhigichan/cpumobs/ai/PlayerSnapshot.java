package com.zhigichan.cpumobs.engine;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.entity.LivingEntity;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class PlayerSnapshot {
    public static volatile AABB[] VANILLA_BOXES = new AABB[0];
    public static volatile double[] VANILLA_COORDS = new double[0]; // [x, y, z, id]

    public static volatile List<Entry> ACTIVE_PLAYERS = Collections.emptyList();

    public static class Entry {
        public final int entityId;
        public final Vec3 pos;
        public final AABB boundingBox;
        public final boolean ignoreAggro;

        public Entry(int entityId, Vec3 pos, AABB boundingBox, boolean ignoreAggro) {
            this.entityId = entityId;
            this.pos = pos;
            this.boundingBox = boundingBox;
            this.ignoreAggro = ignoreAggro;
        }
    }

    public static void capture() {
        if (WorldEntityRegistry.PLAYERS.isEmpty()) {
            ACTIVE_PLAYERS = Collections.emptyList();
            return;
        }
        List<Entry> snapshot = new ArrayList<>(WorldEntityRegistry.PLAYERS.size());
        for (ServerPlayer p : WorldEntityRegistry.PLAYERS) {
            if (!p.isAlive()) continue;
            boolean ignore = p.isCreative() || p.isSpectator();
            snapshot.add(new Entry(p.getId(), p.position(), p.getBoundingBox(), ignore));
        }
        ACTIVE_PLAYERS = snapshot;
        if (WorldEntityRegistry.VANILLA_LIVING.isEmpty()) {
            VANILLA_BOXES = new AABB[0];
            VANILLA_COORDS = new double[0];
            return;
        }
        List<AABB> boxes = new ArrayList<>(WorldEntityRegistry.VANILLA_LIVING.size());
        List<Double> coords = new ArrayList<>(WorldEntityRegistry.VANILLA_LIVING.size() * 4);
        for (net.minecraft.world.entity.LivingEntity e : WorldEntityRegistry.VANILLA_LIVING) {
            if (!e.isAlive() || e.isSpectator()) continue;
            boxes.add(e.getBoundingBox());
            coords.add(e.getX());
            coords.add(e.getY());
            coords.add(e.getZ());
            coords.add((double) e.getId());
        }
        VANILLA_BOXES = boxes.toArray(new AABB[0]);
        double[] cArr = new double[coords.size()];
        for (int i = 0; i < coords.size(); i++) cArr[i] = coords.get(i);
        VANILLA_COORDS = cArr;
    }
}
