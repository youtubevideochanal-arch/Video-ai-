package com.kathastudio.app;

import android.app.ActivityManager;
import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Runs llama.cpp (multimodal) and whisper.cpp as separate local processes, so their memory
 * is fully released after each call. The binaries are built by GitHub Actions.
 */
final class Ai {
    private static File bin(Context c, String name) {
        return new File(c.getApplicationInfo().nativeLibraryDir, name);
    }

    static boolean hasVlm(Context c) {
        return bin(c, "libmtmdcli.so").exists() && Models.file(c, "vlm").exists() && Models.file(c, "mmproj").exists();
    }

    static boolean hasSpeech(Context c) {
        return bin(c, "libwhispercli.so").exists() && Models.file(c, "whisper").exists();
    }

    static String engineStatus(Context c) {
        return "Vision engine: " + (bin(c, "libmtmdcli.so").exists() ? "included" : "missing from this APK (check the GitHub build log)")
                + "\nSpeech engine: " + (bin(c, "libwhispercli.so").exists() ? "included" : "missing from this APK (check the GitHub build log)");
    }

    static synchronized String vision(Context c, File image, String prompt, String grammar, int maxTokens) throws IOException {
        ActivityManager.MemoryInfo m = new ActivityManager.MemoryInfo();
        ((ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE)).getMemoryInfo(m);
        long need = Models.file(c, "vlm").length() + Models.file(c, "mmproj").length();
        // Weights are memory-mapped, so free RAM of about 60% of their size is workable.
        if (m.availMem < need * 6 / 10) throw new IOException("Not enough free RAM. Close other apps or use a smaller (Q4) model.");
        boolean safe = Settings.safe(c);
        List<String> cmd = new ArrayList<>(Arrays.asList(
                bin(c, "libmtmdcli.so").getPath(),
                "-m", Models.file(c, "vlm").getPath(),
                "--mmproj", Models.file(c, "mmproj").getPath(),
                "--image", image.getPath(),
                "-p", prompt,
                "-n", String.valueOf(maxTokens),
                "-c", safe ? "3072" : "4096", "-t", safe ? "3" : String.valueOf(Settings.threads(c)), "--temp", "0.2"));
        if (grammar != null) {
            File rules = new File(c.getCacheDir(), "scene.gbnf");
            Files2.write(rules, grammar);
            cmd.add("--grammar-file");
            cmd.add(rules.getPath());
        }
        return run(c, cmd, 15);
    }

    static boolean flux(Context c) {
        return Models.file(c, "image_llm").exists() && Models.file(c, "image_vae").exists();
    }

    /** One picture from FLUX.3 Klein (if its two extra files are chosen) or SD 1.5. ref may be null. */
    static void picture(Context c, File engine, String prompt, String ref, int w, int h, int seed, File out) throws IOException {
        List<String> cmd = new ArrayList<>(Arrays.asList(engine.getPath(), "-p", prompt,
                "-W", String.valueOf(w), "-H", String.valueOf(h), "-s", String.valueOf(seed),
                "-t", String.valueOf(Settings.threads(c)), "-o", out.getPath()));
        String model = Models.file(c, "image").getPath();
        if (flux(c)) {
            cmd.addAll(Arrays.asList("--diffusion-model", model,
                    "--llm", Models.file(c, "image_llm").getPath(),
                    "--vae", Models.file(c, "image_vae").getPath(),
                    "--cfg-scale", "1.0", "--steps", "16", "--sampling-method", "euler",
                    "--offload-to-cpu", "--vae-tiling"));
            if (ref != null) cmd.addAll(Arrays.asList("-r", ref));
        } else {
            cmd.addAll(Arrays.asList("-m", model, "--steps", "20",
                    "-n", "cartoon, anime, drawing, blurry, deformed"));
            if (ref != null) cmd.addAll(Arrays.asList("-i", ref, "--strength", "0.65"));
        }
        run(c, cmd, flux(c) ? 180 : 30);
    }

    /** Returns subtitle (SRT) text for a 16 kHz mono WAV. */
    static synchronized String transcribe(Context c, File wav) throws IOException {
        File prefix = new File(c.getCacheDir(), "speech");
        File srt = new File(prefix.getPath() + ".srt");
        srt.delete();
        List<String> cmd = new ArrayList<>(Arrays.asList(bin(c, "libwhispercli.so").getPath(),
                "-m", Models.file(c, "whisper").getPath(),
                "-f", wav.getPath(), "-l", "auto", "-t", Settings.safe(c) ? "3" : String.valueOf(Settings.threads(c)),
                "-osrt", "-of", prefix.getPath()));
        // Optional English translation for internal scene planning only.
        if (Settings.english(c)) cmd.add("-tr");
        run(c, cmd, 90);
        if (!srt.exists()) throw new IOException("Speech-to-text returned no text");
        return Files2.read(srt);
    }

    static synchronized String run(Context c, List<String> cmd, int minutes) throws IOException {
        File log = new File(c.getCacheDir(), "engine.log");
        File out = new File(c.getCacheDir(), "engine.out");
        Process p = new ProcessBuilder(cmd).redirectError(log).redirectOutput(out).start();
        p.getOutputStream().close();
        try {
            if (!p.waitFor(minutes, TimeUnit.MINUTES)) {
                p.destroyForcibly();
                try { p.waitFor(); } catch (InterruptedException stop) { Thread.currentThread().interrupt(); }
                throw new IOException("The AI model took too long and was stopped");
            }
        } catch (InterruptedException e) {
            p.destroyForcibly();
                try { p.waitFor(); } catch (InterruptedException stop) { Thread.currentThread().interrupt(); }
            throw new IOException("The task was stopped");
        }
        if (p.exitValue() != 0) {
            String tail = Files2.read(log);
            throw new IOException("AI engine error " + p.exitValue() + ": " + tail.substring(Math.max(0, tail.length() - 300)));
        }
        return Files2.read(out);
    }
}
