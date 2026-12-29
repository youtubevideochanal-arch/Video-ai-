package com.kathastudio.app.core;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The camera director and continuity checker. It cuts the video into takes of one or two
 * seconds and picks framing, camera movement, colour grade and transition for each.
 */
public final class Director {
    /** quiet[i] is true when second i has no voice. */
    public static void direct(List<Scene> scenes, boolean[] quiet) {
        int take = 0;
        for (int i = 0; i < scenes.size(); ) {
            Scene s = scenes.get(i);
            int length = 1;
            if (i + 1 < scenes.size() && sameShot(s, scenes.get(i + 1)) && (take % 3) != 2) length = 2;
            boolean newPlace = i == 0 || !scenes.get(i - 1).bg.equals(s.bg);
            boolean fight = isFight(s);
            String feeling = s.actors.isEmpty() ? "neutral" : s.actors.get(0).emotion;
            String shot = newPlace ? "wide"
                    : feeling.equals("sad") || feeling.equals("surprised") || feeling.equals("fear") ? "close"
                    : fight ? "medium"
                    : Scene.SHOTS[new int[]{1, 2, 0, 1}[take % 4]];
            String move = fight ? (take % 2 == 0 ? "left" : "right") : new String[]{"in", "out", "in", "left", "right"}[take % 5];
            String grade = fight || feeling.equals("angry") || feeling.equals("fear") ? "thriller"
                    : s.bg.equals("night") || feeling.equals("sad") ? "night" : "warm";
            String cut = "cut";
            if (i > 0 && quiet != null && i - 1 < quiet.length && quiet[i - 1]) cut = "fade";
            else if (i > 0 && newPlace) cut = "dissolve";
            else if (fight && i > 0 && !isFight(scenes.get(i - 1))) cut = "whip";
            for (int k = 0; k < length; k++) {
                Scene part = scenes.get(i + k);
                part.shot = shot;
                part.move = move;
                part.grade = grade;
                part.cut = k == 0 ? cut : "cut";
                part.take = take;
                part.step = k;
                part.of = length;
            }
            i += length;
            take++;
        }
        continuity(scenes);
        eyeContact(scenes);
    }

    private static boolean isFight(Scene s) {
        for (Scene.Actor a : s.actors)
            if (a.action.equals("punch") || a.action.equals("kick") || a.action.equals("sword")) return true;
        return false;
    }

    private static boolean sameShot(Scene a, Scene b) {
        if (!a.bg.equals(b.bg) || a.actors.isEmpty() || b.actors.isEmpty()) return false;
        return a.actors.get(0).name.equals(b.actors.get(0).name)
                && a.actors.get(0).emotion.equals(b.actors.get(0).emotion) && isFight(a) == isFight(b);
    }

    /** A character keeps the same clothes while the place stays the same. */
    static void continuity(List<Scene> scenes) {
        Map<String, Scene.Actor> seen = new HashMap<>();
        String place = null;
        for (Scene s : scenes) {
            if (!s.bg.equals(place)) {
                seen.clear();
                place = s.bg;
            }
            for (Scene.Actor a : s.actors) {
                Scene.Actor first = seen.get(a.name);
                if (first == null) seen.put(a.name, a);
                else {
                    a.outfit = first.outfit;
                    a.color = first.color;
                    a.design = first.design;
                }
            }
        }
    }

    /** Listeners turn towards the speaker. */
    static void eyeContact(List<Scene> scenes) {
        for (Scene s : scenes) {
            Scene.Actor speaker = null;
            for (Scene.Actor a : s.actors) if (a.speaking) speaker = a;
            if (speaker == null) continue;
            for (Scene.Actor a : s.actors) if (a != speaker) a.face = speaker.x < a.x ? "left" : "right";
        }
    }
}
