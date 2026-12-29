package com.kathastudio.app;

import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** One background job at a time; survives screen rotation and keeps a notification while working. */
final class Jobs {
    interface Work { void run(Pipeline.Log log) throws Exception; }

    private static final ExecutorService POOL = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    static volatile boolean busy;
    static String status = "";
    static Runnable listener;

    static boolean start(Context context, Work work) {
        if (busy) return false;
        busy = true;
        Context c = context.getApplicationContext();
        c.startForegroundService(new Intent(c, RenderService.class));
        Pipeline.Log log = s -> MAIN.post(() -> {
            status = s;
            if (listener != null) listener.run();
        });
        POOL.execute(() -> {
            try {
                work.run(log);
            } catch (Throwable e) {
                String problem = e instanceof OutOfMemoryError ? "Out of memory. Turn on Safe Mode or Draft Preview, or use shorter audio." : "Error: " + e.getMessage();
                c.getSharedPreferences("settings", 0).edit().remove("pending").apply();
                ChatLog.add(c, false, problem);
                log.say(problem);
            }
            MAIN.post(() -> {
                busy = false;
                c.stopService(new Intent(c, RenderService.class));
                if (listener != null) listener.run();
            });
        });
        return true;
    }
}
