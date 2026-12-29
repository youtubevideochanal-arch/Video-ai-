import com.kathastudio.app.core.*;
import java.util.*;

/** Runs on a normal computer: java CoreTest. */
public final class CoreTest {
    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }

    private static Scene scene(String bg, String name, String action, String emotion) {
        Scene s = new Scene();
        s.bg = bg;
        Scene.Actor a = new Scene.Actor();
        a.name = name;
        a.action = action;
        a.emotion = emotion;
        a.speaking = true;
        s.actors.add(a);
        return s;
    }

    private static ClipPicker.Clip clip(long id, String person, String gender, String tags, int start, int length) {
        ClipPicker.Clip c = new ClipPicker.Clip();
        c.id = id;
        c.person = person;
        c.gender = gender;
        c.tags = tags;
        c.startMs = start;
        c.lengthMs = length;
        c.face = true;
        return c;
    }

    public static void main(String[] args) {
        List<Scene> list = new ArrayList<>();
        list.add(scene("room", "Meera", "talk", "neutral"));
        list.add(scene("room", "Meera", "talk", "neutral"));
        list.add(scene("forest", "Arjun", "punch", "angry"));
        list.add(scene("forest", "Arjun", "cry", "sad"));
        Director.direct(list, new boolean[4]);
        for (Scene s : list) {
            AltronValidator.Result r = AltronValidator.parse(s.toCode());
            check(r.ok(), "code round trip: " + r.errors);
            check(r.scene.toCode().equals(s.toCode()), "same code after parsing");
        }
        check(list.get(0).shot.equals("wide"), "new place starts wide");
        check(list.get(2).grade.equals("thriller") && list.get(2).cut.equals("dissolve"), "fight grade and cut");
        check(list.get(3).shot.equals("close"), "sad is close");

        check(SceneFinder.find("fix the punch angle in the fight scene", list, null).equals(Arrays.asList(2)), "fight scene found");
        check(SceneFinder.find("make the crying scene rainy", list, null).equals(Arrays.asList(3)), "crying scene found");
        check(SceneFinder.find("hello there", list, null).isEmpty(), "no match");

        list.add(scene("forest", "Arjun", "talk", "neutral"));
        list.add(scene("room", "Arjun", "kick", "angry"));
        check(SceneFinder.find("change the fight scene to forest", list, null).equals(Arrays.asList(2, 5)), "all fight seconds");
        check(!ChatParser.namesTime("fix the punch in the fight scene"), "no time");
        check(Arrays.equals(ChatParser.range("change 0:14 to 0:16", 0, 60), new int[]{14, 15}), "clock range");
        check(Arrays.equals(ChatParser.range("second 5 forest", 0, 60), new int[]{4, 4}), "second number");
        check(Arrays.equals(ChatParser.range("whole video night", 0, 60), new int[]{0, 59}), "whole video");

        for (String kind : new String[]{"punch", "whoosh", "door", "step"})
            for (float v : Sfx.make(kind, 44100)) check(v >= -1 && v <= 1, "sound in range " + kind);
        check(!Sfx.events(list).isEmpty(), "effects planned");
        check(Sfx.duck(0.5f) < Sfx.duck(0f), "music ducks under the voice");
        // Real clip picking.
        List<ClipPicker.Clip> clips = new ArrayList<>();
        clips.add(clip(1, "Meera", "female", "talk angry", 0, 3000));
        clips.add(clip(2, "Meera", "female", "talk neutral", 5000, 1500));
        clips.add(clip(3, "Arjun", "male", "talk neutral", 9000, 4000));
        Map<Long, Integer> used = new HashMap<>();
        Scene angry = scene("room", "Meera", "talk", "angry");
        angry.take = 0;
        ClipPicker.Pick first = ClipPicker.pick(angry, "female", clips, used, null, 0);
        check(first.id == 1 && first.fromMs == 0, "emotion match");
        angry.step = 1;
        ClipPicker.Pick next = ClipPicker.pick(angry, "female", clips, used, first, 0);
        check(next.id == 1 && next.fromMs == 1000, "take continues the same clip");
        angry.step = 0;
        check(ClipPicker.pick(angry, "female", clips, used, null, 1).id == 2, "rejected clip is replaced");
        check(ClipPicker.pick(scene("room", "Unknown_M", "talk", "neutral"), "male", clips, used, null, 0) == null, "new character is drawn, not borrowed");
        check(ClipPicker.pick(angry, "female", new ArrayList<>(), used, null, 0) == null, "no clips");

        clips.add(clip(4, "Arjun", "male", "punch", 20000, 700));
        Scene fight = scene("room", "Meera", "punch", "angry");
        check(ClipPicker.pick(fight, "female", clips, used, null, 0).id == 4, "punch clip wins for a punch");
        check(ClipPicker.pick(scene("room", "Arjun", "talk", "neutral"), "male", clips, used, null, 0).id == 3, "no punch while talking");
        float[] quietThenBang = new float[16000];
        Arrays.fill(quietThenBang, 8000, 16000, 0.5f);
        check(AudioAnalyzer.impact(quietThenBang, 0, 16000), "bang found");
        check(!AudioAnalyzer.impact(new float[16000], 0, 16000), "silence");

        int[] dark = new int[160 * 90], light = new int[160 * 90];
        Arrays.fill(dark, 0xFF101830);
        Arrays.fill(light, 0xFFE0C0A0);
        check(ShotCutter.cut(ShotCutter.signature(dark, 160, 90), ShotCutter.signature(light, 160, 90)), "cut found");
        check(!ShotCutter.cut(ShotCutter.signature(dark, 160, 90), ShotCutter.signature(dark, 160, 90)), "same shot");

        // The same face in a later episode is found again; a different one is not.
        List<List<float[]>> saved = new ArrayList<>();
        saved.add(new ArrayList<>(Arrays.asList(new float[]{1, 0, 0})));
        saved.add(new ArrayList<>(Arrays.asList(new float[]{0, 1, 0}, new float[]{0, 0.8f, 0.6f})));
        check(LookMatcher.best(saved, new float[]{0, 0.79f, 0.61f}, 0.82f) == 1, "known face found by its second look");
        check(LookMatcher.best(saved, new float[]{0.95f, 0.1f, 0}, 0.82f) == 0, "known face found");
        check(LookMatcher.best(saved, new float[]{0.6f, 0.5f, 0.62f}, 0.82f) == -1, "stranger stays new");

        System.out.println("CoreTest passed");
    }
}
