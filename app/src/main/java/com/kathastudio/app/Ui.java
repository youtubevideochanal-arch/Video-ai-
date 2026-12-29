package com.kathastudio.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.MediaController;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.VideoView;

/** Small view helpers shared by the chat screen and the menu pages. */
final class Ui {
    static final int INK = 0xFF1F2023, MUTED = 0xFF6B6F76, SOFT = 0xFFF2F2F4, ACCENT = 0xFF111111;

    static int dp(Activity a, int v) { return Math.round(v * a.getResources().getDisplayMetrics().density); }

    static LinearLayout column(Activity a) {
        LinearLayout l = new LinearLayout(a);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    static TextView text(Activity a, String s, int size, int color) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setPadding(0, dp(a, 4), 0, dp(a, 4));
        return t;
    }

    static GradientDrawable round(Activity a, int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(a, radius));
        return d;
    }

    static Button button(Activity a, String label, Runnable click) {
        Button b = new Button(a);
        b.setText(label);
        b.setAllCaps(false);
        b.setStateListAnimator(null);
        b.setTextColor(INK);
        b.setBackground(round(a, SOFT, 14));
        b.setOnClickListener(v -> click.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, dp(a, 4), 0, dp(a, 4));
        b.setLayoutParams(lp);
        return b;
    }

    static EditText input(Activity a, String hint, String value) {
        EditText e = new EditText(a);
        e.setHint(hint);
        e.setText(value);
        e.setTextColor(INK);
        e.setHintTextColor(MUTED);
        return e;
    }

    static ImageView thumb(Activity a, String path, int size) {
        ImageView im = new ImageView(a);
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inSampleSize = 4;
        Bitmap b = BitmapFactory.decodeFile(path, o);
        im.setImageBitmap(b);
        im.setScaleType(ImageView.ScaleType.CENTER_CROP);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(a, size), dp(a, size));
        lp.setMargins(0, 0, dp(a, 8), 0);
        im.setLayoutParams(lp);
        return im;
    }

    /** A full screen page with a back button. Fill the returned column. */
    static LinearLayout page(Activity a, String title, Dialog[] holder) {
        Dialog d = new Dialog(a, android.R.style.Theme_Material_Light_NoActionBar);
        LinearLayout root = column(a);
        root.setBackgroundColor(Color.WHITE);
        root.setFitsSystemWindows(true);
        LinearLayout top = new LinearLayout(a);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = text(a, "\u2190", 24, INK);
        back.setPadding(dp(a, 16), dp(a, 10), dp(a, 16), dp(a, 10));
        back.setContentDescription("Back");
        back.setOnClickListener(v -> d.dismiss());
        top.addView(back);
        top.addView(text(a, title, 19, INK));
        root.addView(top);
        ScrollView sv = new ScrollView(a);
        LinearLayout body = column(a);
        body.setPadding(dp(a, 16), dp(a, 8), dp(a, 16), dp(a, 24));
        sv.addView(body);
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
        d.setContentView(root);
        holder[0] = d;
        d.show();
        return body;
    }

    static void play(Activity a, Uri uri) {
        VideoView v = new VideoView(a);
        MediaController mc = new MediaController(a);
        mc.setAnchorView(v);
        v.setMediaController(mc);
        v.setVideoURI(uri);
        LinearLayout box = column(a);
        box.addView(v, new LinearLayout.LayoutParams(-1, dp(a, 420)));
        AlertDialog d = new AlertDialog.Builder(a).setView(box).setPositiveButton("Close", null).create();
        d.show();
        v.start();
    }

    static void add(ViewGroup parent, View... views) {
        for (View v : views) parent.addView(v);
    }
}
