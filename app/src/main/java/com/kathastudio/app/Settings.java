package com.kathastudio.app;

import android.content.Context;
import android.content.SharedPreferences;

/** All user settings in one place. */
final class Settings {
    static SharedPreferences get(Context c) { return c.getSharedPreferences("settings", 0); }

    static boolean safe(Context c) { return get(c).getBoolean("safe", true); }
    static boolean draft(Context c) { return get(c).getBoolean("draft", false); }
    static boolean resume(Context c) { return get(c).getBoolean("resume", true); }
    static boolean captions(Context c) { return false; }
    static boolean shorts(Context c) { return get(c).getBoolean("shorts", false); }
    static boolean cartoon(Context c) { return get(c).getBoolean("cartoon", false); }
    static boolean sfx(Context c) { return get(c).getBoolean("sfx", false); }
    static boolean aiCheck(Context c) { return get(c).getBoolean("aicheck", false); }
    static boolean keepVideo(Context c) { return get(c).getBoolean("keepvideo", true); }
    static boolean real(Context c) { return get(c).getBoolean("real", true); }
    static boolean english(Context c) { return true; }
    static boolean cloud(Context c) { return get(c).getBoolean("cloud", false); }
    static String captionStyle(Context c) { return get(c).getString("capstyle", "Highlight"); }
    static int threads(Context c) { return get(c).getInt("threads", 4); }

    /** Short side of the normal video: 360 draft, otherwise 720. */
    static int quality(Context c) { return draft(c) ? 360 : 720; }
}
