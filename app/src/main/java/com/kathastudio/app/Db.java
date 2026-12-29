package com.kathastudio.app;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

/** Permanent memory: characters, faces, voices, backgrounds, scene shots and reference videos. */
public final class Db extends SQLiteOpenHelper {
    public static final class Person {
        public long id;
        public String name = "", gender = "male", outfit = "casual", details = "";
        public float[] voice;
        public float pitch;
    }

    public static final class Photo {
        public String path, angle;
        public float mouthX = 0.5f, mouthY = 0.74f;
    }

    /** A scene picture of a character, with where the eyes are so the mouth can move. */
    public static final class Shot {
        public long id;
        public String person = "", path = "", tags = "";
        /** Eye midpoint and eye distance as fractions of the picture width or height; ed = 0 means no face. */
        public float ex = 0.5f, ey = 0.4f, ed = 0;
    }

    public static final class Ref {
        public long id;
        public String name = "", path = "", notes = "";
    }

    private static Db instance;

    public static synchronized Db get(Context c) {
        if (instance == null) instance = new Db(c.getApplicationContext());
        return instance;
    }

    private Db(Context c) { super(c, "memory.db", null, 4); }

    @Override
    public void onCreate(SQLiteDatabase d) {
        d.execSQL("CREATE TABLE person(id INTEGER PRIMARY KEY, name TEXT UNIQUE, gender TEXT, outfit TEXT, details TEXT, voice BLOB, pitch REAL)");
        d.execSQL("CREATE TABLE photo(id INTEGER PRIMARY KEY, person INTEGER, path TEXT, angle TEXT, mx REAL, my REAL)");
        d.execSQL("CREATE TABLE bg(name TEXT PRIMARY KEY, path TEXT)");
        addLibrary(d);
    }

    private static void addLibrary(SQLiteDatabase d) {
        d.execSQL("CREATE TABLE IF NOT EXISTS shot(id INTEGER PRIMARY KEY, person TEXT, path TEXT, tags TEXT, ex REAL, ey REAL, ed REAL)");
        d.execSQL("CREATE TABLE IF NOT EXISTS clip(id INTEGER PRIMARY KEY, path TEXT, person TEXT, tags TEXT, start INTEGER, len INTEGER, ex REAL, face INTEGER, thumb TEXT)");
        d.execSQL("CREATE TABLE IF NOT EXISTS look(id INTEGER PRIMARY KEY, kind TEXT, name TEXT, vec BLOB)");
        d.execSQL("CREATE TABLE IF NOT EXISTS ref(id INTEGER PRIMARY KEY, name TEXT, path TEXT, notes TEXT)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase d, int from, int to) { addLibrary(d); }

    static synchronized void reset() {
        if (instance != null) instance.close();
        instance = null;
    }

    public List<Person> people() {
        List<Person> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT id,name,gender,outfit,details,voice,pitch FROM person ORDER BY name", null)) {
            while (c.moveToNext()) {
                Person p = new Person();
                p.id = c.getLong(0);
                p.name = c.getString(1);
                p.gender = c.getString(2);
                p.outfit = c.getString(3);
                p.details = c.getString(4) == null ? "" : c.getString(4);
                p.voice = c.isNull(5) ? null : floats(c.getBlob(5));
                p.pitch = c.getFloat(6);
                out.add(p);
            }
        }
        return out;
    }

    public Person byName(String name) {
        for (Person p : people()) if (p.name.equalsIgnoreCase(name)) return p;
        return null;
    }

    public void save(Person p) {
        ContentValues v = new ContentValues();
        v.put("name", p.name);
        v.put("gender", p.gender);
        v.put("outfit", p.outfit);
        v.put("details", p.details);
        v.put("pitch", p.pitch);
        if (p.voice != null) v.put("voice", bytes(p.voice));
        if (p.id == 0) p.id = getWritableDatabase().insert("person", null, v);
        else getWritableDatabase().update("person", v, "id=?", new String[]{String.valueOf(p.id)});
    }

    public void delete(Person p) {
        String[] a = {String.valueOf(p.id)};
        getWritableDatabase().delete("person", "id=?", a);
        getWritableDatabase().delete("photo", "person=?", a);
        for (Shot s : shots(p.name)) deleteShot(s);
        for (Clip k : clips()) if (k.person.equals(p.name)) deleteClip(k);
        deleteLooks("person", p.name);
    }

    public void rename(Person p, String name) {
        ContentValues v = new ContentValues();
        v.put("person", name);
        getWritableDatabase().update("shot", v, "person=?", new String[]{p.name});
        getWritableDatabase().update("clip", v, "person=?", new String[]{p.name});
        renameLooks("person", p.name, name);
        p.name = name;
        save(p);
    }

    /** Stable IDs shown to the user. */
    static String charId(Person p) { return String.format(java.util.Locale.US, "CHAR_%03d", p.id); }

    /** b is one row of backgrounds(). */
    static String placeId(String[] b) { return String.format(java.util.Locale.US, "LOC_%03d", Long.parseLong(b[2])); }

    /** Everything saved for "from" moves to "into". Used when one person was saved twice. */
    public void merge(Person from, Person into) {
        ContentValues v = new ContentValues();
        v.put("person", into.name);
        getWritableDatabase().update("shot", v, "person=?", new String[]{from.name});
        getWritableDatabase().update("clip", v, "person=?", new String[]{from.name});
        ContentValues photo = new ContentValues();
        photo.put("person", into.id);
        getWritableDatabase().update("photo", photo, "person=?", new String[]{String.valueOf(from.id)});
        renameLooks("person", from.name, into.name);
        if (into.voice == null && from.voice != null) {
            into.voice = from.voice;
            into.pitch = from.pitch;
            save(into);
        }
        getWritableDatabase().delete("person", "id=?", new String[]{String.valueOf(from.id)});
    }

    /** How each saved person or place looks, keyed by name. */
    public java.util.Map<String, List<float[]>> looks(String kind) {
        java.util.Map<String, List<float[]>> out = new java.util.LinkedHashMap<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT name,vec FROM look WHERE kind=? ORDER BY id", new String[]{kind})) {
            while (c.moveToNext()) out.computeIfAbsent(c.getString(0), k -> new ArrayList<>()).add(floats(c.getBlob(1)));
        }
        return out;
    }

    public void addLook(String kind, String name, float[] look) {
        ContentValues v = new ContentValues();
        v.put("kind", kind);
        v.put("name", name);
        v.put("vec", bytes(look));
        getWritableDatabase().insert("look", null, v);
    }

    private void renameLooks(String kind, String from, String to) {
        ContentValues v = new ContentValues();
        v.put("name", to);
        getWritableDatabase().update("look", v, "kind=? AND name=?", new String[]{kind, from});
    }

    private void deleteLooks(String kind, String name) {
        getWritableDatabase().delete("look", "kind=? AND name=?", new String[]{kind, name});
    }

    public void addShot(Shot s) {
        ContentValues v = new ContentValues();
        v.put("person", s.person);
        v.put("path", s.path);
        v.put("tags", s.tags);
        v.put("ex", s.ex);
        v.put("ey", s.ey);
        v.put("ed", s.ed);
        s.id = getWritableDatabase().insert("shot", null, v);
    }

    public List<Shot> shots(String person) {
        List<Shot> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT id,person,path,tags,ex,ey,ed FROM shot WHERE person=? ORDER BY id", new String[]{person})) {
            while (c.moveToNext()) {
                Shot s = new Shot();
                s.id = c.getLong(0);
                s.person = c.getString(1);
                s.path = c.getString(2);
                s.tags = c.getString(3) == null ? "" : c.getString(3);
                s.ex = c.getFloat(4);
                s.ey = c.getFloat(5);
                s.ed = c.getFloat(6);
                out.add(s);
            }
        }
        return out;
    }

    public void deleteShot(Shot s) {
        getWritableDatabase().delete("shot", "id=?", new String[]{String.valueOf(s.id)});
        new java.io.File(s.path).delete();
    }

    public void updateShot(Shot s) {
        ContentValues v = new ContentValues();
        v.put("tags", s.tags);
        getWritableDatabase().update("shot", v, "id=?", new String[]{String.valueOf(s.id)});
    }

    public void deletePhoto(Photo p) {
        getWritableDatabase().delete("photo", "path=?", new String[]{p.path});
        new java.io.File(p.path).delete();
    }

    public void addRef(String name, String path, String notes) {
        ContentValues v = new ContentValues();
        v.put("name", name);
        v.put("path", path);
        v.put("notes", notes);
        getWritableDatabase().insert("ref", null, v);
    }

    public List<Ref> refs() {
        List<Ref> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT id,name,path,notes FROM ref ORDER BY id DESC", null)) {
            while (c.moveToNext()) {
                Ref r = new Ref();
                r.id = c.getLong(0);
                r.name = c.getString(1);
                r.path = c.getString(2);
                r.notes = c.getString(3) == null ? "" : c.getString(3);
                out.add(r);
            }
        }
        return out;
    }

    public void updateRef(Ref r) {
        ContentValues v = new ContentValues();
        v.put("name", r.name);
        v.put("notes", r.notes);
        getWritableDatabase().update("ref", v, "id=?", new String[]{String.valueOf(r.id)});
    }

    /** Clips and photos carry the place name in their tags. */
    private void retag(String from, String to) {
        String word = "(?<!\\S)" + java.util.regex.Pattern.quote(from) + "(?!\\S)";
        for (Clip k : clips()) {
            String tags = k.tags.replaceAll(word, java.util.regex.Matcher.quoteReplacement(to));
            if (!tags.equals(k.tags)) {
                k.tags = tags;
                updateClip(k);
            }
        }
        for (Person p : people()) for (Shot s : shots(p.name)) {
            String tags = s.tags.replaceAll(word, java.util.regex.Matcher.quoteReplacement(to));
            if (!tags.equals(s.tags)) {
                s.tags = tags;
                updateShot(s);
            }
        }
    }

    public void deleteRef(Ref r) {
        getWritableDatabase().delete("ref", "id=?", new String[]{String.valueOf(r.id)});
        for (Clip k : clips()) if (k.path.equals(r.path)) deleteClip(k);
        new java.io.File(r.path).delete();
    }

    /** A real moving shot inside a reference video. */
    public static final class Clip {
        public long id;
        public String path = "", person = "", tags = "", thumb = "";
        public int startMs, lengthMs;
        public float ex = 0.5f;
        public boolean face;
    }

    private static ContentValues values(Clip k) {
        ContentValues v = new ContentValues();
        v.put("path", k.path);
        v.put("person", k.person);
        v.put("tags", k.tags);
        v.put("start", k.startMs);
        v.put("len", k.lengthMs);
        v.put("ex", k.ex);
        v.put("face", k.face ? 1 : 0);
        v.put("thumb", k.thumb);
        return v;
    }

    public void addClip(Clip k) { k.id = getWritableDatabase().insert("clip", null, values(k)); }

    public void updateClip(Clip k) {
        getWritableDatabase().update("clip", values(k), "id=?", new String[]{String.valueOf(k.id)});
    }

    public void deleteClip(Clip k) {
        getWritableDatabase().delete("clip", "id=?", new String[]{String.valueOf(k.id)});
        new java.io.File(k.thumb).delete();
    }

    public List<Clip> clips() { return clips(null); }

    public List<Clip> clips(String person) {
        List<Clip> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT id,path,person,tags,start,len,ex,face,thumb FROM clip "
                + (person == null ? "" : "WHERE person=? ") + "ORDER BY id", person == null ? null : new String[]{person})) {
            while (c.moveToNext()) {
                Clip k = new Clip();
                k.id = c.getLong(0);
                k.path = c.getString(1);
                k.person = c.getString(2);
                k.tags = c.getString(3) == null ? "" : c.getString(3);
                k.startMs = c.getInt(4);
                k.lengthMs = c.getInt(5);
                k.ex = c.getFloat(6);
                k.face = c.getInt(7) != 0;
                k.thumb = c.getString(8);
                out.add(k);
            }
        }
        return out;
    }

    public void deleteBackground(String name) {
        getWritableDatabase().delete("bg", "name=?", new String[]{name});
        deleteLooks("place", name);
    }

    /** Keeps the LOC id and the learned looks. The new name must be unused. */
    public void renameBackground(String from, String to) {
        ContentValues v = new ContentValues();
        v.put("name", to);
        getWritableDatabase().update("bg", v, "name=?", new String[]{from});
        renameLooks("place", from, to);
        retag(from, to);
    }

    public void mergeBackground(String[] from, String into) {
        renameLooks("place", from[0], into);
        retag(from[0], into);
        getWritableDatabase().delete("bg", "name=?", new String[]{from[0]});
        new java.io.File(from[1]).delete();
    }

    public void addPhoto(long person, String path, String angle, float mx, float my) {
        ContentValues v = new ContentValues();
        v.put("person", person);
        v.put("path", path);
        v.put("angle", angle);
        v.put("mx", mx);
        v.put("my", my);
        getWritableDatabase().insert("photo", null, v);
    }

    public List<Photo> photos(long person) {
        List<Photo> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT path,angle,mx,my FROM photo WHERE person=? ORDER BY id DESC", new String[]{String.valueOf(person)})) {
            while (c.moveToNext()) {
                Photo p = new Photo();
                p.path = c.getString(0);
                p.angle = c.getString(1);
                p.mouthX = c.getFloat(2);
                p.mouthY = c.getFloat(3);
                out.add(p);
            }
        }
        return out;
    }

    public void saveBackground(String name, String path) {
        ContentValues v = new ContentValues();
        v.put("name", name);
        v.put("path", path);
        getWritableDatabase().insertWithOnConflict("bg", null, v, SQLiteDatabase.CONFLICT_REPLACE);
    }

    public List<String[]> backgrounds() {
        List<String[]> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT name,path,rowid FROM bg ORDER BY name", null)) {
            while (c.moveToNext()) out.add(new String[]{c.getString(0), c.getString(1), c.getString(2)});
        }
        return out;
    }

    private static byte[] bytes(float[] f) {
        ByteBuffer b = ByteBuffer.allocate(f.length * 4);
        for (float x : f) b.putFloat(x);
        return b.array();
    }

    private static float[] floats(byte[] raw) {
        ByteBuffer b = ByteBuffer.wrap(raw);
        float[] f = new float[raw.length / 4];
        for (int i = 0; i < f.length; i++) f[i] = b.getFloat();
        return f;
    }
}
