package com.kathastudio.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;

import com.kathastudio.app.core.Scene;
import com.kathastudio.app.core.Srt;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Draws one finished frame: a saved photo shot of the speaker when there is one, otherwise the
 * cartoon scene, then weather, colour grade, impact flash, transition and subtitles.
 */
final class Stage {
    private static final int MESH_W = 64, MESH_H = 48;
    private final Db db;
    private final Painter painter;
    private final boolean cartoonOnly;
    private final Map<String, List<Db.Shot>> shots = new java.util.HashMap<>();
    // A few pictures only, so memory stays small on an 8 GB phone.
    private final Map<String, Bitmap[]> pictures = new LinkedHashMap<String, Bitmap[]>(8, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Bitmap[]> e) { return size() > 6; }
    };
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final float[] mesh = new float[(MESH_W + 1) * (MESH_H + 1) * 2];

    Stage(Context c) {
        db = Db.get(c);
        painter = new Painter(c);
        cartoonOnly = Settings.cartoon(c);
    }

    /** mouth: 0..1, negative for a rounded mouth shape. */
    void draw(Canvas c, int w, int h, Scene s, float t, float time, float mouth, boolean allowPhoto) {
        Db.Shot shot = allowPhoto && !cartoonOnly ? choose(s) : null;
        float progress = (s.step + t) / Math.max(1, s.of);
        boolean speaking = !s.actors.isEmpty() && s.actors.get(0).speaking;
        if (shot == null || !photo(c, w, h, s, shot, progress, time, speaking ? mouth : 0)) cartoon(c, w, h, s, t, time, mouth, progress);
        else painter.weather(c, w, h, s.weather, time);
        grade(c, w, h, s.grade);
    }

    /** Weather and colour tone on top of a real video frame. */
    void finish(Canvas c, int w, int h, Scene s, float time) {
        painter.weather(c, w, h, s.weather, time);
        grade(c, w, h, s.grade);
    }

    private void cartoon(Canvas c, int w, int h, Scene s, float t, float time, float mouth, float progress) {
        c.save();
        float zoom = s.camera.equals("close") ? 1f : s.shot.equals("close") ? 1.3f : s.shot.equals("medium") ? 1.1f : 1f;
        float focus = 0.5f;
        for (Scene.Actor a : s.actors) if (a.speaking) focus = a.x;
        if (s.move.equals("in")) zoom *= 1 + progress * 0.05f;
        else if (s.move.equals("out")) zoom *= 1.05f - progress * 0.05f;
        c.scale(zoom, zoom, w * focus, h * 0.6f);
        painter.draw(c, w, h, s, t, time, mouth);
        c.restore();
    }

    private Db.Shot choose(Scene s) {
        if (s.actors.isEmpty()) return null;
        Scene.Actor a = s.actors.get(0);
        List<Db.Shot> list = shots.get(a.name);
        if (list == null) {
            list = db.shots(a.name);
            shots.put(a.name, list);
        }
        if (list.isEmpty()) return null;
        // A still photo cannot show a body movement, so those seconds are animated instead,
        // unless a saved photo already shows that action.
        if (!a.action.equals("idle") && !a.action.equals("talk") && !a.action.equals("think") && !a.action.equals("cry")) {
            boolean shown = false;
            for (Db.Shot shot : list) shown |= shot.tags.toLowerCase(java.util.Locale.ROOT).contains(a.action);
            if (!shown) return null;
        }
        List<Db.Shot> best = new ArrayList<>();
        int top = -1;
        for (Db.Shot shot : list) {
            String tags = shot.tags.toLowerCase(java.util.Locale.ROOT);
            int score = (tags.contains(a.emotion) ? 2 : 0) + (tags.contains(a.action) ? 2 : 0)
                    + (java.util.Arrays.asList(tags.split("[\\s,.;]+")).contains(s.bg.toLowerCase(java.util.Locale.ROOT)) ? 3 : 0);
            if (score > top) {
                top = score;
                best.clear();
            }
            if (score == top) best.add(shot);
        }
        return best.get(Math.floorMod(s.take, best.size()));
    }

    /** The saved picture that will be used for this second, or null. */
    String keyframe(Scene s) {
        Db.Shot shot = cartoonOnly ? null : choose(s);
        return shot == null ? null : shot.path;
    }

    /** Forgets the cached list after a new picture was saved. */
    void reload() { shots.clear(); }

    /** Sharp picture and a tiny copy that looks blurred when enlarged. */
    private Bitmap[] picture(String path) {
        Bitmap[] b = pictures.get(path);
        if (b == null) {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(path, o);
            o.inSampleSize = 1;
            while (Math.max(o.outWidth, o.outHeight) / o.inSampleSize > 1920) o.inSampleSize *= 2;
            o.inJustDecodeBounds = false;
            Bitmap full = BitmapFactory.decodeFile(path, o);
            if (full == null) return null;
            Bitmap small = Bitmap.createScaledBitmap(full, 48, Math.max(2, 48 * full.getHeight() / full.getWidth()), true);
            b = new Bitmap[]{full, small};
            pictures.put(path, b);
        }
        return b;
    }

    private boolean photo(Canvas c, int w, int h, Scene s, Db.Shot shot, float progress, float time, float mouth) {
        Bitmap[] pic = picture(shot.path);
        if (pic == null) return false;
        Bitmap b = pic[0];
        float bw = b.getWidth(), bh = b.getHeight();
        float aspect = w / (float) h;
        float full = Math.min(bw, bh * aspect);
        float eyes = shot.ed * bw;
        float cropW = full;
        if (eyes > 0 && s.shot.equals("close")) cropW = Math.min(full, eyes * 5.5f * Math.max(1, aspect));
        if (eyes > 0 && s.shot.equals("medium")) cropW = Math.min(full, eyes * 9f * Math.max(1, aspect));
        if (s.move.equals("in")) cropW *= 1 - 0.06f * progress;
        else if (s.move.equals("out")) cropW *= 0.94f + 0.06f * progress;
        else cropW *= 0.95f;
        float cropH = cropW / aspect;
        float cx = eyes > 0 && !s.shot.equals("wide") ? shot.ex * bw : bw / 2;
        float cy = eyes > 0 && !s.shot.equals("wide") ? shot.ey * bh + cropH * 0.14f : bh / 2;
        if (s.move.equals("left")) cx -= (progress - 0.5f) * cropW * 0.05f;
        if (s.move.equals("right")) cx += (progress - 0.5f) * cropW * 0.05f;
        cx = Math.max(cropW / 2, Math.min(bw - cropW / 2, cx));
        cy = Math.max(cropH / 2, Math.min(bh - cropH / 2, cy));
        float scale = w / cropW * (1.004f + 0.003f * (float) Math.sin(time * 2.2f));
        Matrix m = new Matrix();
        m.postTranslate(-cx, -cy);
        m.postScale(scale, scale);
        m.postTranslate(w / 2f, h / 2f);

        // Background layer: blurred and moving slower than the subject (parallax).
        boolean depth = eyes > 0 && !s.shot.equals("wide");
        c.drawColor(Color.BLACK);
        if (depth) {
            float grow = Math.max(w / bw, h / bh) * 1.15f;
            float drift = (progress - 0.5f) * w * 0.015f * (s.move.equals("left") ? 1 : -1);
            c.drawBitmap(pic[1], null, new RectF(w / 2f - bw * grow / 2 + drift, h / 2f - bh * grow / 2,
                    w / 2f + bw * grow / 2 + drift, h / 2f + bh * grow / 2), p);
        }
        float[] face = {shot.ex * bw, shot.ey * bh};
        m.mapPoints(face);
        int layer = depth ? c.saveLayer(0, 0, w, h, null) : c.save();
        warp(c, b, m, shot, Math.abs(mouth));
        if (depth) {
            Paint mask = new Paint(Paint.ANTI_ALIAS_FLAG);
            mask.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
            float radius = Math.max(w, h) * 0.72f;
            mask.setShader(new RadialGradient(face[0], face[1] + h * 0.18f, radius,
                    new int[]{0xFF000000, 0xFF000000, 0x00000000}, new float[]{0, 0.55f, 1}, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, mask);
        }
        c.restoreToCount(layer);
        return true;
    }

    /** Lip movement: the part of the picture below the mouth is pulled down like a jaw. */
    private void warp(Canvas c, Bitmap b, Matrix m, Db.Shot shot, float mouth) {
        float bw = b.getWidth(), bh = b.getHeight();
        float eyes = shot.ed * bw;
        if (eyes <= 0 || mouth < 0.06f) {
            c.drawBitmap(b, m, p);
            return;
        }
        float mx = shot.ex * bw, my = shot.ey * bh + eyes * 1.12f;
        float open = eyes * 0.2f * Math.min(1, mouth);
        int k = 0;
        for (int j = 0; j <= MESH_H; j++) {
            for (int i = 0; i <= MESH_W; i++) {
                float x = bw * i / MESH_W, y = bh * j / MESH_H;
                if (y > my) {
                    float dx = (x - mx) / (eyes * 0.55f), dy = (y - my) / (eyes * 0.7f);
                    y += open * (float) Math.exp(-dx * dx - dy * dy);
                }
                mesh[k++] = x;
                mesh[k++] = y;
            }
        }
        c.save();
        c.concat(m);
        c.drawBitmapMesh(b, MESH_W, MESH_H, mesh, 0, null, 0, p);
        p.setColor(0x9A2A0C10);
        c.drawOval(new RectF(mx - eyes * 0.2f, my - open * 0.1f, mx + eyes * 0.2f, my + open * 0.75f), p);
        p.setColor(Color.BLACK);
        c.restore();
    }

    private void grade(Canvas c, int w, int h, String grade) {
        p.setShader(null);
        int tint = grade.equals("thriller") ? 0x30001828 : grade.equals("warm") ? 0x1CFF9A30 : grade.equals("night") ? 0x40102060 : 0;
        if (tint != 0) c.drawColor(tint);
        if (!grade.equals("none")) {
            p.setColor(Color.BLACK);
            p.setShader(new RadialGradient(w / 2f, h / 2f, (float) Math.hypot(w, h) / 2,
                    new int[]{0, 0, 0x90000000}, new float[]{0, 0.6f, 1}, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, p);
            p.setShader(null);
        }
    }

    void flash(Canvas c) { c.drawColor(0x99FFFFFF); }

    void fade(Canvas c, float shown) { c.drawColor(Color.argb((int) (255 * (1 - shown)), 0, 0, 0)); }

    /** Old picture fades or slides away over the new one. */
    void transition(Canvas c, Bitmap before, String kind, float shown) {
        p.setColor(Color.BLACK);
        if (kind.equals("whip")) {
            c.drawBitmap(before, -before.getWidth() * shown * shown, 0, p);
        } else {
            p.setAlpha((int) (255 * (1 - shown)));
            c.drawBitmap(before, 0, 0, p);
            p.setAlpha(255);
        }
    }

    /** Subtitles in the speaker's colour, with the word being spoken highlighted. */
    void subtitle(Canvas c, int w, int h, List<Srt.Cue> cues, float time, String speaker, String style) {
        Srt.Cue cue = null;
        for (Srt.Cue q : cues) if (time >= q.start && time < q.end) cue = q;
        if (cue == null || cue.text.isEmpty()) return;
        String[] words = cue.text.split("\\s+");
        int now = Math.min(words.length - 1, (int) ((time - cue.start) / Math.max(0.1f, cue.end - cue.start) * words.length));
        int from = now / 7 * 7, to = Math.min(words.length, from + 7);
        float size = Math.min(w, h) * 0.05f;
        p.setShader(null);
        p.setTextSize(size);
        p.setTextAlign(Paint.Align.LEFT);
        float space = p.measureText(" "), total = -space;
        for (int i = from; i < to; i++) total += p.measureText(words[i]) + space;
        if (total > w * 0.94f) {
            size *= w * 0.94f / total;
            p.setTextSize(size);
            space = p.measureText(" ");
            total = w * 0.94f;
        }
        float x = (w - total) / 2, y = h * 0.93f;
        int[] colours = {0xFFFFE066, 0xFF6EE7FF, 0xFFFF9EC7, 0xFF9BFF9B, 0xFFFFB86B, 0xFFC9B6FF};
        int colour = colours[Math.floorMod(speaker.hashCode(), colours.length)];
        if (style.equals("Box")) {
            p.setColor(0xB0000000);
            c.drawRoundRect(new RectF(x - size * 0.4f, y - size * 1.1f, x + total + size * 0.4f, y + size * 0.4f), size * 0.3f, size * 0.3f, p);
        }
        p.setShadowLayer(size * 0.18f, 0, size * 0.06f, Color.BLACK);
        for (int i = from; i < to; i++) {
            p.setColor(i == now && !style.equals("Plain") ? colour : Color.WHITE);
            c.drawText(words[i], x, y, p);
            x += p.measureText(words[i]) + space;
        }
        p.clearShadowLayer();
    }
}
