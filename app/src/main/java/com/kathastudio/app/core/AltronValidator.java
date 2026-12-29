package com.kathastudio.app.core;

import java.util.ArrayList;
import java.util.List;

/** Syntax checker for scene code. Reports line numbers so only the bad line needs fixing. */
public final class AltronValidator {
    public static final class Result {
        public final Scene scene = new Scene();
        public final List<String> errors = new ArrayList<>();
        public boolean ok() { return errors.isEmpty(); }
    }

    private static boolean in(String v, String[] set) {
        for (String s : set) if (s.equals(v)) return true;
        return false;
    }

    public static Result parse(String code) {
        Result r = new Result();
        boolean header = false;
        String[] lines = code == null ? new String[0] : code.split("\n");
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.isEmpty() || line.startsWith("#")) continue;
            int n = i + 1;
            if (line.startsWith("bg=")) {
                header = true;
                for (String tok : line.split("\\s+")) {
                    String[] kv = tok.split("=", 2);
                    if (kv.length != 2 || kv[1].isEmpty()) { r.errors.add("Line " + n + ": '" + tok + "' is not valid"); continue; }
                    if (kv[0].equals("bg")) r.scene.bg = kv[1];
                    else if (kv[0].equals("weather")) {
                        if (in(kv[1], Scene.WEATHERS)) r.scene.weather = kv[1];
                        else r.errors.add("Line " + n + ": weather '" + kv[1] + "' is not supported (none/rain/snow/fire/fog/storm)");
                    } else if (kv[0].equals("camera")) {
                        if (in(kv[1], Scene.CAMERAS)) r.scene.camera = kv[1];
                        else r.errors.add("Line " + n + ": camera '" + kv[1] + "' is not supported (wide/close/shake/zoom/pan)");
                    } else if (kv[0].equals("shot") && in(kv[1], Scene.SHOTS)) r.scene.shot = kv[1];
                    else if (kv[0].equals("move") && in(kv[1], Scene.MOVES)) r.scene.move = kv[1];
                    else if (kv[0].equals("grade") && in(kv[1], Scene.GRADES)) r.scene.grade = kv[1];
                    else if (kv[0].equals("cut") && in(kv[1], Scene.CUTS)) r.scene.cut = kv[1];
                    else if ((kv[0].equals("take") || kv[0].equals("step") || kv[0].equals("of")) && kv[1].matches("\\d{1,5}")) {
                        int value = Integer.parseInt(kv[1]);
                        if (kv[0].equals("take")) r.scene.take = value;
                        else if (kv[0].equals("step")) r.scene.step = value;
                        else r.scene.of = Math.max(1, value);
                    } else r.errors.add("Line " + n + ": unknown or invalid '" + tok + "'");
                }
                continue;
            }
            int colon = line.indexOf(':');
            if (colon <= 0) { r.errors.add("Line " + n + ": write 'Name: action=...'"); continue; }
            Scene.Actor a = new Scene.Actor();
            a.name = line.substring(0, colon).trim();
            for (String tok : line.substring(colon + 1).trim().split("\\s+")) {
                if (tok.isEmpty()) continue;
                String[] kv = tok.split("=", 2);
                if (kv.length != 2 || kv[1].isEmpty()) { r.errors.add("Line " + n + ": '" + tok + "' is not valid"); continue; }
                String k = kv[0], v = kv[1];
                if (k.equals("action")) { if (in(v, Scene.ACTIONS)) a.action = v; else r.errors.add("Line " + n + ": action '" + v + "' is not supported"); }
                else if (k.equals("emotion")) { if (in(v, Scene.EMOTIONS)) a.emotion = v; else r.errors.add("Line " + n + ": emotion '" + v + "' is not supported"); }
                else if (k.equals("outfit")) { if (in(v, Scene.OUTFITS)) a.outfit = v; else r.errors.add("Line " + n + ": outfit '" + v + "' is not supported"); }
                else if (k.equals("color")) { if (in(v, Scene.COLORS)) a.color = v; else r.errors.add("Line " + n + ": color '" + v + "' is not supported"); }
                else if (k.equals("design")) { if (in(v, Scene.DESIGNS)) a.design = v; else r.errors.add("Line " + n + ": design '" + v + "' is not supported"); }
                else if (k.equals("face")) { if (v.equals("left") || v.equals("right")) a.face = v; else r.errors.add("Line " + n + ": face left/right"); }
                else if (k.equals("speak")) { if (v.equals("yes") || v.equals("no")) a.speaking = v.equals("yes"); else r.errors.add("Line " + n + ": speak yes/no"); }
                else if (k.equals("x")) {
                    try { a.x = Float.parseFloat(v); } catch (NumberFormatException e) { r.errors.add("Line " + n + ": x must be a number"); }
                } else r.errors.add("Line " + n + ": unknown key '" + k + "'");
            }
            r.scene.actors.add(a);
        }
        if (!header) r.errors.add("The first line 'bg=... camera=...' is required");
        return r;
    }
}
