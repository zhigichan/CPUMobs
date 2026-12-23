package com.zhigichan.cpumobs.ui;

import com.zhigichan.cpumobs.network.ThreadMonitorPacket;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.Collections;
import java.util.List;

public class ThreadMonitorScreen extends Screen {
    private static volatile List<ThreadMonitorPacket.CoreSnapshot> cachedCores = Collections.emptyList();

    private double scrollOffset = 0.0;
    private int requestTimer = 0;

    private static final int CARD_HEIGHT = 68;
    private static final int CARD_GAP = 10;

    public ThreadMonitorScreen() {
        super(Component.literal("Монитор потоков CpuMobs"));
    }

    public static void updateData(List<ThreadMonitorPacket.CoreSnapshot> cores) {
        cachedCores = cores;
    }

    @Override
    protected void init() {
        super.init();
        PacketDistributor.sendToServer(new ThreadMonitorPacket.RequestPayload(true));
    }

    @Override
    public void tick() {
        super.tick();
        requestTimer++;
        if (requestTimer >= 2) {
            requestTimer = 0;
            PacketDistributor.sendToServer(new ThreadMonitorPacket.RequestPayload(true));
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int totalHeight = cachedCores.size() * (CARD_HEIGHT + CARD_GAP);
        int visibleHeight = this.height - 45;
        double maxScroll = Math.max(0, totalHeight - visibleHeight);

        scrollOffset = Math.max(0.0, Math.min(maxScroll, scrollOffset - scrollY * 24.0));
        return true;
    }

    // Отключаем стандартное размытие меню Minecraft 1.21.1 для этого экрана
    @Override
    protected void renderBlurredBackground(float partialTick) {
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        g.fill(0, 0, this.width, this.height, 0xB0101010);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(g, mouseX, mouseY, partialTick);

        String header = String.format("CpuMobs Monitor — Активных потоков: %d (Колёсико мыши — скролл, ESC — закрыть)", cachedCores.size());
        g.drawCenteredString(this.font, header, this.width / 2, 10, 0xFFFFFF);

        int areaTop = 28;
        int areaBottom = this.height - 10;
        int graphWidth = Math.min(360, this.width - 40);
        int leftX = (this.width - graphWidth) / 2;

        g.enableScissor(0, areaTop, this.width, areaBottom);

        for (int i = 0; i != cachedCores.size(); i++) {
            ThreadMonitorPacket.CoreSnapshot core = cachedCores.get(i);
            int cardTop = (int) (areaTop + 6 + i * (CARD_HEIGHT + CARD_GAP) - scrollOffset);
            int cardBottom = cardTop + CARD_HEIGHT;

            if (cardBottom < areaTop || cardTop > areaBottom) {
                continue;
            }

            renderVanillaStyleGraph(g, core, leftX, cardTop, graphWidth);
        }

        g.disableScissor();
    }

    private void renderVanillaStyleGraph(GuiGraphics g, ThreadMonitorPacket.CoreSnapshot core, int x, int y, int width) {
        float[] hist = core.historyMs();
        float minMs = Float.MAX_VALUE;
        float maxMs = 0.0f;
        float sumMs = 0.0f;
        int count = 0;

        for (float v : hist) {
            if (v > 0.0f) {
                if (v < minMs) minMs = v;
                if (v > maxMs) maxMs = v;
                sumMs += v;
                count++;
            }
        }
        if (count == 0) {
            minMs = 0.0f;
        }
        float avgMs = (count > 0) ? (sumMs / count) : 0.0f;

        String coreTitle = String.format("§eCpuMobs-Core-%d §7| §bСтульев: %d", core.coreId(), core.chairs());
        g.drawString(this.font, coreTitle, x, y, 0xFFFFFF);

        int statsY = y + 11;
        String minStr = String.format("%.2f ms min", minMs);
        String avgStr = String.format("%.2f ms avg", avgMs);
        String maxStr = String.format("%.2f ms max", maxMs);

        g.drawString(this.font, minStr, x, statsY, 0xE0E0E0);
        g.drawString(this.font, avgStr, x + (width - this.font.width(avgStr)) / 2, statsY, 0xE0E0E0);
        g.drawString(this.font, maxStr, x + width - this.font.width(maxStr), statsY, 0xE0E0E0);

        int boxTop = y + 22;
        int boxHeight = 42;
        int boxBottom = boxTop + boxHeight;

        g.fill(x, boxTop, x + width, boxBottom, 0x90151515);

        int samples = hist.length;
        for (int i = 0; i != samples; i++) {
            float ms = hist[i];
            int barX1 = x + 1 + (i * (width - 2)) / samples;
            int barX2 = x + 1 + ((i + 1) * (width - 2)) / samples;
            if (barX2 <= barX1) barX2 = barX1 + 1;

            float ratio = Math.min(1.0f, ms / 50.0f);
            int loadHeight = Math.max(1, (int) (ratio * (boxHeight - 2)));

            g.fill(barX1, boxTop + 1, barX2, boxBottom - 1, 0xFF1EE01E);

            if (ms > 0.01f) {
                int barColor = (ms < 15.0f) ? 0xFF8B1A1A : (ms < 35.0f ? 0xFFB85D19 : 0xFFD91E18);
                g.fill(barX1, boxBottom - 1 - loadHeight, barX2, boxBottom - 1, barColor);
            }
        }

        g.renderOutline(x, boxTop, width, boxHeight, 0xFF55FF55);

        String tpsText = String.format("%.1f TPS", core.tps()).replace('.', ',');
        int badgeW = this.font.width(tpsText) + 4;
        g.fill(x + 2, boxTop + 2, x + 2 + badgeW, boxTop + 12, 0xB0252525);
        g.drawString(this.font, tpsText, x + 4, boxTop + 3, 0xFFFFFF);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
