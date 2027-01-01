package com.zhigichan.cpumobs.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.zhigichan.cpumobs.CpuMobs;
import com.zhigichan.cpumobs.debug.ThreadMonitorPacket;
import com.zhigichan.cpumobs.thread.CpuEngine;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

import java.util.List;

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

    @Mod.EventBusSubscriber(modid = CpuMobs.MODID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
    public static final class ModBusEvents {
        @SubscribeEvent
        public static void registerKeys(RegisterKeyMappingsEvent event) {
            event.register(OPEN_MONITOR_KEY);
            event.register(EXPAND_PIXELS_KEY);
            event.register(ZOOM_SCALE_KEY);
            event.register(ALIGN_RATIO_KEY);
        }
    }

    @Mod.EventBusSubscriber(modid = CpuMobs.MODID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.FORGE)
    public static final class ForgeBusEvents {
        @SubscribeEvent
        public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
            ThreadMonitorScreen.resetSession();
        }

        @SubscribeEvent
        public static void onClientTick(TickEvent.ClientTickEvent event) {
            if (event.phase != TickEvent.Phase.START) return;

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
                        ThreadMonitorPacket.sendSubscribeList(false, true, List.of());
                    } else {
                        ThreadMonitorScreen.onEditorOpened();
                    }
                }
            }
        }

        @SubscribeEvent
        public static void onRenderHud(RenderGuiOverlayEvent.Post event) {
            if (!event.getOverlay().id().equals(VanillaGuiOverlay.DEBUG_TEXT.id())) {
                return;
            }
            Minecraft mc = Minecraft.getInstance();
            if (!(mc.screen instanceof ThreadMonitorScreen) && mc.player != null && !mc.options.hideGui) {
                ThreadMonitorScreen.renderHudOverlay(event.getGuiGraphics());
            }
        }
    }
}
