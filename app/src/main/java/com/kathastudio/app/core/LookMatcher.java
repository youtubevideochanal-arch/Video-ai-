package com.kathastudio.app.core;

import java.util.List;

/** Decides whether a face or place seen now is one that is already saved, also across episodes. */
public final class LookMatcher {
    /** Returns the index of the most similar entry above the threshold, or -1. Each entry holds several looks. */
    public static int best(List<List<float[]>> saved, float[] look, float threshold) {
        int found = -1;
        float top = threshold;
        for (int i = 0; i < saved.size(); i++) {
            float s = closest(saved.get(i), look);
            if (s > top) {
                top = s;
                found = i;
            }
        }
        return found;
    }

    public static float closest(List<float[]> looks, float[] look) {
        float top = -1;
        for (float[] old : looks) top = Math.max(top, AudioAnalyzer.similarity(old, look));
        return top;
    }
}
