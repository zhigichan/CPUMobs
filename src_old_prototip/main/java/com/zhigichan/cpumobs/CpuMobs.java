package com.zhigichan.cpumobs;

import com.zhigichan.cpumobs.parallel.core.ParallelNaturalSpawner;
import com.zhigichan.cpumobs.parallel.core.ParallelWorldSensor;
import net.minecraft.server.level.ServerLevel;
import com.mojang.blaze3d.platform.InputConstants;
import com.zhigichan.cpumobs.engine.PlayerSnapshot;
import com.zhigichan.cpumobs.engine.WorldEntityRegistry;
import com.zhigichan.cpumobs.network.ThreadMonitorPacket;
import com.zhigichan.cpumobs.thread.CpuEngine;
import com.zhigichan.cpumobs.ui.ThreadMonitorScreen;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import org.lwjgl.glfw.GLFW;
import net.minecraft.world.entity.Entity;
import com.zhigichan.cpumobs.parallel.core.ParallelExplosionSolver;



@Mod(CpuMobs.MODID)
public class CpuMobs {
    public static final String MODID = "cpumobs";

    public static final KeyMapping OPEN_MONITOR_KEY = new KeyMapping(
            "key.cpumobs.open_monitor",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_K,
            "key.categories.cpumobs"
    );

    public CpuMobs(IEventBus modBus, ModContainer container) {
        container.registerConfig(ModConfig.Type.SERVER, com.zhigichan.cpumobs.ModConfig.SERVER_SPEC);

        modBus.addListener(this::registerAttributes);
        modBus.addListener(this::registerPayloads);

        NeoForge.EVENT_BUS.addListener(this::onServerAboutToStart);
        NeoForge.EVENT_BUS.addListener(this::onServerStopping);
        NeoForge.EVENT_BUS.addListener(this::onServerTickPre);
        NeoForge.EVENT_BUS.addListener(this::onEntityJoin);
        NeoForge.EVENT_BUS.addListener(this::onEntityLeave);
    }

    private void registerAttributes(final EntityAttributeCreationEvent event) {

    }

    private void registerPayloads(final RegisterPayloadHandlersEvent event) {
        final PayloadRegistrar registrar = event.registrar("1");
        registrar.playToServer(
                ThreadMonitorPacket.RequestPayload.TYPE,
                ThreadMonitorPacket.RequestPayload.STREAM_CODEC,
                ThreadMonitorPacket::handleRequestOnServer
        );
        registrar.playToClient(
                ThreadMonitorPacket.SyncPayload.TYPE,
                ThreadMonitorPacket.SyncPayload.STREAM_CODEC,
                ThreadMonitorPacket::handleSyncOnClient
        );
    }

    private void onServerAboutToStart(final ServerAboutToStartEvent event) {
        event.getServer().execute(() -> CpuEngine.start(com.zhigichan.cpumobs.ModConfig.parseCores()));
    }

    private void onServerStopping(final ServerStoppingEvent event) {
        CpuEngine.stop();
        WorldEntityRegistry.clear();
        ParallelNaturalSpawner.clear();
    }

    private void onServerTickPre(final ServerTickEvent.Pre event) {
        PlayerSnapshot.capture();
        ServerLevel overworld = event.getServer().overworld();
        ParallelWorldSensor.worldDayTime = overworld.getDayTime();
        ParallelWorldSensor.isRaining = overworld.isRaining();

        boolean checkSimDistance = (event.getServer().getTickCount() % 20) == 0;

        for (ServerLevel level : event.getServer().getAllLevels()) {
            com.zhigichan.cpumobs.parallel.core.ParallelExplosionSolver.flushExplosionsOnMainThread(level);
            com.zhigichan.cpumobs.parallel.core.ParallelNaturalSpawner.flushSpawnsOnMainThread(level, 16);

            if (checkSimDistance && !CpuEngine.allowedCores.isEmpty()) {
                for (Entity entity : level.getEntities().getAll()) {
                    if (entity instanceof com.zhigichan.cpumobs.engine.IParallelMob parallelMob) {
                        boolean inSim = level.isPositionEntityTicking(entity.blockPosition());
                        int currentCore = parallelMob.cpumobs$getAssignedCore();
                        if (!inSim && currentCore != -1) {
                            parallelMob.cpumobs$unseat();
                        } else if (inSim && currentCore == -1) {
                            int bestCore = com.zhigichan.cpumobs.thread.ChairPool.pickLeastLoadedCore();
                            parallelMob.cpumobs$assignToCore(bestCore);
                        }
                    }
                }
            }
        }
    }


    private void onEntityJoin(final EntityJoinLevelEvent event) {
        if (!event.getLevel().isClientSide()) {
            Entity entity = event.getEntity();
            if (entity instanceof com.zhigichan.cpumobs.engine.IParallelMob parallelMob) {
                if (parallelMob.cpumobs$getAssignedCore() == -1 && !CpuEngine.allowedCores.isEmpty()) {
                    int bestCore = com.zhigichan.cpumobs.thread.ChairPool.pickLeastLoadedCore();
                    parallelMob.cpumobs$assignToCore(bestCore);
                }
                return;
            }
            WorldEntityRegistry.onEntityJoin(entity);
        }
    }

    private void onEntityLeave(final EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide()) {
            Entity entity = event.getEntity();
            if (entity instanceof com.zhigichan.cpumobs.engine.IParallelMob parallelMob) {
                parallelMob.cpumobs$unseat();
                return;
            }
            WorldEntityRegistry.onEntityLeave(entity);
        }
    }

    @EventBusSubscriber(modid = MODID, value = Dist.CLIENT)
    public static class ClientEvents {
        @SubscribeEvent
        public static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        }

        @SubscribeEvent
        public static void registerKeys(RegisterKeyMappingsEvent event) {
            event.register(OPEN_MONITOR_KEY);
        }

        @SubscribeEvent
        public static void onClientTick(ClientTickEvent.Pre event) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.hasSingleplayerServer()) {
                CpuEngine.isServerPaused = mc.isPaused();
            }
            while (OPEN_MONITOR_KEY.consumeClick()) {
                if (mc.screen == null) {
                    mc.setScreen(new ThreadMonitorScreen());
                }
            }
        }
    }
}
