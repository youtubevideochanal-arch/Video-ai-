package com.kathastudio.app;

import android.content.Context;
import android.graphics.*;
import com.kathastudio.app.core.Scene;
import org.json.JSONObject;
import java.io.*;
import java.util.*;

/**
 * One second of motion, one model process at a time:
 * text model writes the look, image model paints background and character,
 * text model writes the movement code, the app renders it, the video model refines it.
 */
final class MotionArt {
    private static final int W = 512, H = 320, N = 24;
    private final List<Bitmap> frames = new ArrayList<>();

    static MotionArt make(Context c, Scene s, String said, int second, Pipeline.Log log) {
        File engine = new File(c.getApplicationInfo().nativeLibraryDir, "libsdcli.so");
        if (s.actors.isEmpty() || Settings.cartoon(c) || !engine.exists()
                || !Models.file(c, "image").exists() || !Ai.hasVlm(c)) return null;
        try {
            Scene.Actor a = s.actors.get(0);
            File dir = Files2.dir(c, "generated");
            String id = a.name.replaceAll("[^A-Za-z0-9_]", "") + "_" + Integer.toHexString(a.name.hashCode());

            String look = "", ref = null;
            for (Db.Person p : Db.get(c).people()) {
                if (!p.name.equals(a.name)) continue;
                look = (p.gender + " " + p.details).trim();
                for (Db.Photo f : Db.get(c).photos(p.id)) { ref = f.path; break; }
            }
            // Background first, so a new character can be described to fit it.
            File bg = null;
            for (String[] b : Db.get(c).backgrounds()) if (b[0].equalsIgnoreCase(s.bg)) bg = new File(b[1]);
            if (bg == null || !bg.exists()) {
                bg = new File(dir, "bg_" + s.bg + ".png");
                paint(c, engine, "photo of an empty " + s.bg + ", no people, cinematic, realistic", null, bg, log);
            }
            File note = new File(dir, "look_" + id + ".txt");
            if (ref == null && look.length() < 15) {
                if (!note.exists()) Files2.write(note, Ai.vision(c, bg, "Describe in one English line the face, hair, age and clothes of "
                        + "an Indian drama character called " + a.name + " (" + look + ") who fits this place.", null, 80).trim());
                look = Files2.read(note);
            }
            // A new character gets one portrait, reused as the reference from then on.
            if (ref == null) {
                File face = new File(dir, "face_" + id + ".png");
                paint(c, engine, "realistic photo, full body, plain green background, " + look, null, face, log);
                ref = face.getPath();
            }
            // Two keyframes for what is said in this second, each checked by the vision model.
            String line = said.replace('\n', ' ').trim();
            String scene = a.action + ", " + a.emotion + " face" + (line.isEmpty() ? "" : ", while saying: " + line);
            String tag = id + "_" + Integer.toHexString((scene + look + ref + second).hashCode());
            File keyA = keyframe(c, engine, "start of the movement, " + scene, look, ref, new File(dir, "keyA_" + tag + ".png"), log);
            File keyB = keyframe(c, engine, "end of the movement, " + scene, look, keyA.getPath(), new File(dir, "keyB_" + tag + ".png"), log);

            // The movement "code", written after looking at both keyframes.
            File code = new File(dir, "move_" + tag + ".json");
            if (!code.exists()) {
                String grammar = "root ::= \"{\\\"x0\\\":\" n \",\\\"x1\\\":\" n \",\\\"s0\\\":\" n \",\\\"s1\\\":\" n \"}\"\n"
                        + "n ::= \"0.\" [0-9] | \"1.0\"\n";
                File both = pair(c, keyA.getPath(), keyB.getPath());
                Files2.write(code, Ai.vision(c, both, "Left is the start and right is the end of one second: " + scene
                        + ". Write the movement. x0,x1 = start and end position from left (0.0) to right (1.0). "
                        + "s0,s1 = start and end height compared to the frame.", grammar, 60).trim());
            }
            String json = Files2.read(code);
            JSONObject m = new JSONObject(json.substring(json.indexOf('{'), json.lastIndexOf('}') + 1));

            Bitmap back = load(bg), one = cut(load(keyA)), two = cut(load(keyB));
            MotionArt art = new MotionArt();
            Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG), fade = new Paint(Paint.FILTER_BITMAP_FLAG);
            for (int f = 0; f < N; f++) {
                float t = f / (N - 1f);
                Bitmap out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
                Canvas cv = new Canvas(out);
                cv.drawBitmap(back, null, new Rect(0, 0, W, H), paint);
                float x = (float) lerp(m.getDouble("x0"), m.getDouble("x1"), t) * W;
                float h = (float) Math.max(0.3, lerp(m.getDouble("s0"), m.getDouble("s1"), t)) * H;
                float w = h * one.getWidth() / one.getHeight();
                RectF at = new RectF(x - w / 2, H - h, x + w / 2, H);
                cv.drawBitmap(one, null, at, paint);
                fade.setAlpha(Math.round(255 * t));
                cv.drawBitmap(two, null, at, fade);
                art.frames.add(out);
            }
            back.recycle();
            one.recycle();
            two.recycle();
            art.refine(c, engine, "realistic cinematic video, " + look + ", " + scene + ", in a " + s.bg, log);
            return art;
        } catch (Exception e) {
            log.say("Motion Agent failed (" + e.getMessage() + "). Using the old method for this second.");
            return null;
        }
    }

    /** Image model paints, vision model checks against the saved photo; up to three tries. */
    private static File keyframe(Context c, File engine, String what, String look, String ref, File out,
            Pipeline.Log log) throws IOException {
        if (out.length() > 0) return out;
        File part = new File(out.getParentFile(), "try.png");
        for (int i = 0; i < 3; i++) {
            part.delete();
            Ai.picture(c, engine, "realistic photo of the same person, full body, " + what + ", " + look
                    + ", plain solid green background", ref, W, H, (out.getName().hashCode() & 0xffff) + i, part);
            if (part.length() == 0) continue;
            String answer = Ai.vision(c, pair(c, ref, part.getPath()), "Do left and right show the same person, and does "
                    + "the right picture fit: " + what + "? Answer YES or NO.", null, 5).trim().toUpperCase(Locale.US);
            if (answer.startsWith("YES") || i == 2) {
                if (!answer.startsWith("YES")) log.say("Check Agent: picture may be wrong, using the last try.");
                if (part.renameTo(out)) return out;
            }
            log.say("Check Agent: not correct, painting again...");
        }
        throw new IOException("No picture was made");
    }

    /** Two pictures side by side, because the vision call takes one image. */
    private static File pair(Context c, String left, String right) throws IOException {
        Bitmap both = Bitmap.createBitmap(W * 2, H, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(both);
        Bitmap a = load(new File(left)), b = load(new File(right));
        cv.drawBitmap(a, null, new Rect(0, 0, W, H), null);
        cv.drawBitmap(b, null, new Rect(W, 0, W * 2, H), null);
        a.recycle();
        b.recycle();
        File out = new File(c.getCacheDir(), "pair.png");
        try (FileOutputStream o = new FileOutputStream(out)) {
            both.compress(Bitmap.CompressFormat.PNG, 100, o);
        }
        both.recycle();
        return out;
    }

    void draw(Canvas c, int w, int h, float t) {
        Bitmap b = frames.get(Math.min(frames.size() - 1, (int) (t * frames.size())));
        c.drawBitmap(b, null, new Rect(0, 0, w, h), new Paint(Paint.FILTER_BITMAP_FLAG));
    }

    /**
     * Wan 2.2 image-to-video: starts from the first code frame (made realistic by FLUX when available)
     * and generates the motion itself. On any failure the code frames stay.
     */
    private void refine(Context c, File engine, String prompt, Pipeline.Log log) {
        File model = Models.file(c, "video"), vae = Models.file(c, "video_vae"), text = Models.file(c, "video_text");
        if (!model.exists() || !vae.exists() || !text.exists()) return;
        File guide = Files2.dir(c, "guide");
        File first = new File(guide, "first.png"), real = new File(guide, "real.png");
        File out = new File(c.getCacheDir(), "refined.avi");
        try {
            out.delete();
            real.delete();
            try (FileOutputStream o = new FileOutputStream(first)) {
                frames.get(0).compress(Bitmap.CompressFormat.PNG, 100, o);
            }
            File start = first;
            if (Ai.flux(c)) {
                log.say("Art Agent: making the first frame realistic...");
                Ai.picture(c, engine, "turn this into one natural photograph, same person, clothes, pose and place, "
                        + "matching light and shadows", first.getPath(), W, H, 7, real);
                if (real.length() > 0) start = real;
            }
            log.say("Video Agent: Wan 2.2 is making the motion, this can take very long...");
            List<String> cmd = new ArrayList<>(Arrays.asList(engine.getPath(), "-M", "vid_gen",
                    "--diffusion-model", model.getPath(), "--vae", vae.getPath(), "--t5xxl", text.getPath(),
                    "-i", start.getPath(), "-p", prompt, "-W", "480", "-H", "288", "--video-frames", "25",
                    "--steps", "20", "--cfg-scale", "5.0", "--flow-shift", "3.0",
                    "--offload-to-cpu", "--vae-tiling", "-t", String.valueOf(Settings.threads(c)), "-o", out.getPath()));
            File high = Models.file(c, "video_high");
            if (high.exists()) {
                File last = new File(guide, "last.png");
                try (FileOutputStream o = new FileOutputStream(last)) {
                    frames.get(frames.size() - 1).compress(Bitmap.CompressFormat.PNG, 100, o);
                }
                cmd.addAll(Arrays.asList("--high-noise-diffusion-model", high.getPath(), "--end-img", last.getPath()));
            }
            Ai.run(c, cmd, 240);
            List<Bitmap> made = mjpeg(out);
            if (made.isEmpty()) throw new IOException("no frames");
            frames.clear();
            frames.addAll(made);
        } catch (IOException e) {
            log.say("Video model could not run (" + e.getMessage() + "). Keeping the code video.");
        }
    }

    /** Reads the JPEG pictures inside a motion-JPEG AVI. */
    private static List<Bitmap> mjpeg(File f) throws IOException {
        byte[] d = new byte[(int) f.length()];
        try (DataInputStream in = new DataInputStream(new FileInputStream(f))) { in.readFully(d); }
        List<Bitmap> list = new ArrayList<>();
        for (int i = 0, start = -1; i + 1 < d.length; i++) {
            if ((d[i] & 255) != 255) continue;
            if ((d[i + 1] & 255) == 0xD8 && start < 0) start = i;
            else if ((d[i + 1] & 255) == 0xD9 && start >= 0) {
                Bitmap b = BitmapFactory.decodeByteArray(d, start, i + 2 - start);
                if (b != null) list.add(b);
                start = -1;
            }
        }
        return list;
    }

    private static void paint(Context c, File engine, String prompt, String ref, File out, Pipeline.Log log) throws IOException {
        if (out.length() > 0) return;
        log.say("Art Agent: painting " + out.getName());
        File part = new File(out.getParentFile(), "part.png");
        part.delete();
        Ai.picture(c, engine, prompt, ref, W, H, out.getName().hashCode() & 0xffff, part);
        if (part.length() == 0 || !part.renameTo(out)) throw new IOException("No picture was made");
    }

    private static Bitmap load(File f) throws IOException {
        Bitmap b = BitmapFactory.decodeFile(f.getPath());
        if (b == null) throw new IOException("Bad picture " + f.getName());
        return b;
    }

    /** Removes the plain background, judged by the top left pixel. */
    private static Bitmap cut(Bitmap src) {
        int w = src.getWidth(), h = src.getHeight();
        int[] px = new int[w * h];
        src.getPixels(px, 0, w, 0, 0, w, h);
        int key = px[0];
        for (int i = 0; i < px.length; i++)
            if (Math.abs(Color.red(px[i]) - Color.red(key)) + Math.abs(Color.green(px[i]) - Color.green(key))
                    + Math.abs(Color.blue(px[i]) - Color.blue(key)) < 90) px[i] = 0;
        src.recycle();
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888);
    }

    private static double lerp(double a, double b, float t) { return a + (b - a) * t; }
}
