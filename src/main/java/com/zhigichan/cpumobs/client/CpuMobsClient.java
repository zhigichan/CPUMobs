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
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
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

    public static final KeyMapping EXPAND_PIXELS_KEY = new KeyMapping(
            "key.cpumobs.monitor_expand",
            InputConstants.Type.MOUSE,
            GLFW.GLFW_MOUSE_BUTTON_LEFT,
            "key.categories.cpumobs"
    );

    public static final KeyMapping ZOOM_SCALE_KEY = new KeyMapping(
            "key.cpumobs.monitor_zoom",
            InputConstants.Type.MOUSE,
            GLFW.GLFW_MOUSE_BUTTON_RIGHT,
            "key.categories.cpumobs"
    );

    public static final KeyMapping ALIGN_RATIO_KEY = new KeyMapping(
            "key.cpumobs.monitor_align",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_LEFT_SHIFT,
            "key.categories.cpumobs"
    );

    private CpuMobsClient() {}

    @SubscribeEvent
    public static void registerKeys(RegisterKeyMappingsEvent event) {
        event.register(OPEN_MONITOR_KEY);
        event.register(EXPAND_PIXELS_KEY);
        event.register(ZOOM_SCALE_KEY);
        event.register(ALIGN_RATIO_KEY);
    }

    public static boolean isBindHeld(KeyMapping mapping) {
        InputConstants.Key key = mapping.getKey();
        if (key == InputConstants.UNKNOWN) {
            return false;
        }
        long window = Minecraft.getInstance().getWindow().getWindow();
        if (key.getType() == InputConstants.Type.MOUSE) {
            return GLFW.glfwGetMouseButton(window, key.getValue()) == GLFW.GLFW_PRESS;
        }
        return InputConstants.isKeyDown(window, key.getValue());
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.hasSingleplayerServer()) {
            CpuEngine.isServerPaused = mc.isPaused();
        }
        while (OPEN_MONITOR_KEY.consumeClick()) {
            if (mc.screen == null && mc.player != null) {
                mc.setScreen(new ThreadMonitorScreen());
                boolean isAdmin = mc.hasSingleplayerServer() || mc.player.hasPermissions(2);
                if (!isAdmin) {
                    continue;
                }
                if (!ThreadMonitorScreen.isInitialized()) {
                    PacketDistributor.sendToServer(new ThreadMonitorPacket.SubscribeListPayload(
                            false,
                            true,
                            java.util.List.of()
                    ));
                } else {
                    ThreadMonitorScreen.onEditorOpened();
                }
            }
        }
    }

    @SubscribeEvent
    public static void onRenderHud(RenderGuiLayerEvent.Post event) {
        if (!event.getName().equals(VanillaGuiLayers.DEBUG_OVERLAY)) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (!(mc.screen instanceof ThreadMonitorScreen) && mc.player != null && !mc.options.hideGui) {
            ThreadMonitorScreen.renderHudOverlay(event.getGuiGraphics());
        }
    }

    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        ThreadMonitorScreen.resetSession();
    }
}
