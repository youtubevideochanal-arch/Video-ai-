package com.kathastudio.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;

import com.kathastudio.app.core.Scene;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Turns scene code into frames: a 2D cut-out puppet with the saved face photo as head. */
final class Painter {
    private final Db db;
    private final Map<String, Bitmap> cache = new HashMap<>();
    private final Map<String, Db.Person> people = new HashMap<>();
    private final Map<String, List<Db.Photo>> photos = new HashMap<>();
    private final Map<String, String> backgrounds = new HashMap<>();
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

    Painter(Context c) {
        db = Db.get(c);
        for (Db.Person x : db.people()) {
            people.put(x.name.toLowerCase(), x);
            photos.put(x.name.toLowerCase(), db.photos(x.id));
        }
        for (String[] b : db.backgrounds()) backgrounds.put(b[0].toLowerCase(), b[1]);
    }

    private Bitmap load(String path) {
        Bitmap b = cache.get(path);
        if (b == null) {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(path, o);
            o.inSampleSize = 1;
            while (Math.max(o.outWidth, o.outHeight) / o.inSampleSize > 1920) o.inSampleSize *= 2;
            o.inJustDecodeBounds = false;
            b = BitmapFactory.decodeFile(path, o);
            if (b != null) cache.put(path, b);
        }
        return b;
    }

    /** t runs 0..1 inside the second, time is seconds from the start, mouth is 0..1. */
    void draw(Canvas c, int w, int h, Scene s, float t, float time, float mouth) {
        c.save();
        float zoom = s.camera.equals("close") ? 1.45f : 1f;
        float focus = 0.5f;
        for (Scene.Actor a : s.actors) if (a.speaking) focus = a.x;
        if (zoom > 1) c.scale(zoom, zoom, w * focus, h * 0.5f);
        if (s.camera.equals("shake")) c.translate((float) Math.sin(time * 71) * w * 0.006f, (float) Math.cos(time * 63) * h * 0.008f);
        float push = s.camera.equals("zoom") ? t * 0.12f : 0;
        float slide = s.camera.equals("pan") ? (t - 0.5f) * w * 0.07f : 0;
        c.save();
        c.scale(1.08f + push * 0.5f, 1.08f + push * 0.5f, w * 0.5f, h * 0.6f);
        c.translate(slide * 0.4f, 0);
        background(c, w, h, s.bg, time);
        c.restore();
        c.save();
        c.scale(1 + push, 1 + push, w * focus, h * 0.6f);
        c.translate(slide, 0);
        for (Scene.Actor a : s.actors) actor(c, w, h, a, t, time, a.speaking ? mouth : 0);
        c.restore();
        impact(c, w, h, s, t);
        weather(c, w, h, s.weather, time);
        c.restore();
    }

    private void rect(Canvas c, int color, float l, float t, float r, float b) {
        p.setColor(color);
        c.drawRect(l, t, r, b, p);
    }

    private void circle(Canvas c, int color, float x, float y, float r) {
        p.setColor(color);
        c.drawCircle(x, y, r, p);
    }

    private void triangle(Canvas c, int color, float x1, float y1, float x2, float y2, float x3, float y3) {
        Path path = new Path();
        path.moveTo(x1, y1);
        path.lineTo(x2, y2);
        path.lineTo(x3, y3);
        path.close();
        p.setColor(color);
        c.drawPath(path, p);
    }

    private void sky(Canvas c, int w, int h, int top, int bottom) {
        p.setColor(Color.BLACK);
        p.setShader(new LinearGradient(0, 0, 0, h, top, bottom, Shader.TileMode.CLAMP));
        c.drawRect(-w * 0.1f, -h * 0.1f, w * 1.1f, h * 1.1f, p);
        p.setShader(null);
    }

    private void background(Canvas c, int w, int h, String name, float time) {
        String custom = backgrounds.get(name.toLowerCase());
        Bitmap b = custom == null ? null : load(custom);
        if (b != null) {
            float scale = Math.max(w / (float) b.getWidth(), h / (float) b.getHeight()) * 1.04f;
            float bw = b.getWidth() * scale, bh = b.getHeight() * scale;
            c.drawBitmap(b, null, new RectF((w - bw) / 2, (h - bh) / 2, (w + bw) / 2, (h + bh) / 2), p);
            return;
        }
        float ground = h * 0.82f;
        switch (name) {
            case "forest":
                sky(c, w, h, 0xFF4A8FB8, 0xFFCDE8C0);
                for (int i = 0; i < 9; i++) {
                    float x = w * (i / 8f);
                    rect(c, 0xFF4A3020, x - w * 0.008f, h * 0.45f, x + w * 0.008f, ground);
                    triangle(c, i % 2 == 0 ? 0xFF1F5B33 : 0xFF2C7042, x - w * 0.08f, h * 0.6f, x, h * (0.16f + 0.05f * (i % 3)), x + w * 0.08f, h * 0.6f);
                }
                rect(c, 0xFF35612F, -w, ground, 2 * w, 2 * h);
                break;
            case "city":
                sky(c, w, h, 0xFF5C86C2, 0xFFF2C79B);
                for (int i = 0; i < 10; i++) {
                    float x = w * i / 10f, top = h * (0.25f + 0.07f * ((i * 7) % 5));
                    rect(c, i % 2 == 0 ? 0xFF39455E : 0xFF4B5874, x, top, x + w * 0.095f, ground);
                    for (float y = top + h * 0.04f; y < ground - h * 0.06f; y += h * 0.08f)
                        for (int k = 0; k < 3; k++) rect(c, 0xFFFFE08A, x + w * (0.012f + 0.028f * k), y, x + w * (0.027f + 0.028f * k), y + h * 0.035f);
                }
                rect(c, 0xFF2D2D33, -w, ground, 2 * w, 2 * h);
                break;
            case "night":
                sky(c, w, h, 0xFF060A1F, 0xFF25305A);
                for (int i = 0; i < 60; i++)
                    circle(c, 0xFFFFFFFF, (i * 197 % 101) / 101f * w, (i * 89 % 67) / 67f * h * 0.6f, 1.5f + (float) Math.abs(Math.sin(time * 2 + i)) * 1.5f);
                circle(c, 0xFFF4F1D0, w * 0.82f, h * 0.18f, h * 0.08f);
                rect(c, 0xFF151A28, -w, ground, 2 * w, 2 * h);
                break;
            case "cave":
                sky(c, w, h, 0xFF120D0B, 0xFF4A362A);
                for (int i = 0; i < 12; i++) {
                    float x = w * i / 11f;
                    triangle(c, 0xFF241A14, x - w * 0.05f, -h * 0.1f, x, h * (0.12f + 0.07f * (i % 3)), x + w * 0.05f, -h * 0.1f);
                }
                rect(c, 0xFF2B201A, -w, ground, 2 * w, 2 * h);
                break;
            case "battlefield":
                sky(c, w, h, 0xFF5A1E1A, 0xFFE08A45);
                for (int i = 0; i < 7; i++) {
                    float x = w * (0.05f + i * 0.15f);
                    rect(c, 0xFF231A16, x, h * 0.55f, x + w * 0.006f, ground);
                    triangle(c, 0xFF7A1F1F, x, h * 0.55f, x + w * 0.05f, h * 0.59f, x, h * 0.63f);
                    circle(c, 0x55333333, x + w * 0.05f, h * (0.35f - 0.08f * ((time * 0.3f + i * 0.2f) % 1)), h * 0.07f);
                }
                rect(c, 0xFF4B3526, -w, ground, 2 * w, 2 * h);
                break;
            case "palace":
                sky(c, w, h, 0xFF6B2D4E, 0xFFD9A35B);
                for (int i = 0; i < 6; i++) {
                    float x = w * (0.04f + i * 0.184f);
                    rect(c, 0xFFE8D5A8, x, h * 0.2f, x + w * 0.04f, ground);
                    rect(c, 0xFFC9A04E, x - w * 0.012f, h * 0.17f, x + w * 0.052f, h * 0.22f);
                }
                rect(c, 0xFF7E2430, -w, ground, 2 * w, 2 * h);
                break;
            case "mountain":
                sky(c, w, h, 0xFF4E78B5, 0xFFD6E6F5);
                triangle(c, 0xFF66728A, -w * 0.1f, ground, w * 0.22f, h * 0.25f, w * 0.55f, ground);
                triangle(c, 0xFF515D75, w * 0.3f, ground, w * 0.66f, h * 0.15f, w * 1.05f, ground);
                triangle(c, 0xFFFFFFFF, w * 0.6f, h * 0.25f, w * 0.66f, h * 0.15f, w * 0.725f, h * 0.25f);
                rect(c, 0xFF54704A, -w, ground, 2 * w, 2 * h);
                break;
            case "temple":
                sky(c, w, h, 0xFFF29E4C, 0xFFFFE3B0);
                for (int i = 0; i < 3; i++) {
                    float x = w * (0.25f + i * 0.25f), top = h * (i == 1 ? 0.12f : 0.28f);
                    rect(c, 0xFFB5523B, x - w * 0.09f, h * 0.48f, x + w * 0.09f, ground);
                    triangle(c, 0xFFD9774A, x - w * 0.1f, h * 0.48f, x, top, x + w * 0.1f, h * 0.48f);
                    triangle(c, 0xFFE5B80B, x, top - h * 0.08f, x + w * 0.035f, top - h * 0.055f, x, top - h * 0.03f);
                    rect(c, 0xFF3A1E16, x - w * 0.025f, h * 0.62f, x + w * 0.025f, ground);
                }
                rect(c, 0xFFA98B6B, -w, ground, 2 * w, 2 * h);
                break;
            case "beach":
                sky(c, w, h, 0xFF4FA8E0, 0xFFCFEFFF);
                circle(c, 0xFFFFE27A, w * 0.15f, h * 0.18f, h * 0.08f);
                rect(c, 0xFF1F7FA8, -w, h * 0.56f, 2 * w, ground);
                for (int i = 0; i < 14; i++) {
                    float x = ((i / 14f + time * 0.03f) % 1f) * w;
                    rect(c, 0xAAFFFFFF, x, h * (0.6f + 0.035f * (i % 5)), x + w * 0.045f, h * (0.606f + 0.035f * (i % 5)));
                }
                rect(c, 0xFFE5CB8E, -w, ground - h * 0.04f, 2 * w, 2 * h);
                break;
            case "school":
                sky(c, w, h, 0xFF78B7E8, 0xFFE8F4FF);
                rect(c, 0xFFD9A066, w * 0.08f, h * 0.3f, w * 0.92f, ground);
                triangle(c, 0xFF8E3B2F, w * 0.34f, h * 0.3f, w * 0.5f, h * 0.14f, w * 0.66f, h * 0.3f);
                for (int i = 0; i < 6; i++) {
                    float x = w * (0.13f + i * 0.135f);
                    if (i == 2 || i == 3) continue;
                    rect(c, 0xFF355070, x, h * 0.4f, x + w * 0.07f, h * 0.54f);
                }
                rect(c, 0xFF5B3E2E, w * 0.45f, h * 0.56f, w * 0.55f, ground);
                rect(c, 0xFF8FA870, -w, ground, 2 * w, 2 * h);
                break;
            case "office":
                sky(c, w, h, 0xFFCBD5E1, 0xFFE9EEF5);
                for (int i = 0; i < 3; i++) {
                    float x = w * (0.08f + i * 0.31f);
                    rect(c, 0xFF334155, x, h * 0.14f, x + w * 0.22f, h * 0.46f);
                    rect(c, 0xFF9CC9F0, x + w * 0.01f, h * 0.16f, x + w * 0.21f, h * 0.44f);
                    rect(c, 0xFF7A5A40, x, h * 0.62f, x + w * 0.22f, h * 0.66f);
                    rect(c, 0xFF1E293B, x + w * 0.07f, h * 0.52f, x + w * 0.15f, h * 0.62f);
                }
                rect(c, 0xFF64748B, -w, ground, 2 * w, 2 * h);
                break;
            default:
                sky(c, w, h, 0xFF6E5A7A, 0xFFB89AA0);
                rect(c, 0xFFEFE6D8, w * 0.08f, h * 0.14f, w * 0.3f, h * 0.48f);
                rect(c, 0xFF7FB4E0, w * 0.095f, h * 0.165f, w * 0.285f, h * 0.455f);
                rect(c, 0xFFEFE6D8, w * 0.187f, h * 0.165f, w * 0.193f, h * 0.455f);
                rect(c, 0xFF5B3E2E, w * 0.78f, h * 0.3f, w * 0.92f, ground);
                rect(c, 0xFF8A6446, -w, ground, 2 * w, 2 * h);
                break;
        }
    }

    /** Speed lines and a flash at the moment a strike lands. */
    private void impact(Canvas c, int w, int h, Scene s, float t) {
        boolean strike = false;
        for (Scene.Actor a : s.actors) strike |= a.action.equals("punch") || a.action.equals("kick") || a.action.equals("sword");
        if (!strike || t < 0.3f || t > 0.62f) return;
        p.setShader(null);
        p.setColor(0x88FFFFFF);
        p.setStrokeWidth(h * 0.005f);
        for (int i = 0; i < 36; i++) {
            double an = i * Math.PI / 18;
            float in = 0.42f + 0.1f * ((i * 7) % 5) / 5f;
            c.drawLine(w / 2f + (float) Math.cos(an) * w * in, h / 2f + (float) Math.sin(an) * h * in,
                    w / 2f + (float) Math.cos(an) * w * 0.75f, h / 2f + (float) Math.sin(an) * h * 0.75f, p);
        }
        if (t < 0.38f) rect(c, 0x55FFFFFF, -w * 0.1f, -h * 0.1f, w * 1.1f, h * 1.1f);
    }

    void weather(Canvas c, int w, int h, String kind, float time) {
        p.setShader(null);
        if (kind.equals("storm")) {
            rect(c, 0x55101830, -w * 0.1f, -h * 0.1f, w * 1.1f, h * 1.1f);
            if (time % 2.3f < 0.12f) {
                rect(c, 0x66FFFFFF, -w * 0.1f, -h * 0.1f, w * 1.1f, h * 1.1f);
                p.setColor(0xFFFFFFE0);
                p.setStrokeWidth(h * 0.008f);
                c.drawLine(w * 0.7f, 0, w * 0.64f, h * 0.2f, p);
                c.drawLine(w * 0.64f, h * 0.2f, w * 0.69f, h * 0.24f, p);
                c.drawLine(w * 0.69f, h * 0.24f, w * 0.6f, h * 0.48f, p);
            }
        }
        if (kind.equals("rain") || kind.equals("storm")) {
            p.setColor(0x99BBD7FF);
            p.setStrokeWidth(h * 0.003f);
            for (int i = 0; i < 160; i++) {
                float x = (i * 137 % 997) / 997f * w, y = ((i * 71 % 499) / 499f + time * 1.7f) % 1f * h;
                c.drawLine(x, y, x - w * 0.006f, y + h * 0.04f, p);
            }
        } else if (kind.equals("snow")) {
            for (int i = 0; i < 120; i++) {
                float x = (i * 137 % 997) / 997f * w + (float) Math.sin(time * 2 + i) * w * 0.01f;
                circle(c, 0xDDFFFFFF, x, ((i * 71 % 499) / 499f + time * 0.18f) % 1f * h, h * 0.005f);
            }
        } else if (kind.equals("fire")) {
            for (int i = 0; i < 26; i++) {
                float x = i / 25f * w, tall = h * (0.08f + 0.05f * (float) Math.abs(Math.sin(time * 6 + i * 1.7f)));
                triangle(c, 0xCCFF6A1A, x - w * 0.03f, h, x, h - tall, x + w * 0.03f, h);
                triangle(c, 0xDDFFD23C, x - w * 0.015f, h, x, h - tall * 0.55f, x + w * 0.015f, h);
            }
        } else if (kind.equals("fog")) {
            rect(c, 0x66D8DDE3, -w * 0.1f, -h * 0.1f, w * 1.1f, h * 1.1f);
        }
    }

    private static int colorOf(String name, int fallback) {
        switch (name) {
            case "red": return 0xFFB3261E;
            case "blue": return 0xFF2457C5;
            case "green": return 0xFF2E7D32;
            case "black": return 0xFF1B1B1F;
            case "white": return 0xFFEDEDED;
            case "yellow": return 0xFFE5B80B;
            case "orange": return 0xFFE06A10;
            case "purple": return 0xFF6A2C91;
            case "pink": return 0xFFD6538A;
            case "brown": return 0xFF6D4C35;
            case "golden": return 0xFFC9A04E;
            case "grey": return 0xFF70757F;
            default: return fallback;
        }
    }

    private void limb(Canvas c, int color, float x, float y, float a1, float len1, float a2, float len2, float width, float[] end) {
        float mx = x + (float) Math.sin(a1) * len1, my = y + (float) Math.cos(a1) * len1;
        float ex = mx + (float) Math.sin(a2) * len2, ey = my + (float) Math.cos(a2) * len2;
        p.setColor(color);
        p.setStrokeWidth(width);
        p.setStrokeCap(Paint.Cap.ROUND);
        c.drawLine(x, y, mx, my, p);
        c.drawLine(mx, my, ex, ey, p);
        if (end != null) { end[0] = ex; end[1] = ey; }
    }

    private void actor(Canvas c, int w, int h, Scene.Actor a, float t, float time, float mouth) {
        Db.Person person = people.get(a.name.toLowerCase());
        boolean female = person != null ? person.gender.equals("female") : a.name.endsWith("_F");
        float u = Math.min(h, w * 1.2f) * 0.1f;
        float dir = a.face.equals("left") ? -1 : 1;
        float x = a.x * w, hipY = h * 0.82f - 2.3f * u;
        float swing = (float) Math.sin(time * 2 * Math.PI * (a.action.equals("run") ? 2.2 : 1.2));
        float strike = (float) Math.sin(Math.PI * Math.min(1, t * 1.6f));
        // Breathing, plus a small shoulder lift while speaking loudly.
        float breathe = (float) Math.sin(time * 2.4f) * 0.03f * u - mouth * mouth * 0.07f * u;

        // Joint angles: 0 points down, positive points to where the actor faces.
        float legF = 0.12f, legF2 = 0.05f, legB = -0.12f, legB2 = -0.05f;
        float armF = 0.2f, armF2 = 0.35f, armB = -0.2f, armB2 = -0.05f;
        float lean = 0, rotate = 0, lift = 0;
        switch (a.action) {
            case "talk": armF = 0.5f + 0.25f * (float) Math.sin(time * 5); armF2 = 1.5f + 0.4f * (float) Math.sin(time * 7); break;
            case "walk": legF = 0.45f * swing; legF2 = legF - 0.2f; legB = -0.45f * swing; legB2 = legB - 0.2f; armF = -0.4f * swing; armF2 = armF + 0.3f; armB = 0.4f * swing; armB2 = armB + 0.3f; x += dir * (t - 0.5f) * u * 0.8f; break;
            case "run": legF = 0.85f * swing; legF2 = legF - 0.7f; legB = -0.85f * swing; legB2 = legB - 0.7f; armF = -0.9f * swing; armF2 = armF + 1.4f; armB = 0.9f * swing; armB2 = armB + 1.4f; lean = 0.25f; x += dir * (t - 0.5f) * u * 2f; break;
            case "punch": armF = 0.3f + 1.27f * strike; armF2 = 2.3f - 0.73f * strike; armB = 0.6f; armB2 = 2.5f; legF = 0.45f; legB = -0.4f; lean = 0.2f * strike; x += dir * strike * u * 0.7f; break;
            case "kick": legF = 1.6f * strike; legF2 = 1.6f * strike; armB = -0.9f; armF = -0.3f; lean = -0.25f * strike; break;
            case "hit": lean = -0.45f * strike; armF = -0.8f * strike; armB = -1.2f * strike; x -= dir * strike * u * 0.6f; break;
            case "fall": rotate = -88 * Math.min(1, t * 1.4f); armF = 2f; armB = 2.4f; break;
            case "think": armF = 0.7f; armF2 = 2.75f; break;
            case "wave": armF = 2.4f; armF2 = 3.0f + 0.45f * (float) Math.sin(time * 11); break;
            case "sit": legF = 1.5f; legF2 = 0; legB = 1.3f; legB2 = -0.1f; lift = -u; break;
            case "jump": lift = (float) Math.sin(Math.PI * t) * 1.8f * u; legF = 0.7f; legF2 = -0.4f; legB = 0.3f; legB2 = -0.8f; armF = 2.6f; armF2 = 2.9f; armB = 2.3f; armB2 = 2.6f; break;
            case "lift": armF = 1.2f + 1.5f * t; armF2 = armF + 0.3f; armB = armF - 0.15f; armB2 = armF2; break;
            case "sword": armF = 2.8f - 2.0f * strike; armF2 = 3.0f - 1.6f * strike; armB = -0.5f; legF = 0.4f; legB = -0.4f; break;
            case "dance": armF = 2.2f + 0.7f * swing; armF2 = 2.8f; armB = 2.2f - 0.7f * swing; armB2 = 2.8f; legF = 0.35f * swing; legB = -0.35f * swing; lean = 0.15f * swing; lift = Math.abs(swing) * 0.25f * u; break;
            case "bow": lean = 0.9f * strike; armF = 1.3f; armF2 = 2.4f; armB = 1.2f; armB2 = 2.3f; break;
            case "point": armF = 1.6f; armF2 = 1.6f; lean = 0.08f; break;
            case "cry": armF = 0.9f; armF2 = 2.9f; armB = 0.8f; armB2 = 2.8f; lean = 0.12f + 0.03f * (float) Math.sin(time * 14); break;
            default: break;
        }

        int shirt, pants;
        switch (a.outfit) {
            case "warrior": shirt = 0xFF7A2E22; pants = 0xFF3A2A1E; break;
            case "royal": shirt = 0xFF6A2C91; pants = 0xFFC9A04E; break;
            case "formal": shirt = 0xFF1F2A44; pants = 0xFF12182A; break;
            case "school": shirt = 0xFFEFEFEF; pants = 0xFF274472; break;
            case "night": shirt = 0xFF4C6A8F; pants = 0xFF3A5270; break;
            default: shirt = female ? 0xFFC2476B : 0xFF2F7D8C; pants = 0xFF2E3448; break;
        }
        shirt = colorOf(a.color, shirt);
        int skin = 0xFFD9A57E;

        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0x44000000);
        c.drawOval(new RectF(x - u * 1.1f, h * 0.82f - u * 0.12f, x + u * 1.1f, h * 0.82f + u * 0.18f), p);

        c.save();
        c.translate(x, hipY - lift + breathe);
        c.scale(dir, 1);
        if (rotate != 0) c.rotate(rotate, 0, 2.3f * u);
        float[] hand = new float[2];
        limb(c, pants, -0.2f * u, 0, legB, 1.2f * u, legB2, 1.15f * u, 0.48f * u, null);
        float sx = (float) Math.sin(lean) * 1.9f * u, sy = -(float) Math.cos(lean) * 1.9f * u;
        limb(c, darker(shirt), sx - 0.15f * u, sy + 0.2f * u, armB, 0.95f * u, armB2, 0.9f * u, 0.34f * u, hand);
        circle(c, skin, hand[0], hand[1], 0.2f * u);
        limb(c, pants, 0.2f * u, 0, legF, 1.2f * u, legF2, 1.15f * u, 0.5f * u, null);
        if (a.design.equals("cape")) triangle(c, darker(darker(shirt)), sx, sy, -1.7f * u, 1.5f * u, 0.2f * u, 1.2f * u);
        p.setStrokeWidth(1.15f * u);
        p.setColor(shirt);
        c.drawLine(0, 0, sx, sy, p);
        if (female || a.outfit.equals("royal")) triangle(c, shirt, -0.95f * u, 0.85f * u, sx * 0.4f, sy * 0.45f, 0.95f * u, 0.85f * u);
        if (a.outfit.equals("warrior")) rect(c, 0xFFC9A04E, -0.6f * u, -0.25f * u, 0.6f * u, 0);
        if (a.design.equals("robe")) triangle(c, shirt, -1.05f * u, 2f * u, sx * 0.6f, sy * 0.7f, 1.05f * u, 2f * u);
        if (a.design.equals("stripes")) {
            p.setColor(0xCCFFFFFF);
            p.setStrokeWidth(0.09f * u);
            for (float k = 0.25f; k < 0.9f; k += 0.2f) c.drawLine(sx * k - 0.48f * u, sy * k, sx * k + 0.48f * u, sy * k, p);
        }
        if (a.design.equals("armor")) {
            p.setColor(0xFF9AA3AE);
            p.setStrokeWidth(0.9f * u);
            c.drawLine(sx * 0.3f, sy * 0.3f, sx * 0.85f, sy * 0.85f, p);
            circle(c, 0xFFC9A04E, sx * 0.6f, sy * 0.6f, 0.18f * u);
        }
        head(c, a, person, female, sx * 1.1f, sy - 0.95f * u, 0.82f * u, mouth, time);
        limb(c, shirt, sx + 0.15f * u, sy + 0.2f * u, armF, 0.95f * u, armF2, 0.9f * u, 0.36f * u, hand);
        circle(c, skin, hand[0], hand[1], 0.22f * u);
        if (a.action.equals("sword")) {
            p.setColor(0xFFDDE3EA);
            p.setStrokeWidth(0.14f * u);
            c.drawLine(hand[0], hand[1], hand[0] + (float) Math.sin(armF2 + 0.3f) * 1.8f * u, hand[1] + (float) Math.cos(armF2 + 0.3f) * 1.8f * u, p);
        }
        if (a.action.equals("lift")) rect(c, 0xFF8A6446, hand[0] - 0.6f * u, hand[1] - 0.8f * u, hand[0] + 0.6f * u, hand[1]);
        if ((a.action.equals("punch") || a.action.equals("kick")) && t > 0.3f && t < 0.6f) {
            float ix = hand[0] + 0.4f * u, iy = hand[1];
            if (a.action.equals("kick")) { ix = 2.3f * u; iy = 0; }
            for (int i = 0; i < 8; i++) {
                double an = i * Math.PI / 4;
                p.setColor(0xFFFFD23C);
                p.setStrokeWidth(0.1f * u);
                c.drawLine(ix + (float) Math.cos(an) * 0.25f * u, iy + (float) Math.sin(an) * 0.25f * u,
                        ix + (float) Math.cos(an) * 0.7f * u, iy + (float) Math.sin(an) * 0.7f * u, p);
            }
        }
        c.restore();

        p.setColor(Color.WHITE);
        p.setTextAlign(Paint.Align.CENTER);
        p.setTextSize(h * 0.028f);
        p.setShadowLayer(4, 0, 0, Color.BLACK);
        c.drawText(a.name, x, h * 0.865f, p);
        p.clearShadowLayer();
    }

    private static int darker(int c) {
        return Color.rgb(Color.red(c) * 3 / 4, Color.green(c) * 3 / 4, Color.blue(c) * 3 / 4);
    }

    private Db.Photo pick(String name, String action) {
        List<Db.Photo> list = photos.get(name.toLowerCase());
        if (list == null || list.isEmpty()) return null;
        boolean side = action.equals("walk") || action.equals("run") || action.equals("punch") || action.equals("kick");
        for (Db.Photo f : list) if (f.angle.equals(side ? "side" : "front")) return f;
        return list.get(0);
    }

    private void head(Canvas c, Scene.Actor a, Db.Person person, boolean female, float x, float y, float r, float mouth, float time) {
        Db.Photo photo = pick(a.name, a.action);
        Bitmap b = photo == null ? null : load(photo.path);
        float mx = x + r * 0.12f, my = y + r * 0.45f;
        if (b != null) {
            Path clip = new Path();
            clip.addOval(new RectF(x - r, y - r * 1.08f, x + r, y + r * 1.08f), Path.Direction.CW);
            c.save();
            c.clipPath(clip);
            int side = Math.min(b.getWidth(), b.getHeight());
            Rect src = new Rect((b.getWidth() - side) / 2, (b.getHeight() - side) / 2, (b.getWidth() + side) / 2, (b.getHeight() + side) / 2);
            c.drawBitmap(b, src, new RectF(x - r * 1.08f, y - r * 1.08f, x + r * 1.08f, y + r * 1.08f), p);
            c.restore();
            mx = x + (photo.mouthX - 0.5f) * 2.16f * r;
            my = y + (photo.mouthY - 0.5f) * 2.16f * r;
        } else {
            int hair = female ? 0xFF2A1810 : 0xFF17100C;
            if (female) circle(c, hair, x - r * 0.15f, y + r * 0.15f, r * 1.15f);
            circle(c, hair, x, y - r * 0.15f, r * 1.02f);
            circle(c, 0xFFD9A57E, x + r * 0.06f, y + r * 0.08f, r * 0.9f);
            boolean blink = (time % 3.7f) < 0.12f;
            for (float ex : new float[]{x - r * 0.2f, x + r * 0.42f}) {
                if (blink) rect(c, hair, ex - r * 0.13f, y - r * 0.05f, ex + r * 0.13f, y);
                else {
                    circle(c, Color.WHITE, ex, y - r * 0.05f, r * 0.14f);
                    circle(c, hair, ex + r * 0.04f, y - r * 0.05f, r * 0.07f);
                }
                float tilt = a.emotion.equals("angry") ? 0.12f : a.emotion.equals("sad") || a.emotion.equals("fear") ? -0.1f : 0;
                float sign = ex < x + r * 0.1f ? 1 : -1;
                // Eyebrows lift with the loudness of the voice.
                float raise = (a.emotion.equals("surprised") ? r * 0.14f : 0) + Math.abs(mouth) * r * 0.1f;
                p.setColor(hair);
                p.setStrokeWidth(r * 0.08f);
                c.drawLine(ex - r * 0.17f, y - r * (0.28f + tilt * sign) - raise, ex + r * 0.17f, y - r * (0.28f - tilt * sign) - raise, p);
            }
        }
        boolean round = mouth < 0;
        mouth = Math.abs(mouth);
        if (mouth > 0.08f) {
            float ow = r * (0.24f - 0.06f * mouth), oh = r * (0.03f + 0.22f * mouth);
            if (round) ow *= 0.65f;
            p.setColor(0xFF4A1216);
            c.drawOval(new RectF(mx - ow, my - oh, mx + ow, my + oh), p);
        } else if (b == null) {
            float curve = a.emotion.equals("happy") ? r * 0.16f : a.emotion.equals("sad") ? -r * 0.12f : 0;
            Path line = new Path();
            line.moveTo(mx - r * 0.22f, my);
            line.quadTo(mx, my + curve, mx + r * 0.22f, my);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(r * 0.07f);
            p.setColor(0xFF4A1216);
            c.drawPath(line, p);
            p.setStyle(Paint.Style.FILL);
        }
    }
}
