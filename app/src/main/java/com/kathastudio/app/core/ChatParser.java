package com.kathastudio.app.core;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Finds which seconds a chat message is talking about. */
public final class ChatParser {
    private static final Pattern RANGE = Pattern.compile("(\\d{1,4})\\s*(?:se|to|-|से)\\s*(\\d{1,4})");
    private static final Pattern ONE = Pattern.compile("(?:second|sec|segment|scene|सेकंड)\\s*(\\d{1,4})|(\\d{1,4})\\s*(?:second|sec|s\\b|सेकंड|वें|va\\b|ve\\b)");

    private static final Pattern CLOCK = Pattern.compile("(\\d{1,2}):(\\d{2})(?:\\s*(?:se|to|-|से)\\s*(\\d{1,2}):(\\d{2}))?");

    /** True when the message names a time, a second number or the whole video. */
    public static boolean namesTime(String text) {
        String t = text.toLowerCase(Locale.ROOT);
        return whole(t) || CLOCK.matcher(t).find() || RANGE.matcher(t).find() || ONE.matcher(t).find();
    }

    private static boolean whole(String t) {
        return t.contains("whole video") || t.contains("entire video") || t.contains("full video") || t.contains("every second")
                || t.contains("poori video") || t.contains("puri video") || t.contains("पूरी वीडियो") || t.contains("har second");
    }

    /** Returns zero-based {from, to}, both inside 0..count-1. */
    public static int[] range(String text, int current, int count) {
        String t = text.toLowerCase(Locale.ROOT);
        int from = current, to = current;
        Matcher r = RANGE.matcher(t), o = ONE.matcher(t);
        Matcher k = CLOCK.matcher(t);
        if (whole(t)) {
            from = 0;
            to = count - 1;
        } else if (k.find()) {
            // 0:14 means fourteen seconds after the start.
            from = to = Integer.parseInt(k.group(1)) * 60 + Integer.parseInt(k.group(2));
            if (k.group(3) != null) to = Integer.parseInt(k.group(3)) * 60 + Integer.parseInt(k.group(4)) - 1;
        } else if (r.find()) {
            from = Integer.parseInt(r.group(1)) - 1;
            to = Integer.parseInt(r.group(2)) - 1;
        } else if (o.find()) {
            from = to = Integer.parseInt(o.group(1) != null ? o.group(1) : o.group(2)) - 1;
        }
        from = Math.max(0, Math.min(count - 1, from));
        to = Math.max(from, Math.min(count - 1, to));
        return new int[]{from, to};
    }
}
