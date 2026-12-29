package com.kathastudio.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.PointF;
import android.media.FaceDetector;
import android.media.MediaMetadataRetriever;
import android.net.Uri;

import com.kathastudio.app.core.AudioAnalyzer;
import com.kathastudio.app.core.ClipPicker;
import com.kathastudio.app.core.LookMatcher;
import com.kathastudio.app.core.ShotCutter;
import com.kathastudio.app.core.Stylist;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Learns from a reference video. Frames are read one at a time, so the video can be very long.
 * Faces are grouped by colour of face and clothes into characters; frames without a face become places.
 */
final class Analyzer {
    private static final int MAX_FRAMES = 600, MAX_PEOPLE = 12, SHOTS_EACH = 3;
    private static final int MAX_SHOTS_TOTAL = 24, MAX_LOOKS = 8, PLACES_EACH = 6, MAX_PLACES = 80;
    private static final float SAME_FACE = 0.82f, SAME_PLACE = 0.7f;

    private static final class Group {
        final List<float[]> looks = new ArrayList<>();
        final List<float[]> added = new ArrayList<>();
        /** Set when this character was saved from an earlier video. */
        boolean known;
        int saved;
        int hits;
        final List<Db.Shot> shots = new ArrayList<>();
        String name;
    }

    private static final int MAX_CLIPS = 400, MAX_SAMPLES = 4800;

    /** A stretch of the video with no camera cut in it. */
    private static final class Part {
        long from, to;
        Group who;
        float ex = 0.5f;
        String thumb, place;
        float motion;
        int moves;
    }

    /** Imports the video into the library, then studies it. */
    static void learn(Context c, Uri uri, String name, Jobs.Work after, Pipeline.Log log) throws Exception {
        // The size marks a video as studied, so choosing all episodes again continues where it stopped.
        long bytes = size(c, uri);
        String mark = "[bytes " + bytes + "]";
        if (bytes > 0) for (Db.Ref old : Db.get(c).refs()) if (old.name.equals(name) && old.notes.contains(mark)) {
            log.say(name + " was already studied, skipping.");
            return;
        }
        log.say("Reference Analyzer: copying the video into the library...");
        if (c.getFilesDir().getUsableSpace() < 500L * 1024 * 1024) throw new IOException("Not enough free storage on the phone");
        File video = new File(Files2.dir(c, "refs"), System.currentTimeMillis() + ".mp4");
        Files2.importUri(c, uri, video);
        Db db = Db.get(c);
        List<Group> groups = new ArrayList<>();
        List<String> places = new ArrayList<>();
        List<String> placeNames = new ArrayList<>();
        List<List<float[]>> placeLooks = new ArrayList<>();
        for (java.util.Map.Entry<String, List<float[]>> e : db.looks("place").entrySet()) {
            placeNames.add(e.getKey());
            placeLooks.add(e.getValue());
        }
        loadKnown(db, groups);
        List<Part> parts = new ArrayList<>();
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(video.getPath());
            String dur = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            long ms = dur == null ? 0 : Long.parseLong(dur);
            if (ms <= 0) throw new IOException("This video could not be read");
            int size = Settings.safe(c) ? 960 : 1280;
            // Small frames a few times per second find the cuts; faces are studied about once per second.
            long step = Math.max(250, ms / MAX_SAMPLES);
            long studyEvery = Math.max(1000, ms / MAX_FRAMES);
            long nextStudy = 0;
            float[] last = null;
            Part part = null;
            int samples = (int) Math.max(1, ms / step);
            for (int f = 0; f < samples; f++) {
                if (f % 20 == 0) log.say("Reference Analyzer: scanning " + (f + 1) + " of " + samples);
                long at = f * step + 100;
                Bitmap tiny = r.getScaledFrameAtTime(at * 1000, MediaMetadataRetriever.OPTION_CLOSEST, 320, 320);
                if (tiny == null) continue;
                int tw = tiny.getWidth(), th = tiny.getHeight();
                int[] px = new int[tw * th];
                tiny.getPixels(px, 0, tw, 0, 0, tw, th);
                float[] sign = ShotCutter.signature(px, tw, th);
                boolean fresh = part == null || ShotCutter.cut(last, sign);
                float[] previous = last;
                last = sign;
                if (fresh) {
                    part = new Part();
                    part.from = at;
                    parts.add(part);
                    part.thumb = save(c, tiny, "shots");
                }
                if (!fresh) {
                    part.motion += ShotCutter.motion(previous, sign);
                    part.moves++;
                }
                part.to = at;
                tiny.recycle();
                if (fresh || at >= nextStudy) {
                    Bitmap frame = r.getScaledFrameAtTime(at * 1000, MediaMetadataRetriever.OPTION_CLOSEST, size, size);
                    if (frame == null) continue;
                    study(c, frame, at >= nextStudy, groups, places, placeNames, placeLooks, part);
                    frame.recycle();
                    if (at >= nextStudy) nextStudy = at + studyEvery;
                }
            }
        } catch (Exception | OutOfMemoryError e) {
            video.delete();
            throw e;
        } finally {
            r.release();
        }

        groups.sort((a, b) -> b.hits - a.hits);
        int saved = 0, again = 0, next = 1;
        StringBuilder notes = new StringBuilder();
        for (Group g : groups) {
            if (g.known) {
                for (Db.Shot s : g.shots) {
                    s.person = g.name;
                    db.addShot(s);
                }
                for (float[] look : g.added) db.addLook("person", g.name, look);
                if (g.hits > 0) {
                    notes.append(g.name).append(" (seen ").append(g.hits).append(" times)\n");
                    again++;
                }
                continue;
            }
            // A face seen only once in a long video is usually noise.
            if (saved >= MAX_PEOPLE || g.shots.isEmpty() || (g.hits < 2 && groups.size() > 1)) {
                for (Db.Shot s : g.shots) new File(s.path).delete();
                g.name = null;
                continue;
            }
            while (db.byName("Character_" + next) != null) next++;
            Db.Person person = new Db.Person();
            person.name = "Character_" + next;
            person.details = "Learned from " + name;
            db.save(person);
            g.name = person.name;
            for (Db.Shot s : g.shots) {
                s.person = person.name;
                db.addShot(s);
            }
            for (float[] look : g.added) db.addLook("person", person.name, look);
            savePortrait(c, db, person, g.shots.get(0));
            notes.append(person.name).append(" (seen ").append(g.hits).append(" times)\n");
            saved++;
        }
        boolean keepVideo = Settings.keepVideo(c);
        int clips = 0;
        if (keepVideo) clips = saveClips(c, video, parts, log);
        else for (Part part2 : parts) if (part2.thumb != null) new File(part2.thumb).delete();
        notes.append(places.size()).append(" new places saved, ").append(clips).append(" video clips saved\n").append(mark);
        db.addRef(name, keepVideo ? video.getPath() : "", notes.toString());
        if (!keepVideo) video.delete();
        if (Ai.hasVlm(c)) {
            describe(c, log);
            if (keepVideo) labelFights(c, video, log);
        }
        log.say("Learned " + saved + " new and " + again + " already known characters, " + places.size() + " new places and " + clips + " video clips. Open Saved Videos & Library to name them, "
                + "set male or female, and teach each voice.");
        if (after != null) after.run(log);
    }

    private static long size(Context c, Uri uri) {
        try (android.os.ParcelFileDescriptor f = c.getContentResolver().openFileDescriptor(uri, "r")) {
            return f == null ? -1 : f.getStatSize();
        } catch (IOException | RuntimeException e) {
            return -1;
        }
    }

    /** Characters from earlier videos, so the same face is not saved again as a new character. */
    private static void loadKnown(Db db, List<Group> groups) {
        java.util.Map<String, List<float[]>> looks = db.looks("person");
        for (Db.Person p : db.people()) {
            List<float[]> mine = looks.get(p.name);
            List<Db.Shot> shots = db.shots(p.name);
            if (mine == null) {
                // Saved before this version: learn the look from one of the saved pictures.
                mine = new ArrayList<>();
                for (Db.Shot s : shots) {
                    Bitmap b = s.ed > 0 ? BitmapFactory.decodeFile(s.path) : null;
                    if (b == null) continue;
                    float[] look = faceLook(b, s.ex * b.getWidth(), s.ey * b.getHeight(), s.ed * b.getWidth());
                    b.recycle();
                    mine.add(look);
                    db.addLook("person", p.name, look);
                    break;
                }
            }
            if (mine.isEmpty()) continue;
            Group g = new Group();
            g.known = true;
            g.name = p.name;
            g.saved = shots.size();
            g.looks.addAll(mine);
            groups.add(g);
        }
    }

    private static float[] faceLook(Bitmap b, float x, float y, float eyes) {
        return look(b, x - eyes, y - eyes, x + eyes, y + eyes * 1.5f,
                x - eyes * 1.8f, y + eyes * 2.2f, x + eyes * 1.8f, y + eyes * 4.5f);
    }

    /** Keeps every shot of one second or more, and tags its mood from the sound of the reference. */
    private static int saveClips(Context c, File video, List<Part> parts, Pipeline.Log log) {
        float[] pcm = null;
        try {
            pcm = Media.pcm16k(video);
        } catch (IOException e) {
            log.say("Reference Analyzer: no mood tags, because " + e.getMessage());
        }
        float usualLevel = 0, usualPitch = 0;
        int voiced = 0;
        List<float[]> sound = new ArrayList<>();
        for (Part p : parts) {
            float[] v = new float[2];
            if (pcm != null) {
                int from = (int) (p.from * 16), to = (int) Math.min(pcm.length, Math.min(p.to, p.from + 4000) * 16);
                v[0] = AudioAnalyzer.rms(pcm, from, to);
                v[1] = AudioAnalyzer.pitch(pcm, from, to);
                if (v[1] > 0) {
                    usualLevel += v[0];
                    usualPitch += v[1];
                    voiced++;
                }
            }
            sound.add(v);
        }
        int count = 0;
        for (int i = 0; i < parts.size(); i++) {
            Part p = parts.get(i);
            int length = (int) (p.to - p.from);
            if (length < ClipPicker.MIN_MS || count >= MAX_CLIPS) {
                new File(p.thumb).delete();
                continue;
            }
            Db.Clip clip = new Db.Clip();
            clip.path = video.getPath();
            clip.startMs = (int) p.from;
            clip.lengthMs = length;
            clip.thumb = p.thumb;
            clip.face = p.who != null;
            clip.ex = p.ex;
            clip.person = p.who == null || p.who.name == null ? "" : p.who.name;
            float[] v = sound.get(i);
            if (v[1] > 0) clip.tags = "talk " + Stylist.mood(v[0], usualLevel / voiced, v[1], usualPitch / voiced);
            // Fast picture movement together with a sudden bang is most likely a fight.
            if (pcm != null && p.moves > 0 && p.motion / p.moves > 12 && AudioAnalyzer.impact(pcm, (int) (p.from * 16), (int) (p.to * 16)))
                clip.tags = (clip.tags + " fight").trim();
            if (p.place != null) clip.tags = (clip.tags + " " + p.place).trim();
            Db.get(c).addClip(clip);
            count++;
        }
        return count;
    }

    private static void study(Context c, Bitmap frame, boolean keepPictures, List<Group> groups, List<String> places,
            List<String> placeNames, List<List<float[]>> placeLooks, Part part) throws IOException {
        int w = frame.getWidth() & ~1, h = frame.getHeight();
        Bitmap small = Bitmap.createBitmap(frame, 0, 0, w, h).copy(Bitmap.Config.RGB_565, false);
        FaceDetector.Face[] faces = new FaceDetector.Face[4];
        int n = new FaceDetector(w, h, faces.length).findFaces(small, faces);
        small.recycle();
        boolean any = false;
        for (int i = 0; i < n; i++) {
            if (faces[i].confidence() < 0.4f) continue;
            PointF mid = new PointF();
            faces[i].getMidPoint(mid);
            float eyes = faces[i].eyesDistance();
            if (eyes < w * 0.025f) continue;
            any = true;
            float[] look = faceLook(frame, mid.x, mid.y, eyes);
            List<List<float[]>> all = new ArrayList<>();
            int strangers = 0;
            for (Group g : groups) {
                all.add(g.looks);
                if (!g.known) strangers++;
            }
            int found = LookMatcher.best(all, look, SAME_FACE);
            Group best;
            if (found < 0) {
                if (strangers >= 30) continue;
                best = new Group();
                best.looks.add(look);
                best.added.add(look);
                groups.add(best);
            } else {
                best = groups.get(found);
                // Remember other clothes or light, so the next episode still finds this person.
                if (best.looks.size() < MAX_LOOKS && LookMatcher.closest(best.looks, look) < 0.9f) {
                    best.looks.add(look);
                    best.added.add(look);
                }
            }
            if (part.who == null) {
                part.who = best;
                part.ex = mid.x / frame.getWidth();
            }
            if (!keepPictures) continue;
            best.hits++;
            // Spread the kept pictures over the video instead of keeping near copies.
            boolean keep = best.shots.size() < (best.known ? 0 : SHOTS_EACH) && best.saved + best.shots.size() < MAX_SHOTS_TOTAL
                    && (best.shots.size() < 2 || best.hits % 3 == 0);
            if (keep) {
                Db.Shot shot = new Db.Shot();
                shot.path = save(c, frame, "shots");
                shot.ex = mid.x / frame.getWidth();
                shot.ey = mid.y / frame.getHeight();
                shot.ed = eyes / frame.getWidth();
                best.shots.add(shot);
            }
        }
        if (any) return;
        float[] look = look(frame, 0, 0, w, h / 2f, 0, h / 2f, w, h);
        int old = LookMatcher.best(placeLooks, look, SAME_PLACE);
        if (old >= 0) {
            part.place = placeNames.get(old);
            return;
        }
        if (!keepPictures || places.size() >= PLACES_EACH || placeNames.size() >= MAX_PLACES) return;
        float sum = 0;
        for (float v : look) sum += v * v;
        if (sum <= 0) return;
        int number = 1;
        List<String> used = new ArrayList<>();
        for (String[] b : Db.get(c).backgrounds()) used.add(b[0]);
        while (used.contains("Place_" + number)) number++;
        String placeName = "Place_" + number;
        Db.get(c).saveBackground(placeName, save(c, frame, "backgrounds"));
        Db.get(c).addLook("place", placeName, look);
        places.add(placeName);
        placeNames.add(placeName);
        placeLooks.add(new ArrayList<>(java.util.Collections.singletonList(look)));
        part.place = placeName;
    }

    /** Two small colour histograms joined: one for the face and hair, one for the clothes. */
    private static float[] look(Bitmap b, float... box) {
        float[] out = new float[128];
        for (int part = 0; part < 2; part++) {
            int l = clamp(box[part * 4], b.getWidth()), t = clamp(box[part * 4 + 1], b.getHeight());
            int r = clamp(box[part * 4 + 2], b.getWidth()), bottom = clamp(box[part * 4 + 3], b.getHeight());
            int count = 0;
            int[] hist = new int[64];
            for (int y = t; y < bottom; y += 3) {
                for (int x = l; x < r; x += 3) {
                    int c = b.getPixel(x, y);
                    hist[((c >> 22) & 3) * 16 + ((c >> 14) & 3) * 4 + ((c >> 6) & 3)]++;
                    count++;
                }
            }
            for (int i = 0; i < 64; i++) out[part * 64 + i] = count == 0 ? 0 : (float) Math.sqrt(hist[i] / (float) count);
        }
        return out;
    }

    private static int clamp(float v, int size) { return Math.max(0, Math.min(size - 1, (int) v)); }

    private static int counter;

    private static String save(Context c, Bitmap b, String folder) throws IOException {
        File f = new File(Files2.dir(c, folder), System.currentTimeMillis() + "_" + (counter++) + ".jpg");
        try (FileOutputStream o = new FileOutputStream(f)) {
            b.compress(Bitmap.CompressFormat.JPEG, 92, o);
        }
        return f.getPath();
    }

    /** Square face picture for the library and the cartoon head. */
    private static void savePortrait(Context c, Db db, Db.Person person, Db.Shot shot) throws IOException {
        Bitmap b = BitmapFactory.decodeFile(shot.path);
        if (b == null) return;
        float eyes = shot.ed * b.getWidth();
        int side = (int) Math.max(16, Math.min(Math.min(b.getWidth(), b.getHeight()), eyes * 3.2f));
        float cx = shot.ex * b.getWidth(), cy = shot.ey * b.getHeight() + eyes * 0.35f;
        int left = (int) Math.max(0, Math.min(b.getWidth() - side, cx - side / 2f));
        int top = (int) Math.max(0, Math.min(b.getHeight() - side, cy - side / 2f));
        Bitmap face = Bitmap.createBitmap(b, left, top, side, side);
        float mouthY = (shot.ey * b.getHeight() + eyes * 1.12f - top) / side;
        db.addPhoto(person.id, save(c, face, "faces"), "front", (cx - left) / side, Math.max(0, Math.min(1, mouthY)));
        b.recycle();
    }

    /** The vision model names the move in the middle frame of each likely fight shot. */
    private static void labelFights(Context c, File video, Pipeline.Log log) {
        Db db = Db.get(c);
        int done = 0;
        for (Db.Clip clip : db.clips()) {
            if (!clip.path.equals(video.getPath()) || !clip.tags.contains("fight") || done >= 40) continue;
            log.say("Reference Analyzer: naming fight move " + (++done));
            MediaMetadataRetriever r = new MediaMetadataRetriever();
            try {
                r.setDataSource(clip.path);
                Bitmap frame = r.getScaledFrameAtTime((clip.startMs + clip.lengthMs / 2) * 1000L, MediaMetadataRetriever.OPTION_CLOSEST, 640, 640);
                if (frame == null) continue;
                File picture = new File(c.getCacheDir(), "move.jpg");
                try (FileOutputStream o = new FileOutputStream(picture)) {
                    frame.compress(Bitmap.CompressFormat.JPEG, 90, o);
                }
                frame.recycle();
                String reply = Ai.vision(c, picture, "Which move is shown? Answer with one word: punch, kick, sword, fall, lift or none.", null, 8)
                        .toLowerCase(java.util.Locale.ROOT);
                for (String move : new String[]{"punch", "kick", "sword", "fall", "lift"}) {
                    if (!reply.matches("(?s).*\\b" + move + "\\b.*")) continue;
                    clip.tags = clip.tags + " " + move;
                    db.updateClip(clip);
                    break;
                }
            } catch (IOException | RuntimeException e) {
                log.say("Vision model stopped: " + e.getMessage());
                return;
            } finally {
                try { r.release(); } catch (Exception ignored) { }
            }
        }
    }

    /** With a vision model, adds gender, clothes, mood, action and place of each new shot. */
    private static void describe(Context c, Pipeline.Log log) {
        Db db = Db.get(c);
        for (Db.Person person : db.people()) {
            List<Db.Shot> shots = db.shots(person.name);
            if (shots.isEmpty() || !person.details.startsWith("Learned from") || person.details.contains(":")) continue;
            log.say("Reference Analyzer: the vision model is studying " + person.name + "...");
            try {
                String reply = Ai.vision(c, new File(shots.get(0).path),
                        "Describe the main person in one line: male or female, age, clothes, hair, facial expression, body action and place.", null, 90);
                String line = reply.replace('\n', ' ').replace(':', ' ').trim();
                person.details = person.details + " : " + line;
                // The same words help the clip picker find this character's looks and places.
                for (Db.Clip clip : db.clips()) if (clip.person.equals(person.name)) {
                    clip.tags = (clip.tags + " " + line).trim();
                    db.updateClip(clip);
                }
                if (line.toLowerCase(java.util.Locale.ROOT).matches(".*\\b(female|woman|girl|lady)\\b.*")) person.gender = "female";
                db.save(person);
                // A name is taken only from text written on screen, never guessed from the face.
                if (person.name.startsWith("Character_")) {
                    String seen = Ai.vision(c, new File(shots.get(0).path),
                            "If this person's name is written as text on the picture, reply with only that name. "
                                    + "Otherwise reply NONE.", null, 12).trim().split("\n")[0].trim();
                    if (seen.matches("\\p{L}[\\p{L}\\p{M} ]{1,29}") && !seen.equalsIgnoreCase("none")
                            && db.byName(seen) == null) db.rename(person, seen);
                }
            } catch (IOException e) {
                log.say("Vision model stopped: " + e.getMessage());
                return;
            }
        }
    }
}
