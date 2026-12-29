package com.kathastudio.app;

import android.content.Context;
import android.util.Base64;

import com.kathastudio.app.core.Scene;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/** Hybrid mode: asks the user's own video-generation server for a scene that the library lacks. */
final class ApiClip {
    static String url(Context c) { return Settings.get(c).getString("apiurl", "").trim(); }
    static String key(Context c) { return Settings.get(c).getString("apikey", "").trim(); }

    private static byte[] bytes(File file) throws IOException {
        if (file.length() == 0 || file.length() > 4_000_000) return null;
        byte[] out = new byte[(int) file.length()];
        try (java.io.DataInputStream in = new java.io.DataInputStream(new FileInputStream(file))) {
            in.readFully(out);
        }
        return out;
    }

    static boolean on(Context c) { return Settings.cloud(c) && url(c).startsWith("https://"); }

    /** Returns an MP4, or null so that the offline renderer draws the scene. */
    static File get(Context c, Scene s, String first, String last, Pipeline.Log log) {
        if (!on(c)) return null;
        try {
            Scene.Actor a = s.actors.isEmpty() ? null : s.actors.get(0);
            String prompt = "photorealistic cinematic drama, " + s.shot + " shot, " + s.bg
                    + (a == null ? "" : ", one person, " + a.emotion + ", " + a.action + ", " + a.outfit + " clothes");
            byte[] image = first == null ? null : bytes(new File(first));
            byte[] end = last == null || last.equals(first) ? null : bytes(new File(last));
            // Fixed words for each character, so the server draws the same person every time.
            String look = a == null ? "" : a.name.equals("Unknown_F")
                    ? "Indian woman, 30 years old, black hair tied back, red saree"
                    : "Indian man, 25 years old, short black hair, white shirt";
            if (a != null) for (Db.Person p : Db.get(c).people()) {
                if (!p.name.equals(a.name)) continue;
                look = p.gender + ", " + p.details;
                prompt += ", " + p.gender + ", " + p.details;
                for (Db.Photo f : Db.get(c).photos(p.id)) {
                    File file = new File(f.path);
                    if (image != null) break;
                    image = bytes(file);
                    if (image != null) break;
                }
            }
            // The same character, place, action and mood reuses one generated clip.
            File out = new File(Files2.dir(c, "generated"),
                    Integer.toHexString((url(c) + prompt + (a == null ? "" : a.name) + first + last + s.take).hashCode()) + ".mp4");
            if (out.length() > 0) return out;
            JSONObject body = new JSONObject().put("prompt", prompt).put("seconds", 2)
                    .put("who", a == null ? "" : a.name).put("look", look).put("place", s.bg).put("shot", s.shot)
                    .put("mood", a == null ? "" : a.emotion + " face, " + a.action).put("seed", out.getName().hashCode() & 0x7fffffff);
            if (image != null) body.put("image", Base64.encodeToString(image, Base64.NO_WRAP));
            if (end != null) body.put("last_image", Base64.encodeToString(end, Base64.NO_WRAP));
            log.say("Cloud Agent: generating a new scene, this can take minutes...");
            HttpURLConnection h = (HttpURLConnection) new URL(url(c)).openConnection();
            File part = new File(out.getPath() + ".part");
            try {
                h.setConnectTimeout(30000);
                h.setReadTimeout(15 * 60 * 1000);
                h.setDoOutput(true);
                h.setRequestMethod("POST");
                h.setRequestProperty("Content-Type", "application/json");
                h.setRequestProperty("Authorization", "Bearer " + key(c));
                try (OutputStream o = h.getOutputStream()) { o.write(body.toString().getBytes("UTF-8")); }
                if (h.getResponseCode() != 200) throw new IOException("Server answered " + h.getResponseCode());
                try (InputStream in = h.getInputStream(); FileOutputStream o = new FileOutputStream(part)) {
                    byte[] b = new byte[1 << 16];
                    for (int n; (n = in.read(b)) > 0; ) o.write(b, 0, n);
                }
                if (part.length() < 1000 || !part.renameTo(out)) throw new IOException("Empty video");
                return out;
            } finally {
                part.delete();
                h.disconnect();
            }
        } catch (Exception e) {
            log.say("Cloud scene failed (" + e.getMessage() + ").");
            return null;
        }
    }
}
