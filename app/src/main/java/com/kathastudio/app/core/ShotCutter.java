package com.kathastudio.app.core;

/** Finds camera cuts in a reference video by comparing small frame signatures. */
public final class ShotCutter {
    private static final int GW = 16, GH = 9, BINS = 64;

    /** A 16x9 brightness map followed by a 64 colour histogram. */
    public static float[] signature(int[] argb, int w, int h) {
        float[] out = new float[GW * GH + BINS];
        int[] count = new int[GW * GH];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int c = argb[y * w + x];
                int cell = (y * GH / h) * GW + x * GW / w;
                out[cell] += (((c >> 16) & 255) * 3 + ((c >> 8) & 255) * 6 + (c & 255)) / 10f;
                count[cell]++;
                out[GW * GH + ((c >> 22) & 3) * 16 + ((c >> 14) & 3) * 4 + ((c >> 6) & 3)] += 1f / (w * h);
            }
        }
        for (int i = 0; i < count.length; i++) out[i] /= Math.max(1, count[i]);
        return out;
    }

    /** How much the picture moved between two frames of one shot. */
    public static float motion(float[] a, float[] b) {
        float light = 0;
        for (int i = 0; i < GW * GH; i++) light += Math.abs(a[i] - b[i]);
        return light / (GW * GH);
    }

    /** True when the two frames belong to different shots. */
    public static boolean cut(float[] a, float[] b) {
        float light = 0;
        for (int i = 0; i < GW * GH; i++) light += Math.abs(a[i] - b[i]);
        light /= GW * GH;
        float shared = 0;
        for (int i = GW * GH; i < a.length; i++) shared += Math.min(a[i], b[i]);
        return light > 30 || shared < 0.6f || (light > 18 && shared < 0.8f);
    }
}
