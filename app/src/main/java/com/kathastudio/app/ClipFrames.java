package com.kathastudio.app;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.media.MediaMetadataRetriever;

import java.io.IOException;
import java.util.List;

/** Reads real frames from a reference video, a few at a time so memory stays small. */
final class ClipFrames implements AutoCloseable {
    private static final int BATCH = 6;

    private final MediaMetadataRetriever r = new MediaMetadataRetriever();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final float frameRate;
    private final int frameCount;
    private List<Bitmap> batch;
    private int batchFrom = -1;
    private Bitmap single;

    ClipFrames(String path) throws IOException {
        try {
            r.setDataSource(path);
            String n = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT);
            String d = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            frameCount = n == null ? 0 : Integer.parseInt(n);
            long ms = d == null ? 0 : Long.parseLong(d);
            frameRate = ms > 0 && frameCount > 0 ? frameCount * 1000f / ms : 0;
        } catch (RuntimeException e) {
            release();
            throw new IOException("A reference video could not be read");
        }
    }

    private Bitmap at(long ms) {
        if (frameRate > 0) {
            int index = Math.max(0, Math.min(frameCount - 1, (int) (ms * frameRate / 1000)));
            try {
                if (batch == null || index < batchFrom || index >= batchFrom + batch.size()) {
                    free();
                    batch = r.getFramesAtIndex(index, Math.min(BATCH, frameCount - index));
                    batchFrom = index;
                }
                if (index - batchFrom < batch.size()) return batch.get(index - batchFrom);
            } catch (RuntimeException e) {
                batch = null;
            }
        }
        // Some files cannot be read by frame number, so seek by time.
        Bitmap b = null;
        try {
            b = r.getScaledFrameAtTime(ms * 1000, MediaMetadataRetriever.OPTION_CLOSEST, 1280, 1280);
        } catch (RuntimeException e) {
            // Keep the last good frame.
        }
        if (b != null) {
            if (single != null && single != b) single.recycle();
            single = b;
        }
        return single;
    }

    /** Fills the canvas with the frame at this time. zoom is 1 or a little more; ex keeps the face in view. */
    boolean draw(Canvas c, int w, int h, long ms, float zoom, float ex) {
        Bitmap b = at(ms);
        if (b == null) return false;
        float scale = Math.max(w / (float) b.getWidth(), h / (float) b.getHeight()) * zoom;
        float bw = b.getWidth() * scale, bh = b.getHeight() * scale;
        float left = Math.max(w - bw, Math.min(0, w / 2f - ex * bw));
        float top = (h - bh) / 2;
        c.drawBitmap(b, null, new RectF(left, top, left + bw, top + bh), paint);
        return true;
    }

    private void free() {
        if (batch != null) for (Bitmap b : batch) b.recycle();
        batch = null;
    }

    private void release() {
        try { r.release(); } catch (Exception ignored) { }
    }

    @Override
    public void close() {
        free();
        if (single != null) single.recycle();
        release();
    }
}
