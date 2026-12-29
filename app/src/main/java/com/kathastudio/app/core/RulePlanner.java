package com.kathastudio.app.core;

import java.util.List;
import java.util.Locale;

/** Keyword based scene planner (Hindi, Hinglish, English). Works without any AI model. */
public final class RulePlanner {
    private static final String[][] ACTION = {
        {"punch","punch","punched","beat him","beat her","beating","fight","attack","slap","mukka","ghusa","ghoonsa","thappad","maar","मुक्का","घूंसा","थप्पड़","मारा","मारो","पंच"},
        {"kick","kick","laat","लात"},
        {"sword","sword","talwar","तलवार"},
        {"fall","fall","gir","गिर"},
        {"run","running","run","daud","bhaag","bhag","दौड़","भाग"},
        {"walk","walking","walk","chal","चल पड़","चलने","चलते"},
        {"jump","jump","kood","कूद"},
        {"think","think","soch","सोच"},
        {"wave","wave","hath hila","alvida","हाथ हिला","अलविदा"},
        {"sit","sit","baith","बैठ"},
        {"lift","lift","threw","throw","uthao","uthaya","उठा"},
        {"dance","dance","naach","नाच"},
        {"bow","bow down","pranam","namaste","प्रणाम","नमस्ते"},
        {"point","point at","ishara","इशारा"},
        {"cry","cry","crying","ro pad","ro raha","रो पड़","रो रह","रोने लग"}};
    private static final String[][] PLACE = {
        {"forest","forest","jungle","जंगल"},
        {"city","city","street","road","shehar","sadak","market","शहर","सड़क","बाज़ार","बाजार"},
        {"cave","cave","gufa","गुफा"},
        {"battlefield","battlefield","maidan","yuddh","मैदान","युद्ध"},
        {"palace","palace","mahal","महल"},
        {"mountain","mountain","pahad","पहाड़"},
        {"night","night","raat","रात"},
        {"temple","temple","mandir","मंदिर"},
        {"beach","beach","samundar","samudra","समुद्र","समंदर"},
        {"school","school","vidyalaya","स्कूल","विद्यालय","पाठशाला"},
        {"office","office","daftar","ऑफिस","दफ्तर","दफ़्तर"},
        {"room","room","kamra","ghar","कमरा","कमरे","घर"}};
    private static final String[][] MOOD = {
        {"angry","angry","anger","gussa","krodh","गुस्सा","गुस्से","क्रोध"},
        {"happy","happy","khush","hans","muskur","खुश","हंस","मुस्कुरा"},
        {"sad","sad","dukh","udas","rone","दुख","उदास","रोने","आंसू"},
        {"fear","fear","darr","dara","डर"},
        {"surprised","surprised","hairan","shock","हैरान","चौंक"}};
    private static final String[][] CLOTH = {
        {"warrior","warrior","yoddha","kavach","योद्धा","कवच","युद्ध"},
        {"royal","royal","raja","rani","राजा","रानी"},
        {"school","school","स्कूल"},
        {"formal","formal","office","suit","ऑफिस","दफ्तर"},
        {"night","sleep","so ja","सोने","नींद"},
        {"casual","casual","kurta","sada kapda"}};

    private static final String[][] COLOR = {
        {"red","red","laal","लाल"},
        {"blue","blue","neela","neele","neeli","नीला","नीले","नीली"},
        {"green","green","hara ","hare ","hari ","हरा ","हरे ","हरी "},
        {"black","black","kaala","kaale","kaali","काला","काले","काली"},
        {"white","white","safed","सफेद","सफ़ेद"},
        {"yellow","yellow","peela","peele","peeli","पीला","पीले","पीली"},
        {"orange","orange","kesariya","narangi","केसरिया","नारंगी","भगवा"},
        {"purple","purple","baingani","बैंगनी"},
        {"pink","pink","gulabi","गुलाबी"},
        {"brown","brown","bhoora","bhoore","भूरा","भूरे","भूरी"},
        {"golden","golden","sunehra","sunehre","सुनहरा","सुनहरे","सुनहरी"},
        {"grey","grey","gray","slaty","स्लेटी"}};
    private static final String[][] DESIGN = {
        {"armor","armor","armour","kavach","कवच"},
        {"cape","cape","chogha","labada","चोगा","लबादा"},
        {"stripes","stripe","dhaari","धारीदार","धारियों"},
        {"robe","robe","sadhu","साधु","बाबा के वस्त्र"},
        {"plain","plain","saada","सादा","सादे"}};
    private static final String[][] WEATHER = {
        {"storm","storm","toofan","bijli kadak","तूफान","तूफ़ान","बिजली कड़क"},
        {"rain","rain","barish","baarish","बारिश","बरसात"},
        {"snow","snow","barf","बर्फ"},
        {"fire","fire","aag ","आग "},
        {"fog","fog","kohra","dhund","कोहरा","धुंध"},
        {"none","mausam saaf","no rain","barish band","बारिश बंद","मौसम साफ"}};
    private static final String[] CLOTH_WORDS = {"kapde","kapda","kurta","shirt","dress","poshak","libaas","saree","sari ","coat","chogha","kavach","cape","armor",
        "कपड़े","कपड़ा","कपड़ों","कुर्ता","कुर्ते","कमीज","पोशाक","लिबास","वस्त्र","साड़ी","कोट","चोगा","लबादा","कवच"};

    public static String color(String text) { return find(text.toLowerCase(Locale.ROOT) + " ", COLOR); }
    public static String design(String text) { return find(text.toLowerCase(Locale.ROOT), DESIGN); }
    public static String weather(String text) {
        String t = text.toLowerCase(Locale.ROOT) + " ";
        String clear = find(t, new String[][]{WEATHER[WEATHER.length - 1]});
        return clear != null ? clear : find(t, WEATHER);
    }
    /** A colour in dialogue only counts when clothes are being talked about. */
    public static boolean mentionsClothes(String text) {
        String t = text.toLowerCase(Locale.ROOT) + " ";
        for (String w : CLOTH_WORDS) if (has(t, w)) return true;
        return false;
    }

    private static boolean has(String text, String word) {
        if (word.charAt(0) > 127) return text.contains(word);
        // Latin words must start on a word boundary ("sit" must not match "visit").
        int i = text.indexOf(word);
        while (i >= 0) {
            if (i == 0 || !Character.isLetter(text.charAt(i - 1))) return true;
            i = text.indexOf(word, i + 1);
        }
        return false;
    }

    private static String find(String text, String[][] table) {
        for (String[] row : table)
            for (int i = 1; i < row.length; i++)
                if (has(text, row[i])) return row[0];
        return null;
    }

    public static String background(String text) { return find(text.toLowerCase(Locale.ROOT), PLACE); }
    public static String action(String text) { return find(text.toLowerCase(Locale.ROOT), ACTION); }
    public static String emotion(String text) { return find(text.toLowerCase(Locale.ROOT), MOOD); }
    public static String outfit(String text) { return find(text.toLowerCase(Locale.ROOT), CLOTH); }

    /** Applies a user's edit sentence to one scene. Returns false if nothing was understood. */
    public static boolean edit(Scene s, String instruction, List<String> knownNames) {
        String t = instruction.toLowerCase(Locale.ROOT);
        String bg = background(t), act = action(t), mood = emotion(t), cloth = outfit(t);
        for (String b : knownNames) if (b.startsWith("bg:") && t.contains(b.substring(3).toLowerCase(Locale.ROOT))) bg = b.substring(3);
        Scene.Actor target = null;
        for (Scene.Actor a : s.actors) if (t.contains(a.name.toLowerCase(Locale.ROOT))) { target = a; break; }
        if (target == null) {
            for (String n : knownNames) {
                if (!n.startsWith("bg:") && t.contains(n.toLowerCase(Locale.ROOT))) {
                    target = new Scene.Actor();
                    target.name = n;
                    s.actors.add(target);
                    break;
                }
            }
        }
        boolean changed = target != null;
        if (target == null && !s.actors.isEmpty()) target = s.actors.get(0);
        if (bg != null) { s.bg = bg; changed = true; }
        if (t.contains("close") || t.contains("paas se")) { s.camera = "close"; changed = true; }
        if (t.contains("wide") || t.contains("door se")) { s.camera = "wide"; changed = true; }
        if (t.contains("zoom")) { s.camera = "zoom"; changed = true; }
        if (has(t, "pan ") || t.contains("camera ghum")) { s.camera = "pan"; changed = true; }
        String sky = weather(t), tint = color(t), style = design(t);
        if (sky != null) { s.weather = sky; changed = true; }
        if (target != null) {
            if (tint != null) { target.color = tint; changed = true; }
            if (style != null) { target.design = style; changed = true; }
            if (act != null) { target.action = act; changed = true; }
            if (mood != null) { target.emotion = mood; changed = true; }
            if (cloth != null) { target.outfit = cloth; changed = true; }
        }
        return changed;
    }
}
