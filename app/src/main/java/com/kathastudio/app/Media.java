package com.kathastudio.app;

import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;

import com.kathastudio.app.core.Sfx;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Audio extraction and decoding with Android's built-in codecs. */
final class Media {
    static final int MAX_SECONDS = 20 * 60;

    private static int audioTrack(MediaExtractor ex) throws IOException {
        for (int i = 0; i < ex.getTrackCount(); i++) {
            String mime = ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME);
            if (mime != null && mime.startsWith("audio/")) return i;
        }
        throw new IOException("No audio was found in this file");
    }

    private interface Sink {
        void pcm(ShortBuffer data, int channels, int rate) throws IOException;
    }

    private static void decode(File src, Sink sink) throws IOException {
        MediaExtractor ex = new MediaExtractor();
        MediaCodec dec = null;
        try {
            ex.setDataSource(src.getPath());
            int track = audioTrack(ex);
            ex.selectTrack(track);
            MediaFormat f = ex.getTrackFormat(track);
            dec = MediaCodec.createDecoderByType(f.getString(MediaFormat.KEY_MIME));
            dec.configure(f, null, null, 0);
            dec.start();
            int rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE);
            int ch = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean inDone = false;
            int idle = 0;
            while (true) {
                if (!inDone) {
                    int in = dec.dequeueInputBuffer(10000);
                    if (in >= 0) {
                        int n = ex.readSampleData(dec.getInputBuffer(in), 0);
                        if (n < 0) {
                            dec.queueInputBuffer(in, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inDone = true;
                        } else {
                            dec.queueInputBuffer(in, 0, n, ex.getSampleTime(), 0);
                            ex.advance();
                        }
                    }
                }
                int out = dec.dequeueOutputBuffer(info, 10000);
                if (out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    rate = dec.getOutputFormat().getInteger(MediaFormat.KEY_SAMPLE_RATE);
                    ch = dec.getOutputFormat().getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                } else if (out >= 0) {
                    idle = 0;
                    if (info.size > 0) {
                        ByteBuffer b = dec.getOutputBuffer(out);
                        b.position(info.offset);
                        b.limit(info.offset + info.size);
                        sink.pcm(b.order(ByteOrder.nativeOrder()).asShortBuffer(), ch, rate);
                    }
                    dec.releaseOutputBuffer(out, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break;
                } else if (inDone && ++idle > 300) {
                    throw new IOException("Audio decoding stopped responding");
                }
            }
        } finally {
            if (dec != null) dec.release();
            ex.release();
        }
    }

    /** Decodes to 16 kHz mono floats for analysis (the output video never uses this copy). */
    static float[] pcm16k(File src) throws IOException {
        final float[][] buf = {new float[16000 * 60]};
        final int[] n = {0};
        final double[] acc = {0, 0, 0}; // phase, sum, count
        decode(src, (data, ch, rate) -> {
            while (data.remaining() >= ch) {
                double s = 0;
                for (int i = 0; i < ch; i++) s += data.get();
                acc[1] += s / ch / 32768.0;
                acc[2]++;
                acc[0] += 16000.0 / rate;
                while (acc[0] >= 1) {
                    if (n[0] == buf[0].length) {
                        if (n[0] >= 16000 * MAX_SECONDS) throw new IOException("The audio is longer than 20 minutes. Please split it.");
                        buf[0] = java.util.Arrays.copyOf(buf[0], Math.min(n[0] * 2, 16000 * MAX_SECONDS));
                    }
                    buf[0][n[0]++] = (float) (acc[1] / Math.max(1, acc[2]));
                    acc[0] -= 1;
                    if (acc[0] < 1) { acc[1] = 0; acc[2] = 0; }
                }
            }
        });
        if (n[0] == 0) throw new IOException("The audio is empty");
        return java.util.Arrays.copyOf(buf[0], n[0]);
    }

    static void writeWav(float[] p, File out) throws IOException {
        ByteBuffer b = ByteBuffer.allocate(44 + p.length * 2).order(ByteOrder.LITTLE_ENDIAN);
        b.put("RIFF".getBytes()).putInt(36 + p.length * 2).put("WAVEfmt ".getBytes()).putInt(16)
                .putShort((short) 1).putShort((short) 1).putInt(16000).putInt(32000)
                .putShort((short) 2).putShort((short) 16).put("data".getBytes()).putInt(p.length * 2);
        for (float v : p) b.putShort((short) (Math.max(-1, Math.min(1, v)) * 32767));
        try (FileOutputStream o = new FileOutputStream(out)) {
            o.write(b.array());
        }
    }

    /**
     * Puts the voice into an .m4a. AAC sources are copied bit for bit. Other formats (MP3, WAV...)
     * cannot go into MP4 directly, so they are encoded once to 192 kbps AAC without any effect.
     * Returns true when it was an exact copy.
     */
    static boolean extractAudio(File src, File out) throws IOException {
        MediaExtractor ex = new MediaExtractor();
        try {
            ex.setDataSource(src.getPath());
            int track = audioTrack(ex);
            MediaFormat f = ex.getTrackFormat(track);
            if ("audio/mp4a-latm".equals(f.getString(MediaFormat.KEY_MIME))) {
                ex.selectTrack(track);
                MediaMuxer mux = new MediaMuxer(out.getPath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
                try {
                    int t = mux.addTrack(f);
                    mux.start();
                    ByteBuffer b = ByteBuffer.allocate(1 << 20);
                    MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
                    int n;
                    while ((n = ex.readSampleData(b, 0)) >= 0) {
                        info.set(0, n, Math.max(0, ex.getSampleTime()), MediaCodec.BUFFER_FLAG_KEY_FRAME);
                        mux.writeSampleData(t, b, info);
                        ex.advance();
                    }
                    mux.stop();
                } finally {
                    mux.release();
                }
                return true;
            }
        } finally {
            ex.release();
        }
        encodeAac(src, out);
        return false;
    }

    /** Writes 16-bit PCM of the file to raw and returns {sample rate, channels}. */
    private static int[] decodeRaw(File src, File raw) throws IOException {
        final int[] fmt = {44100, 2};
        try (FileOutputStream o = new FileOutputStream(raw)) {
            decode(src, (data, ch, rate) -> {
                fmt[0] = rate;
                fmt[1] = Math.min(ch, 2);
                ByteBuffer b = ByteBuffer.allocate(data.remaining() / ch * fmt[1] * 2).order(ByteOrder.nativeOrder());
                while (data.remaining() >= ch) {
                    for (int i = 0; i < ch; i++) {
                        short s = data.get();
                        if (i < 2) b.putShort(s);
                    }
                }
                o.write(b.array(), 0, b.position());
            });
        }
        return fmt;
    }

    private static void encodeAac(File src, File out) throws IOException {
        File raw = new File(out.getPath() + ".pcm");
        encodeRaw(raw, decodeRaw(src, raw), out);
    }

    /**
     * Mixes sound effects and quiet background music under the voice. The voice samples are
     * added at full volume; only the added sounds are turned down while someone speaks.
     */
    static void mix(File voice, File out, List<Sfx.Event> events, File music) throws IOException {
        File raw = new File(out.getPath() + ".pcm"), mixed = new File(out.getPath() + ".mix");
        int[] fmt = decodeRaw(voice, raw);
        int rate = fmt[0], ch = fmt[1];
        float[] tune = null;
        if (music != null && music.exists()) {
            float[] m = pcm16k(music);
            tune = m;
        }
        Map<String, float[]> sounds = new HashMap<>();
        try (FileInputStream in = new FileInputStream(raw); FileOutputStream o = new FileOutputStream(mixed)) {
            byte[] block = new byte[rate / 10 * ch * 2];
            long at = 0;
            int n;
            float gain = 0.2f;
            while ((n = readFully(in, block)) > 0) {
                ShortBuffer s = ByteBuffer.wrap(block, 0, n).order(ByteOrder.nativeOrder()).asShortBuffer();
                double sum = 0;
                for (int i = 0; i < s.limit(); i++) sum += (s.get(i) / 32768.0) * (s.get(i) / 32768.0);
                float target = Sfx.duck((float) Math.sqrt(sum / Math.max(1, s.limit())));
                int frames = s.limit() / ch;
                float start = at / (float) rate, end = (at + frames) / (float) rate;
                float[] add = new float[frames];
                for (Sfx.Event e : events) {
                    if (e.at >= end || e.at + 0.5f < start) continue;
                    float[] sound = sounds.get(e.kind);
                    if (sound == null) {
                        sound = Sfx.make(e.kind, rate);
                        sounds.put(e.kind, sound);
                    }
                    long from = (long) (e.at * rate);
                    for (int i = 0; i < frames; i++) {
                        long k = at + i - from;
                        if (k >= 0 && k < sound.length) add[i] += sound[(int) k] * (target < 0.1f ? 0.45f : 0.8f);
                    }
                }
                for (int i = 0; i < frames; i++) {
                    gain += (target - gain) * 0.0006f;
                    if (tune != null) add[i] += tune[(int) (((at + i) * 16000L / rate) % tune.length)] * gain;
                    for (int c = 0; c < ch; c++) {
                        int v = s.get(i * ch + c) + (int) (add[i] * 32767);
                        s.put(i * ch + c, (short) Math.max(-32768, Math.min(32767, v)));
                    }
                }
                o.write(block, 0, n);
                at += frames;
            }
        }
        raw.delete();
        encodeRaw(mixed, fmt, out);
    }

    private static int readFully(FileInputStream in, byte[] block) throws IOException {
        int n = 0, r;
        while (n < block.length && (r = in.read(block, n, block.length - n)) > 0) n += r;
        return n;
    }

    /** Encodes raw PCM to AAC and deletes the raw file. */
    private static void encodeRaw(File raw, int[] fmt, File out) throws IOException {
        MediaFormat f = MediaFormat.createAudioFormat("audio/mp4a-latm", fmt[0], fmt[1]);
        f.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC);
        f.setInteger(MediaFormat.KEY_BIT_RATE, 192000);
        f.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 1 << 16);
        MediaCodec enc = MediaCodec.createEncoderByType("audio/mp4a-latm");
        MediaMuxer mux = new MediaMuxer(out.getPath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        try (RandomAccessFile in = new RandomAccessFile(raw, "r")) {
            enc.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            enc.start();
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            int frame = 2 * fmt[1], track = -1;
            long frames = 0;
            boolean inDone = false;
            byte[] chunk = new byte[8192];
            while (true) {
                if (!inDone) {
                    int i = enc.dequeueInputBuffer(10000);
                    if (i >= 0) {
                        ByteBuffer b = enc.getInputBuffer(i);
                        b.clear();
                        int n = in.read(chunk, 0, Math.min(chunk.length, b.remaining()) / frame * frame);
                        long pts = frames * 1000000L / fmt[0];
                        if (n <= 0) {
                            enc.queueInputBuffer(i, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inDone = true;
                        } else {
                            b.put(chunk, 0, n);
                            enc.queueInputBuffer(i, 0, n, pts, 0);
                            frames += n / frame;
                        }
                    }
                }
                int o = enc.dequeueOutputBuffer(info, 10000);
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    track = mux.addTrack(enc.getOutputFormat());
                    mux.start();
                } else if (o >= 0) {
                    if (info.size > 0 && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                        mux.writeSampleData(track, enc.getOutputBuffer(o), info);
                    }
                    enc.releaseOutputBuffer(o, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break;
                }
            }
            mux.stop();
        } finally {
            enc.release();
            mux.release();
            raw.delete();
        }
    }
}
