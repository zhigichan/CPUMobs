package com.zhigichan.cpumobs.client;

import com.zhigichan.cpumobs.debug.ThreadMonitorPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public class ThreadMonitorScreen extends Screen {

    private static final int MAX_HISTORY = 240;
    private static final int DEFAULT_VISIBLE_SAMPLES = 120;
    private static final int MIN_VISIBLE_SAMPLES = 40;

    private static final int DEFAULT_WIDTH = 220;
    private static final int DEFAULT_BOX_HEIGHT = 38;
    private static final int MIN_WIDTH = 90;
    private static final int MAX_WIDTH = 460;
    private static final int MIN_BOX_HEIGHT = 18;
    private static final int MAX_BOX_HEIGHT = 130;

    private static final int EDGE_LEFT = 1;
    private static final int EDGE_RIGHT = 2;
    private static final int EDGE_TOP = 4;
    private static final int EDGE_BOTTOM = 8;

    private static final int COLOR_ACTIVE = 0xFF55FF55;
    private static final int COLOR_HUD = 0xFFBB66FF;
    private static final int COLOR_BG_REC = 0xFFFF5555;

    private static final class ClientCoreData {
        final int coreId;
        int slots;
        float tps;
        float lastMs;
        final float[] history = new float[MAX_HISTORY];

        int x = -1;
        int y = -1;
        int width = DEFAULT_WIDTH;
        int boxHeight = DEFAULT_BOX_HEIGHT;
        int visibleSamples = DEFAULT_VISIBLE_SAMPLES;

        ClientCoreData(int coreId, int slots, float tps, float[] initialHistory) {
            this.coreId = coreId;
            this.slots = slots;
            this.tps = tps;
            if (initialHistory != null && initialHistory.length > 0) {
                int copyLen = Math.min(history.length, initialHistory.length);
                System.arraycopy(initialHistory, initialHistory.length - copyLen, history, history.length - copyLen, copyLen);
                this.lastMs = history[history.length - 1];
            }
        }

        void pushSample(int newSlots, float newTps, float durationMs) {
            this.slots = newSlots;
            this.tps = newTps;
            this.lastMs = durationMs;
            System.arraycopy(history, 1, history, 0, history.length - 1);
            history[history.length - 1] = durationMs;
        }

        void resetLayout(int defaultX, int defaultY) {
            this.x = defaultX;
            this.y = defaultY;
            this.width = DEFAULT_WIDTH;
            this.boxHeight = DEFAULT_BOX_HEIGHT;
            this.visibleSamples = DEFAULT_VISIBLE_SAMPLES;
        }
    }

    private static final Map<Integer, ClientCoreData> CORES = new ConcurrentHashMap<>();

    private static final Set<Integer> ACTIVE_CORES = ConcurrentHashMap.newKeySet();
    private static final Set<Integer> HUD_CORES = ConcurrentHashMap.newKeySet();
    private static final Set<Integer> BG_REC_CORES = ConcurrentHashMap.newKeySet();// Красный

    private static boolean globalActive = true;
    private static boolean globalHud = false;
    private static boolean globalBgRec = false;
    private static boolean initializedSelection = false;

    private static double scrollOffset = 0.0;

    private ClientCoreData activeCard = null;
    private boolean isMovingCard = false;
    private int resizeMask = 0;
    private boolean activePixelMode = true;
    private int dragOffsetX = 0;
    private int dragOffsetY = 0;

    private int startX = 0;
    private int startY = 0;
    private int startW = DEFAULT_WIDTH;
    private int startH = DEFAULT_BOX_HEIGHT;
    private int startSamples = DEFAULT_VISIBLE_SAMPLES;

    private int gActiveX, gActiveY, gActiveW;
    private int gHudX, gHudY, gHudW;
    private int gBgRecX, gBgRecY, gBgRecW;
    private int resetAllX, resetAllY, resetAllW;

    public static void resetSession() {
        CORES.clear();
        ACTIVE_CORES.clear();
        HUD_CORES.clear();
        BG_REC_CORES.clear();
        globalActive = true;
        globalHud = false;
        globalBgRec = false;
        initializedSelection = false;
        scrollOffset = 0.0;
    }

    public ThreadMonitorScreen() {
        super(Component.literal("Монитор потоков CpuMobs"));
    }

    public static java.util.List<Integer> getInitialCoreIds() {
        return new ArrayList<>(ACTIVE_CORES);
    }

    public static boolean isMasterEnabled() {
        return globalActive;
    }

    public static boolean isInitialized() {
        return initializedSelection;
    }

    public static void onEditorOpened() {
        if (initializedSelection) {
            sendOpenInstruction();
        }
    }

    public static void applyFullSnapshot(java.util.List<ThreadMonitorPacket.CoreSnapshot> snapshots) {
        for (ThreadMonitorPacket.CoreSnapshot snap : snapshots) {
            ClientCoreData existing = CORES.get(snap.coreId());
            if (existing == null) {
                CORES.put(snap.coreId(), new ClientCoreData(snap.coreId(), snap.slots(), snap.tps(), snap.historyMs()));
            } else {
                existing.slots = snap.slots();
                existing.tps = snap.tps();
                float[] hist = snap.historyMs();
                if (hist != null && hist.length > 0) {
                    int copyLen = Math.min(existing.history.length, hist.length);
                    System.arraycopy(hist, hist.length - copyLen, existing.history, existing.history.length - copyLen, copyLen);
                    existing.lastMs = existing.history[existing.history.length - 1];
                }
            }
        }
        if (!snapshots.isEmpty() && !initializedSelection) {
            initializedSelection = true;
            sendOpenInstruction();
        }
    }

    public static void appendTickSample(int coreId, int slots, float tps, float durationMs) {
        CORES.compute(coreId, (id, existing) -> {
            if (existing == null) {
                ClientCoreData created = new ClientCoreData(id, slots, tps, null);
                created.pushSample(slots, tps, durationMs);
                return created;
            }
            existing.pushSample(slots, tps, durationMs);
            return existing;
        });
    }

    /**
     * Массовая инструкция серверу при ОТКРЫТИИ GUI:
     * включить все ядра с зелёной галочкой (ACTIVE_CORES), если общий мониторинг включён.
     */
    private static void sendOpenInstruction() {
        if (!globalActive || ACTIVE_CORES.isEmpty()) {
            PacketDistributor.sendToServer(new ThreadMonitorPacket.SubscribeListPayload(false, false, java.util.List.of()));
            return;
        }
        PacketDistributor.sendToServer(new ThreadMonitorPacket.SubscribeListPayload(true, false, new ArrayList<>(ACTIVE_CORES)));
    }

    /**
     * Массовая инструкция серверу при ЗАКРЫТИИ GUI:
     * оставить только те ядра, у которых включена красная (фоновая запись) ИЛИ фиолетовая (HUD) галочка.
     */
    private static void sendCloseInstruction() {
        if (!globalActive) {
            PacketDistributor.sendToServer(new ThreadMonitorPacket.SubscribeListPayload(false, false, java.util.List.of()));
            return;
        }
        java.util.List<Integer> keepAlive = new ArrayList<>();
        for (ClientCoreData data : CORES.values()) {
            int id = data.coreId;
            boolean keepBg = globalBgRec && BG_REC_CORES.contains(id);
            boolean keepHud = globalHud && HUD_CORES.contains(id) && ACTIVE_CORES.contains(id);
            if (keepBg || keepHud) {
                keepAlive.add(id);
            }
        }
        PacketDistributor.sendToServer(new ThreadMonitorPacket.SubscribeListPayload(!keepAlive.isEmpty(), false, keepAlive));
    }

    private static java.util.List<ClientCoreData> getSortedCores() {
        java.util.List<ClientCoreData> list = new ArrayList<>(CORES.values());
        list.sort(Comparator.comparingInt(c -> c.coreId));
        return list;
    }

    private void ensureDefaultPositions(java.util.List<ClientCoreData> cores, boolean forceReset) {
        int usableW = Math.max(DEFAULT_WIDTH, this.width - 16);
        int cols = Math.max(1, (usableW + 10) / (DEFAULT_WIDTH + 10));
        int totalW = cols * DEFAULT_WIDTH + (cols - 1) * 10;
        int beginX = Math.max(8, (this.width - totalW) / 2);
        int beginY = 30;

        for (int i = 0; i < cores.size(); i++) {
            ClientCoreData c = cores.get(i);
            if (forceReset || c.x < 0 || c.y < 0) {
                int row = i / cols;
                int col = i % cols;
                c.resetLayout(beginX + col * (DEFAULT_WIDTH + 10), beginY + row * (DEFAULT_BOX_HEIGHT + 24));
            }
        }
    }

    @Override
    protected void init() {
        super.init();
        ensureDefaultPositions(getSortedCores(), false);
        if (initializedSelection) {
            sendOpenInstruction();
        }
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
        sendCloseInstruction();
        super.removed();
    }

    private static int detectResizeMask(double mouseX, double mouseY, int x, int boxTop, int w, int boxH) {
        int boxRight = x + w;
        int boxBottom = boxTop + boxH;
        if (mouseX < x - 4 || mouseX > boxRight + 4 || mouseY < boxTop - 4 || mouseY > boxBottom + 4) {
            return 0;
        }
        int mask = 0;
        if (Math.abs(mouseX - x) <= 4) mask |= EDGE_LEFT;
        else if (Math.abs(mouseX - boxRight) <= 4) mask |= EDGE_RIGHT;

        if (Math.abs(mouseY - boxTop) <= 4) mask |= EDGE_TOP;
        else if (Math.abs(mouseY - boxBottom) <= 4) mask |= EDGE_BOTTOM;
        return mask;
    }

    private static void toggleSet(Set<Integer> set, int id) {
        if (!set.remove(id)) {
            set.add(id);
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        java.util.List<ClientCoreData> cores = getSortedCores();
        int maxBottom = 0;
        for (ClientCoreData c : cores) {
            maxBottom = Math.max(maxBottom, c.y + c.boxHeight + 26);
        }
        double maxScroll = Math.max(0.0, maxBottom - this.height);
        scrollOffset = Math.max(0.0, Math.min(maxScroll, scrollOffset - scrollY * 28.0));
        return true;
    }
    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
// Общая зелёная галочка: массово включает/выключает поток на сервере
            if (inRect(mouseX, mouseY, gActiveX, gActiveY, gActiveW, 11)) {
                globalActive = !globalActive;
                if (globalActive && ACTIVE_CORES.isEmpty()) {
                    for (ClientCoreData c : CORES.values()) {
                        ACTIVE_CORES.add(c.coreId);
                    }
                }
                sendOpenInstruction();
                return true;
            }
// Общая фиолетовая галочка (HUD)
            if (inRect(mouseX, mouseY, gHudX, gHudY, gHudW, 11)) {
                globalHud = !globalHud;
                return true;
            }
// Общая красная галочка (Фоновая запись)
            if (inRect(mouseX, mouseY, gBgRecX, gBgRecY, gBgRecW, 11)) {
                globalBgRec = !globalBgRec;
                return true;
            }
// Общий сброс
            if (inRect(mouseX, mouseY, resetAllX, resetAllY, resetAllW, 11)) {
                globalActive = true;
                globalHud = false;
                globalBgRec = false;
                scrollOffset = 0.0;
                ACTIVE_CORES.clear();
                HUD_CORES.clear();
                BG_REC_CORES.clear();
                ensureDefaultPositions(getSortedCores(), true);
                sendOpenInstruction();
                return true;
            }
        }
        if (mouseY < 26) {
            return super.mouseClicked(mouseX, mouseY, button);
        }
        boolean expandHeld = CpuMobsClient.isBindHeld(CpuMobsClient.EXPAND_PIXELS_KEY);
        boolean zoomHeld = CpuMobsClient.isBindHeld(CpuMobsClient.ZOOM_SCALE_KEY);
        if (button == 0 || button == 1 || expandHeld || zoomHeld) {
            java.util.List<ClientCoreData> cores = getSortedCores();
            ensureDefaultPositions(cores, false);
            for (int i = cores.size() - 1; i >= 0; i--) {
                ClientCoreData core = cores.get(i);
                int x = core.x;
                int screenY = (int) (core.y - scrollOffset);
                int w = core.width;
                int boxTop = screenY + 19;
                int boxBottom = boxTop + core.boxHeight;
                if (boxBottom < 26 || screenY > this.height) {
                    continue;
                }
                if (button == 0) {
// Зелёный квадратик: мгновенно шлёт серверу вкл/выкл этого потока
                    if (inRect(mouseX, mouseY, x, screenY - 1, 10, 10)) {
                        toggleSet(ACTIVE_CORES, core.coreId);
                        boolean nowActive = ACTIVE_CORES.contains(core.coreId);
                        if (!nowActive) {
                            HUD_CORES.remove(core.coreId);
                            BG_REC_CORES.remove(core.coreId);
                        }
                        if (globalActive) {
                            PacketDistributor.sendToServer(new ThreadMonitorPacket.SubscribeCorePayload(core.coreId, nowActive));
                        }
                        return true;
                    }
// Фиолетовый квадратик (HUD поверх игры)
                    if (inRect(mouseX, mouseY, x + 11, screenY - 1, 10, 10)) {
                        toggleSet(HUD_CORES, core.coreId);
                        if (HUD_CORES.contains(core.coreId)) {
                            ACTIVE_CORES.add(core.coreId);
                            globalActive = true;
                            globalHud = true;
                            PacketDistributor.sendToServer(new ThreadMonitorPacket.SubscribeCorePayload(core.coreId, true));
                        }
                        return true;
                    }
// Красный квадратик (Фоновая запись при закрытии окна)
                    if (inRect(mouseX, mouseY, x + 22, screenY - 1, 10, 10)) {
                        toggleSet(BG_REC_CORES, core.coreId);
                        if (BG_REC_CORES.contains(core.coreId)) {
                            ACTIVE_CORES.add(core.coreId);
                            globalActive = true;
                            globalBgRec = true;
                            PacketDistributor.sendToServer(new ThreadMonitorPacket.SubscribeCorePayload(core.coreId, true));
                        }
                        return true;
                    }
// Кнопка индивидуального сброса карточки [↺]
                    if (inRect(mouseX, mouseY, x + w - 12, screenY - 2, 12, 12)) {
                        core.width = DEFAULT_WIDTH;
                        core.boxHeight = DEFAULT_BOX_HEIGHT;
                        core.visibleSamples = DEFAULT_VISIBLE_SAMPLES;
                        core.x = Math.max(8, Math.min(this.width - core.width - 8, core.x));
                        return true;
                    }
                }
                int edgeMask = detectResizeMask(mouseX, mouseY, x, boxTop, w, core.boxHeight);
                if (edgeMask != 0 && (expandHeld || zoomHeld)) {
                    this.activeCard = core;
                    this.isMovingCard = false;
                    this.resizeMask = edgeMask;
                    this.activePixelMode = expandHeld && !zoomHeld;
                    this.startX = core.x;
                    this.startY = core.y;
                    this.startW = core.width;
                    this.startH = core.boxHeight;
                    this.startSamples = core.visibleSamples;
                    return true;
                }
                if (button == 0 && inRect(mouseX, mouseY, x, screenY - 2, w, (boxBottom - screenY) + 2)) {
                    this.activeCard = core;
                    this.isMovingCard = true;
                    this.resizeMask = 0;
                    this.dragOffsetX = (int) mouseX - x;
                    this.dragOffsetY = (int) mouseY - screenY;
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }
    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if ((button == 0 || button == 1) && this.activeCard != null) {
            ClientCoreData c = this.activeCard;
            if (this.isMovingCard && button == 0) {
                int maxX = Math.max(4, this.width - c.width - 4);
                c.x = Math.max(4, Math.min(maxX, (int) mouseX - this.dragOffsetX));
                c.y = Math.max(28, (int) (mouseY + scrollOffset) - this.dragOffsetY);
                return true;
            }
            double worldMouseY = mouseY + scrollOffset;
            int startRight = this.startX + this.startW;
            int startBoxTop = this.startY + 19;
            int startBoxBottom = startBoxTop + this.startH;
            int newW = this.startW;
            int newH = this.startH;
            if ((this.resizeMask & EDGE_LEFT) != 0) {
                int clampedX = Math.max(4, Math.min(startRight - MIN_WIDTH, (int) mouseX));
                newW = Math.min(MAX_WIDTH, startRight - clampedX);
            } else if ((this.resizeMask & EDGE_RIGHT) != 0) {
                newW = Math.max(MIN_WIDTH, Math.min(Math.min(MAX_WIDTH, this.width - this.startX - 4), (int) mouseX - this.startX));
            }
            if ((this.resizeMask & EDGE_TOP) != 0) {
                int clampedTop = Math.max(28 + 19, Math.min(startBoxBottom - MIN_BOX_HEIGHT, (int) worldMouseY));
                newH = Math.min(MAX_BOX_HEIGHT, startBoxBottom - clampedTop);
            } else if ((this.resizeMask & EDGE_BOTTOM) != 0) {
                newH = Math.max(MIN_BOX_HEIGHT, Math.min(MAX_BOX_HEIGHT, (int) worldMouseY - startBoxTop));
            }
            boolean isCorner = ((this.resizeMask & (EDGE_LEFT | EDGE_RIGHT)) != 0)
                    && ((this.resizeMask & (EDGE_TOP | EDGE_BOTTOM)) != 0);
            if (isCorner && CpuMobsClient.isBindHeld(CpuMobsClient.ALIGN_RATIO_KEY) && this.startW > 0 && this.startH > 0) {
                double aspect = (double) this.startW / (double) this.startH;
                double scaleW = (double) newW / (double) this.startW;
                double scaleH = (double) newH / (double) this.startH;
                if (Math.abs(scaleW - 1.0) >= Math.abs(scaleH - 1.0)) {
                    newH = (int) Math.round(newW / aspect);
                } else {
                    newW = (int) Math.round(newH * aspect);
                }
                newW = Math.max(MIN_WIDTH, Math.min(MAX_WIDTH, newW));
                newH = Math.max(MIN_BOX_HEIGHT, Math.min(MAX_BOX_HEIGHT, newH));
            }
            if ((this.resizeMask & EDGE_LEFT) != 0) {
                c.x = Math.max(4, startRight - newW);
            } else {
                c.x = this.startX;
            }
            c.width = newW;
            if ((this.resizeMask & EDGE_TOP) != 0) {
                c.y = Math.max(28, (startBoxBottom - newH) - 19);
            } else {
                c.y = this.startY;
            }
            c.boxHeight = newH;
            if (this.activePixelMode) {
                int scaledSamples = (int) Math.round(this.startSamples * ((double) newW / (double) this.startW));
                c.visibleSamples = Math.max(MIN_VISIBLE_SAMPLES, Math.min(MAX_HISTORY, scaledSamples));
            }
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }
    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if ((button == 0 || button == 1) && this.activeCard != null) {
            this.activeCard = null;
            this.isMovingCard = false;
            this.resizeMask = 0;
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }
    private static boolean inRect(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx <= x + w && my >= y && my <= y + h;
    }
    @Override
    protected void renderBlurredBackground(float partialTick) {
    }
    @Override
    public void renderBackground(@NotNull GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        g.fill(0, 0, this.width, this.height, 0x90101010);
    }
    private static void drawColoredCheckbox(GuiGraphics g, Font font, int x, int y, boolean checked, int accentColor, String label) {
        g.fill(x, y, x + 9, y + 9, 0xFF1A1A1A);
        g.renderOutline(x, y, 9, 9, checked ? accentColor : 0xFF666666);
        if (checked) {
            g.fill(x + 2, y + 2, x + 7, y + 7, accentColor);
        }
        if (label != null) {
            g.drawString(font, label, x + 13, y + 1, checked ? 0xFFFFFF : 0x999999);
        }
    }
    @Override
    public void render(@NotNull GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(g, mouseX, mouseY, partialTick);
        java.util.List<ClientCoreData> cores = getSortedCores();
        ensureDefaultPositions(cores, false);
        String activeLabel = "Мониторинг";
        String hudLabel = "Поверх игры";
        String bgRecLabel = "Фоновая запись";
        String resetLabel = "Сброс";
        this.gActiveW = 14 + this.font.width(activeLabel);
        this.gHudW = 14 + this.font.width(hudLabel);
        this.gBgRecW = 14 + this.font.width(bgRecLabel);
        this.resetAllW = 8 + this.font.width(resetLabel);
        int totalTopW = gActiveW + gHudW + gBgRecW + resetAllW + 36;
        int curX = Math.max(8, (this.width - totalTopW) / 2);
        int barY = 9;
        this.gActiveX = curX; this.gActiveY = barY;
        drawColoredCheckbox(g, this.font, gActiveX, gActiveY, globalActive, COLOR_ACTIVE, activeLabel);
        curX += gActiveW + 12;
        this.gHudX = curX; this.gHudY = barY;
        drawColoredCheckbox(g, this.font, gHudX, gHudY, globalHud, COLOR_HUD, hudLabel);
        curX += gHudW + 12;
        this.gBgRecX = curX; this.gBgRecY = barY;
        drawColoredCheckbox(g, this.font, gBgRecX, gBgRecY, globalBgRec, COLOR_BG_REC, bgRecLabel);
        curX += gBgRecW + 12;
        this.resetAllX = curX; this.resetAllY = barY - 1;
        g.fill(resetAllX, resetAllY, resetAllX + resetAllW, resetAllY + 11, 0xFF2B2B2B);
        g.renderOutline(resetAllX, resetAllY, resetAllW, 11, 0xFFAAAAAA);
        g.drawString(this.font, resetLabel, resetAllX + 4, resetAllY + 2, 0xFFFFFF);
        Component hoveredTooltip = null;
        g.enableScissor(0, 26, this.width, this.height);
        for (ClientCoreData core : cores) {
            int drawY = (int) (core.y - scrollOffset);
            if (drawY + core.boxHeight + 20 < 26 || drawY > this.height) {
                continue;
            }
            Component tip = renderCard(g, this.font, core, core.x, drawY, true, mouseX, mouseY);
            if (tip != null) {
                hoveredTooltip = tip;
            }
        }
        g.disableScissor();
        if (hoveredTooltip != null && mouseY >= 26) {
            g.renderTooltip(this.font, hoveredTooltip, mouseX, mouseY);
        }
    }
    public static void renderHudOverlay(GuiGraphics g) {
        if (!globalActive || !globalHud || CORES.isEmpty()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        Font font = mc.font;
        java.util.List<ClientCoreData> cores = getSortedCores();
        int screenW = mc.getWindow().getGuiScaledWidth();
        int screenH = mc.getWindow().getGuiScaledHeight();
        int fallbackY = 8;
        for (ClientCoreData core : cores) {
            if (!ACTIVE_CORES.contains(core.coreId) || !HUD_CORES.contains(core.coreId)) {
                continue;
            }
            if (core.x < 0 || core.y < 0) {
                core.x = Math.max(6, screenW - core.width - 8);
                core.y = fallbackY;
                fallbackY += core.boxHeight + 16;
            }
            int hudX = Math.max(2, Math.min(Math.max(2, screenW - core.width - 2), core.x));
            int hudY = Math.max(2, Math.min(Math.max(2, screenH - core.boxHeight - 14), core.y));
            renderCard(g, font, core, hudX, hudY, false, -1, -1);
        }
    }
    private static Component renderCard(
            GuiGraphics g,
            Font font,
            ClientCoreData core,
            int x,
            int y,
            boolean editMode,
            int mouseX,
            int mouseY
    ) {
        boolean isCoreActive = ACTIVE_CORES.contains(core.coreId);
        boolean isCoreHud = HUD_CORES.contains(core.coreId);
        boolean isCoreBgRec = BG_REC_CORES.contains(core.coreId);
        boolean streamingNow = globalActive && isCoreActive;
        boolean hudPinned = streamingNow && globalHud && isCoreHud;
        boolean bgRecActive = streamingNow && globalBgRec && isCoreBgRec;
        int w = core.width;
        int boxTop = editMode ? (y + 19) : (y + 10);
        int boxH = core.boxHeight;
        int boxBottom = boxTop + boxH;
        float[] hist = core.history;
        int samples = Math.max(MIN_VISIBLE_SAMPLES, Math.min(hist.length, core.visibleSamples));
        int startIdx = hist.length - samples;
        float minMs = Float.MAX_VALUE;
        float maxMs = 0.0f;
        float sumMs = 0.0f;
        int count = 0;
        for (int i = startIdx; i < hist.length; i++) {
            float v = hist[i];
            if (v > 0.0f) {
                if (v < minMs) minMs = v;
                if (v > maxMs) maxMs = v;
                sumMs += v;
                count++;
            }
        }
        if (count == 0) minMs = 0.0f;
        float avgMs = (count > 0) ? (sumMs / count) : 0.0f;
        if (editMode) {
            drawColoredCheckbox(g, font, x, y - 1, isCoreActive, COLOR_ACTIVE, null);
            drawColoredCheckbox(g, font, x + 11, y - 1, isCoreHud, COLOR_HUD, null);
            drawColoredCheckbox(g, font, x + 22, y - 1, isCoreBgRec, COLOR_BG_REC, null);
            String title = streamingNow
                    ? String.format("§e#%d §7| §b%d сл.", core.coreId, core.slots)
                    : String.format("§8#%d | пауза", core.coreId);
            g.drawString(font, title, x + 35, y, 0xFFFFFF);
            int resetX = x + w - 12;
            int resetY = y - 2;
            g.fill(resetX, resetY, resetX + 12, resetY + 12, 0xFF2A2A2A);
            g.renderOutline(resetX, resetY, 12, 12, 0xFF999999);
            float iconScale = 1.4f;
            String icon = "↺";
            float iconW = font.width(icon) * iconScale;
            float iconH = font.lineHeight * iconScale;
            g.pose().pushPose();
            g.pose().translate(resetX + (12.0f - iconW) / 2.0f + 0.5f, resetY + (12.0f - iconH) / 2.0f + 0.5f, 0.0f);
            g.pose().scale(iconScale, iconScale, 1.0f);
            g.drawString(font, icon, 0, 0, 0xFFFFFF, false);
            g.pose().popPose();
            String nowStr = String.format("%.1f ms", core.lastMs);
            int nowColor = !streamingNow ? 0x777777 : (core.lastMs < 15.0f ? 0x55FF55 : (core.lastMs < 35.0f ? 0xFFAA00 : 0xFF5555));
            g.drawString(font, nowStr, resetX - font.width(nowStr) - 4, y, nowColor);
            int statsY = y + 10;
            g.drawString(font, String.format("min %.1f", minMs), x, statsY, 0xB0B0B0);
            String avgStr = String.format("avg %.1f", avgMs);
            g.drawString(font, avgStr, x + (w - font.width(avgStr)) / 2, statsY, 0xB0B0B0);
            String maxStr = String.format("max %.1f", maxMs);
            g.drawString(font, maxStr, x + w - font.width(maxStr), statsY, 0xB0B0B0);
        } else {
            String hudTitle = String.format("§e#%d", core.coreId);
            g.drawString(font, hudTitle, x + 1, y, 0xFFFFFF);
            String nowStr = String.format("%.1f ms", core.lastMs);
            int nowColor = (core.lastMs < 15.0f) ? 0x55FF55 : (core.lastMs < 35.0f ? 0xFFAA00 : 0xFF5555);
            g.drawString(font, nowStr, x + w - font.width(nowStr) - 1, y, nowColor);
        }
        g.fill(x, boxTop, x + w, boxBottom, editMode ? 0xA8141414 : 0x68101010);
        for (int i = 0; i < samples; i++) {
            float ms = hist[startIdx + i];
            int barX1 = x + 1 + (i * (w - 2)) / samples;
            int barX2 = x + 1 + ((i + 1) * (w - 2)) / samples;
            if (barX2 <= barX1) barX2 = barX1 + 1;
            float ratio = Math.min(1.0f, ms / 50.0f);
            int loadHeight = Math.max(1, (int) (ratio * (boxH - 2)));
            if (editMode) {
                g.fill(barX1, boxTop + 1, barX2, boxBottom - 1, streamingNow ? 0x281EE01E : 0x12555555);
            }
            if (ms > 0.01f) {
                int barColor = !streamingNow
                        ? 0xFF666666
                        : (ms < 15.0f ? 0xD828C840 : (ms < 35.0f ? 0xE6E69128 : 0xF0E63228));
                g.fill(barX1, boxBottom - 1 - loadHeight, barX2, boxBottom - 1, barColor);
            }
        }
        int midY = boxTop + boxH / 2;
        g.fill(x + 1, midY, x + w - 1, midY + 1, 0x38FFFFFF);
        int statusBorder = !streamingNow
                ? 0xFF555555
                : (hudPinned ? (editMode ? COLOR_HUD : 0xA0BB66FF)
                : (bgRecActive ? COLOR_BG_REC
                : (editMode ? COLOR_ACTIVE : 0x9055FF55)));
        int hoverEdges = editMode ? detectResizeMask(mouseX, mouseY, x, boxTop, w, boxH) : 0;
        g.renderOutline(x, boxTop, w, boxH, hoverEdges != 0 ? 0xFFFFFFFF : statusBorder);
        if (editMode) {
            if ((hoverEdges & EDGE_LEFT) != 0) g.fill(x, boxTop, x + 2, boxBottom, 0xFFFFFFFF);
            if ((hoverEdges & EDGE_RIGHT) != 0) g.fill(x + w - 2, boxTop, x + w, boxBottom, 0xFFFFFFFF);
            if ((hoverEdges & EDGE_TOP) != 0) g.fill(x, boxTop, x + w, boxTop + 2, 0xFFFFFFFF);
            if ((hoverEdges & EDGE_BOTTOM) != 0) g.fill(x, boxBottom - 2, x + w, boxBottom, 0xFFFFFFFF);
            String tpsText = String.format("%.1f TPS", core.tps).replace('.', ',');
            int badgeW = font.width(tpsText) + 4;
            g.fill(x + 2, boxTop + 2, x + 2 + badgeW, boxTop + 11, 0xB8202020);
            g.drawString(font, tpsText, x + 4, boxTop + 3, streamingNow ? 0xFFFFFF : 0x888888);
            if (inRect(mouseX, mouseY, x, y - 1, 10, 10)) {
                return Component.literal("§aМониторинг потока: §fвкл/выкл получение данных");
            }
            if (inRect(mouseX, mouseY, x + 11, y - 1, 10, 10)) {
                return Component.literal("§dПоверх игры (HUD): §fзакрепить мини-график после закрытия окна");
            }
            if (inRect(mouseX, mouseY, x + 22, y - 1, 10, 10)) {
                return Component.literal("§cФоновая запись: §fпродолжать запись ленты при закрытом окне");
            }
            if (hoverEdges == 0 && mouseY >= boxTop && mouseY <= boxBottom && mouseX >= x + 1 && mouseX < x + w - 1) {
                int relX = mouseX - (x + 1);
                int idx = Math.min(samples - 1, Math.max(0, (relX * samples) / (w - 2)));
                float sampleMs = hist[startIdx + idx];
                int ticksAgo = samples - 1 - idx;
                return Component.literal(String.format("#%d | %d тик. назад: %.2f ms", core.coreId, ticksAgo, sampleMs));
            }
        }
        return null;
    }
    @Override
    public boolean isPauseScreen() {
        return false;
    }
}