package com.kathastudio.app.core;

/** Logic checker with auto-fix: keeps frames from breaking. (App's own checker, not Anthropic's Rattle.) */
public final class RettleChecker {
    public static final int MAX_ACTORS = 4;

    /** Fixes the scene in place and returns the number of fixes. */
    public static int fix(Scene s) {
        int fixes = 0;
        while (s.actors.size() > MAX_ACTORS) { s.actors.remove(s.actors.size() - 1); fixes++; }
        for (Scene.Actor a : s.actors) {
            if (Float.isNaN(a.x)) { a.x = 0.5f; fixes++; }
            if (a.x < 0.12f) { a.x = 0.12f; fixes++; }
            if (a.x > 0.88f) { a.x = 0.88f; fixes++; }
        }
        // Keep actors from drawing on top of each other.
        for (int i = 1; i < s.actors.size(); i++) {
            for (int j = 0; j < i; j++) {
                if (Math.abs(s.actors.get(i).x - s.actors.get(j).x) < 0.15f) {
                    s.actors.get(i).x = 0.14f + 0.72f * i / Math.max(1, s.actors.size() - 1);
                    fixes++;
                }
            }
        }
        boolean speaker = false;
        for (Scene.Actor a : s.actors) {
            if (a.speaking && speaker) { a.speaking = false; fixes++; }
            speaker |= a.speaking;
        }
        return fixes;
    }
}
