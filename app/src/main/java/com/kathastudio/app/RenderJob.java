package com.kathastudio.app;

import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.provider.MediaStore;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Builds job.zip (chunks.json + media) for the 3D render workflow. */
final class RenderJob {
    private static final List<String> TAGS = Arrays.asList("calm", "talk", "angry", "sad", "happy");

    static int export(Context c, Uri media, String words, Pipeline.Log log) throws IOException, JSONException {
        File src = new File(c.getCacheDir(), "job_media");
        try {
            Files2.importUri(c, media, src);
            log.say("Analysing audio...");
            float[] pcm = Media.pcm16k(src);
            if (pcm.length < 1600) throw new IOException("The audio is too short");
            JSONObject spec = build(pcm, words.toLowerCase(Locale.ROOT), true);
            if (!valid(spec)) spec = build(pcm, "", false);
            if (!valid(spec)) throw new IOException("Could not make a valid chunk file");
            ContentValues v = new ContentValues();
            v.put(MediaStore.Downloads.DISPLAY_NAME, "job.zip");
            v.put(MediaStore.Downloads.MIME_TYPE, "application/zip");
            Uri u = c.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
            if (u == null) throw new IOException("Could not save to Downloads");
            try (ZipOutputStream z = new ZipOutputStream(c.getContentResolver().openOutputStream(u));
                 InputStream in = new FileInputStream(src)) {
                z.putNextEntry(new ZipEntry("chunks.json"));
                z.write(spec.toString().getBytes("UTF-8"));
                z.putNextEntry(new ZipEntry("media.bin"));
                byte[] b = new byte[1 << 16];
                for (int n; (n = in.read(b)) > 0; ) z.write(b, 0, n);
            }
            return spec.getJSONArray("chunks").length();
        } finally {
            src.delete();
        }
    }

    /** words: "angry" sets every chunk, "0:14 sad" sets the chunk at that time. */
    private static JSONObject build(float[] pcm, String words, boolean effects) throws JSONException {
        double[] e = new double[pcm.length / 1600]; // one value per 0.1 s at 16 kHz
        for (int i = 0; i < e.length; i++) {
            double s = 0;
            for (int k = 0; k < 1600; k++) s += pcm[i * 1600 + k] * pcm[i * 1600 + k];
            e[i] = Math.sqrt(s / 1600);
        }
        double[] sorted = e.clone();
        Arrays.sort(sorted);
        double peak = Math.max(sorted[sorted.length * 95 / 100], 0.01);
        Matcher m = Pattern.compile("(\\d+):(\\d\\d)\\s+(\\w+)").matcher(words);
        int at = -1;
        String one = null, all = null;
        if (m.find() && TAGS.contains(m.group(3))) {
            at = (Integer.parseInt(m.group(1)) * 60 + Integer.parseInt(m.group(2))) / 2;
            one = m.group(3);
        } else for (String w : words.split("\\W+")) if (TAGS.contains(w)) all = w;

        JSONArray chunks = new JSONArray();
        for (int i = 0; i * 20 < e.length; i++) {
            int n = Math.min(20, e.length - i * 20);
            JSONArray jaw = new JSONArray();
            double sum = 0;
            boolean onset = false;
            for (int k = 0; k < n; k++) {
                double x = e[i * 20 + k];
                sum += x;
                if (k > 0 && x - e[i * 20 + k - 1] > peak * 0.6) onset = true;
                double open = x / peak < 0.08 ? 0 : Math.min(1, x / peak);
                jaw.put(new JSONObject().put("t", k / 10.0).put("v", open));
            }
            String emotion = i == at ? one : all != null ? all : sum / n / peak < 0.25 ? "calm" : "talk";
            JSONObject camera = new JSONObject()
                    .put("zoom", effects && i % 3 == 0 ? 1.15 : 1.0)
                    .put("pan", !effects ? 0 : i % 2 == 0 ? 0.05 : -0.05)
                    .put("shake", effects && onset ? 0.6 : 0);
            chunks.put(new JSONObject().put("id", i + 1).put("duration_sec", n / 10.0)
                    .put("emotion", emotion).put("camera", camera).put("jaw", jaw));
        }
        return new JSONObject().put("version", 1).put("chunks", chunks);
    }

    private static boolean in(double x, double lo, double hi) { return x >= lo && x <= hi; }

    /** Same rules as worker/schema.py. */
    private static boolean valid(JSONObject spec) {
        try {
            JSONArray chunks = spec.getJSONArray("chunks");
            for (int i = 0; i < chunks.length(); i++) {
                JSONObject c = chunks.getJSONObject(i), cam = c.getJSONObject("camera");
                JSONArray jaw = c.getJSONArray("jaw");
                if (c.getInt("id") != i + 1 || !in(c.getDouble("duration_sec"), 0.1, 2)
                        || !TAGS.contains(c.getString("emotion")) || !in(cam.getDouble("zoom"), 0.8, 2)
                        || !in(cam.getDouble("pan"), -0.5, 0.5) || !in(cam.getDouble("shake"), 0, 1)
                        || jaw.length() == 0) return false;
                for (int k = 0; k < jaw.length(); k++) {
                    JSONObject key = jaw.getJSONObject(k);
                    if (!in(key.getDouble("t"), 0, 2) || !in(key.getDouble("v"), 0, 1)) return false;
                }
            }
            return chunks.length() > 0;
        } catch (JSONException e) {
            return false;
        }
    }
}
