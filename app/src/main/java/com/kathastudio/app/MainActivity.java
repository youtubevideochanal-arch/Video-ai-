package com.kathastudio.app;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** One clean chat screen. Everything else is behind the menu at the top right. */
public final class MainActivity extends Activity {
    interface Picked { void on(List<Uri> uris); }

    private static final Pattern COUNT = Pattern.compile("(\\d+) of (\\d+)");
    // Static so that attachments and an open picker survive the screen being recreated.
    private static Uri media, script;
    private static String mediaName, scriptName;
    private static Picked picked;

    private LinearLayout chat;
    private ScrollView scroll;
    private EditText input;
    private TextView attached, status;
    private ProgressBar bar;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        LinearLayout root = Ui.column(this);
        root.setBackgroundColor(0xFFFFFFFF);
        root.setFitsSystemWindows(true);

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = Ui.text(this, "Video AI", 18, Ui.INK);
        title.setPadding(dp(16), dp(10), 0, dp(10));
        top.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        TextView menu = Ui.text(this, "\u22EE", 26, Ui.INK);
        menu.setPadding(dp(20), dp(6), dp(20), dp(6));
        menu.setContentDescription("Menu");
        menu.setOnClickListener(v -> {
            PopupMenu m = new PopupMenu(this, v);
            String[] items = {"AI Model Manager", "Reference Video Analyzer", "Saved Videos & Library", "Render & Performance Settings", "3D Render Job"};
            for (int i = 0; i < items.length; i++) m.getMenu().add(0, i, i, items[i]);
            m.setOnMenuItemClickListener(item -> {
                if (item.getItemId() == 0) Screens.models(this);
                else if (item.getItemId() == 1) Screens.analyzer(this);
                else if (item.getItemId() == 2) Screens.library(this);
                else if (item.getItemId() == 3) Screens.settings(this);
                else export3d();
                return true;
            });
            m.show();
        });
        top.addView(menu);
        root.addView(top);

        scroll = new ScrollView(this);
        chat = Ui.column(this);
        chat.setPadding(dp(14), dp(8), dp(14), dp(8));
        scroll.addView(chat);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        attached = Ui.text(this, "", 13, Ui.MUTED);
        attached.setPadding(dp(20), 0, dp(20), 0);
        attached.setOnClickListener(v -> {
            media = null;
            script = null;
            showAttached();
        });
        root.addView(attached);

        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(Ui.round(this, Ui.SOFT, 28));
        TextView plus = Ui.text(this, "+", 28, Ui.INK);
        plus.setPadding(dp(18), dp(4), dp(10), dp(4));
        plus.setContentDescription("Attach audio, video or subtitle file");
        plus.setOnClickListener(v -> pick("*/*", false, uris -> attach(uris.get(0))));
        input = Ui.input(this, "Describe the scene or a change", "");
        input.setBackground(null);
        input.setMaxLines(4);
        TextView send = Ui.text(this, "\u2191", 22, 0xFFFFFFFF);
        send.setGravity(Gravity.CENTER);
        send.setPadding(0, 0, 0, 0);
        send.setBackground(Ui.round(this, Ui.ACCENT, 22));
        send.setContentDescription("Send");
        send.setOnClickListener(v -> send());
        row.addView(plus);
        row.addView(input, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams round = new LinearLayout.LayoutParams(dp(42), dp(42));
        round.setMargins(dp(4), dp(6), dp(8), dp(6));
        row.addView(send, round);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(dp(10), dp(4), dp(10), dp(10));
        root.addView(row, lp);
        setContentView(root);
        if (Build.VERSION.SDK_INT >= 33 && b == null) requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        showAttached();
        refresh();
        resumeRender();
    }

    int dp(int v) { return Ui.dp(this, v); }

    void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    boolean job(Jobs.Work w) {
        boolean started = Jobs.start(this, w);
        if (!started) toast("Another task is running. Please wait.");
        else refresh();
        return started;
    }

    /** Continues a render that was cut off by a call, heat or the app being closed. */
    private void resumeRender() {
        int quality = Settings.get(this).getInt("pending", 0);
        if (quality == 0 || Jobs.busy || !Settings.resume(this) || Pipeline.count(this) == 0) return;
        ChatLog.add(this, false, "The last render was interrupted. Continuing from the saved segments.");
        job(log -> render(getApplicationContext(), quality, log));
    }

    private static void render(android.content.Context c, int quality, Pipeline.Log log) throws java.io.IOException {
        Pipeline.render(c, quality, log);
        ChatLog.add(c, false, "Your video is ready (" + quality + "p). It is also saved in Movies/VideoAI.");
    }

    @Override
    protected void onResume() {
        super.onResume();
        final boolean[] was = {Jobs.busy};
        Jobs.listener = () -> {
            if (was[0] != Jobs.busy) refresh();
            else progress();
            was[0] = Jobs.busy;
        };
        refresh();
    }

    @Override
    protected void onPause() {
        Jobs.listener = null;
        super.onPause();
    }

    private void refresh() {
        chat.removeAllViews();
        status = null;
        List<ChatLog.Message> messages = ChatLog.all(this);
        if (messages.isEmpty() && !Jobs.busy) {
            TextView hello = Ui.text(this, "What story shall we make?\n\nTap + to attach audio or video, add a few words about the scene, then send.\nAfterwards just type changes, like \"fix the punch angle in the fight scene\".", 16, Ui.MUTED);
            hello.setGravity(Gravity.CENTER);
            hello.setPadding(dp(16), dp(120), dp(16), 0);
            chat.addView(hello);
        }
        for (ChatLog.Message m : messages) bubble(m.text, m.mine);
        if (Jobs.busy) {
            status = bubble(Jobs.status, false);
            bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
            chat.addView(bar);
            progress();
        } else if (Pipeline.finalVideo(this).exists()) videoCard();
        scroll.post(() -> scroll.fullScroll(ScrollView.FOCUS_DOWN));
    }

    private void progress() {
        if (status == null) return;
        status.setText(Jobs.status);
        Matcher m = COUNT.matcher(Jobs.status);
        boolean known = m.find();
        bar.setIndeterminate(!known);
        if (known) {
            bar.setMax(Integer.parseInt(m.group(2)));
            bar.setProgress(Integer.parseInt(m.group(1)));
        }
    }

    private TextView bubble(String text, boolean mine) {
        TextView t = Ui.text(this, text, 16, Ui.INK);
        t.setTextIsSelectable(true);
        t.setPadding(dp(14), dp(10), dp(14), dp(10));
        if (mine) t.setBackground(Ui.round(this, Ui.SOFT, 20));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(mine ? -2 : -1, -2);
        lp.gravity = mine ? Gravity.END : Gravity.START;
        lp.setMargins(mine ? dp(48) : 0, dp(4), 0, dp(4));
        chat.addView(t, lp);
        return t;
    }

    private void videoCard() {
        LinearLayout card = Ui.column(this);
        card.setBackground(Ui.round(this, 0xFFF7F7F8, 18));
        card.setPadding(dp(12), dp(12), dp(12), dp(8));
        File video = Pipeline.finalVideo(this);
        android.media.MediaMetadataRetriever r = new android.media.MediaMetadataRetriever();
        try {
            r.setDataSource(video.getPath());
            android.widget.ImageView im = new android.widget.ImageView(this);
            im.setImageBitmap(r.getScaledFrameAtTime(1000000, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 640, 640));
            im.setAdjustViewBounds(true);
            im.setContentDescription("Play video");
            im.setOnClickListener(v -> playFinal());
            card.addView(im);
        } catch (RuntimeException e) {
            card.addView(Ui.text(this, "Preview not available", 13, Ui.MUTED));
        } finally {
            try { r.release(); } catch (Exception ignored) { }
        }
        card.addView(Ui.button(this, "\u25B6 Play", this::playFinal));
        card.addView(Ui.button(this, "Share", this::share));
        card.addView(Ui.button(this, "Save to Library", () -> job(log -> {
            // A copy of the video and its character pictures, kept in app storage.
            java.io.File box = Files2.dir(getApplicationContext(), "library/" + System.currentTimeMillis());
            java.util.List<java.io.File> items = new java.util.ArrayList<>();
            items.add(Pipeline.finalVideo(getApplicationContext()));
            java.io.File[] made = Files2.dir(getApplicationContext(), "generated").listFiles();
            if (made != null) for (java.io.File p : made) if (p.getName().startsWith("key")) items.add(p);
            for (java.io.File item : items) try (java.io.InputStream in = new java.io.FileInputStream(item);
                    java.io.OutputStream o = new java.io.FileOutputStream(new java.io.File(box, item.getName()))) {
                Files2.copy(in, o);
            }
            log.say("Saved to library: video and " + (items.size() - 1) + " pictures.");
        })));
        card.addView(Ui.button(this, "Export Full HD (1080p)", () -> job(log -> render(getApplicationContext(), 1080, log))));
        chat.addView(card);
    }

    private void playFinal() {
        String last = Settings.get(this).getString("last", null);
        if (last != null) Ui.play(this, Uri.parse(last));
    }

    private void share() {
        String last = Settings.get(this).getString("last", null);
        if (last == null) return;
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("video/mp4");
        send.putExtra(Intent.EXTRA_STREAM, Uri.parse(last));
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(send, "Share"));
    }

    String nameOf(Uri uri) {
        try (Cursor c = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst() && c.getString(0) != null) return c.getString(0);
        } catch (RuntimeException ignored) {
            // Some file providers do not give a name.
        }
        return "file";
    }

    private void attach(Uri uri) {
        String name = nameOf(uri);
        String type = String.valueOf(getContentResolver().getType(uri));
        if (name.toLowerCase(Locale.ROOT).endsWith(".srt")) {
            script = uri;
            scriptName = name;
        } else if (type.startsWith("audio/") || type.startsWith("video/")) {
            media = uri;
            mediaName = name;
        } else toast("Attach an audio file, a video file or an .srt subtitle file.");
        showAttached();
    }

    private void export3d() {
        if (media == null) { toast("Attach an audio or video file with + first."); return; }
        Uri source = media;
        String words = input.getText().toString();
        android.content.Context app = getApplicationContext();
        if (Jobs.busy) { toast("Please wait for the current task."); return; }
        job(log -> {
            int n = RenderJob.export(app, source, words, log);
            ChatLog.add(app, false, "job.zip saved in Downloads (" + n + " chunks). Upload it to job/job.zip on GitHub.");
            log.say("job.zip is ready");
        });
    }

    private void showAttached() {
        String s = (media != null ? "\uD83D\uDCCE " + mediaName + "  " : "") + (script != null ? "\uD83D\uDCDD " + scriptName + "  " : "");
        attached.setText(s.isEmpty() ? "" : s + "(tap to remove)");
    }

    private void send() {
        String message = input.getText().toString().trim();
        if (Jobs.busy) {
            toast("Another task is running. Please wait.");
            return;
        }
        android.content.Context app = getApplicationContext();
        if (media != null) {
            Uri source = media, subtitles = script;
            ChatLog.add(this, true, (message.isEmpty() ? "Create a video" : message) + "\n\uD83D\uDCCE " + mediaName);
            media = null;
            script = null;
            input.setText("");
            showAttached();
            int quality = Settings.quality(this);
            job(log -> {
                Pipeline.create(app, source, subtitles, message, log);
                render(app, quality, log);
            });
            return;
        }
        if (message.isEmpty()) return;
        ChatLog.add(this, true, message);
        input.setText("");
        String low = message.toLowerCase(Locale.ROOT);
        if (Pipeline.count(this) == 0) {
            ChatLog.add(this, false, "Attach an audio or video file with + first.");
            refresh();
            return;
        }
        if (low.contains("export") || low.contains("full hd") || low.contains("1080")) {
            job(log -> render(app, 1080, log));
        } else if (low.matches("(continue|resume|render|create|make video|create video)\\W*")) {
            job(log -> render(app, Settings.quality(app), log));
        } else {
            int quality = Settings.quality(this);
            job(log -> {
                ChatLog.add(app, false, Pipeline.chat(app, message, log));
                if (!Pipeline.finalVideo(app).exists()) render(app, quality, log);
            });
        }
    }

    // ---------- file picking ----------

    void pick(String type, boolean many, Picked then) {
        picked = then;
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType(type);
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, many);
        startActivityForResult(i, 7);
    }

    void createFile(String name, Picked then) {
        picked = then;
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("application/zip");
        i.putExtra(Intent.EXTRA_TITLE, name);
        startActivityForResult(i, 7);
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != 7 || result != RESULT_OK || data == null || picked == null) return;
        List<Uri> uris = new ArrayList<>();
        ClipData clip = data.getClipData();
        if (clip != null) for (int i = 0; i < clip.getItemCount(); i++) uris.add(clip.getItemAt(i).getUri());
        else if (data.getData() != null) uris.add(data.getData());
        if (!uris.isEmpty()) picked.on(uris);
    }
}
