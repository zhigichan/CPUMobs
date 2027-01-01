package com.zhigichan.cpumobs.client.monitor;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

public final class MonitorCardRenderer {

    public static final int COLOR_ACTIVE = 0xFF55FF55;
    public static final int COLOR_HUD = 0xFFBB66FF;
    public static final int COLOR_BG_REC = 0xFFFF5555;
    public static final int COLOR_HINTS = 0xFF55AAFF;

    private MonitorCardRenderer() {}

    public static void drawColoredCheckbox(GuiGraphics g, Font font, int x, int y, boolean checked, int accentColor, String label) {
        g.fill(x, y, x + 9, y + 9, 0xFF1A1A1A);
        g.renderOutline(x, y, 9, 9, checked ? accentColor : 0xFF666666);
        if (checked) {
            g.fill(x + 2, y + 2, x + 7, y + 7, accentColor);
        }
        if (label != null) {
            g.drawString(font, label, x + 13, y + 1, checked ? 0xFFFFFF : 0x999999);
        }
    }

    public static Component renderCard(
            GuiGraphics g,
            Font font,
            MonitorCoreData core,
            int x,
            int y,
            boolean editMode,
            boolean globalActive,
            boolean globalHud,
            boolean globalBgRec,
            boolean globalHints,
            boolean isCoreActive,
            boolean isCoreHud,
            boolean isCoreBgRec,
            int hoverEdges,
            int mouseX,
            int mouseY
    ) {
        boolean streamingNow = globalActive && isCoreActive;
        boolean hudPinned = streamingNow && globalHud && isCoreHud;
        boolean bgRecActive = streamingNow && globalBgRec && isCoreBgRec;

        int w = core.getBoxW();
        int boxTop = editMode ? (y + 19) : (y + 10);
        int boxH = core.getBoxH();
        int boxBottom = boxTop + boxH;

        float[] hist = core.history;
        int samples = Math.max(MonitorCoreData.MIN_PIXEL_W, Math.min(hist.length, core.pixelW));
        int startIdx = hist.length - samples;
        float scaleMaxMs = Math.max(MonitorCoreData.MIN_PIXEL_H, Math.min(MonitorCoreData.MAX_PIXEL_H, (float) core.pixelH));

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

            String slotsStr = Component.translatable("gui.cpumobs.monitor.slots", core.slots).getString();
            String pausedStr = Component.translatable("gui.cpumobs.monitor.paused").getString();
            String title = streamingNow
                    ? ("§e#" + core.coreId + " §7| §b" + slotsStr)
                    : ("§8#" + core.coreId + " | " + pausedStr);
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

            int statsY = y + 10;
            g.drawString(font, String.format("min %.1f", minMs), x, statsY, 0xB0B0B0);
            String avgStr = String.format("avg %.1f", avgMs);
            g.drawString(font, avgStr, x + (w - font.width(avgStr)) / 2, statsY, 0xB0B0B0);
            String maxStr = String.format("max %.1f", maxMs);
            g.drawString(font, maxStr, x + w - font.width(maxStr), statsY, 0xB0B0B0);
        } else {
            String hudTitle = String.format("§e#%d", core.coreId);
            g.drawString(font, hudTitle, x + 1, y, 0xFFFFFF);

            String statsCompact = (w >= 175)
                    ? String.format("§7min §f%.1f §7avg §e%.1f §7max §c%.1f", minMs, avgMs, maxMs)
                    : String.format("§f%.1f§7/§e%.1f§7/§c%.1f", minMs, avgMs, maxMs);
            g.drawString(font, statsCompact, x + w - font.width(statsCompact) - 1, y, 0xFFFFFF);
        }

        g.fill(x, boxTop, x + w, boxBottom, editMode ? 0xA8141414 : 0x68101010);

        for (int i = 0; i < samples; i++) {
            float ms = hist[startIdx + i];
            int barX1 = x + 1 + (i * (w - 2)) / samples;
            int barX2 = x + 1 + ((i + 1) * (w - 2)) / samples;
            if (barX2 <= barX1) barX2 = barX1 + 1;

            float ratio = Math.min(1.0f, ms / scaleMaxMs);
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

        g.renderOutline(x, boxTop, w, boxH, hoverEdges != 0 ? 0xFFFFFFFF : statusBorder);

        if (editMode) {
            if ((hoverEdges & 1) != 0) g.fill(x, boxTop, x + 2, boxBottom, 0xFFFFFFFF);
            if ((hoverEdges & 2) != 0) g.fill(x + w - 2, boxTop, x + w, boxBottom, 0xFFFFFFFF);
            if ((hoverEdges & 4) != 0) g.fill(x, boxTop, x + w, boxTop + 2, 0xFFFFFFFF);
            if ((hoverEdges & 8) != 0) g.fill(x, boxBottom - 2, x + w, boxBottom, 0xFFFFFFFF);

            String tpsText = String.format("%.1f TPS | %dms", core.tps, core.pixelH).replace('.', ',');
            int badgeW = font.width(tpsText) + 4;
            g.fill(x + 2, boxTop + 2, x + 2 + badgeW, boxTop + 11, 0xB8202020);
            g.drawString(font, tpsText, x + 4, boxTop + 3, streamingNow ? 0xFFFFFF : 0x888888);

            if (globalHints) {
                if (mouseX >= x && mouseX <= x + 10 && mouseY >= y - 1 && mouseY <= y + 9) {
                    return Component.translatable("gui.cpumobs.monitor.tip_active");
                }
                if (mouseX >= x + 11 && mouseX <= x + 21 && mouseY >= y - 1 && mouseY <= y + 9) {
                    return Component.translatable("gui.cpumobs.monitor.tip_hud");
                }
                if (mouseX >= x + 22 && mouseX <= x + 32 && mouseY >= y - 1 && mouseY <= y + 9) {
                    return Component.translatable("gui.cpumobs.monitor.tip_bg_rec");
                }
                if (hoverEdges == 0 && mouseY >= boxTop && mouseY <= boxBottom && mouseX >= x + 1 && mouseX < x + w - 1) {
                    int relX = mouseX - (x + 1);
                    int idx = Math.min(samples - 1, Math.max(0, (relX * samples) / (w - 2)));
                    float sampleMs = hist[startIdx + idx];
                    return Component.literal(String.format("§e#%d: §f%.2f ms", core.coreId, sampleMs));
                }
            }
        }

        return null;
    }
}
