package com.kathastudio.app.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Finds the seconds a chat message is about when it has no time in it. */
public final class SceneFinder {
    private static final String[] FIGHT_WORDS = {"fight", "punch", "kick", "sword", "attack", "slap", "hit", "ladai", "mukka", "लड़ाई", "मुक्का"};

    /** Returns zero-based seconds that best match the message, empty when nothing matches. */
    public static List<Integer> find(String message, List<Scene> scenes, List<String> dialogue) {
        // In "change the fight scene to forest" only the part before "to" says which scene.
        String[] parts = message.split("(?i)\\s(?:to|into)\\s", 2);
        if (parts.length == 2) {
            List<Integer> named = match(parts[0], scenes, dialogue);
            if (!named.isEmpty()) return named;
        }
        return match(message, scenes, dialogue);
    }

    private static List<Integer> match(String message, List<Scene> scenes, List<String> dialogue) {
        String t = message.toLowerCase(Locale.ROOT);
        boolean fight = false;
        for (String w : FIGHT_WORDS) fight |= t.contains(w);
        String bg = RulePlanner.background(t), action = RulePlanner.action(t), mood = RulePlanner.emotion(t), sky = RulePlanner.weather(t);
        // "fight" means any kind of strike, not only a punch.
        if (fight && "punch".equals(action) && !t.contains("punch") && !t.contains("mukka") && !t.contains("मुक्का")) action = null;
        int[] score = new int[scenes.size()];
        int best = 0;
        for (int i = 0; i < scenes.size(); i++) {
            Scene s = scenes.get(i);
            int n = 0;
            boolean strikes = false;
            for (Scene.Actor a : s.actors) {
                if (t.contains(a.name.toLowerCase(Locale.ROOT))) n += 2;
                if (action != null && a.action.equals(action)) n += 3;
                if (mood != null && a.emotion.equals(mood)) n += 3;
                strikes |= a.action.equals("punch") || a.action.equals("kick") || a.action.equals("sword") || a.action.equals("hit");
            }
            if (fight && strikes) n += 4;
            if (bg != null && s.bg.equals(bg)) n += 2;
            if (sky != null && !sky.equals("none") && s.weather.equals(sky)) n += 2;
            if (dialogue != null && i < dialogue.size()) {
                String said = dialogue.get(i).toLowerCase(Locale.ROOT);
                for (String word : t.split("[\\s,.!?]+")) if (word.length() > 4 && said.contains(word)) n += 1;
            }
            score[i] = n;
            best = Math.max(best, n);
        }
        List<Integer> out = new ArrayList<>();
        if (best == 0) return out;
        for (int i = 0; i < score.length; i++) if (score[i] == best) out.add(i);
        return out;
    }
}
