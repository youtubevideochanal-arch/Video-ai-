package com.kathastudio.app.core;

import java.util.List;

/** GBNF grammar: the model can only produce valid scene code with known character names. */
public final class Grammar {
    private static String lit(String s) {
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    private static String choice(String rule, String[] values) {
        StringBuilder b = new StringBuilder(rule).append(" ::= ");
        for (int i = 0; i < values.length; i++) b.append(i > 0 ? " | " : "").append(lit(values[i]));
        return b.append('\n').toString();
    }

    /** For checking a finished frame: the model says OK or writes better code. */
    public static String review(List<String> names, List<String> customBg) {
        return build(names, customBg, false).replace("root ::= scene\n", "root ::= \"OK\" | scene\n");
    }

    public static String build(List<String> names, List<String> customBg, boolean blocks) {
        String[] who = new String[names.size() + 2];
        names.toArray(who);
        who[names.size()] = "Unknown_M";
        who[names.size() + 1] = "Unknown_F";
        String[] places = new String[Scene.BACKGROUNDS.length + customBg.size()];
        System.arraycopy(Scene.BACKGROUNDS, 0, places, 0, Scene.BACKGROUNDS.length);
        for (int i = 0; i < customBg.size(); i++) places[Scene.BACKGROUNDS.length + i] = customBg.get(i);
        return (blocks ? "root ::= block+\nblock ::= \"=== \" [0-9]+ \" ===\\n\" scene\n" : "root ::= scene\n")
                + "scene ::= \"bg=\" bg \" camera=\" cam \" weather=\" sky \"\\n\" actor actor? actor?\n"
                + "actor ::= name \": action=\" action \" emotion=\" emo \" outfit=\" outfit \" color=\" color \" design=\" design \" x=0.\" [1-8] \" face=\" face \" speak=\" yn \"\\n\"\n"
                + choice("name", who) + choice("bg", places) + choice("cam", Scene.CAMERAS)
                + choice("action", Scene.ACTIONS) + choice("emo", Scene.EMOTIONS) + choice("outfit", Scene.OUTFITS)
                + choice("sky", Scene.WEATHERS) + choice("color", Scene.COLORS) + choice("design", Scene.DESIGNS)
                + choice("face", new String[]{"left", "right"}) + choice("yn", new String[]{"yes", "no"});
    }
}
