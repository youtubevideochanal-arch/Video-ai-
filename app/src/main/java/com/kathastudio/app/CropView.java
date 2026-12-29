package com.kathastudio.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

/** Drag to place the face square, then in mouth mode tap the mouth. */
final class CropView extends View {
    private final Bitmap image;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private float cx, cy, side, mx, my;
    boolean mouthMode;

    CropView(Context c, Bitmap image) {
        super(c);
        this.image = image;
        cx = image.getWidth() / 2f;
        cy = image.getHeight() / 2f;
        setSize(60);
    }

    void setSize(int percent) {
        side = Math.max(32, Math.min(image.getWidth(), image.getHeight()) * percent / 100f);
        mx = cx;
        my = cy + side * 0.24f;
        invalidate();
    }

    private float scale() {
        return Math.min(getWidth() / (float) image.getWidth(), getHeight() / (float) image.getHeight());
    }

    @Override
    protected void onDraw(Canvas c) {
        float s = scale();
        c.drawBitmap(image, null, new RectF(0, 0, image.getWidth() * s, image.getHeight() * s), p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(5);
        p.setColor(Color.YELLOW);
        c.drawOval(new RectF((cx - side / 2) * s, (cy - side / 2) * s, (cx + side / 2) * s, (cy + side / 2) * s), p);
        p.setColor(Color.RED);
        c.drawCircle(mx * s, my * s, 14, p);
        p.setStyle(Paint.Style.FILL);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float s = scale();
        float x = e.getX() / s, y = e.getY() / s;
        if (mouthMode) {
            mx = x;
            my = y;
        } else {
            cx = x;
            cy = y;
            mx = cx;
            my = cy + side * 0.24f;
        }
        getParent().requestDisallowInterceptTouchEvent(true);
        invalidate();
        return true;
    }

    private int left() { return (int) Math.max(0, Math.min(image.getWidth() - side, cx - side / 2)); }
    private int top() { return (int) Math.max(0, Math.min(image.getHeight() - side, cy - side / 2)); }

    Bitmap crop() {
        int size = (int) Math.min(side, Math.min(image.getWidth(), image.getHeight()));
        return Bitmap.createBitmap(image, left(), top(), size, size);
    }

    float mouthX() { return Math.max(0, Math.min(1, (mx - left()) / side)); }
    float mouthY() { return Math.max(0, Math.min(1, (my - top()) / side)); }
}
