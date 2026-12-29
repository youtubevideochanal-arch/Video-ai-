package com.kathastudio.app.core;

import java.util.ArrayList;
import java.util.List;

/** One 1-second segment, described by a small text "scene code". */
public final class Scene {
    public static final String[] ACTIONS = {"idle","talk","walk","run","punch","kick","hit","fall","think","wave","sit","jump","lift","sword","dance","bow","point","cry"};
    public static final String[] EMOTIONS = {"neutral","happy","angry","sad","surprised","fear"};
    public static final String[] OUTFITS = {"casual","warrior","royal","formal","school","night"};
    public static final String[] BACKGROUNDS = {"room","forest","city","night","cave","battlefield","palace","mountain","temple","beach","school","office"};
    public static final String[] CAMERAS = {"wide","close","shake","zoom","pan"};

    public static final String[] COLORS = {"auto","red","blue","green","black","white","yellow","orange","purple","pink","brown","golden","grey"};
    public static final String[] DESIGNS = {"plain","armor","cape","stripes","robe"};
    public static final String[] WEATHERS = {"none","rain","snow","fire","fog","storm"};

    public static final class Actor {
        public String color = "auto";
        public String design = "plain";
        public String name = "Unknown_M";
        public String action = "idle";
        public String emotion = "neutral";
        public String outfit = "casual";
        public String face = "right";
        public float x = 0.5f;
        public boolean speaking = false;
    }

    public String bg = "room";
    public String camera = "wide";
    public String weather = "none";
    public static final String[] SHOTS = {"wide","medium","close"};
    public static final String[] MOVES = {"none","in","out","left","right"};
    public static final String[] GRADES = {"none","thriller","warm","night"};
    public static final String[] CUTS = {"cut","fade","dissolve","whip"};
    public String shot = "medium", move = "in", grade = "none", cut = "cut";
    /** Which camera take this second belongs to, its position in the take and the take length. */
    public int take = 0, step = 0, of = 1;
    public final List<Actor> actors = new ArrayList<>();

    public String toCode() {
        StringBuilder b = new StringBuilder();
        b.append("bg=").append(bg).append(" camera=").append(camera).append(" weather=").append(weather)
         .append(" shot=").append(shot).append(" move=").append(move).append(" grade=").append(grade)
         .append(" cut=").append(cut).append(" take=").append(take).append(" step=").append(step)
         .append(" of=").append(of).append('\n');
        for (Actor a : actors) {
            b.append(a.name).append(": action=").append(a.action)
             .append(" emotion=").append(a.emotion)
             .append(" outfit=").append(a.outfit)
             .append(" color=").append(a.color)
             .append(" design=").append(a.design)
             .append(" x=").append(Math.round(a.x * 100) / 100f)
             .append(" face=").append(a.face)
             .append(" speak=").append(a.speaking ? "yes" : "no").append('\n');
        }
        return b.toString();
    }
}
