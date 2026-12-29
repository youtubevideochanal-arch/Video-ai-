package com.kathastudio.app.core;

/** Offline voice analysis on 16 kHz mono PCM in [-1, 1]. */
public final class AudioAnalyzer {
    public static final int RATE = 16000;
    public static final int VEC = 13;

    public static float rms(float[] p, int from, int to) {
        from = Math.max(0, from);
        to = Math.min(p.length, to);
        if (to <= from) return 0;
        double s = 0;
        for (int i = from; i < to; i++) s += p[i] * p[i];
        return (float) Math.sqrt(s / (to - from));
    }

    /** True when the sound jumps suddenly, like a blow or a crash. */
    public static boolean impact(float[] p, int from, int to) {
        float before = -1;
        for (int s = Math.max(0, from); s + 800 <= Math.min(p.length, to); s += 800) {
            float now = rms(p, s, s + 800);
            if (before >= 0 && now > 0.12f && now > before * 2.5f) return true;
            before = now;
        }
        return false;
    }

    /** Median pitch in Hz of the voiced frames, or 0 when there is no voice. */
    public static float pitch(float[] p, int from, int to) {
        float[] found = new float[1 + Math.max(0, to - from) / 320];
        int n = 0;
        int win = 640;
        for (int s = Math.max(0, from); s + win + 230 < Math.min(p.length, to) && n < found.length; s += 320) {
            if (rms(p, s, s + win) < 0.015f) continue;
            double[] c = new double[231];
            double best = 0;
            for (int lag = 40; lag <= 230; lag++) {
                double num = 0, e1 = 0, e2 = 0;
                for (int i = 0; i < win; i++) {
                    float a = p[s + i], b = p[s + i + lag];
                    num += a * b; e1 += a * a; e2 += b * b;
                }
                c[lag] = num / Math.sqrt(e1 * e2 + 1e-12);
                best = Math.max(best, c[lag]);
            }
            if (best < 0.5) continue;
            // First strong peak avoids picking an octave below.
            for (int lag = 41; lag < 230; lag++) {
                if (c[lag] >= 0.9 * best && c[lag] >= c[lag - 1] && c[lag] >= c[lag + 1]) {
                    found[n++] = (float) RATE / lag;
                    break;
                }
            }
        }
        if (n == 0) return 0;
        java.util.Arrays.sort(found, 0, n);
        return found[n / 2];
    }

    public static String gender(float pitchHz) {
        if (pitchHz <= 0) return "";
        return pitchHz < 165 ? "male" : "female";
    }

    /** Average MFCC (without loudness term) of voiced frames; null if too little voice. */
    public static float[] voicePrint(float[] p, int from, int to) {
        int size = 512, hop = 256, bands = 26, used = 0;
        double[] sum = new double[VEC];
        double[] re = new double[size], im = new double[size];
        int[] edge = new int[bands + 2];
        double top = mel(RATE / 2.0);
        for (int i = 0; i < edge.length; i++) {
            double hz = 700 * (Math.pow(10, top * i / (bands + 1) / 2595) - 1);
            edge[i] = (int) Math.floor((size + 1) * hz / RATE);
        }
        for (int s = Math.max(0, from); s + size <= Math.min(p.length, to); s += hop) {
            if (rms(p, s, s + size) < 0.015f) continue;
            for (int i = 0; i < size; i++) {
                re[i] = p[s + i] * (0.54 - 0.46 * Math.cos(2 * Math.PI * i / (size - 1)));
                im[i] = 0;
            }
            fft(re, im);
            double[] e = new double[bands];
            for (int b = 0; b < bands; b++) {
                for (int k = edge[b]; k < edge[b + 2] && k <= size / 2; k++) {
                    double w = k < edge[b + 1]
                            ? (k - edge[b]) / (double) Math.max(1, edge[b + 1] - edge[b])
                            : (edge[b + 2] - k) / (double) Math.max(1, edge[b + 2] - edge[b + 1]);
                    e[b] += w * (re[k] * re[k] + im[k] * im[k]);
                }
                e[b] = Math.log(e[b] + 1e-9);
            }
            for (int c = 0; c < VEC; c++) {
                double v = 0;
                for (int b = 0; b < bands; b++) v += e[b] * Math.cos(Math.PI * (c + 1) * (b + 0.5) / bands);
                sum[c] += v;
            }
            used++;
        }
        if (used < 8) return null;
        float[] out = new float[VEC];
        for (int c = 0; c < VEC; c++) out[c] = (float) (sum[c] / used);
        return out;
    }

    /** Cosine similarity, -1..1. */
    public static float similarity(float[] a, float[] b) {
        if (a == null || b == null || a.length != b.length) return -1;
        double d = 0, x = 0, y = 0;
        for (int i = 0; i < a.length; i++) { d += a[i] * b[i]; x += a[i] * a[i]; y += b[i] * b[i]; }
        return (float) (d / Math.sqrt(x * y + 1e-12));
    }

    private static double mel(double hz) { return 2595 * Math.log10(1 + hz / 700); }

    private static void fft(double[] re, double[] im) {
        int n = re.length;
        for (int i = 1, j = 0; i < n; i++) {
            int bit = n >> 1;
            for (; (j & bit) != 0; bit >>= 1) j ^= bit;
            j ^= bit;
            if (i < j) { double t = re[i]; re[i] = re[j]; re[j] = t; t = im[i]; im[i] = im[j]; im[j] = t; }
        }
        for (int len = 2; len <= n; len <<= 1) {
            double ang = -2 * Math.PI / len;
            for (int i = 0; i < n; i += len) {
                for (int k = 0; k < len / 2; k++) {
                    double wr = Math.cos(ang * k), wi = Math.sin(ang * k);
                    int a = i + k, b = i + k + len / 2;
                    double vr = re[b] * wr - im[b] * wi, vi = re[b] * wi + im[b] * wr;
                    re[b] = re[a] - vr; im[b] = im[a] - vi;
                    re[a] += vr; im[a] += vi;
                }
            }
        }
    }
}
