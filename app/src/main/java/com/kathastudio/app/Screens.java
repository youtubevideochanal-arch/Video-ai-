package com.kathastudio.app;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.ContentUris;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.PointF;
import android.media.FaceDetector;
import android.net.Uri;
import android.provider.MediaStore;
import android.view.Gravity;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.ArrayAdapter;

import com.kathastudio.app.core.AudioAnalyzer;
import com.kathastudio.app.core.Scene;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** The four pages behind the menu. */
final class Screens {

    // ---------- AI Model Manager ----------

    static void models(MainActivity a) {
        Dialog[] d = new Dialog[1];
        LinearLayout page = Ui.page(a, "AI Model Manager", d);
        fillModels(a, page);
    }

    private static void fillModels(MainActivity a, LinearLayout page) {
        page.removeAllViews();
        page.addView(Ui.text(a, Ai.engineStatus(a) + "\nModel files stay on this phone. They are not inside the APK.", 13, Ui.MUTED));
        for (int i = 0; i < Models.SLOTS.length; i++) {
            String slot = Models.SLOTS[i];
            page.addView(Ui.text(a, Models.LABELS[i] + "\n" + Models.describe(a, slot), 15, Ui.INK));
            page.addView(Ui.button(a, "Choose file", () -> a.pick("*/*", false, uris -> {
                a.job(log -> {
                    log.say("Copying the model, please wait...");
                    Models.importModel(a.getApplicationContext(), slot, uris.get(0));
                    ChatLog.add(a.getApplicationContext(), false, "Model saved: " + Models.describe(a, slot));
                    a.runOnUiThread(() -> fillModels(a, page));
                });
            })));
            int index = i;
            if (Models.URLS[i] != null && !Models.file(a, slot).exists())
                page.addView(Ui.button(a, "Download (internet)", () -> a.job(log -> {
                    Models.download(a.getApplicationContext(), index, log);
                    ChatLog.add(a.getApplicationContext(), false, "Model downloaded: " + Models.describe(a, slot));
                    a.runOnUiThread(() -> fillModels(a, page));
                })));
            if (Models.file(a, slot).exists()) page.addView(Ui.button(a, "Remove", () -> {
                if (Jobs.busy) { a.toast("Please wait for the current task."); return; }
                Models.file(a, slot).delete();
                fillModels(a, page);
            }));
        }
    }

    // ---------- Reference Video Analyzer ----------

    static void analyzer(MainActivity a) {
        Dialog[] d = new Dialog[1];
        LinearLayout page = Ui.page(a, "Reference Video Analyzer", d);
        page.addView(Ui.text(a, "Add episodes or clips of any length. Faces, clothes, places and short moving shots are saved so later videos can reuse them. Use only videos you have the right to reuse.", 14, Ui.MUTED));
        page.addView(Ui.button(a, "Add reference videos", () -> a.pick("video/*", true, uris -> {
            d[0].dismiss();
            List<String> names = new ArrayList<>();
            for (Uri u : uris) names.add(a.nameOf(u).replace(':', ' '));
            a.job(log -> {
                int failed = 0;
                for (int i = 0; i < uris.size(); i++) {
                    String step = "Video " + (i + 1) + " of " + uris.size() + ": ";
                    try {
                        Analyzer.learn(a.getApplicationContext(), uris.get(i), names.get(i), null, s -> log.say(step + s));
                    } catch (Exception | OutOfMemoryError e) {
                        // One bad episode must not stop the others.
                        failed++;
                        ChatLog.add(a.getApplicationContext(), false, names.get(i) + " could not be studied: " + e.getMessage());
                    }
                }
                ChatLog.add(a.getApplicationContext(), false, "Studied " + (uris.size() - failed) + " of " + uris.size()
                        + " videos. Check the results in Menu > Saved Videos & Library.");
            });
        })));
        page.addView(toggle(a, "Keep episode videos (needed for real moving clips, uses much storage)", "keepvideo", true));
        for (Db.Ref r : Db.get(a).refs()) page.addView(Ui.text(a, r.name + "\n" + r.notes, 14, Ui.INK));
    }

    // ---------- Saved Videos & Library ----------

    static void library(MainActivity a) {
        Dialog[] d = new Dialog[1];
        LinearLayout page = Ui.page(a, "Saved Videos & Library", d);
        fillLibrary(a, page);
    }

    private static void fillLibrary(MainActivity a, LinearLayout page) {
        page.removeAllViews();
        Db db = Db.get(a);
        Runnable again = () -> fillLibrary(a, page);

        page.addView(heading(a, "Characters"));
        for (Db.Person p : db.people()) {
            LinearLayout row = new LinearLayout(a);
            row.setGravity(Gravity.CENTER_VERTICAL);
            List<Db.Photo> photos = db.photos(p.id);
            if (!photos.isEmpty()) row.addView(Ui.thumb(a, photos.get(0).path, 56));
            row.addView(Ui.button(a, Db.charId(p) + "  " + p.name + "\n" + p.gender + ", " + db.shots(p.name).size() + " scene photos, " + db.clips(p.name).size() + " video clips, "
                    + (p.voice == null ? "no voice" : "voice saved"), () -> person(a, p, again)), new LinearLayout.LayoutParams(0, -2, 1));
            page.addView(row);
        }
        page.addView(Ui.button(a, "+ New character", () -> person(a, new Db.Person(), again)));

        page.addView(heading(a, "Places"));
        for (String[] b : db.backgrounds()) {
            LinearLayout row = new LinearLayout(a);
            ImageView picture = Ui.thumb(a, b[1], 56);
            picture.setOnClickListener(v -> enlarge(a, b[1]));
            row.addView(picture);
            row.addView(Ui.button(a, Db.placeId(b) + "  " + b[0], () -> place(a, b, again)), new LinearLayout.LayoutParams(0, -2, 1));
            page.addView(row);
        }
        page.addView(Ui.button(a, "+ Add place photo", () -> a.pick("image/*", false, uris -> {
            Bitmap bitmap = fromUri(a, uris.get(0));
            if (bitmap != null) ask(a, "Name of the place", "", name -> {
                db.saveBackground(name, save(a, bitmap, "backgrounds"));
                again.run();
            });
        })));

        page.addView(heading(a, "Action bank"));
        page.addView(Ui.text(a, "Cartoon actions: " + android.text.TextUtils.join(", ", Scene.ACTIONS)
                + "\nPhoto scenes are picked by the action, mood and place words the vision model saved for them.", 13, Ui.MUTED));

        page.addView(heading(a, "My videos"));
        videos(a, page, again);

        page.addView(heading(a, "Reference videos"));
        for (Db.Ref r : db.refs()) page.addView(Ui.button(a, r.name, () -> new AlertDialog.Builder(a).setTitle(r.name)
                .setItems(new String[]{"Play", "Rename", "Delete"}, (x, which) -> {
                    if (which == 0) {
                        if (r.path.isEmpty()) a.toast("The video was not kept, only its characters and places.");
                        else Ui.play(a, Uri.fromFile(new File(r.path)));
                    }
                    else if (which == 1) ask(a, "New name", r.name, name -> {
                        r.name = name;
                        db.updateRef(r);
                        again.run();
                    });
                    else {
                        db.deleteRef(r);
                        again.run();
                    }
                }).show()));
        page.addView(Ui.button(a, "+ Save a phone video without analysing", () -> a.pick("video/*", false, uris -> {
            String name = a.nameOf(uris.get(0));
            a.job(log -> {
                log.say("Saving the video...");
                File f = new File(Files2.dir(a, "refs"), System.currentTimeMillis() + ".mp4");
                Files2.importUri(a, uris.get(0), f);
                db.addRef(name, f.getPath(), "Saved only");
                a.runOnUiThread(again);
            });
        })));

        page.addView(heading(a, "Video clips without a face"));
        clipList(a, page, db.clips(""));

        page.addView(heading(a, "Current video"));
        page.addView(Ui.button(a, "Shot list (character, place, pose, picture)", () -> shotList(a)));
        page.addView(Ui.button(a, "Timeline (second by second)", () -> timeline(a)));
        page.addView(Ui.button(a, "Scene code editor", () -> editor(a)));

        page.addView(heading(a, "Memory backup"));
        page.addView(Ui.button(a, "Back up characters", () -> a.createFile("video-ai-memory.zip", uris -> a.job(log -> {
            Backup.export(a, uris.get(0));
            ChatLog.add(a.getApplicationContext(), false, "Backup saved.");
        }))));
        page.addView(Ui.button(a, "Restore from backup", () -> a.pick("*/*", false, uris -> a.job(log -> {
            Backup.restore(a, uris.get(0));
            ChatLog.add(a.getApplicationContext(), false, "Characters restored.");
            a.runOnUiThread(again);
        }))));
    }

    private static android.widget.TextView heading(MainActivity a, String s) {
        android.widget.TextView t = Ui.text(a, s, 17, Ui.INK);
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        t.setPadding(0, a.dp(18), 0, a.dp(4));
        return t;
    }

    private static void videos(MainActivity a, LinearLayout page, Runnable again) {
        Uri all = MediaStore.Video.Media.EXTERNAL_CONTENT_URI;
        try (Cursor c = a.getContentResolver().query(all, new String[]{"_id", "_display_name"},
                "_display_name LIKE 'videoai_%' OR _display_name LIKE 'katha_%'", null, "date_added DESC")) {
            int shown = 0;
            while (c != null && c.moveToNext() && shown++ < 30) {
                Uri uri = ContentUris.withAppendedId(all, c.getLong(0));
                String name = c.getString(1);
                page.addView(Ui.button(a, name, () -> new AlertDialog.Builder(a).setTitle(name)
                        .setItems(new String[]{"Play", "Delete"}, (x, which) -> {
                            if (which == 0) Ui.play(a, uri);
                            else {
                                a.getContentResolver().delete(uri, null, null);
                                again.run();
                            }
                        }).show()));
            }
            if (shown == 0) page.addView(Ui.text(a, "No videos yet.", 13, Ui.MUTED));
        }
    }

    private static void place(MainActivity a, String[] b, Runnable again) {
        new AlertDialog.Builder(a).setTitle(b[0]).setItems(new String[]{"View", "Rename", "Same as another place (merge)", "Delete"}, (x, which) -> {
            Db db = Db.get(a);
            if (which == 0) enlarge(a, b[1]);
            else if (Jobs.busy) a.toast("Please wait for the current task.");
            else if (which == 1) ask(a, "New name", b[0], name -> {
                for (String[] other : db.backgrounds()) if (other[0].equalsIgnoreCase(name)) {
                    a.toast("That name is used. Use merge instead.");
                    return;
                }
                db.renameBackground(b[0], name);
                Pipeline.renamePlaceInProject(a, b[0], name);
                Pipeline.clearClips(a);
                again.run();
            });
            else if (which == 2) {
                List<String> others = new ArrayList<>();
                for (String[] o : db.backgrounds()) if (!o[0].equals(b[0])) others.add(o[0]);
                new AlertDialog.Builder(a).setTitle("Merge " + b[0] + " into").setItems(others.toArray(new String[0]), (y, n) -> {
                    db.mergeBackground(b, others.get(n));
                    try {
                        Pipeline.renamePlaceInProject(a, b[0], others.get(n));
                    } catch (IOException e) {
                        a.toast(e.getMessage());
                    }
                    Pipeline.clearClips(a);
                    again.run();
                }).show();
            } else {
                db.deleteBackground(b[0]);
                new File(b[1]).delete();
                Pipeline.clearClips(a);
                again.run();
            }
        }).show();
    }

    private static void enlarge(MainActivity a, String path) {
        ImageView im = new ImageView(a);
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inSampleSize = 1;
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(path, o);
        while (Math.max(o.outWidth, o.outHeight) / o.inSampleSize > 1600) o.inSampleSize *= 2;
        o.inJustDecodeBounds = false;
        im.setImageBitmap(BitmapFactory.decodeFile(path, o));
        im.setAdjustViewBounds(true);
        new AlertDialog.Builder(a).setView(im).setPositiveButton("Close", null).show();
    }

    /** Which picture or clip each second will use, so missing keyframes can be added. */
    private static void shotList(MainActivity a) {
        if (Pipeline.count(a) == 0) {
            a.toast("Create a video first.");
            return;
        }
        try {
            new AlertDialog.Builder(a).setTitle("Shot list").setPositiveButton("Close", null)
                    .setItems(Pipeline.shotList(a), null).show();
        } catch (IOException e) {
            a.toast(e.getMessage());
        }
    }

    private static void person(MainActivity a, Db.Person p, Runnable again) {
        Db db = Db.get(a);
        Dialog[] d = new Dialog[1];
        LinearLayout page = Ui.page(a, p.id == 0 ? "New character" : p.name, d);
        d[0].setOnDismissListener(x -> again.run());
        EditText name = Ui.input(a, "Name", p.name);
        Spinner gender = spinner(a, new String[]{"male", "female"}, p.gender);
        Spinner outfit = spinner(a, Scene.OUTFITS, p.outfit);
        EditText details = Ui.input(a, "Looks and lifestyle notes", p.details);
        Ui.add(page, name, gender, outfit, details);
        java.util.function.BooleanSupplier keep = () -> {
            String n = clean(name.getText().toString());
            Db.Person other = db.byName(n);
            if (n.isEmpty() || (other != null && other.id != p.id)) {
                a.toast("Enter a name that is not used yet.");
                return false;
            }
            if (Jobs.busy) {
                a.toast("Please wait for the current task.");
                return false;
            }
            p.gender = (String) gender.getSelectedItem();
            p.outfit = (String) outfit.getSelectedItem();
            p.details = details.getText().toString();
            String old = p.name;
            if (p.id != 0 && !old.equals(n)) {
                db.rename(p, n);
                try {
                    Pipeline.renameInProject(a, old, n);
                } catch (IOException e) {
                    a.toast(e.getMessage());
                }
            } else {
                p.name = n;
                db.save(p);
            }
            Pipeline.clearClips(a);
            return true;
        };
        page.addView(Ui.button(a, "Save", () -> { if (keep.getAsBoolean()) d[0].dismiss(); }));
        page.addView(Ui.button(a, "Add face photo (for the cartoon style)", () -> {
            if (keep.getAsBoolean()) a.pick("image/*", false, uris -> {
                Bitmap b = fromUri(a, uris.get(0));
                if (b != null) cropFace(a, p, b);
            });
        }));
        page.addView(Ui.button(a, "Add scene photos (for the cinematic style)", () -> {
            if (keep.getAsBoolean()) a.pick("image/*", true, uris -> {
                for (Uri u : uris) addShot(a, p, u);
                d[0].dismiss();
            });
        }));
        page.addView(Ui.button(a, "Teach voice (a clip with only this voice)", () -> {
            if (keep.getAsBoolean()) a.pick("*/*", false, uris -> a.job(log -> {
                log.say("Learning the voice...");
                File tmp = new File(a.getCacheDir(), "sample");
                Files2.importUri(a, uris.get(0), tmp);
                float[] pcm = Media.pcm16k(tmp);
                float[] print = AudioAnalyzer.voicePrint(pcm, 0, pcm.length);
                float pitch = AudioAnalyzer.pitch(pcm, 0, Math.min(pcm.length, AudioAnalyzer.RATE * 60));
                tmp.delete();
                if (print == null || pitch <= 0) throw new IOException("No clear voice found. Give a 10 to 30 second clip.");
                p.voice = print;
                p.pitch = pitch;
                db.save(p);
                ChatLog.add(a.getApplicationContext(), false, "Saved the voice of " + p.name + ".");
            }));
        }));
        if (p.id == 0) return;
        List<Db.Photo> faces = db.photos(p.id);
        if (!faces.isEmpty()) {
            page.addView(Ui.text(a, "Saved face photos, front and side (tap one to delete it)", 14, Ui.MUTED));
            LinearLayout strip = new LinearLayout(a);
            HorizontalScrollView hs = new HorizontalScrollView(a);
            hs.addView(strip);
            for (Db.Photo f : faces) {
                LinearLayout one = Ui.column(a);
                Ui.add(one, Ui.thumb(a, f.path, 96), Ui.text(a, f.angle, 12, Ui.MUTED));
                one.setOnClickListener(v -> new AlertDialog.Builder(a).setTitle("Delete this face photo?")
                        .setPositiveButton("Delete", (x, y) -> {
                            if (Jobs.busy) return;
                            db.deletePhoto(f);
                            Pipeline.clearClips(a);
                            strip.removeView(one);
                        }).setNegativeButton("Cancel", null).show());
                strip.addView(one);
            }
            page.addView(hs);
        }
        List<Db.Shot> shots = db.shots(p.name);
        if (!shots.isEmpty()) {
            page.addView(Ui.text(a, "Saved scene photos (tap one to set its pose and place, or delete it)", 14, Ui.MUTED));
            LinearLayout strip = new LinearLayout(a);
            HorizontalScrollView hs = new HorizontalScrollView(a);
            hs.addView(strip);
            for (Db.Shot s : shots) {
                ImageView im = Ui.thumb(a, s.path, 120);
                im.setOnClickListener(v -> {
                    LinearLayout box = Ui.column(a);
                    ImageView big = new ImageView(a);
                    BitmapFactory.Options o = new BitmapFactory.Options();
                    o.inSampleSize = 2;
                    big.setImageBitmap(BitmapFactory.decodeFile(s.path, o));
                    big.setAdjustViewBounds(true);
                    EditText tags = Ui.input(a, "Pose, mood, place. Example: sit sad hall", s.tags);
                    Ui.add(box, big, tags);
                    ScrollView sv = new ScrollView(a);
                    sv.addView(box);
                    new AlertDialog.Builder(a).setView(sv)
                            .setPositiveButton("Save", (x, y) -> {
                                if (Jobs.busy) return;
                                s.tags = tags.getText().toString().trim();
                                db.updateShot(s);
                                Pipeline.clearClips(a);
                            })
                            .setNeutralButton("Delete photo", (x, y) -> {
                                if (Jobs.busy) return;
                                db.deleteShot(s);
                                Pipeline.clearClips(a);
                                strip.removeView(im);
                            }).setNegativeButton("Cancel", null).show();
                });
                strip.addView(im);
            }
            page.addView(hs);
        }
        List<Db.Clip> clips = db.clips(p.name);
        if (!clips.isEmpty()) {
            page.addView(Ui.text(a, "Saved video clips (tap one to change or delete it)", 14, Ui.MUTED));
            clipList(a, page, clips);
        }
        page.addView(Ui.button(a, "Same as another character (merge)", () -> {
            if (Jobs.busy) return;
            List<Db.Person> others = new ArrayList<>();
            List<String> labels = new ArrayList<>();
            for (Db.Person o : db.people()) if (o.id != p.id) {
                others.add(o);
                labels.add(Db.charId(o) + "  " + o.name);
            }
            new AlertDialog.Builder(a).setTitle("Move everything of " + p.name + " into").setItems(labels.toArray(new String[0]), (x, n) -> {
                Db.Person into = others.get(n);
                db.merge(p, into);
                try {
                    Pipeline.renameInProject(a, p.name, into.name);
                } catch (IOException e) {
                    a.toast(e.getMessage());
                }
                Pipeline.clearClips(a);
                d[0].dismiss();
            }).show();
        }));
        page.addView(Ui.button(a, "Delete character", () -> new AlertDialog.Builder(a).setTitle("Delete " + p.name + "?")
                .setPositiveButton("Delete", (x, y) -> {
                    if (Jobs.busy) return;
                    db.delete(p);
                    Pipeline.clearClips(a);
                    d[0].dismiss();
                }).setNegativeButton("Cancel", null).show()));
    }

    private static String clipLabel(Db.Clip k) {
        return String.format(java.util.Locale.US, "Starts at %.1f s, %.1f s long\n%s", k.startMs / 1000f, k.lengthMs / 1000f,
                k.tags.isEmpty() ? "no tags" : k.tags);
    }

    /** At most 40 rows, so a long episode does not fill the memory with pictures. */
    private static void clipList(MainActivity a, LinearLayout page, List<Db.Clip> clips) {
        for (int i = 0; i < Math.min(40, clips.size()); i++) {
            Db.Clip k = clips.get(i);
            LinearLayout row = new LinearLayout(a);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.addView(Ui.thumb(a, k.thumb, 72));
            android.widget.Button[] b = new android.widget.Button[1];
            b[0] = Ui.button(a, clipLabel(k), () -> new AlertDialog.Builder(a).setTitle("Video clip")
                    .setItems(new String[]{"Set fight move", "Move to another character", "Edit tags", "Delete"}, (x, which) -> {
                        Db db = Db.get(a);
                        if (Jobs.busy) return;
                        if (which == 0) {
                            String[] labels = {"Punch or slap", "Kick", "Sword", "Fall or wall hit", "Lift or throw", "No fighting"};
                            String[] moves = {"punch", "kick", "sword", "fall", "lift", ""};
                            new AlertDialog.Builder(a).setTitle("Fight move").setItems(labels, (y, n) -> {
                                String rest = k.tags.replaceAll("\\b(fight|punch|kick|sword|hit|fall|lift)\\b", "").replaceAll("\\s+", " ").trim();
                                k.tags = moves[n].isEmpty() ? rest : (rest + " " + moves[n]).trim();
                                db.updateClip(k);
                                Pipeline.clearClips(a);
                                b[0].setText(clipLabel(k));
                            }).show();
                        } else if (which == 1) {
                            List<String> names = new ArrayList<>();
                            for (Db.Person p : db.people()) names.add(p.name);
                            new AlertDialog.Builder(a).setTitle("Character").setItems(names.toArray(new String[0]), (y, n) -> {
                                k.person = names.get(n);
                                db.updateClip(k);
                                Pipeline.clearClips(a);
                                page.removeView(row);
                            }).show();
                        } else if (which == 2) {
                            EditText field = Ui.input(a, "Words such as angry, cry, punch, office", k.tags);
                            new AlertDialog.Builder(a).setTitle("Tags").setView(field).setPositiveButton("Save", (y, n) -> {
                                k.tags = field.getText().toString().trim();
                                db.updateClip(k);
                                Pipeline.clearClips(a);
                                b[0].setText(clipLabel(k));
                            }).setNegativeButton("Cancel", null).show();
                        } else {
                            db.deleteClip(k);
                            Pipeline.clearClips(a);
                            page.removeView(row);
                        }
                    }).show());
            row.addView(b[0], new LinearLayout.LayoutParams(0, -2, 1));
            page.addView(row);
        }
        if (clips.size() > 40) page.addView(Ui.text(a, (clips.size() - 40) + " more clips are saved.", 13, Ui.MUTED));
        if (clips.isEmpty()) page.addView(Ui.text(a, "None.", 13, Ui.MUTED));
    }

    private static void timeline(MainActivity a) {
        int n = Pipeline.count(a);
        if (n == 0) {
            a.toast("Create a video first.");
            return;
        }
        String[] rows = new String[n];
        try {
            List<Scene> scenes = Pipeline.load(a);
            for (int i = 0; i < n; i++) {
                Scene s = scenes.get(i);
                rows[i] = "Second " + (i + 1) + "  " + (s.actors.isEmpty() ? "no character"
                        : s.actors.get(0).name + ", " + s.actors.get(0).action + ", " + s.actors.get(0).emotion) + ", " + s.bg;
            }
        } catch (IOException e) {
            a.toast(e.getMessage());
            return;
        }
        new AlertDialog.Builder(a).setTitle("Timeline").setPositiveButton("Close", null).setItems(rows, (d, i) ->
                new AlertDialog.Builder(a).setTitle(rows[i]).setItems(new String[]{"Use a different shot", "Undo last change"}, (x, which) -> {
                    if (Jobs.busy) return;
                    try {
                        if (which == 0) Pipeline.differentShot(a, i);
                        else Pipeline.undo(a, i);
                        a.toast("Saved. Type 'render' in the chat to update the video.");
                    } catch (IOException e) {
                        a.toast(e.getMessage());
                    }
                }).show()).show();
    }

    private static void addShot(MainActivity a, Db.Person p, Uri uri) {
        Bitmap b = fromUri(a, uri);
        if (b == null) return;
        try {
            Db.Shot shot = new Db.Shot();
            shot.person = p.name;
            int w = b.getWidth() & ~1, h = b.getHeight();
            Bitmap small = Bitmap.createBitmap(b, 0, 0, w, h).copy(Bitmap.Config.RGB_565, false);
            FaceDetector.Face[] faces = new FaceDetector.Face[1];
            if (new FaceDetector(w, h, 1).findFaces(small, faces) > 0) {
                PointF mid = new PointF();
                faces[0].getMidPoint(mid);
                shot.ex = mid.x / b.getWidth();
                shot.ey = mid.y / b.getHeight();
                shot.ed = faces[0].eyesDistance() / b.getWidth();
            } else a.toast("No face found in one photo, so its lips will not move.");
            shot.path = save(a, b, "shots");
            Db.get(a).addShot(shot);
        } catch (IOException e) {
            a.toast(e.getMessage());
        }
    }

    private static void cropFace(MainActivity a, Db.Person p, Bitmap image) {
        LinearLayout box = Ui.column(a);
        CropView crop = new CropView(a, image);
        box.addView(Ui.text(a, "Tap the face. Then turn on mouth mode and tap the mouth.", 14, Ui.INK));
        box.addView(crop, new LinearLayout.LayoutParams(-1, a.dp(300)));
        SeekBar size = new SeekBar(a);
        size.setMax(100);
        size.setProgress(60);
        size.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int v, boolean user) { crop.setSize(Math.max(10, v)); }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { }
        });
        box.addView(size);
        CheckBox mouth = new CheckBox(a);
        mouth.setText("Mouth mode");
        mouth.setOnCheckedChangeListener((v, on) -> crop.mouthMode = on);
        box.addView(mouth);
        Spinner angle = spinner(a, new String[]{"front", "side"}, "front");
        box.addView(angle);
        new AlertDialog.Builder(a).setView(box).setPositiveButton("Save", (x, y) -> {
            try {
                Db.get(a).addPhoto(p.id, save(a, crop.crop(), "faces"), (String) angle.getSelectedItem(), crop.mouthX(), crop.mouthY());
                Pipeline.clearClips(a);
            } catch (IOException e) {
                a.toast(e.getMessage());
            }
        }).setNegativeButton("Cancel", null).show();
    }

    private static void editor(MainActivity a) {
        int n = Pipeline.count(a);
        if (n == 0) {
            a.toast("Create a video first.");
            return;
        }
        LinearLayout box = Ui.column(a);
        box.setPadding(a.dp(16), a.dp(8), a.dp(16), 0);
        EditText second = Ui.input(a, "Second (1 to " + n + ")", "1");
        second.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        EditText code = Ui.input(a, "Scene code", "");
        code.setTypeface(android.graphics.Typeface.MONOSPACE);
        code.setTextSize(12);
        int[] at = {0};
        Runnable load = () -> {
            try {
                at[0] = Math.max(0, Math.min(n - 1, Integer.parseInt(second.getText().toString().trim()) - 1));
                code.setText(Files2.read(Pipeline.codeFile(a, at[0])));
            } catch (NumberFormatException | IOException e) {
                a.toast("Enter a second number.");
            }
        };
        load.run();
        Ui.add(box, second, Ui.button(a, "Open this second", load), code,
                Ui.button(a, "Check and save", () -> {
                    if (Jobs.busy) return;
                    try {
                        Pipeline.save(a, at[0], code.getText().toString());
                        a.toast("Saved. Type 'render' in the chat to update the video.");
                    } catch (IOException e) {
                        a.toast(e.getMessage());
                    }
                }),
                Ui.button(a, "Undo / redo", () -> {
                    if (Jobs.busy) return;
                    try {
                        Pipeline.undo(a, at[0]);
                        code.setText(Files2.read(Pipeline.codeFile(a, at[0])));
                    } catch (IOException e) {
                        a.toast(e.getMessage());
                    }
                }));
        ScrollView sv = new ScrollView(a);
        sv.addView(box);
        new AlertDialog.Builder(a).setTitle("Scene code editor").setView(sv).setPositiveButton("Close", null).show();
    }

    // ---------- Render & Performance Settings ----------

    static void settings(MainActivity a) {
        Dialog[] d = new Dialog[1];
        LinearLayout page = Ui.page(a, "Render & Performance", d);
        fillSettings(a, page);
    }

    private static void fillSettings(MainActivity a, LinearLayout page) {
        page.removeAllViews();
        android.widget.EditText url = Ui.input(a, "Video server URL (https://...)", ApiClip.url(a));
        android.widget.EditText key = Ui.input(a, "API key", ApiClip.key(a));
        key.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        Ui.add(page, url, key, Ui.button(a, "Save API settings (empty = offline)", () -> {
            Settings.get(a).edit().putString("apiurl", url.getText().toString().trim())
                    .putString("apikey", key.getText().toString().trim()).apply();
            a.toast("Saved");
        }));
        Ui.add(page,
                toggle(a, "8 GB RAM Safe Mode (smaller AI context, fewer threads)", "safe", true),
                toggle(a, "Fast Draft Preview (360p instead of 720p)", "draft", false),
                toggle(a, "Checkpoint Auto-Resume", "resume", true),
                toggle(a, "Allow optional cloud video generation (sends scene data)", "cloud", false),
                toggle(a, "Real video clips from reference videos", "real", true),
                toggle(a, "Vertical video (Shorts / Reels)", "shorts", false),
                toggle(a, "Cartoon style only (ignore scene photos)", "cartoon", false),
                toggle(a, "Sound effects (mixed under the voice)", "sfx", false),
                toggle(a, "AI frame check with the vision model (very slow)", "aicheck", false));
        page.addView(Ui.text(a, "AI threads when Safe Mode is off", 14, Ui.INK));
        Spinner threads = spinner(a, new String[]{"2", "3", "4", "5", "6"}, String.valueOf(Settings.threads(a)));
        threads.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(android.widget.AdapterView<?> parent, android.view.View view, int position, long id) {
                Settings.get(a).edit().putInt("threads", position + 2).apply();
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent) { }
        });
        page.addView(threads);
        boolean music = Pipeline.musicFile(a).exists();
        page.addView(Ui.text(a, "Background music: " + (music ? "added (turned down while someone speaks)" : "none"), 14, Ui.INK));
        page.addView(Ui.button(a, "Choose music", () -> a.pick("audio/*", false, uris -> a.job(log -> {
            log.say("Saving the music...");
            Files2.importUri(a, uris.get(0), Pipeline.musicFile(a));
            Pipeline.finalVideo(a).delete();
            a.runOnUiThread(() -> fillSettings(a, page));
        }))));
        if (music) page.addView(Ui.button(a, "Remove music", () -> {
            if (Jobs.busy) return;
            Pipeline.musicFile(a).delete();
            Pipeline.finalVideo(a).delete();
            fillSettings(a, page);
        }));
        page.addView(Ui.text(a, "With effects and music off, the original voice is copied into the video unchanged. After changing a setting, type 'render' in the chat.", 12, Ui.MUTED));
    }

    private static CheckBox toggle(MainActivity a, String label, String key, boolean fallback) {
        CheckBox box = new CheckBox(a);
        box.setText(label);
        box.setTextColor(Ui.INK);
        box.setPadding(0, a.dp(8), 0, a.dp(8));
        box.setChecked(Settings.get(a).getBoolean(key, fallback));
        box.setOnCheckedChangeListener((v, on) -> {
            if (Jobs.busy) {
                a.toast("Please wait for the current task.");
                v.setOnCheckedChangeListener(null);
                v.setChecked(!on);
                return;
            }
            Settings.get(a).edit().putBoolean(key, on).apply();
            if (key.equals("sfx")) Pipeline.finalVideo(a).delete();
        });
        return box;
    }

    // ---------- helpers ----------

    private interface Named { void on(String name) throws IOException; }

    private static String clean(String s) { return s.trim().replace(":", "").replaceAll("\\s+", "_"); }

    private static void ask(MainActivity a, String title, String value, Named then) {
        EditText field = Ui.input(a, title, value);
        new AlertDialog.Builder(a).setTitle(title).setView(field).setPositiveButton("Save", (d, w) -> {
            String n = clean(field.getText().toString());
            if (n.isEmpty() || Jobs.busy) return;
            try {
                then.on(n);
            } catch (IOException e) {
                a.toast(e.getMessage());
            }
        }).setNegativeButton("Cancel", null).show();
    }

    private static Spinner spinner(MainActivity a, String[] values, String selected) {
        Spinner s = new Spinner(a);
        s.setAdapter(new ArrayAdapter<>(a, android.R.layout.simple_spinner_dropdown_item, values));
        for (int i = 0; i < values.length; i++) if (values[i].equals(selected)) s.setSelection(i);
        return s;
    }

    private static Bitmap fromUri(MainActivity a, Uri uri) {
        try {
            File tmp = new File(a.getCacheDir(), "pick.img");
            Files2.importUri(a, uri, tmp);
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(tmp.getPath(), o);
            o.inSampleSize = 1;
            while (Math.max(o.outWidth, o.outHeight) / o.inSampleSize > 1600) o.inSampleSize *= 2;
            o.inJustDecodeBounds = false;
            Bitmap b = BitmapFactory.decodeFile(tmp.getPath(), o);
            if (b == null) a.toast("The photo could not be opened");
            return b;
        } catch (IOException e) {
            a.toast(e.getMessage());
            return null;
        }
    }

    private static String save(MainActivity a, Bitmap b, String folder) throws IOException {
        File f = new File(Files2.dir(a, folder), System.currentTimeMillis() + "_" + (int) (Math.random() * 100000) + ".png");
        try (FileOutputStream o = new FileOutputStream(f)) {
            b.compress(Bitmap.CompressFormat.PNG, 100, o);
        }
        return f.getPath();
    }
}
