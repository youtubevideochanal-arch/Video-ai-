package com.kathastudio.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;

import com.kathastudio.app.core.Scene;

import java.io.File;
import java.io.IOException;

/** Offline picture for a scene the library lacks. The engine is its own process, so only one model is loaded. */
final class ImageArt {
    static synchronized Bitmap get(Context c, Scene s, Pipeline.Log log) {
        File engine = new File(c.getApplicationInfo().nativeLibraryDir, "libsdcli.so");
        File model = Models.file(c, "image");
        if (!engine.exists() || !model.exists() || Settings.cartoon(c)) return null;
        try {
            Scene.Actor a = s.actors.isEmpty() ? null : s.actors.get(0);
            // A place with a saved picture needs no new one.
            if (a == null) for (String[] b : Db.get(c).backgrounds()) if (b[0].equalsIgnoreCase(s.bg)) return null;
            String prompt = "photo, realistic, cinematic film still, " + s.shot + " shot, " + s.bg;
            if (a != null) {
                prompt += ", one person, " + a.emotion + " face, " + a.outfit + " clothes, " + a.action;
                for (Db.Person p : Db.get(c).people()) {
                    if (!p.name.equals(a.name)) continue;
                    // A character with saved photos keeps the real face.
                    if (!Db.get(c).photos(p.id).isEmpty()) return null;
                    prompt += ", " + p.gender + ", " + p.details;
                }
            }
            // Same character keeps the same seed; the same scene is generated only once.
            int seed = a == null ? s.bg.hashCode() & 0xffff : a.name.hashCode() & 0xffff;
            File out = new File(Files2.dir(c, "generated"), Integer.toHexString((prompt + seed).hashCode()) + ".png");
            if (!out.exists()) {
                log.say("Art Agent: making a new picture, this can take several minutes...");
                File part = new File(out.getParentFile(), "part.png");
                part.delete();
                Ai.picture(c, engine, prompt, null, 512, 320, seed, part);
                Bitmap check = BitmapFactory.decodeFile(part.getPath());
                if (check == null) { part.delete(); throw new IOException("Invalid generated image"); }
                check.recycle();
                if (!part.renameTo(out)) return null;
                Bitmap made = BitmapFactory.decodeFile(out.getPath());
                // Once it is in the library, the library copy is the one that gets reused.
                if (made != null && keep(c, s, made)) out.delete();
                return made;
            }
            return BitmapFactory.decodeFile(out.getPath());
        } catch (IOException e) {
            log.say("Picture failed (" + e.getMessage() + "). Drawing the scene instead.");
            return null;
        }
    }

    /**
     * Puts a new picture into the library, where it can be viewed, deleted and reused:
     * as a keyframe of the character, or as the picture of a place that had none.
     */
    private static boolean keep(Context c, Scene s, Bitmap made) throws IOException {
        Db db = Db.get(c);
        Scene.Actor a = s.actors.isEmpty() ? null : s.actors.get(0);
        if (a != null && db.byName(a.name) == null) return false;
        if (a == null) for (String[] b : db.backgrounds()) if (b[0].equalsIgnoreCase(s.bg)) return false;
        File f = new File(Files2.dir(c, a == null ? "backgrounds" : "shots"),
                System.currentTimeMillis() + "_" + (int) (Math.random() * 100000) + ".png");
        try (java.io.FileOutputStream o = new java.io.FileOutputStream(f)) {
            made.compress(Bitmap.CompressFormat.PNG, 100, o);
        }
        if (a == null) {
            db.saveBackground(s.bg, f.getPath());
            return true;
        }
        Db.Shot shot = new Db.Shot();
        shot.person = a.name;
        shot.path = f.getPath();
        shot.tags = a.action + " " + a.emotion + " " + s.bg;
        // Where the eyes are, so the lips can move.
        int w = made.getWidth() & ~1, h = made.getHeight();
        Bitmap small = Bitmap.createBitmap(made, 0, 0, w, h).copy(Bitmap.Config.RGB_565, false);
        android.media.FaceDetector.Face[] faces = new android.media.FaceDetector.Face[1];
        if (new android.media.FaceDetector(w, h, 1).findFaces(small, faces) > 0) {
            android.graphics.PointF mid = new android.graphics.PointF();
            faces[0].getMidPoint(mid);
            shot.ex = mid.x / made.getWidth();
            shot.ey = mid.y / made.getHeight();
            shot.ed = faces[0].eyesDistance() / made.getWidth();
        }
        small.recycle();
        db.addShot(shot);
        return true;
    }

    static boolean draw(Canvas c, int w, int h, Bitmap b, float progress, int second) {
        float zoom = 1f + 0.08f * (second % 2 == 0 ? progress : 1f - progress);
        float k = Math.max(w / (float) b.getWidth(), h / (float) b.getHeight()) * zoom;
        float dw = b.getWidth() * k, dh = b.getHeight() * k;
        c.drawBitmap(b, null, new RectF((w - dw) / 2, (h - dh) / 2, (w + dw) / 2, (h + dh) / 2),
                new Paint(Paint.FILTER_BITMAP_FLAG));
        return true;
    }
}
