package com.kathastudio.app;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.media.Image;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;

/** Renders one second to H.264, checks it, and joins the clips with the voice. */
final class SegmentRenderer {
    static final int FPS = 24;

    interface Frames {
        void draw(Canvas canvas, int frame);
    }

    /** Encodes exactly one second and checks that all frames arrived and the picture is not blank. */
    static void render(Frames frames, int index, int w, int h, File out) throws IOException {
        MediaFormat f = MediaFormat.createVideoFormat("video/avc", w, h);
        f.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible);
        f.setInteger(MediaFormat.KEY_BIT_RATE, w * h * 6);
        f.setInteger(MediaFormat.KEY_FRAME_RATE, FPS);
        f.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);
        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bmp);
        int[] px = new int[w * h];
        MediaCodec enc = MediaCodec.createEncoderByType("video/avc");
        MediaMuxer mux = null;
        File tmp = new File(out.getPath() + ".part");
        int written = 0;
        try {
            enc.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            enc.start();
            mux = new MediaMuxer(tmp.getPath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            int frame = 0, track = -1, idle = 0;
            boolean inDone = false;
            while (true) {
                if (!inDone) {
                    int i = enc.dequeueInputBuffer(10000);
                    if (i >= 0) {
                        long pts = frame * 1000000L / FPS;
                        if (frame == FPS) {
                            enc.queueInputBuffer(i, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inDone = true;
                        } else {
                            frames.draw(canvas, frame);
                            bmp.getPixels(px, 0, w, 0, 0, w, h);
                            if (frame == FPS / 2) checkNotBlank(px);
                            fill(enc.getInputImage(i), px, w, h);
                            enc.queueInputBuffer(i, 0, w * h * 3 / 2, pts, 0);
                            frame++;
                        }
                    }
                }
                int o = enc.dequeueOutputBuffer(info, 10000);
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    track = mux.addTrack(enc.getOutputFormat());
                    mux.start();
                } else if (o >= 0) {
                    idle = 0;
                    if (info.size > 0 && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                        mux.writeSampleData(track, enc.getOutputBuffer(o), info);
                        written++;
                    }
                    enc.releaseOutputBuffer(o, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break;
                } else if (inDone && ++idle > 300) {
                    throw new IOException("The video encoder stopped responding");
                }
            }
            if (written != FPS) throw new IOException("Segment " + (index + 1) + " produced " + written + " of " + FPS + " frames");
            mux.stop();
        } finally {
            enc.release();
            if (mux != null) mux.release();
            bmp.recycle();
        }
        out.delete();
        if (!tmp.renameTo(out)) throw new IOException("The segment could not be saved");
    }

    private static void checkNotBlank(int[] px) throws IOException {
        for (int i = 0; i < px.length; i += 997) {
            int c = px[i];
            if (((c >> 16) & 255) + ((c >> 8) & 255) + (c & 255) > 60) return;
        }
        throw new IOException("The frame came out black");
    }

    /** ARGB to YUV420 (BT.601) honouring the encoder's strides. */
    private static void fill(Image img, int[] px, int w, int h) {
        Image.Plane[] pl = img.getPlanes();
        ByteBuffer y = pl[0].getBuffer(), u = pl[1].getBuffer(), v = pl[2].getBuffer();
        int yr = pl[0].getRowStride(), ys = pl[0].getPixelStride();
        int ur = pl[1].getRowStride(), us = pl[1].getPixelStride();
        int vr = pl[2].getRowStride(), vs = pl[2].getPixelStride();
        byte[] row = new byte[(w - 1) * ys + 1];
        for (int j = 0; j < h; j++) {
            for (int i = 0; i < w; i++) {
                int c = px[j * w + i];
                int r = (c >> 16) & 255, g = (c >> 8) & 255, b = c & 255;
                row[i * ys] = (byte) (((66 * r + 129 * g + 25 * b + 128) >> 8) + 16);
                if ((i & 1) == 0 && (j & 1) == 0) {
                    u.put((j / 2) * ur + (i / 2) * us, (byte) (((-38 * r - 74 * g + 112 * b + 128) >> 8) + 128));
                    v.put((j / 2) * vr + (i / 2) * vs, (byte) (((112 * r - 94 * g - 18 * b + 128) >> 8) + 128));
                }
            }
            y.position(j * yr);
            y.put(row);
        }
    }

    /** Joins the one-second clips and adds the voice without re-encoding anything. */
    static void stitch(File[] clips, File audio, File out) throws IOException {
        MediaMuxer mux = new MediaMuxer(out.getPath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        MediaExtractor voice = new MediaExtractor();
        try {
            MediaExtractor first = new MediaExtractor();
            first.setDataSource(clips[0].getPath());
            MediaFormat videoFormat = first.getTrackFormat(0);
            first.release();
            voice.setDataSource(audio.getPath());
            voice.selectTrack(0);
            int vt = mux.addTrack(videoFormat);
            int at = mux.addTrack(voice.getTrackFormat(0));
            mux.start();
            ByteBuffer buf = ByteBuffer.allocate(4 << 20);
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            for (int i = 0; i < clips.length; i++) {
                MediaExtractor ex = new MediaExtractor();
                ex.setDataSource(clips[i].getPath());
                ex.selectTrack(0);
                int n;
                while ((n = ex.readSampleData(buf, 0)) >= 0) {
                    int flags = (ex.getSampleFlags() & MediaExtractor.SAMPLE_FLAG_SYNC) != 0 ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0;
                    info.set(0, n, i * 1000000L + ex.getSampleTime(), flags);
                    mux.writeSampleData(vt, buf, info);
                    ex.advance();
                }
                ex.release();
            }
            int n;
            while ((n = voice.readSampleData(buf, 0)) >= 0) {
                info.set(0, n, Math.max(0, voice.getSampleTime()), MediaCodec.BUFFER_FLAG_KEY_FRAME);
                mux.writeSampleData(at, buf, info);
                voice.advance();
            }
            mux.stop();
        } finally {
            mux.release();
            voice.release();
        }
    }
}
