package com.zhigichan.cpumobs.client;

import com.zhigichan.cpumobs.client.monitor.MonitorCardRenderer;
import com.zhigichan.cpumobs.client.monitor.MonitorCoreData;
import com.zhigichan.cpumobs.debug.ThreadMonitorPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.NotNull;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public class ThreadMonitorScreen extends Screen {

    private static final int EDGE_LEFT = 1;
    private static final int EDGE_RIGHT = 2;
    private static final int EDGE_TOP = 4;
    private static final int EDGE_BOTTOM = 8;

    private static final Map<Integer, MonitorCoreData> CORES = new ConcurrentHashMap<>();
    private static final Set<Integer> ACTIVE_CORES = ConcurrentHashMap.newKeySet();
    private static final Set<Integer> HUD_CORES = ConcurrentHashMap.newKeySet();
    private static final Set<Integer> BG_REC_CORES = ConcurrentHashMap.newKeySet();

    private static boolean globalActive = true;
    private static boolean globalHud = false;
    private static boolean globalBgRec = false;
    private static boolean globalHints = true;
    private static boolean initializedSelection = false;
    private static double scrollOffset = 0.0;

    private static long cursorArrow = 0L, cursorHResize = 0L, cursorVResize = 0L, cursorNwse = 0L, cursorNesw = 0L, cursorMove = 0L;
    private long currentCursorHandle = 0L;

    private MonitorCoreData activeCard = null;
    private boolean isMovingCard = false;
    private int resizeMask = 0;
    private boolean activePixelMode = true;
    private int dragOffsetX = 0;
    private int dragOffsetY = 0;

    private int startX = 0, startY = 0;
    private int startBoxW = MonitorCoreData.DEFAULT_PIXEL_W;
    private int startBoxH = MonitorCoreData.DEFAULT_PIXEL_H;
    private double startZoomX = 1.0, startZoomY = 1.0;

    private int gActiveX, gActiveY, gActiveW;
    private int gHudX, gHudY, gHudW;
    private int gBgRecX, gBgRecY, gBgRecW;
    private int gHintsX, gHintsY, gHintsW;
    private int resetAllX, resetAllY, resetAllW;

    public ThreadMonitorScreen() {
        super(Component.translatable("gui.cpumobs.monitor.title"));
    }

    private void applyCursorForMask(int mask, boolean moving) {
        if (cursorArrow == 0L) {
            cursorArrow = GLFW.glfwCreateStandardCursor(GLFW.GLFW_ARROW_CURSOR);
            cursorHResize = GLFW.glfwCreateStandardCursor(GLFW.GLFW_HRESIZE_CURSOR);
            cursorVResize = GLFW.glfwCreateStandardCursor(GLFW.GLFW_VRESIZE_CURSOR);
            cursorNwse = GLFW.glfwCreateStandardCursor(GLFW.GLFW_RESIZE_NWSE_CURSOR);
            cursorNesw = GLFW.glfwCreateStandardCursor(GLFW.GLFW_RESIZE_NESW_CURSOR);
            cursorMove = GLFW.glfwCreateStandardCursor(GLFW.GLFW_RESIZE_ALL_CURSOR);
        }
        long target = moving ? cursorMove : cursorArrow;
        if (!moving && mask != 0) {
            boolean l = (mask & EDGE_LEFT) != 0, r = (mask & EDGE_RIGHT) != 0;
            boolean t = (mask & EDGE_TOP) != 0, b = (mask & EDGE_BOTTOM) != 0;
            if ((l && t) || (r && b)) target = cursorNwse;
            else if ((r && t) || (l && b)) target = cursorNesw;
            else if (l || r) target = cursorHResize;
            else if (t || b) target = cursorVResize;
        }
        if (target != this.currentCursorHandle) {
            this.currentCursorHandle = target;
            GLFW.glfwSetCursor(Minecraft.getInstance().getWindow().getWindow(), target);
        }
    }

    public static void resetSession() {
        CORES.clear();
        ACTIVE_CORES.clear();
        HUD_CORES.clear();
        BG_REC_CORES.clear();
        globalActive = true;
        globalHud = false;
        globalBgRec = false;
        globalHints = true;
        initializedSelection = false;
        scrollOffset = 0.0;
    }

    public static boolean isInitialized() {
        return initializedSelection;
    }

    public static void onEditorOpened() {
        if (initializedSelection && globalActive && !ACTIVE_CORES.isEmpty()) {
            sendOpenInstruction();
        }
    }

    public static void applyFullSnapshot(List<ThreadMonitorPacket.CoreSnapshot> snapshots) {
        for (ThreadMonitorPacket.CoreSnapshot snap : snapshots) {
            CORES.compute(snap.coreId(), (id, existing) -> {
                if (existing == null) return new MonitorCoreData(id, snap.slots(), snap.tps(), snap.historyMs());
                existing.slots = snap.slots();
                existing.tps = snap.tps();
                return existing;
            });
        }
        if (!snapshots.isEmpty()) initializedSelection = true;
    }

    public static void appendTickSample(int coreId, int slots, float tps, float durationMs) {
        CORES.compute(coreId, (id, existing) -> {
            MonitorCoreData data = (existing != null) ? existing : new MonitorCoreData(id, slots, tps, null);
            data.pushSample(slots, tps, durationMs);
            return data;
        });
    }

    private static void sendOpenInstruction() {
        if (!globalActive || ACTIVE_CORES.isEmpty()) {
            PacketDistributor.sendToServer(new ThreadMonitorPacket.SubscribeListPayload(false, false, List.of()));
            return;
        }
        PacketDistributor.sendToServer(new ThreadMonitorPacket.SubscribeListPayload(true, false, new ArrayList<>(ACTIVE_CORES)));
    }

    private static void sendCloseInstruction() {
        if (!globalActive) {
            PacketDistributor.sendToServer(new ThreadMonitorPacket.SubscribeListPayload(false, false, List.of()));
            return;
        }
        List<Integer> keepAlive = new ArrayList<>();
        for (MonitorCoreData data : CORES.values()) {
            int id = data.coreId;
            boolean keepBg = globalBgRec && BG_REC_CORES.contains(id);
            boolean keepHud = globalHud && HUD_CORES.contains(id) && ACTIVE_CORES.contains(id);
            if (keepBg || keepHud) keepAlive.add(id);
        }
        PacketDistributor.sendToServer(new ThreadMonitorPacket.SubscribeListPayload(!keepAlive.isEmpty(), false, keepAlive));
    }

    private static List<MonitorCoreData> getSortedCores() {
        List<MonitorCoreData> list = new ArrayList<>(CORES.values());
        list.sort(Comparator.comparingInt(c -> c.coreId));
        return list;
    }

    private void ensureDefaultPositions(List<MonitorCoreData> cores, boolean forceReset) {
        int defW = MonitorCoreData.DEFAULT_PIXEL_W;
        int defH = MonitorCoreData.DEFAULT_PIXEL_H;
        int usableW = Math.max(defW, this.width - 16);
        int cols = Math.max(1, (usableW + 10) / (defW + 10));
        int beginX = Math.max(8, (this.width - (cols * defW + (cols - 1) * 10)) / 2);

        for (int i = 0; i < cores.size(); i++) {
            MonitorCoreData c = cores.get(i);
            if (forceReset || c.x < 0 || c.y < 0) {
                c.resetLayout(beginX + (i % cols) * (defW + 10), 30 + (i / cols) * (defH + 24));
            } else if (c.x + c.getBoxW() > this.width - 4) {
                c.x = Math.max(4, this.width - c.getBoxW() - 4);
            }
        }
    }

    @Override
    protected void init() {
        super.init();
        ensureDefaultPositions(getSortedCores(), false);
        onEditorOpened();
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (CpuMobsClient.OPEN_MONITOR_KEY.matches(keyCode, scanCode)) {
            this.onClose();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void removed() {
        applyCursorForMask(0, false);
        if (!CORES.isEmpty()) sendCloseInstruction();
        super.removed();
    }
    private static int detectResizeMask(double mx, double my, int x, int boxTop, int w, int boxH) {
        int boxRight = x + w;
        int boxBottom = boxTop + boxH;
        if (mx < x - 4 || mx > boxRight + 4 || my < boxTop - 4 || my > boxBottom + 4) return 0;
        int mask = 0;
        if (Math.abs(mx - x) <= 4) mask |= EDGE_LEFT;
        else if (Math.abs(mx - boxRight) <= 4) mask |= EDGE_RIGHT;
        if (Math.abs(my - boxTop) <= 4) mask |= EDGE_TOP;
        else if (Math.abs(my - boxBottom) <= 4) mask |= EDGE_BOTTOM;
        return mask;
    }

    private static void toggleSet(Set<Integer> set, int id) {
        if (!set.remove(id)) set.add(id);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int maxBottom = 0;
        for (MonitorCoreData c : getSortedCores()) {
            maxBottom = Math.max(maxBottom, c.y + c.getBoxH() + 26);
        }
        scrollOffset = Math.max(0.0, Math.min(Math.max(0.0, maxBottom - this.height), scrollOffset - scrollY * 28.0));
        return true;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            if (inRect(mouseX, mouseY, gActiveX, gActiveY, gActiveW, 11)) {
                globalActive = !globalActive;
                if (globalActive && ACTIVE_CORES.isEmpty()) ACTIVE_CORES.addAll(CORES.keySet());
                sendOpenInstruction();
                return true;
            }
            if (inRect(mouseX, mouseY, gHudX, gHudY, gHudW, 11)) { globalHud = !globalHud; return true; }
            if (inRect(mouseX, mouseY, gBgRecX, gBgRecY, gBgRecW, 11)) { globalBgRec = !globalBgRec; return true; }
            if (inRect(mouseX, mouseY, gHintsX, gHintsY, gHintsW, 11)) { globalHints = !globalHints; return true; }
            if (inRect(mouseX, mouseY, resetAllX, resetAllY, resetAllW, 11)) {
                globalActive = true; globalHud = false; globalBgRec = false; globalHints = true;
                scrollOffset = 0.0; ACTIVE_CORES.clear(); HUD_CORES.clear(); BG_REC_CORES.clear();
                ensureDefaultPositions(getSortedCores(), true);
                sendOpenInstruction();
                return true;
            }
        }
        if (mouseY < 26) return super.mouseClicked(mouseX, mouseY, button);

        boolean expandHeld = CpuMobsClient.isBindHeld(CpuMobsClient.EXPAND_PIXELS_KEY);
        boolean zoomHeld = CpuMobsClient.isBindHeld(CpuMobsClient.ZOOM_SCALE_KEY);

        if (button == 0 || button == 1 || expandHeld || zoomHeld) {
            List<MonitorCoreData> cores = getSortedCores();
            for (int i = cores.size() - 1; i >= 0; i--) {
                MonitorCoreData core = cores.get(i);
                int x = core.x;
                int screenY = (int) (core.y - scrollOffset);
                int w = core.getBoxW(), h = core.getBoxH();
                int boxTop = screenY + 19, boxBottom = boxTop + h;
                if (boxBottom < 26 || screenY > this.height) continue;

                if (button == 0) {
                    if (inRect(mouseX, mouseY, x, screenY - 1, 10, 10)) {
                        toggleSet(ACTIVE_CORES, core.coreId);
                        boolean nowActive = ACTIVE_CORES.contains(core.coreId);
                        if (!nowActive) { HUD_CORES.remove(core.coreId); BG_REC_CORES.remove(core.coreId); }
                        if (globalActive) PacketDistributor.sendToServer(new ThreadMonitorPacket.SubscribeCorePayload(core.coreId, nowActive));
                        return true;
                    }
                    if (inRect(mouseX, mouseY, x + 11, screenY - 1, 10, 10)) {
                        toggleSet(HUD_CORES, core.coreId);
                        if (HUD_CORES.contains(core.coreId)) {
                            ACTIVE_CORES.add(core.coreId); globalActive = true; globalHud = true;
                            PacketDistributor.sendToServer(new ThreadMonitorPacket.SubscribeCorePayload(core.coreId, true));
                        }
                        return true;
                    }
                    if (inRect(mouseX, mouseY, x + 22, screenY - 1, 10, 10)) {
                        toggleSet(BG_REC_CORES, core.coreId);
                        if (BG_REC_CORES.contains(core.coreId)) {
                            ACTIVE_CORES.add(core.coreId); globalActive = true; globalBgRec = true;
                            PacketDistributor.sendToServer(new ThreadMonitorPacket.SubscribeCorePayload(core.coreId, true));
                        }
                        return true;
                    }
                    if (inRect(mouseX, mouseY, x + w - 12, screenY - 2, 12, 12)) {
                        core.pixelW = MonitorCoreData.DEFAULT_PIXEL_W; core.pixelH = MonitorCoreData.DEFAULT_PIXEL_H;
                        core.zoomX = 1.0; core.zoomY = 1.0;
                        core.x = Math.max(8, Math.min(this.width - core.getBoxW() - 8, core.x));
                        return true;
                    }
                }

                int edgeMask = detectResizeMask(mouseX, mouseY, x, boxTop, w, h);
                if (edgeMask != 0 && (expandHeld || zoomHeld)) {
                    this.activeCard = core; this.isMovingCard = false; this.resizeMask = edgeMask;
                    this.activePixelMode = expandHeld && !zoomHeld;
                    this.startX = core.x; this.startY = core.y; this.startBoxW = w; this.startBoxH = h;
                    this.startZoomX = core.zoomX; this.startZoomY = core.zoomY;
                    applyCursorForMask(edgeMask, false);
                    return true;
                }
                if (button == 0 && inRect(mouseX, mouseY, x, screenY - 2, w, (boxBottom - screenY) + 2)) {
                    this.activeCard = core; this.isMovingCard = true; this.resizeMask = 0;
                    this.dragOffsetX = (int) mouseX - x; this.dragOffsetY = (int) mouseY - screenY;
                    applyCursorForMask(0, true);
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if ((button == 0 || button == 1) && this.activeCard != null) {
            MonitorCoreData c = this.activeCard;
            if (this.isMovingCard && button == 0) {
                c.x = Math.max(4, Math.min(Math.max(4, this.width - c.getBoxW() - 4), (int) mouseX - this.dragOffsetX));
                c.y = Math.max(28, (int) (mouseY + scrollOffset) - this.dragOffsetY);
                return true;
            }
            double worldMouseY = mouseY + scrollOffset;
            int startRight = this.startX + this.startBoxW;
            int startBoxTop = this.startY + 19;
            int startBoxBottom = startBoxTop + this.startBoxH;

            int minW = this.activePixelMode ? (int) Math.round(MonitorCoreData.MIN_PIXEL_W * this.startZoomX) : 44;
            int maxW = this.activePixelMode ? Math.min(this.width - 8, (int) Math.round(MonitorCoreData.MAX_PIXEL_W * this.startZoomX)) : Math.max(44, this.width - 8);
            int minH = this.activePixelMode ? (int) Math.round(MonitorCoreData.MIN_PIXEL_H * this.startZoomY) : 20;
            int maxH = this.activePixelMode ? Math.min(this.height - 52, (int) Math.round(MonitorCoreData.MAX_PIXEL_H * this.startZoomY)) : Math.max(20, this.height - 52);

            int newW = this.startBoxW, newH = this.startBoxH;
            if ((this.resizeMask & EDGE_LEFT) != 0) newW = Math.min(maxW, startRight - Math.max(4, Math.min(startRight - minW, (int) mouseX)));
            else if ((this.resizeMask & EDGE_RIGHT) != 0) newW = Math.max(minW, Math.min(Math.min(maxW, this.width - this.startX - 4), (int) mouseX - this.startX));

            if ((this.resizeMask & EDGE_TOP) != 0) newH = Math.min(maxH, startBoxBottom - Math.max(47, Math.min(startBoxBottom - minH, (int) worldMouseY)));
            else if ((this.resizeMask & EDGE_BOTTOM) != 0) newH = Math.max(minH, Math.min(maxH, (int) worldMouseY - startBoxTop));

            boolean isCorner = ((this.resizeMask & (EDGE_LEFT | EDGE_RIGHT)) != 0) && ((this.resizeMask & (EDGE_TOP | EDGE_BOTTOM)) != 0);
            if (isCorner && CpuMobsClient.isBindHeld(CpuMobsClient.ALIGN_RATIO_KEY) && this.startBoxW > 0 && this.startBoxH > 0) {
                double aspect = (double) this.startBoxW / (double) this.startBoxH;
                if (Math.abs((double) newW / this.startBoxW - 1.0) >= Math.abs((double) newH / this.startBoxH - 1.0)) newH = (int) Math.round(newW / aspect);
                else newW = (int) Math.round(newH * aspect);
                newW = Math.max(minW, Math.min(maxW, newW));
                newH = Math.max(minH, Math.min(maxH, newH));
            }

            if (this.activePixelMode) {
                if ((this.resizeMask & (EDGE_LEFT | EDGE_RIGHT)) != 0) c.pixelW = Math.max(MonitorCoreData.MIN_PIXEL_W, Math.min(MonitorCoreData.MAX_PIXEL_W, (int) Math.round(newW / this.startZoomX)));
                if ((this.resizeMask & (EDGE_TOP | EDGE_BOTTOM)) != 0) c.pixelH = Math.max(MonitorCoreData.MIN_PIXEL_H, Math.min(MonitorCoreData.MAX_PIXEL_H, (int) Math.round(newH / this.startZoomY)));
            } else {
                if ((this.resizeMask & (EDGE_LEFT | EDGE_RIGHT)) != 0) c.zoomX = Math.max(0.4, (double) newW / (double) c.pixelW);
                if ((this.resizeMask & (EDGE_TOP | EDGE_BOTTOM)) != 0) c.zoomY = Math.max(0.4, (double) newH / (double) c.pixelH);
            }

            c.x = ((this.resizeMask & EDGE_LEFT) != 0) ? Math.max(4, startRight - c.getBoxW()) : this.startX;
            c.y = ((this.resizeMask & EDGE_TOP) != 0) ? Math.max(28, (startBoxBottom - c.getBoxH()) - 19) : this.startY;
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }
    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if ((button == 0 || button == 1) && this.activeCard != null) {
            this.activeCard = null; this.isMovingCard = false; this.resizeMask = 0;
            applyCursorForMask(0, false);
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }
    private static boolean inRect(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx <= x + w && my >= y && my <= y + h;
    }
    @Override protected void renderBlurredBackground(float partialTick) {}
    @Override
    public void renderBackground(@NotNull GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        g.fill(0, 0, this.width, this.height, 0x90101010);
    }
    @Override
    public void render(@NotNull GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(g, mouseX, mouseY, partialTick);
        List<MonitorCoreData> cores = getSortedCores();
        if (cores.isEmpty()) {
            g.drawCenteredString(this.font, Component.translatable("gui.cpumobs.monitor.empty"), this.width / 2, this.height / 2 - 4, 0x999999);
            return;
        }
        ensureDefaultPositions(cores, false);
        String aLbl = Component.translatable("gui.cpumobs.monitor.active").getString();
        String hLbl = Component.translatable("gui.cpumobs.monitor.hud").getString();
        String bLbl = Component.translatable("gui.cpumobs.monitor.bg_rec").getString();
        String tLbl = Component.translatable("gui.cpumobs.monitor.hints").getString();
        String rLbl = Component.translatable("gui.cpumobs.monitor.reset").getString();
        this.gActiveW = 14 + this.font.width(aLbl); this.gHudW = 14 + this.font.width(hLbl);
        this.gBgRecW = 14 + this.font.width(bLbl); this.gHintsW = 14 + this.font.width(tLbl);
        this.resetAllW = 8 + this.font.width(rLbl);
        int curX = Math.max(8, (this.width - (gActiveW + gHudW + gBgRecW + gHintsW + resetAllW + 44)) / 2);
        this.gActiveX = curX; this.gActiveY = 9;
        MonitorCardRenderer.drawColoredCheckbox(g, this.font, gActiveX, 9, globalActive, MonitorCardRenderer.COLOR_ACTIVE, aLbl);
        curX += gActiveW + 11;
        this.gHudX = curX; this.gHudY = 9;
        MonitorCardRenderer.drawColoredCheckbox(g, this.font, gHudX, 9, globalHud, MonitorCardRenderer.COLOR_HUD, hLbl);
        curX += gHudW + 11;
        this.gBgRecX = curX; this.gBgRecY = 9;
        MonitorCardRenderer.drawColoredCheckbox(g, this.font, gBgRecX, 9, globalBgRec, MonitorCardRenderer.COLOR_BG_REC, bLbl);
        curX += gBgRecW + 11;
        this.gHintsX = curX; this.gHintsY = 9;
        MonitorCardRenderer.drawColoredCheckbox(g, this.font, gHintsX, 9, globalHints, MonitorCardRenderer.COLOR_HINTS, tLbl);
        curX += gHintsW + 11;
        this.resetAllX = curX; this.resetAllY = 8;
        g.fill(resetAllX, 8, resetAllX + resetAllW, 19, 0xFF2B2B2B);
        g.renderOutline(resetAllX, 8, resetAllW, 11, 0xFFAAAAAA);
        g.drawString(this.font, rLbl, resetAllX + 4, 10, 0xFFFFFF);
        Component hoveredTooltip = null;
        int foundEdgeMask = 0;
        g.enableScissor(0, 26, this.width, this.height);
        for (MonitorCoreData core : cores) {
            int drawY = (int) (core.y - scrollOffset);
            int boxW = core.getBoxW(), boxH = core.getBoxH();
            if (drawY + 19 + boxH < 26 || drawY > this.height) continue;
            int mask = (this.activeCard == null && mouseY >= 26) ? detectResizeMask(mouseX, mouseY, core.x, drawY + 19, boxW, boxH) : 0;
            if (mask != 0) foundEdgeMask = mask;
            int id = core.coreId;
            Component tip = MonitorCardRenderer.renderCard(g, this.font, core, core.x, drawY, true,
                    globalActive, globalHud, globalBgRec, globalHints,
                    ACTIVE_CORES.contains(id), HUD_CORES.contains(id), BG_REC_CORES.contains(id),
                    mask, mouseX, mouseY);
            if (tip != null) hoveredTooltip = tip;
        }
        g.disableScissor();
        if (this.activeCard == null) applyCursorForMask(foundEdgeMask, false);
        if (globalHints) {
            if (this.activeCard != null && this.resizeMask != 0) {
                MonitorCoreData c = this.activeCard;
                String badgeText = this.activePixelMode
                        ? String.format("§b%d × %d", c.pixelW, c.pixelH)
                        : String.format("§ex%.2f  y%.2f", c.zoomX, c.zoomY).replace(',', '.');
                int bw = this.font.width(badgeText) + 8, bh = 13;
                int bx = (mouseX + 10 + bw <= this.width - 4) ? (mouseX + 10) : Math.max(4, mouseX - bw - 8);
                int by = (mouseY - bh - 4 >= 28) ? (mouseY - bh - 4) : Math.min(this.height - bh - 4, mouseY + 14);
                g.fill(bx, by, bx + bw, by + bh, 0xE0141414);
                g.renderOutline(bx, by, bw, bh, this.activePixelMode ? 0xFF55AAFF : 0xFFFFAA00);
                g.drawString(this.font, badgeText, bx + 4, by + 3, 0xFFFFFF);
            } else if (hoveredTooltip != null && mouseY >= 26) {
                g.renderTooltip(this.font, hoveredTooltip, mouseX, mouseY);
            }
        }
    }
    public static void renderHudOverlay(GuiGraphics g) {
        if (!globalActive || !globalHud || CORES.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        Font font = mc.font;
        int screenW = mc.getWindow().getGuiScaledWidth(), screenH = mc.getWindow().getGuiScaledHeight();
        int fallbackY = 8;
        for (MonitorCoreData core : getSortedCores()) {
            int id = core.coreId;
            if (!ACTIVE_CORES.contains(id) || !HUD_CORES.contains(id)) continue;
            int boxW = core.getBoxW(), boxH = core.getBoxH();
            if (core.x < 0 || core.y < 0) { core.x = Math.max(6, screenW - boxW - 8); core.y = fallbackY; fallbackY += boxH + 16; }
            int hudX = Math.max(2, Math.min(Math.max(2, screenW - boxW - 2), core.x));
            int hudY = Math.max(2, Math.min(Math.max(2, screenH - boxH - 14), core.y));
            MonitorCardRenderer.renderCard(g, font, core, hudX, hudY, false, true, true, false, false, true, true, false, 0, -1, -1);
        }
    }
    @Override public boolean isPauseScreen() { return false; }
}