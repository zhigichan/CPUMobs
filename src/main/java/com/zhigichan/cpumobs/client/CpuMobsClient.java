package com.zhigichan.cpumobs.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.zhigichan.cpumobs.CpuMobs;
import com.zhigichan.cpumobs.debug.ThreadMonitorPacket;
import com.zhigichan.cpumobs.thread.CpuEngine;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

public final class CpuMobsClient {
    public static final KeyMapping OPEN_MONITOR_KEY = new KeyMapping(
            "key.cpumobs.open_monitor",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_K,
            "key.categories.cpumobs"
    );

    private CpuMobsClient() {}

    @Mod.EventBusSubscriber(modid = CpuMobs.MODID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
    public static final class ModBusEvents {
        @SubscribeEvent
        public static void registerKeys(RegisterKeyMappingsEvent event) {
            event.register(OPEN_MONITOR_KEY);
        }
    }

    @Mod.EventBusSubscriber(modid = CpuMobs.MODID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.FORGE)
    public static final class ForgeBusEvents {
        @SubscribeEvent
        public static void onClientTick(TickEvent.ClientTickEvent event) {
            if (event.phase != TickEvent.Phase.START) return;

            Minecraft mc = Minecraft.getInstance();
            if (mc.hasSingleplayerServer()) {
                CpuEngine.isServerPaused = mc.isPaused();
            }
            while (OPEN_MONITOR_KEY.consumeClick()) {
                if (mc.screen == null && mc.player != null) {
                    ThreadMonitorPacket.sendToServer(true);
                }
            }
        }
    }
}
