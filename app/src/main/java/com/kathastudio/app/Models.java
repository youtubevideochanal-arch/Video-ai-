package com.kathastudio.app;

import android.content.Context;
import android.net.Uri;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;

/** Local model files. Each slot holds one file copied into app storage. */
final class Models {
    static final String[] SLOTS = {"vlm", "mmproj", "whisper", "video", "extra", "image", "video_vae", "video_text", "image_llm", "image_vae", "video_high"};
    static final String[] LABELS = {
            /* order follows SLOTS; the image label is last */
            "Vision + code model (.gguf), for example Qwen2.5-VL-3B Q4_K_M",
            "mmproj file for the vision model (.gguf)",
            "Speech-to-text model (whisper ggml .bin)",
            "Video model: Wan 2.2 TI2V-5B, or I2V-A14B low-noise (.gguf)",
            "Extra custom GGUF (stored only)",
            "Image model: FLUX.3 Image Klein (.gguf), or SD 1.5",
            "Video VAE: wan2.2_vae for 5B, wan_2.1_vae for A14B (.safetensors)",
            "Video text encoder: umt5-xxl (.gguf)",
            "FLUX text encoder: Qwen3-VL-4B (.gguf)",
            "FLUX VAE: flux2_ae (.safetensors)",
            "Only for Wan A14B: high-noise model (.gguf)"};

    static File file(Context c, String slot) {
        return new File(Files2.dir(c, "models"), slot + (slot.equals("whisper") ? ".bin" : slot.endsWith("_vae") ? ".safetensors" : ".gguf"));
    }

    static void importModel(Context c, String slot, Uri uri) throws IOException {
        try (InputStream in = c.getContentResolver().openInputStream(uri)) {
            byte[] h = new byte[4];
            if (in == null || in.read(h) != 4) throw new IOException("The file could not be read");
            String magic = new String(h, "US-ASCII");
            boolean ok = slot.endsWith("_vae") || (slot.equals("whisper") ? magic.equals("lmgg") : magic.equals("GGUF"));
            if (!ok) throw new IOException("This is not the right kind of model file");
        }
        long free = c.getFilesDir().getUsableSpace();
        if (free < 500L * 1024 * 1024) throw new IOException("Not enough free storage on the phone");
        Files2.importUri(c, uri, file(c, slot));
    }

    private static final String HF = "https://huggingface.co/";
    private static final String QWEN = HF + "ggml-org/Qwen2.5-VL-3B-Instruct-GGUF/resolve/main/";
    /** Official download links, in SLOTS order. null = choose a file yourself. */
    static final String[] URLS = {
            QWEN + "Qwen2.5-VL-3B-Instruct-Q4_K_M.gguf",
            QWEN + "mmproj-Qwen2.5-VL-3B-Instruct-Q8_0.gguf",
            HF + "ggerganov/whisper.cpp/resolve/main/ggml-small.bin",
            null, null,
            null,
            null, null, null, null, null};

    /** Streams to a .part file, so a broken download continues where it stopped. */
    static void download(Context c, int i, Pipeline.Log log) throws IOException {
        File target = file(c, SLOTS[i]);
        File part = new File(target.getPath() + ".part");
        long have = part.length();
        java.net.HttpURLConnection h = (java.net.HttpURLConnection) new java.net.URL(URLS[i]).openConnection();
        h.setConnectTimeout(30000);
        h.setReadTimeout(60000);
        if (have > 0) h.setRequestProperty("Range", "bytes=" + have + "-");
        try {
            int code = h.getResponseCode();
            if (code != 200 && code != 206) {
                if (code == 416) part.delete();
                throw new IOException("Download failed (" + code + "). Please try again.");
            }
            if (code == 200) have = 0;
            long left = h.getContentLengthLong();
            if (left > c.getFilesDir().getUsableSpace() - 200L * 1024 * 1024)
                throw new IOException("Not enough free storage on the phone");
            long total = have + left, done = have, shown = -1;
            try (InputStream in = h.getInputStream();
                 java.io.FileOutputStream out = new java.io.FileOutputStream(part, code == 206)) {
                byte[] b = new byte[1 << 20];
                for (int n; (n = in.read(b)) > 0; ) {
                    out.write(b, 0, n);
                    done += n;
                    long pct = total > 0 ? done * 100 / total : 0;
                    if (pct != shown) { shown = pct; log.say("Downloading model: " + pct + "%"); }
                }
            }
            if (left > 0 && done < total) throw new IOException("Download stopped. Tap Download again to continue.");
            if (!part.renameTo(target)) throw new IOException("Could not save the model");
        } finally {
            h.disconnect();
        }
    }

    static String describe(Context c, String slot) {
        File f = file(c, slot);
        return f.exists() ? String.format(java.util.Locale.US, "Saved: %.2f GB", f.length() / 1e9) : "No file selected";
    }
}
