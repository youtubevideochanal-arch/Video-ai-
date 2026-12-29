package com.kathastudio.app.core;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Parses subtitle output of the speech-to-text engine. */
public final class Srt {
    public static final class Cue {
        public float start, end;
        public String text = "";
    }

    private static final Pattern TIME = Pattern.compile(
            "(\\d+):(\\d+):(\\d+)[,.](\\d+)\\s*-->\\s*(\\d+):(\\d+):(\\d+)[,.](\\d+)");

    public static List<Cue> parse(String srt) {
        List<Cue> out = new ArrayList<>();
        Cue cur = null;
        for (String raw : srt.split("\n")) {
            String line = raw.trim();
            Matcher m = TIME.matcher(line);
            if (m.find()) {
                cur = new Cue();
                cur.start = secs(m, 1);
                cur.end = secs(m, 5);
                out.add(cur);
            } else if (line.isEmpty()) {
                cur = null;
            } else if (cur != null) {
                cur.text = (cur.text + " " + line).trim();
            }
        }
        return out;
    }

    private static float secs(Matcher m, int g) {
        return Integer.parseInt(m.group(g)) * 3600 + Integer.parseInt(m.group(g + 1)) * 60
                + Integer.parseInt(m.group(g + 2)) + Integer.parseInt(m.group(g + 3)) / 1000f;
    }

    /** Text overlapping the second [sec, sec+1). */
    public static String textAt(List<Cue> cues, int sec) {
        StringBuilder b = new StringBuilder();
        for (Cue c : cues) if (c.start < sec + 1 && c.end > sec) b.append(c.text).append(' ');
        return b.toString().trim();
    }
}
