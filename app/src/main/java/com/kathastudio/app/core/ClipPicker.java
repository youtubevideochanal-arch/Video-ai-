package com.kathastudio.app.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Chooses which real reference clip is shown for each second of the new audio. */
public final class ClipPicker {
    public static final class Clip {
        public long id;
        public String person = "", gender = "", tags = "", path = "";
        public int startMs, lengthMs;
        /** Where the face is, 0..1 across the picture. */
        public float ex = 0.5f;
        public boolean face;
    }

    public static final class Pick {
        public final long id;
        public final int fromMs;
        public Pick(long id, int fromMs) { this.id = id; this.fromMs = fromMs; }
    }

    /** Shortest clip used. Under one second it is played a little slower. */
    public static final int MIN_MS = 500;

    private static final String[] STRIKES = {"punch", "kick", "sword", "hit", "fall", "lift"};

    public static boolean isStrike(String action) {
        for (String a : STRIKES) if (a.equals(action)) return true;
        return false;
    }

    private static boolean showsFight(String tags) {
        if (tags.contains("fight")) return true;
        for (String word : tags.split("\\W+")) if (isStrike(word)) return true;
        return false;
    }

    /** True when the tags hold this exact word. */
    private static boolean has(String tags, String word) {
        for (String t : tags.split("\\W+")) if (t.equals(word)) return true;
        return false;
    }

    private static Clip byId(List<Clip> all, long id) {
        for (Clip c : all) if (c.id == id) return c;
        return null;
    }

    /**
     * @param gender   gender of the speaker, used when the speaker has no clip of their own
     * @param used     how many other seconds already show each clip
     * @param previous pick of the second before, or null
     * @param avoid    clip the user rejected for this second, or 0
     * @return null when there is no usable clip
     */
    public static Pick pick(Scene s, String gender, List<Clip> all, Map<Long, Integer> used, Pick previous, long avoid) {
        Scene.Actor actor = s.actors.isEmpty() ? null : s.actors.get(0);
        // Second half of a camera take: let the same clip keep playing.
        if (s.step > 0 && previous != null && avoid == 0) {
            Clip c = byId(all, previous.id);
            if (c != null && previous.fromMs + 2000 <= c.startMs + c.lengthMs && (actor == null || c.person.equals(actor.name)))
                return new Pick(c.id, previous.fromMs + 1000);
        }
        List<Clip> best = new ArrayList<>();
        int top = Integer.MIN_VALUE;
        for (Clip c : all) {
            if (c.lengthMs < MIN_MS) continue;
            String tags = c.tags.toLowerCase(Locale.ROOT);
            // Only the same person (or place, or a fight move) may stand in; otherwise a new scene is drawn.
            boolean same = actor == null ? has(tags, s.bg.toLowerCase(Locale.ROOT)) : c.person.equals(actor.name);
            boolean standIn = actor != null && isStrike(actor.action) && showsFight(tags);
            if (!same && !standIn) continue;
            int score = 0;
            if (actor != null && c.person.equals(actor.name)) score += 100;
            else if (!gender.isEmpty() && c.gender.equals(gender)) score += 30;
            if (actor != null) {
                if (tags.contains(actor.emotion)) score += 6;
                if (isStrike(actor.action)) {
                    // A saved fight move matters more than who is in it.
                    if (has(tags, actor.action)) score += 200;
                    else if (showsFight(tags)) score += 140;
                } else {
                    if (has(tags, actor.action)) score += 6;
                    // A punch must not appear while people are only talking.
                    if (showsFight(tags)) score -= 80;
                }
                if (actor.speaking && c.face) score += 4;
            }
            if (tags.contains(s.bg.toLowerCase(Locale.ROOT))) score += 3;
            Integer times = used.get(c.id);
            if (times != null) score -= 5 * Math.min(times, 4);
            if (previous != null && c.id == previous.id) score -= 8;
            if (c.id == avoid) score -= 50;
            if (score > top) {
                top = score;
                best.clear();
            }
            if (score == top) best.add(c);
        }
        if (best.isEmpty()) return null;
        Clip c = best.get(Math.floorMod(s.take, best.size()));
        Integer times = used.get(c.id);
        int room = c.lengthMs - 1000;
        int offset = times == null || room <= 0 ? 0 : (times * 1000) % (room + 1);
        return new Pick(c.id, c.startMs + offset);
    }
}
