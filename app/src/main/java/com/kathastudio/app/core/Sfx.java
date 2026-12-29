package com.kathastudio.app.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Sound effects made by code, so no sound files are needed. */
public final class Sfx {
    public static final class Event {
        public final String kind;
        public final float at;
        Event(String kind, float at) { this.kind = kind; this.at = at; }
    }

    public static List<Event> events(List<Scene> scenes) {
        List<Event> out = new ArrayList<>();
        for (int i = 0; i < scenes.size(); i++) {
            Scene s = scenes.get(i);
            boolean strike = false, steps = false;
            for (Scene.Actor a : s.actors) {
                strike |= a.action.equals("punch") || a.action.equals("kick") || a.action.equals("sword");
                steps |= a.action.equals("walk") || a.action.equals("run");
            }
            if (strike) out.add(new Event("punch", i + 0.4f));
            else if (steps) {
                out.add(new Event("step", i + 0.15f));
                out.add(new Event("step", i + 0.65f));
            }
            if (s.cut.equals("whip")) out.add(new Event("whoosh", i));
            if (i > 0 && s.cut.equals("dissolve")) out.add(new Event("door", i));
        }
        return out;
    }

    /** Mono samples in -1..1 at the given rate. */
    public static float[] make(String kind, int rate) {
        float seconds = kind.equals("whoosh") ? 0.4f : kind.equals("door") ? 0.3f : 0.18f;
        float[] out = new float[(int) (rate * seconds)];
        Random random = new Random(kind.hashCode());
        float low = 0;
        for (int i = 0; i < out.length; i++) {
            float x = i / (float) out.length, t = i / (float) rate;
            float noise = random.nextFloat() * 2 - 1;
            if (kind.equals("punch")) {
                low += 0.25f * (noise - low);
                out[i] = (float) ((low + 0.7 * Math.sin(2 * Math.PI * 80 * t)) * Math.exp(-7 * x) * 0.6);
            } else if (kind.equals("whoosh")) {
                low += (0.03f + 0.3f * x) * (noise - low);
                out[i] = (float) (low * Math.sin(Math.PI * x) * 0.5);
            } else if (kind.equals("door")) {
                low += 0.08f * (noise - low);
                out[i] = (float) ((low + 0.4 * Math.sin(2 * Math.PI * 140 * t)) * Math.exp(-9 * x) * 0.5);
            } else {
                low += 0.12f * (noise - low);
                out[i] = (float) (low * Math.exp(-12 * x) * 0.7);
            }
        }
        return out;
    }

    /** Background music gain: quiet while someone speaks. */
    public static float duck(float voiceLevel) {
        return voiceLevel > 0.02f ? 0.07f : 0.22f;
    }
}
