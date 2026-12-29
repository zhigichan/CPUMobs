package com.zhigichan.cpumobs.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.zhigichan.cpumobs.CpuMobs;
import com.zhigichan.cpumobs.debug.ThreadMonitorPacket;
import com.zhigichan.cpumobs.thread.CpuEngine;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

@EventBusSubscriber(modid = CpuMobs.MODID, value = Dist.CLIENT)
public final class CpuMobsClient {
    public static final KeyMapping OPEN_MONITOR_KEY = new KeyMapping(
            "key.cpumobs.open_monitor",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_K,
            "key.categories.cpumobs"
    );

    private CpuMobsClient() {}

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
            if (mc.screen == null && mc.player != null) {
                PacketDistributor.sendToServer(new ThreadMonitorPacket.RequestPayload(true));
            }
        }
    }
}
