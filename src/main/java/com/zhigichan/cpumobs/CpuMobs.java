package com.zhigichan.cpumobs;

import com.zhigichan.cpumobs.api.IParallelEntity;
import com.zhigichan.cpumobs.api.IParallelWorld;
import com.zhigichan.cpumobs.core.ParallelEventQueues;
import com.zhigichan.cpumobs.debug.ThreadMonitorPacket;
import com.zhigichan.cpumobs.engine.SpatialGrid;
import com.zhigichan.cpumobs.thread.CpuEngine;
import com.zhigichan.cpumobs.world.ParallelSpawner;
import com.zhigichan.cpumobs.world.WorldBlockCache;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.HangingEntity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.config.ModConfigEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

import java.util.ArrayList;
import java.util.List;

@Mod(CpuMobs.MODID)
public class CpuMobs {
    public static final String MODID = "cpumobs";
    public static volatile List<ServerLevel> ACTIVE_LEVELS = List.of();

    public CpuMobs(IEventBus modBus, ModContainer container) {
        container.registerConfig(ModConfig.Type.SERVER, com.zhigichan.cpumobs.ModConfig.SERVER_SPEC);

        modBus.addListener(this::registerPayloads);
        modBus.addListener(this::onConfigEvent);

        NeoForge.EVENT_BUS.addListener(CpuMobsCommands::register);
        NeoForge.EVENT_BUS.addListener(this::onServerAboutToStart);
        NeoForge.EVENT_BUS.addListener(this::onServerStopping);
        NeoForge.EVENT_BUS.addListener(this::onServerTickPre);
    }

    private void onConfigEvent(final ModConfigEvent event) {
        if (event.getConfig().getSpec() == com.zhigichan.cpumobs.ModConfig.SERVER_SPEC) {
            com.zhigichan.cpumobs.ModConfig.clearEntityFilterCache();
        }
    }

    public static void syncAllEntitiesWithConfig(MinecraftServer server) {
        if (server == null) return;
        for (ServerLevel level : server.getAllLevels()) {
            for (Entity entity : level.getAllEntities()) {
                if (entity instanceof Player || entity instanceof HangingEntity || entity.isRemoved()) continue;
                if (!(entity instanceof IParallelEntity pe)) continue;

                boolean shouldBeParallel = com.zhigichan.cpumobs.ModConfig.isEntityAllowed(entity.getType())
                        && level.isPositionEntityTicking(entity.blockPosition());
                boolean currentlyParallel = pe.cpumobs$isParallelManaged();

                if (shouldBeParallel && !currentlyParallel) {
                    pe.cpumobs$setParallelManaged(true);
                    ((IParallelWorld) level).cpumobs$getMobTable().allocate(entity);
                    SpatialGrid.updateEntityCell(entity);
                } else if (!shouldBeParallel && currentlyParallel) {
                    int slot = pe.cpumobs$getSlotId();
                    if (slot >= 0) {
                        ((IParallelWorld) level).cpumobs$getMobTable().free(slot);
                    }
                    SpatialGrid.removeEntity(entity);
                    pe.cpumobs$setSlotId(-1);
                    pe.cpumobs$setParallelManaged(false);
                }
            }
        }
    }

    private void registerPayloads(final RegisterPayloadHandlersEvent event) {
        final PayloadRegistrar registrar = event.registrar("1").optional();
        registrar.playToServer(
                ThreadMonitorPacket.SubscribeCorePayload.TYPE,
                ThreadMonitorPacket.SubscribeCorePayload.STREAM_CODEC,
                ThreadMonitorPacket::handleSubCoreOnServer
        );
        registrar.playToServer(
                ThreadMonitorPacket.SubscribeListPayload.TYPE,
                ThreadMonitorPacket.SubscribeListPayload.STREAM_CODEC,
                ThreadMonitorPacket::handleSubListOnServer
        );
        registrar.playToClient(
                ThreadMonitorPacket.SyncPayload.TYPE,
                ThreadMonitorPacket.SyncPayload.STREAM_CODEC,
                ThreadMonitorPacket::handleSyncOnClient
        );
        registrar.playToClient(
                ThreadMonitorPacket.TickSamplePayload.TYPE,
                ThreadMonitorPacket.TickSamplePayload.STREAM_CODEC,
                ThreadMonitorPacket::handleTickSampleOnClient
        );
    }

    private void onServerAboutToStart(final ServerAboutToStartEvent event) {
        com.zhigichan.cpumobs.ModConfig.clearEntityFilterCache();
        event.getServer().execute(() -> CpuEngine.start(com.zhigichan.cpumobs.ModConfig.parseCores()));
    }

    private void onServerStopping(final ServerStoppingEvent event) {
        CpuEngine.stop();
        ACTIVE_LEVELS = List.of();
        ParallelSpawner.clear();
        WorldBlockCache.clearAll();
        ParallelEventQueues.clearAll();
        com.zhigichan.cpumobs.ModConfig.clearEntityFilterCache();
    }

    private void onServerTickPre(final ServerTickEvent.Pre event) {
        List<ServerLevel> levels = new ArrayList<>();
        boolean doCompact = (event.getServer().getTickCount() % 20) == 0;
        for (ServerLevel level : event.getServer().getAllLevels()) {
            levels.add(level);
            ParallelSpawner.flushSpawnsOnMainThread(level, 16);
            ParallelEventQueues.flushForLevel(level);

            if (doCompact) {
                ((IParallelWorld) level).cpumobs$getMobTable().compactIfNeeded(level);
            }
        }
        ACTIVE_LEVELS = levels;
        WorldBlockCache.capturePlayers(levels);
    }
}
