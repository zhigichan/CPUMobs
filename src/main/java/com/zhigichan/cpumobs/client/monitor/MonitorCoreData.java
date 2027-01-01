package com.zhigichan.cpumobs.client.monitor;

public final class MonitorCoreData {
    public static final int MAX_HISTORY = 240;

    public static final int MIN_PIXEL_W = 44;
    public static final int MAX_PIXEL_W = 240;
    public static final int DEFAULT_PIXEL_W = 180;

    public static final int MIN_PIXEL_H = 20;
    public static final int MAX_PIXEL_H = 120;
    public static final int DEFAULT_PIXEL_H = 40;

    public final int coreId;
    public int slots;
    public float tps;
    public final float[] history = new float[MAX_HISTORY];

    public int x = -1;
    public int y = -1;

    public int pixelW = DEFAULT_PIXEL_W;
    public int pixelH = DEFAULT_PIXEL_H;
    public double zoomX = 1.0;
    public double zoomY = 1.0;

    public MonitorCoreData(int coreId, int slots, float tps, float[] initialHistory) {
        this.coreId = coreId;
        this.slots = slots;
        this.tps = tps;
        if (initialHistory != null && initialHistory.length > 0) {
            int copyLen = Math.min(history.length, initialHistory.length);
            System.arraycopy(initialHistory, initialHistory.length - copyLen, history, history.length - copyLen, copyLen);
        }
    }

    public int getBoxW() {
        return Math.max(44, (int) Math.round(pixelW * zoomX));
    }

    public int getBoxH() {
        return Math.max(20, (int) Math.round(pixelH * zoomY));
    }

    public void pushSample(int newSlots, float newTps, float durationMs) {
        this.slots = newSlots;
        this.tps = newTps;
        System.arraycopy(history, 1, history, 0, history.length - 1);
        history[history.length - 1] = durationMs;
    }

    public void resetLayout(int defaultX, int defaultY) {
        this.x = defaultX;
        this.y = defaultY;
        this.pixelW = DEFAULT_PIXEL_W;
        this.pixelH = DEFAULT_PIXEL_H;
        this.zoomX = 1.0;
        this.zoomY = 1.0;
    }
}
