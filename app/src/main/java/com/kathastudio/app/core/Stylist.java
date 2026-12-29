package com.kathastudio.app.core;

/** Decides mood and clothes from how the voice sounds and where the scene is. */
public final class Stylist {
    /** level/pitch of this second compared with the usual values of this audio or character. */
    public static String mood(float level, float usualLevel, float pitch, float usualPitch) {
        if (pitch <= 0 || usualLevel <= 0 || usualPitch <= 0) return "neutral";
        float loud = level / usualLevel, high = pitch / usualPitch;
        if (loud > 1.35f) return "angry";
        if (high > 1.18f) return "surprised";
        if (loud < 0.65f && high < 0.97f) return "sad";
        return "neutral";
    }

    /** Spoken words win, then the place, then the voice, then the character's usual clothes. */
    public static String outfit(String spoken, String bg, String mood, String usual) {
        if (spoken != null) return spoken;
        if (bg.equals("battlefield") || bg.equals("cave")) return "warrior";
        if (bg.equals("palace")) return "royal";
        if (mood.equals("angry")) return "warrior";
        if (bg.equals("night") && mood.equals("sad")) return "night";
        return usual;
    }
}
