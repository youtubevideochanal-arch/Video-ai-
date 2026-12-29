package com.kathastudio.app;

import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;

import com.kathastudio.app.core.AltronValidator;
import com.kathastudio.app.core.AudioAnalyzer;
import com.kathastudio.app.core.ChatParser;
import com.kathastudio.app.core.ClipPicker;
import com.kathastudio.app.core.Director;
import com.kathastudio.app.core.Grammar;
import com.kathastudio.app.core.RettleChecker;
import com.kathastudio.app.core.RulePlanner;
import com.kathastudio.app.core.Scene;
import com.kathastudio.app.core.SceneFinder;
import com.kathastudio.app.core.Sfx;
import com.kathastudio.app.core.Srt;
import com.kathastudio.app.core.Stylist;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The current project on disk: input, voice.m4a, scene_N.txt (code) and clips_Q/clip_N.mp4.
 * A clip is deleted when its code changes, so only that second is rendered again. Finished
 * clips stay on disk, so an interrupted render continues where it stopped.
 */
final class Pipeline {
    interface Log { void say(String s); }

    static File dir(Context c) { return Files2.dir(c, "project"); }
    static File codeFile(Context c, int i) { return new File(dir(c), "scene_" + i + ".txt"); }
    static File clipFile(Context c, int quality, int i) {
        File d = new File(dir(c), "clips_" + quality);
        d.mkdirs();
        return new File(d, "clip_" + i + ".mp4");
    }
    static File finalVideo(Context c) { return new File(dir(c), "final.mp4"); }
    static File musicFile(Context c) { return new File(Files2.dir(c, "extras"), "music"); }

    static File pickFile(Context c, int i) { return new File(dir(c), "pick_" + i + ".txt"); }
    static File avoidFile(Context c, int i) { return new File(dir(c), "avoid_" + i + ".txt"); }

    /** Reference clips whose video is still on the phone. */
    private static List<ClipPicker.Clip> library(Context c) {
        Map<String, String> genders = new HashMap<>();
        for (Db.Person p : Db.get(c).people()) genders.put(p.name, p.gender);
        List<ClipPicker.Clip> out = new ArrayList<>();
        for (Db.Clip k : Db.get(c).clips()) {
            if (!new File(k.path).exists()) continue;
            ClipPicker.Clip x = new ClipPicker.Clip();
            x.id = k.id;
            x.path = k.path;
            x.person = k.person;
            x.gender = genders.containsKey(k.person) ? genders.get(k.person) : "";
            x.tags = k.tags;
            x.startMs = k.startMs;
            x.lengthMs = k.lengthMs;
            x.ex = k.ex;
            x.face = k.face;
            out.add(x);
        }
        return out;
    }

    private static ClipPicker.Pick readPick(Context c, int i) {
        try {
            String[] s = Files2.read(pickFile(c, i)).trim().split(" ");
            return new ClipPicker.Pick(Long.parseLong(s[0]), Integer.parseInt(s[1]));
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /** Chooses a clip for every second that has none yet. Earlier choices are kept. */
    private static ClipPicker.Pick[] picks(Context c, List<Scene> scenes, List<ClipPicker.Clip> library) throws IOException {
        ClipPicker.Pick[] out = new ClipPicker.Pick[scenes.size()];
        Map<Long, Integer> used = new HashMap<>();
        Map<String, String> genders = new HashMap<>();
        for (Db.Person p : Db.get(c).people()) genders.put(p.name, p.gender);
        for (int i = 0; i < out.length; i++) {
            ClipPicker.Pick p = readPick(c, i);
            if (p == null) continue;
            boolean exists = false;
            for (ClipPicker.Clip x : library) exists |= x.id == p.id;
            if (!exists) continue;
            out[i] = p;
            used.merge(p.id, 1, Integer::sum);
        }
        for (int i = 0; i < out.length; i++) {
            if (out[i] != null) continue;
            Scene s = scenes.get(i);
            String name = s.actors.isEmpty() ? "" : s.actors.get(0).name;
            String gender = name.equals("Unknown_F") ? "female" : name.equals("Unknown_M") ? "male"
                    : genders.containsKey(name) ? genders.get(name) : "";
            long avoid = 0;
            if (avoidFile(c, i).exists()) {
                try { avoid = Long.parseLong(Files2.read(avoidFile(c, i)).trim()); } catch (NumberFormatException ignored) { }
            }
            out[i] = ClipPicker.pick(s, gender, library, used, i > 0 ? out[i - 1] : null, avoid);
            if (out[i] == null) continue;
            used.merge(out[i].id, 1, Integer::sum);
            Files2.write(pickFile(c, i), out[i].id + " " + out[i].fromMs);
        }
        return out;
    }

    /** Forgets the clip of one second, so another one is chosen at the next render. */
    private static void forgetPick(Context c, int i) throws IOException {
        ClipPicker.Pick old = readPick(c, i);
        if (old != null) Files2.write(avoidFile(c, i), String.valueOf(old.id));
        pickFile(c, i).delete();
    }

    static void differentShot(Context c, int i) throws IOException {
        Scene s = AltronValidator.parse(Files2.read(codeFile(c, i))).scene;
        s.take++;
        s.step = 0;
        save(c, i, s.toCode());
    }

    static int count(Context c) {
        int n = 0;
        while (codeFile(c, n).exists()) n++;
        return n;
    }

    private static void delete(File f) {
        File[] inside = f.listFiles();
        if (inside != null) for (File x : inside) delete(x);
        f.delete();
    }

    static void clearClips(Context c) {
        File[] all = dir(c).listFiles();
        if (all != null) for (File f : all) if (f.isDirectory()) delete(f);
        finalVideo(c).delete();
        for (int i = 0, n = count(c); i < n; i++) pickFile(c, i).delete();
    }

    /** One clip in every quality, plus the next one because a transition shows the previous picture. */
    private static void invalidate(Context c, int i) {
        for (int q : new int[]{360, 720, 1080}) {
            clipFile(c, q, i).delete();
            clipFile(c, q, i + 1).delete();
        }
        finalVideo(c).delete();
    }

    static void create(Context c, Uri input, Uri script, String instruction, Log log) throws IOException {
        Settings.get(c).edit().remove("pending").remove("lastEdit").apply();
        delete(dir(c));
        File source = new File(dir(c), "input");
        log.say("Audio Agent: copying your file...");
        Files2.importUri(c, input, source);
        File voice = new File(dir(c), "voice.m4a");
        boolean exact = Media.extractAudio(source, voice);
        log.say(exact ? "Audio Agent: the original voice was copied without any change."
                : "Audio Agent: the voice was converted to AAC (needed for MP4), with no effects.");
        if (script != null) Files2.importUri(c, script, new File(dir(c), "speech.srt"));
        plan(c, instruction, log);
    }

    static List<Srt.Cue> cues(Context c) throws IOException {
        File srt = new File(dir(c), "speech.srt");
        return srt.exists() ? Srt.parse(Files2.read(srt)) : new ArrayList<>();
    }

    /** Writes the scene code for every second of the current input. */
    private static void plan(Context c, String instruction, Log log) throws IOException {
        File source = new File(dir(c), "input");
        float[] pcm = Media.pcm16k(source);
        int seconds = (pcm.length + AudioAnalyzer.RATE - 1) / AudioAnalyzer.RATE;

        List<Srt.Cue> cues = cues(c);
        if (cues.isEmpty() && Ai.hasSpeech(c)) {
            log.say("Speech Agent: listening to the dialogue...");
            try {
                File wav = new File(c.getCacheDir(), "voice.wav");
                Media.writeWav(pcm, wav);
                String srt = Ai.transcribe(c, wav);
                Files2.write(new File(dir(c), "speech.srt"), srt);
                cues = Srt.parse(srt);
                wav.delete();
            } catch (IOException e) {
                log.say("Speech-to-text failed: " + e.getMessage());
            }
        } else if (cues.isEmpty()) {
            log.say("No speech model or subtitle file, so names and actions cannot be read from the words.");
        }

        List<Db.Person> people = Db.get(c).people();
        List<String[]> custom = Db.get(c).backgrounds();
        String asked = instruction.toLowerCase(Locale.ROOT);
        String bg = "room", lastOutfit = null, weather = "none";
        String askedBg = RulePlanner.background(asked);
        for (String[] b : custom) if (asked.contains(b[0].toLowerCase(Locale.ROOT))) askedBg = b[0];
        if (askedBg != null) bg = askedBg;
        if (RulePlanner.weather(asked) != null) weather = RulePlanner.weather(asked);
        String last = null;
        Map<String, String> colors = new HashMap<>(), designs = new HashMap<>();
        boolean fighting = false;

        log.say("Emotion Agent: studying pitch and loudness...");
        float levelSum = 0, malePitch = 0, femalePitch = 0;
        int voiced = 0, males = 0, females = 0;
        float[] pitches = new float[seconds];
        for (int i = 0; i < seconds; i++) {
            int from = i * AudioAnalyzer.RATE, to = from + AudioAnalyzer.RATE;
            pitches[i] = AudioAnalyzer.pitch(pcm, from, to);
            if (pitches[i] <= 0) continue;
            levelSum += AudioAnalyzer.rms(pcm, from, to);
            voiced++;
            if (AudioAnalyzer.gender(pitches[i]).equals("female")) { femalePitch += pitches[i]; females++; }
            else { malePitch += pitches[i]; males++; }
        }
        float usualLevel = voiced == 0 ? 0 : levelSum / voiced;
        String[] speakers = speakers(c, pcm, pitches, people, asked);

        List<Scene> scenes = new ArrayList<>();
        boolean[] quiet = new boolean[seconds];
        for (int i = 0; i < seconds; i++) {
            int from = i * AudioAnalyzer.RATE, to = from + AudioAnalyzer.RATE;
            String text = Srt.textAt(cues, i);
            String newBg = RulePlanner.background(text);
            for (String[] b : custom) if (text.toLowerCase(Locale.ROOT).contains(b[0].toLowerCase(Locale.ROOT))) newBg = b[0];
            if (newBg != null && !newBg.equals(bg)) { bg = newBg; fighting = false; lastOutfit = null; }
            String cloth = RulePlanner.outfit(text);
            if (cloth != null) lastOutfit = cloth;

            float pitch = pitches[i];
            quiet[i] = pitch <= 0;
            String speaker = speakers[i];
            if (speaker != null) last = speaker;

            List<String> mentioned = new ArrayList<>();
            for (Db.Person p : people) if (text.toLowerCase(Locale.ROOT).contains(p.name.toLowerCase(Locale.ROOT))) mentioned.add(p.name);

            Scene s = new Scene();
            s.bg = bg;
            String action = RulePlanner.action(text), mood = RulePlanner.emotion(text);
            // A name heard in this second picks that saved character.
            String main = !mentioned.isEmpty() ? mentioned.get(0) : speaker != null ? speaker : last;
            if (main != null) add(s, main, people, lastOutfit, speaker != null);
            for (String m : mentioned) if (!m.equals(main) && s.actors.size() < 3) add(s, m, people, lastOutfit, false);
            if (!s.actors.isEmpty()) {
                Scene.Actor first = s.actors.get(0);
                first.action = action != null ? action : speaker != null ? "talk" : "idle";
                if (mood != null) first.emotion = mood;
                if ("punch".equals(action) || "kick".equals(action) || "sword".equals(action)) {
                    // A strike needs a target; an unsaved character gets a generic drawn body.
                    if (s.actors.size() == 1) add(s, "Unknown_M", people, lastOutfit, false);
                    Scene.Actor target = s.actors.get(1);
                    first.x = 0.42f;
                    first.face = "right";
                    target.x = 0.62f;
                    target.face = "left";
                    target.action = "hit";
                    target.emotion = "surprised";
                    s.camera = "shake";
                } else if (s.actors.size() > 1) {
                    first.x = 0.3f;
                    s.actors.get(1).x = 0.7f;
                    s.actors.get(1).face = "left";
                }
            }
            if (speaker != null && !s.actors.isEmpty()) {
                Scene.Actor talker = s.actors.get(0);
                boolean female = AudioAnalyzer.gender(pitch).equals("female");
                float usualPitch = female ? femalePitch / Math.max(1, females) : malePitch / Math.max(1, males);
                String usualClothes = "casual";
                for (Db.Person p : people) if (p.name.equals(speaker)) {
                    usualClothes = p.outfit;
                    if (p.pitch > 0) usualPitch = p.pitch;
                }
                if (mood == null) talker.emotion = Stylist.mood(AudioAnalyzer.rms(pcm, from, to), usualLevel, pitch, usualPitch);
                // Clothes stay the same until the place changes, so they do not flicker every second.
                fighting |= talker.emotion.equals("angry");
                talker.outfit = Stylist.outfit(lastOutfit, bg, fighting ? "angry" : talker.emotion, usualClothes);
            }
            String sky = RulePlanner.weather(text);
            if (newBg != null && sky == null) weather = "none";
            if (sky != null) weather = sky;
            s.weather = weather;
            if (!s.actors.isEmpty() && RulePlanner.mentionsClothes(text)) {
                // Clothes described in the voice belong to the named character, else the speaker.
                String who = mentioned.isEmpty() ? s.actors.get(0).name : mentioned.get(0);
                String tint = RulePlanner.color(text), style = RulePlanner.design(text);
                if (tint != null) colors.put(who, tint);
                if (style != null) designs.put(who, style);
            }
            for (Scene.Actor a : s.actors) {
                if (colors.containsKey(a.name)) a.color = colors.get(a.name);
                if (designs.containsKey(a.name)) a.design = designs.get(a.name);
            }
            RettleChecker.fix(s);
            scenes.add(s);
        }
        log.say("Camera Director: choosing shots, camera moves and transitions...");
        log.say("Continuity Checker: keeping clothes and places consistent...");
        Director.direct(scenes, quiet);
        for (int i = 0; i < seconds; i++) Files2.write(codeFile(c, i), scenes.get(i).toCode());

        if (Ai.hasVlm(c)) aiPlan(c, cues, seconds, log);
        else log.say("No vision model, so the scene code comes from built-in rules.");
        if (Ai.hasVlm(c) && Settings.aiCheck(c)) review(c, cues, seconds, log);
        if (Ai.hasVlm(c)) {
            // The model writes only the story part of the code; the camera plan is applied again.
            List<Scene> written = load(c);
            Director.direct(written, quiet);
            for (int i = 0; i < written.size(); i++) Files2.write(codeFile(c, i), written.get(i).toCode());
        }
    }

    /**
     * Who speaks in each second. A taught voice wins. Other voices are grouped by their sound,
     * and each group gets a saved character of the same gender that has scene shots.
     */
    private static String[] speakers(Context c, float[] pcm, float[] pitches, List<Db.Person> people, String asked) {
        String[] out = new String[pitches.length];
        List<float[]> prints = new ArrayList<>();
        List<Float> groupPitch = new ArrayList<>();
        List<String> groupName = new ArrayList<>();
        List<Db.Person> cast = new ArrayList<>();
        List<String> filmed = new ArrayList<>();
        for (Db.Clip k : Db.get(c).clips()) filmed.add(k.person);
        // With a video server, a written description is enough to cast a character.
        for (Db.Person p : people) if (!Db.get(c).shots(p.name).isEmpty() || filmed.contains(p.name)
                || (ApiClip.on(c) && !p.details.trim().isEmpty())) cast.add(p);
        // Characters named in the instruction come first, then those with the most pictures.
        cast.sort((a, b) -> {
            boolean x = asked.contains(a.name.toLowerCase(Locale.ROOT)), y = asked.contains(b.name.toLowerCase(Locale.ROOT));
            if (x != y) return x ? -1 : 1;
            return Db.get(c).shots(b.name).size() - Db.get(c).shots(a.name).size();
        });
        List<String> used = new ArrayList<>();
        for (int i = 0; i < pitches.length; i++) {
            float pitch = pitches[i];
            if (pitch <= 0) continue;
            float[] print = AudioAnalyzer.voicePrint(pcm, i * AudioAnalyzer.RATE, (i + 1) * AudioAnalyzer.RATE);
            float best = 0.90f;
            for (Db.Person p : people) {
                if (p.voice == null || print == null || Math.abs(p.pitch - pitch) > 60) continue;
                float score = AudioAnalyzer.similarity(print, p.voice);
                if (score > best) { best = score; out[i] = p.name; }
            }
            if (out[i] != null) continue;
            String gender = AudioAnalyzer.gender(pitch);
            int group = -1;
            float near = 0.93f;
            for (int g = 0; g < prints.size(); g++) {
                if (print == null || !AudioAnalyzer.gender(groupPitch.get(g)).equals(gender)) continue;
                float score = AudioAnalyzer.similarity(print, prints.get(g));
                if (score > near && Math.abs(groupPitch.get(g) - pitch) < 45) { near = score; group = g; }
            }
            if (group < 0) {
                String name = null;
                for (Db.Person p : cast) if (name == null && p.voice == null && p.gender.equals(gender) && !used.contains(p.name)) name = p.name;
                if (name == null) for (int g = 0; g < prints.size(); g++)
                    if (AudioAnalyzer.gender(groupPitch.get(g)).equals(gender)) name = groupName.get(g);
                if (name == null) name = gender.equals("female") ? "Unknown_F" : "Unknown_M";
                if (print != null) {
                    prints.add(print);
                    groupPitch.add(pitch);
                    groupName.add(name);
                    used.add(name);
                }
                out[i] = name;
            } else out[i] = groupName.get(group);
        }
        // A single odd second between two seconds of the same voice is a detection slip.
        for (int i = 1; i + 1 < out.length; i++)
            if (out[i] != null && out[i - 1] != null && out[i - 1].equals(out[i + 1])) out[i] = out[i - 1];
        return out;
    }

    private static void add(Scene s, String name, List<Db.Person> people, String outfit, boolean speaking) {
        Scene.Actor a = new Scene.Actor();
        a.name = name;
        a.speaking = speaking;
        for (Db.Person p : people) if (p.name.equals(name)) a.outfit = p.outfit;
        if (outfit != null) a.outfit = outfit;
        s.actors.add(a);
    }

    static List<Scene> load(Context c) throws IOException {
        List<Scene> out = new ArrayList<>();
        for (int i = 0, n = count(c); i < n; i++) out.add(AltronValidator.parse(Files2.read(codeFile(c, i))).scene);
        return out;
    }

    private static void keepCamera(Scene from, Scene to) {
        to.shot = from.shot;
        to.move = from.move;
        to.grade = from.grade;
        to.cut = from.cut;
        to.take = from.take;
        to.step = from.step;
        to.of = from.of;
    }

    private static final String RULES = "Scene code format:\nbg=<room|forest|city|night|cave|battlefield|palace|mountain|temple|beach|school|office> camera=<wide|close|shake|zoom|pan> weather=<none|rain|snow|fire|fog|storm>\n"
            + "Name: action=<idle|talk|walk|run|punch|kick|hit|fall|think|wave|sit|jump|lift|sword|dance|bow|point|cry> emotion=<neutral|happy|angry|sad|surprised|fear> "
            + "outfit=<casual|warrior|royal|formal|school|night> color=<auto|red|blue|green|black|white|yellow|orange|purple|pink|brown|golden|grey> design=<plain|armor|cape|stripes|robe> x=<0.1-0.9> face=<left|right> speak=<yes|no>\n";

    /** Picture showing the saved faces with their names, so the model knows who looks like what. */
    private static File castSheet(Context c) throws IOException {
        List<Db.Person> people = namedFirst(c);
        Bitmap sheet = Bitmap.createBitmap(1008, 672, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(sheet);
        canvas.drawColor(Color.DKGRAY);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        p.setColor(Color.WHITE);
        p.setTextSize(32);
        int slot = 0;
        for (Db.Person person : people) {
            List<Db.Photo> ph = Db.get(c).photos(person.id);
            if (ph.isEmpty() || slot >= 6) continue;
            Bitmap face = BitmapFactory.decodeFile(ph.get(0).path);
            if (face == null) continue;
            int x = (slot % 3) * 336, y = (slot / 3) * 336;
            canvas.drawBitmap(face, null, new Rect(x + 18, y, x + 318, y + 290), p);
            canvas.drawText(person.name, x + 18, y + 325, p);
            face.recycle();
            slot++;
        }
        File f = new File(c.getCacheDir(), "cast.jpg");
        try (FileOutputStream o = new FileOutputStream(f)) {
            sheet.compress(Bitmap.CompressFormat.JPEG, 90, o);
        }
        sheet.recycle();
        return f;
    }

    private static String grammar(Context c, boolean blocks) {
        List<String> names = new ArrayList<>(), places = new ArrayList<>();
        for (Db.Person p : Db.get(c).people()) names.add(p.name);
        for (String[] b : Db.get(c).backgrounds()) places.add(b[0]);
        return Grammar.build(names, places, blocks);
    }

    /** Lets the model improve the draft code, a few seconds per call. Invalid code is ignored. */
    private static void aiPlan(Context c, List<Srt.Cue> cues, int seconds, Log log) throws IOException {
        File cast = castSheet(c);
        String known = describeLibrary(c);
        int step = Settings.safe(c) ? 4 : 6;
        for (int start = 0; start < seconds; start += step) {
            boolean anyText = false;
            StringBuilder prompt = new StringBuilder("You write animation scene code. The image shows the saved characters with names.\n").append(known).append(RULES);
            for (int i = start; i < Math.min(seconds, start + step); i++) {
                String text = Srt.textAt(cues, i);
                anyText |= !text.isEmpty();
                prompt.append("\n=== ").append(i).append(" ===\nDialogue: ").append(text).append("\nDraft:\n").append(Files2.read(codeFile(c, i)));
            }
            if (!anyText) continue;
            prompt.append("\nImprove actions, emotions, background and clothes to match the dialogue. Reply only with the blocks, each starting with its === number === line.");
            log.say("Scene Planner (AI model): second " + (start + 1) + " of " + seconds);
            try {
                String reply = Ai.vision(c, cast, prompt.toString(), grammar(c, true), 900);
                String[] parts = reply.split("===");
                for (int k = 1; k + 1 < parts.length; k += 2) {
                    int i;
                    try { i = Integer.parseInt(parts[k].trim()); } catch (NumberFormatException e) { continue; }
                    if (i < start || i >= start + step || i >= seconds) continue;
                    AltronValidator.Result r = AltronValidator.parse(parts[k + 1].replace("```", ""));
                    if (r.ok() && !r.scene.actors.isEmpty()) {
                        RettleChecker.fix(r.scene);
                        keepCamera(AltronValidator.parse(Files2.read(codeFile(c, i))).scene, r.scene);
                        Files2.write(codeFile(c, i), r.scene.toCode());
                    }
                }
            } catch (IOException e) {
                log.say("The AI model stopped, the rest keeps the rule-based plan: " + e.getMessage());
                return;
            }
        }
    }

    /**
     * Code, draw, look, fix: the model sees a frame of each spoken second and may correct its code.
     * Runs only while creating, so it never overrides the user's own edits.
     */
    private static void review(Context c, List<Srt.Cue> cues, int seconds, Log log) throws IOException {
        List<String> names = new ArrayList<>(), places = new ArrayList<>();
        for (Db.Person p : Db.get(c).people()) names.add(p.name);
        for (String[] b : Db.get(c).backgrounds()) places.add(b[0]);
        String grammar = Grammar.review(names, places);
        Stage stage = new Stage(c);
        Bitmap frame = Bitmap.createBitmap(640, 360, Bitmap.Config.ARGB_8888);
        File shot = new File(c.getCacheDir(), "frame.jpg");
        for (int i = 0; i < seconds; i++) {
            String text = Srt.textAt(cues, i);
            if (text.isEmpty()) continue;
            for (int round = 0; round < 2; round++) {
                log.say("Quality Checker (AI model): second " + (i + 1) + " of " + seconds);
                String code = Files2.read(codeFile(c, i));
                Scene before = AltronValidator.parse(code).scene;
                stage.draw(new Canvas(frame), 640, 360, before, 0.45f, i + 0.45f, 0.5f, true);
                try (FileOutputStream o = new FileOutputStream(shot)) {
                    frame.compress(Bitmap.CompressFormat.JPEG, 90, o);
                }
                try {
                    String reply = Ai.vision(c, shot, "This is a frame from an animation. Dialogue: " + text + "\n" + RULES
                            + "\nCode:\n" + code + "\nIf the picture matches the dialogue reply OK. Otherwise reply only with corrected code.", grammar, 250);
                    int at = reply.indexOf("bg=");
                    if (at < 0) break;
                    AltronValidator.Result r = AltronValidator.parse(reply.substring(at));
                    if (!r.ok() || r.scene.actors.isEmpty()) break;
                    RettleChecker.fix(r.scene);
                    keepCamera(before, r.scene);
                    if (r.scene.toCode().equals(code)) break;
                    Files2.write(codeFile(c, i), r.scene.toCode());
                } catch (IOException e) {
                    log.say("AI check stopped: " + e.getMessage());
                    frame.recycle();
                    return;
                }
            }
        }
        frame.recycle();
    }

    private static final Pattern REPLACE = Pattern.compile("(?:replace|swap)\\s+(\\S+)\\s+with\\s+(\\S+)");
    private static final String[] VAGUE = {"different", "another", "fix", "wrong", "correct", "better", "change", "theek", "thik", "sahi", "galat", "ठीक", "गलत"};

    /** Applies one chat sentence to one second. Returns false if it was not understood. */
    private static boolean apply(Context c, int i, String instruction) throws IOException {
        AltronValidator.Result current = AltronValidator.parse(Files2.read(codeFile(c, i)));
        List<String> names = new ArrayList<>();
        for (Db.Person p : Db.get(c).people()) names.add(p.name);
        for (String[] b : Db.get(c).backgrounds()) names.add("bg:" + b[0]);
        Scene scene = current.scene;
        String t = instruction.toLowerCase(Locale.ROOT);
        boolean changed = RulePlanner.edit(scene, instruction, names);
        if (t.contains("medium")) { scene.shot = "medium"; changed = true; }
        else if (t.contains("close")) { scene.shot = "close"; scene.camera = "close"; changed = true; }
        else if (t.contains("wide")) { scene.shot = "wide"; changed = true; }
        boolean angle = t.contains("angle") || t.contains("camera") || t.contains("shot");
        boolean vague = false;
        for (String w : VAGUE) vague |= t.contains(w);
        if ((angle && !t.matches(".*\\b(close|wide|medium|zoom|pan)\\b.*")) || (!changed && vague)) {
            // No exact new angle was asked, so take a different one.
            scene.shot = Scene.SHOTS[(java.util.Arrays.asList(Scene.SHOTS).indexOf(scene.shot) + 1) % Scene.SHOTS.length];
            scene.move = scene.move.equals("left") ? "right" : "left";
            scene.take++;
            changed = true;
        }
        if (!changed && Ai.hasVlm(c)) {
            String reply = Ai.vision(c, castSheet(c), "Change this animation scene code as the user asks.\n" + RULES
                    + "\nCode:\n" + scene.toCode() + "\nUser: " + instruction + "\nReply only with the new code.", grammar(c, false), 250);
            int at = reply.lastIndexOf("bg=");
            AltronValidator.Result r = AltronValidator.parse(at < 0 ? "" : reply.substring(at).replace("```", ""));
            if (r.ok()) {
                keepCamera(scene, r.scene);
                scene = r.scene;
                changed = true;
            }
        }
        if (!changed) return false;
        RettleChecker.fix(scene);
        save(c, i, scene.toCode());
        return true;
    }

    static void save(Context c, int i, String code) throws IOException {
        AltronValidator.Result r = AltronValidator.parse(code);
        if (!r.ok()) throw new IOException(android.text.TextUtils.join("\n", r.errors));
        RettleChecker.fix(r.scene);
        String old = Files2.read(codeFile(c, i));
        Files2.write(undoFile(c, i), old);
        Files2.write(codeFile(c, i), r.scene.toCode());
        // The clip is chosen again only when the edit is about what the clip shows.
        Scene before = AltronValidator.parse(old).scene;
        if (before.take != r.scene.take) forgetPick(c, i);
        else if (!shows(before).equals(shows(r.scene))) pickFile(c, i).delete();
        invalidate(c, i);
    }

    private static String shows(Scene s) {
        if (s.actors.isEmpty()) return s.bg;
        Scene.Actor a = s.actors.get(0);
        return s.bg + " " + a.name + " " + a.action + " " + a.emotion;
    }

    static File undoFile(Context c, int i) { return new File(dir(c), "undo_" + i + ".txt"); }

    /** Swaps the code with the version before the last change, so doing it twice redoes it. */
    static void undo(Context c, int i) throws IOException {
        if (!undoFile(c, i).exists()) throw new IOException("Second " + (i + 1) + " has no older version");
        save(c, i, Files2.read(undoFile(c, i)));
    }

    /** Understands a chat message, changes only the seconds it is about, and returns a reply. */
    static String chat(Context c, String message, Log log) throws IOException {
        int n = count(c);
        if (n == 0) return "Attach an audio or video file with + first.";
        String t = message.toLowerCase(Locale.ROOT);
        boolean undo = t.contains("undo") || t.contains("redo") || t.contains("wapas karo");
        List<Integer> targets = new ArrayList<>();
        Matcher swap = REPLACE.matcher(t);
        if (swap.find()) return replace(c, swap.group(1), swap.group(2));
        if (ChatParser.namesTime(message)) {
            int[] range = ChatParser.range(message, 0, n);
            for (int i = range[0]; i <= range[1]; i++) targets.add(i);
        } else if (undo) {
            for (String s : Settings.get(c).getString("lastEdit", "").split(",")) if (!s.isEmpty()) targets.add(Integer.parseInt(s));
        } else {
            List<String> said = new ArrayList<>();
            List<Srt.Cue> cues = cues(c);
            for (int i = 0; i < n; i++) said.add(Srt.textAt(cues, i));
            targets = SceneFinder.find(message, load(c), said);
        }
        if (targets.isEmpty()) return "I could not tell which scene you mean. Name the action, place, mood or character, or give the second, for example 'second 14 close up'.";
        StringBuilder done = new StringBuilder(), list = new StringBuilder();
        int count = 0;
        for (int i : targets) {
            log.say("Editor Agent: updating second " + (i + 1));
            if (undo) undo(c, i);
            else if (!apply(c, i, message)) continue;
            list.append(list.length() > 0 ? "," : "").append(i);
            if (count < 20) done.append(count > 0 ? ", " : "").append(i + 1);
            count++;
        }
        if (count == 0) return "I found the scene but did not understand the change. Try words like punch, forest, angry, rain, close up.";
        Settings.get(c).edit().putString("lastEdit", list.toString()).apply();
        return (undo ? "Restored " : "Changed ") + "second " + done + (count > 20 ? " and more" : "") + ". Only these parts are rendered again.";
    }

    private static String replace(Context c, String from, String to) throws IOException {
        Db.Person next = Db.get(c).byName(to);
        if (next == null) return "There is no saved character named " + to + ".";
        List<Scene> scenes = load(c);
        StringBuilder list = new StringBuilder();
        int count = 0;
        for (int i = 0; i < scenes.size(); i++) {
            boolean hit = false;
            for (Scene.Actor a : scenes.get(i).actors) if (a.name.equalsIgnoreCase(from)) {
                a.name = next.name;
                hit = true;
            }
            if (!hit) continue;
            save(c, i, scenes.get(i).toCode());
            list.append(list.length() > 0 ? "," : "").append(i);
            count++;
        }
        if (count == 0) return from + " does not appear in this video.";
        Settings.get(c).edit().putString("lastEdit", list.toString()).apply();
        return "Replaced " + from + " with " + next.name + " in " + count + " seconds.";
    }

    private static boolean sameSubject(Scene a, Scene b) {
        return a.bg.equals(b.bg) && !a.actors.isEmpty() && !b.actors.isEmpty()
                && a.actors.get(0).name.equals(b.actors.get(0).name);
    }

    static void renamePlaceInProject(Context c, String from, String to) throws IOException {
        for (int i = 0, n = count(c); i < n; i++) {
            Scene s = AltronValidator.parse(Files2.read(codeFile(c, i))).scene;
            if (!s.bg.equals(from)) continue;
            s.bg = to;
            Files2.write(codeFile(c, i), s.toCode());
        }
    }

    /** One line per second: character ID, place ID, pose, mood and the picture source. */
    static String[] shotList(Context c) throws IOException {
        List<Scene> scenes = load(c);
        Stage stage = new Stage(c);
        Map<String, String> places = new HashMap<>();
        for (String[] b : Db.get(c).backgrounds()) places.put(b[0], Db.placeId(b) + " ");
        String[] out = new String[scenes.size()];
        for (int i = 0; i < out.length; i++) {
            Scene s = scenes.get(i);
            String who = "no character", source;
            if (!s.actors.isEmpty()) {
                Scene.Actor a = s.actors.get(0);
                Db.Person p = Db.get(c).byName(a.name);
                who = (p == null ? "" : Db.charId(p) + " ") + a.name + ", " + a.action + ", " + a.emotion;
            }
            if (Settings.real(c) && !Settings.cartoon(c) && readPick(c, i) != null) source = "real clip";
            else if (stage.keyframe(s) != null) source = "saved photo";
            else if (!s.actors.isEmpty()) source = "NO PHOTO for this pose";
            else source = places.containsKey(s.bg) ? "saved place" : "drawn";
            out[i] = String.format(Locale.US, "%d:%02d  %s\n%s%s  |  %s", i / 60, i % 60, who,
                    places.containsKey(s.bg) ? places.get(s.bg) : "", s.bg, source);
        }
        return out;
    }

    /** Characters the user has named are the important ones, so they come first. */
    private static List<Db.Person> namedFirst(Context c) {
        List<Db.Person> people = Db.get(c).people();
        people.sort((x, y) -> Boolean.compare(x.name.startsWith("Character_"), y.name.startsWith("Character_")));
        return people;
    }

    /** Tells the planning model what is in the library. Kept short to fit its small memory. */
    private static String describeLibrary(Context c) {
        StringBuilder b = new StringBuilder("Saved characters:");
        int shown = 0;
        for (Db.Person p : namedFirst(c)) {
            if (shown++ >= 8) break;
            b.append(' ').append(p.name).append(" (").append(p.gender).append(')');
        }
        List<String[]> places = new ArrayList<>(Db.get(c).backgrounds());
        places.sort((x, y) -> Boolean.compare(x[0].startsWith("Place_"), y[0].startsWith("Place_")));
        b.append("\nSaved places:");
        for (int i = 0; i < Math.min(15, places.size()); i++) b.append(' ').append(places.get(i)[0]);
        return b.append('\n').toString();
    }

    /** Keeps the current project in step when a character is renamed. */
    static void renameInProject(Context c, String from, String to) throws IOException {
        for (int i = 0, n = count(c); i < n; i++) {
            Scene s = AltronValidator.parse(Files2.read(codeFile(c, i))).scene;
            boolean hit = false;
            for (Scene.Actor a : s.actors) if (a.name.equals(from)) {
                a.name = to;
                hit = true;
            }
            if (hit) Files2.write(codeFile(c, i), s.toCode());
        }
    }

    /** Renders missing clips only, then joins them with the voice. quality is the short side. */
    static void render(Context c, int quality, Log log) throws IOException {
        int n = count(c);
        if (n == 0) throw new IOException("Attach an audio or video file first");
        int w = quality == 1080 ? 1920 : quality == 720 ? 1280 : 640, h = quality == 1080 ? 1080 : quality;
        if (Settings.shorts(c)) {
            int swap = w;
            w = h;
            h = swap;
        }
        String look = "motion-v13:" + Settings.shorts(c) + Settings.cartoon(c) + Settings.real(c) + Settings.cloud(c) + ApiClip.url(c) + Models.file(c, "image").length() + Models.file(c, "image").lastModified() + ":" + Models.file(c, "video").length();
        File key = new File(dir(c), "look.txt");
        if (!key.exists() || !Files2.read(key).equals(look)) {
            clearClips(c);
            Files2.write(key, look);
        }
        Settings.get(c).edit().putInt("pending", quality).apply();
        float[] pcm = Media.pcm16k(new File(dir(c), "input"));
        List<Srt.Cue> cues = cues(c);
        float peak = 0.05f;
        for (int s = 0; s + 667 <= pcm.length; s += 667) peak = Math.max(peak, AudioAnalyzer.rms(pcm, s, s + 667));
        List<Scene> scenes = load(c);
        Stage stage = new Stage(c);
        List<ClipPicker.Clip> library = Settings.real(c) && !Settings.cartoon(c) ? library(c) : new ArrayList<>();
        Map<Long, ClipPicker.Clip> byId = new HashMap<>();
        for (ClipPicker.Clip x : library) byId.put(x.id, x);
        ClipPicker.Pick[] picks = picks(c, scenes, library);
        if (!library.isEmpty()) log.say("Clip Agent: using real video shots from your reference videos.");
        Bitmap before = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        File[] clips = new File[n];
        int width = w, height = h;
        for (int i = 0; i < n; i++) {
            clips[i] = clipFile(c, quality, i);
            if (clips[i].length() > 0) continue;
            log.say("Rendering second " + (i + 1) + " of " + n);
            AltronValidator.Result r = AltronValidator.parse(Files2.read(codeFile(c, i)));
            if (!r.ok()) throw new IOException("Segment " + (i + 1) + ": " + r.errors.get(0));
            float[] mouth = new float[SegmentRenderer.FPS];
            float[] loud = new float[SegmentRenderer.FPS];
            for (int f = 0; f < mouth.length; f++) {
                int from = i * AudioAnalyzer.RATE + f * AudioAnalyzer.RATE / SegmentRenderer.FPS;
                loud[f] = AudioAnalyzer.rms(pcm, from, from + 667) / peak;
                mouth[f] = loud[f] < 0.08f ? 0 : Math.min(1, loud[f] * 1.4f);
                int crossings = 0;
                for (int k = from + 1; k < Math.min(pcm.length, from + 667); k++) if ((pcm[k] >= 0) != (pcm[k - 1] >= 0)) crossings++;
                if (crossings < 30) mouth[f] = -mouth[f];
            }
            Scene scene = r.scene;
            boolean strike = false;
            for (Scene.Actor a : scene.actors) strike |= a.action.equals("punch") || a.action.equals("kick") || a.action.equals("sword");
            // Impact frame: the strike itself, or a sudden very loud sound.
            int impact = strike ? 10 : -100;
            for (int f = 1; f < loud.length && impact < 0; f++) if (loud[f] > 0.85f && loud[f - 1] < 0.3f) impact = f;
            final int hit = impact;
            final boolean sceneCut = i > 0 && (scene.cut.equals("dissolve") || scene.cut.equals("whip"));
            // Offline motion between two keyframes: the first one blends smoothly into the second.
            final boolean keyframes = i > 0 && !sceneCut && picks[i] == null && picks[i - 1] == null
                    && sameSubject(scenes.get(i - 1), scene) && stage.keyframe(scene) != null
                    && stage.keyframe(scenes.get(i - 1)) != null
                    && !stage.keyframe(scene).equals(stage.keyframe(scenes.get(i - 1)));
            if (sceneCut || keyframes) {
                boolean drawn = false;
                ClipPicker.Pick last = picks[i - 1];
                if (last != null) try (ClipFrames frames = new ClipFrames(byId.get(last.id).path)) {
                    drawn = frames.draw(new Canvas(before), w, h, last.fromMs + 958, 1.02f, byId.get(last.id).ex);
                    if (drawn) stage.finish(new Canvas(before), w, h, scenes.get(i - 1), i - 0.001f);
                } catch (IOException e) {
                    log.say(e.getMessage());
                }
                if (!drawn) stage.draw(new Canvas(before), w, h, scenes.get(i - 1), 0.999f, i - 0.001f, 0, true);
            }
            final ClipPicker.Pick pick = picks[i];
            final ClipPicker.Clip footage = pick == null || Ai.flux(c) ? null : byId.get(pick.id);
            ClipFrames reader = null;
            // Keyframe 1 is the picture of the second before, keyframe 2 the picture of this second.
            final String here = footage == null ? stage.keyframe(scene) : null;
            final String prior = here != null && i > 0 && picks[i - 1] == null && sameSubject(scenes.get(i - 1), scene)
                    ? stage.keyframe(scenes.get(i - 1)) : null;
            final boolean between = prior != null && !prior.equals(here);
            final File made = footage == null ? ApiClip.get(c, scene, between ? prior : here, between ? here : null, log) : null;
            // Never save a cartoon in place of a server shot: stop, so that "continue" tries this second again.
            if (footage == null && made == null && ApiClip.on(c))
                throw new IOException("The video server did not answer at second " + (i + 1) + ". Check it, then type continue.");
            // A saved keyframe is reused; a new picture is only made when there is none.
            final MotionArt motion = footage == null && made == null ? MotionArt.make(c, scene, Srt.textAt(cues(c), i), i, log) : null;
            final android.graphics.Bitmap art = motion == null && footage == null && made == null && here == null ? ImageArt.get(c, scene, log) : null;
            if (art != null) stage.reload();
            if (footage != null || made != null) try {
                reader = new ClipFrames(made != null ? made.getPath() : footage.path);
            } catch (IOException e) {
                log.say(e.getMessage());
            }
            final ClipFrames real = reader;
            // Never read past the end of the shot; a short shot plays in slow motion.
            final long span = footage == null ? 1000 : Math.max(1, Math.min(1000, footage.startMs + footage.lengthMs - pick.fromMs));
            String speaker = scene.actors.isEmpty() ? "" : scene.actors.get(0).name;
            final int second = i;
            IOException problem = null;
            // Frame check: a broken segment is rendered again, at most twice, the last time without photos.
            for (int attempt = 0; attempt < 3; attempt++) {
                final boolean photos = attempt < 2;
                try {
                    SegmentRenderer.render((canvas, f) -> {
                        float t = f / (float) SegmentRenderer.FPS;
                        canvas.save();
                        if (f >= hit && f < hit + 6) {
                            canvas.scale(1.04f, 1.04f, width / 2f, height / 2f);
                            canvas.translate((f % 2 == 0 ? 1 : -1) * width * 0.008f, (f % 3 - 1) * height * 0.008f);
                        }
                        float progress = (scene.step + t) / Math.max(1, scene.of);
                        float zoom = scene.move.equals("out") ? 1.05f - 0.04f * progress : 1.01f + 0.04f * progress;
                        if (motion != null) {
                            motion.draw(canvas, width, height, f / (float) SegmentRenderer.FPS);
                            stage.finish(canvas, width, height, scene, second + t);
                        } else if (art != null ? ImageArt.draw(canvas, width, height, art, f / (float) SegmentRenderer.FPS, second)
                                : photos && real != null && real.draw(canvas, width, height,
                                // A server shot is two seconds long, so the second half of a take plays on.
                                footage == null ? (between ? 0 : scene.step * 1000) + f * 1000 / SegmentRenderer.FPS : (int) (pick.fromMs + f * span / SegmentRenderer.FPS),
                                zoom, footage == null ? 0.5f : footage.ex))
                            stage.finish(canvas, width, height, scene, second + t);
                        else stage.draw(canvas, width, height, scene, t, second + t, mouth[f], photos);
                        canvas.restore();
                        if (f == hit) stage.flash(canvas);
                        if (sceneCut && f < 8) stage.transition(canvas, before, scene.cut, f / 8f);
                        // A generated video already moves from one keyframe to the other.
                        if (keyframes && motion == null && real == null && f < 16) stage.transition(canvas, before, "dissolve", f / 16f);
                        if (scene.cut.equals("fade") && f < 8) stage.fade(canvas, f / 8f);
                    }, i, w, h, clips[i]);
                    problem = null;
                    break;
                } catch (IOException e) {
                    problem = e;
                    log.say("Quality Checker: second " + (i + 1) + " failed the check, rendering it again.");
                }
            }
            if (real != null) real.close();
            if (art != null) art.recycle();
            if (problem != null) throw problem;
        }
        before.recycle();
        log.say("Editor Agent: joining the segments...");
        File voice = new File(dir(c), "voice.m4a");
        File music = musicFile(c);
        if (Settings.sfx(c) || music.exists()) {
            log.say("Sound Agent: adding effects and music under the voice...");
            File mixed = new File(dir(c), "mixed.m4a");
            mixed.delete();
            Media.mix(voice, mixed, Settings.sfx(c) ? Sfx.events(scenes) : new ArrayList<>(), music);
            voice = mixed;
        }
        SegmentRenderer.stitch(clips, voice, finalVideo(c));
        publish(c);
        Settings.get(c).edit().remove("pending").apply();
    }

    private static void publish(Context c) throws IOException {
        ContentValues v = new ContentValues();
        v.put(MediaStore.Video.Media.DISPLAY_NAME, "videoai_" + System.currentTimeMillis() + ".mp4");
        v.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
        v.put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/VideoAI");
        Uri uri = c.getContentResolver().insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, v);
        if (uri == null) throw new IOException("Could not save to the gallery");
        try (InputStream in = new FileInputStream(finalVideo(c)); OutputStream out = c.getContentResolver().openOutputStream(uri)) {
            Files2.copy(in, out);
        }
        Settings.get(c).edit().putString("last", uri.toString()).apply();
    }
}
