package com.agy.termux;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.FileInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

/**
 * Entry point for the generated shell shims. A shim drops a request into
 * {@code files/.agy-termux/req/<id>/}, then runs
 * {@code am broadcast -n com.agy/.termux.TermuxShimReceiver --es id <id>}.
 * We run the command through {@link TermuxBridge} and write {@code out}, {@code err},
 * {@code rc} and finally {@code done} back into the same directory (all app-private).
 *
 * Not exported: only code running under this app's UID (the shims) can reach it.
 */
public final class TermuxShimReceiver extends BroadcastReceiver {

    public static final String ACTION_RUN = "com.agy.ACTION_TERMUX_RUN";
    private static final String TAG = "TermuxShimReceiver";
    private static final Pattern SAFE_ID = Pattern.compile("[0-9A-Za-z_-]{1,64}");
    private static final Charset UTF8 = Charset.forName("UTF-8");
    private static final long DEFAULT_TIMEOUT_S = 120;
    private static final long MAX_TIMEOUT_S = 600;
    /** The app process stays alive (foreground service), so a plain worker pool is enough here. */
    private static final ExecutorService POOL = Executors.newCachedThreadPool();

    static File requestRoot(Context c) {
        return new File(c.getFilesDir(), ".agy-termux/req");
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !ACTION_RUN.equals(intent.getAction())) return;
        final String id = intent.getStringExtra("id");
        if (id == null || !SAFE_ID.matcher(id).matches()) return;
        final Context app = context.getApplicationContext();
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                handle(app, id);
            }
        });
    }

    private static void handle(Context app, String id) {
        File dir = new File(requestRoot(app), id);
        TermuxBridge.Result res;
        try {
            String tool = read(new File(dir, "tool"));
            String cwd = read(new File(dir, "cwd"));
            int argc = Integer.parseInt(read(new File(dir, "argc")).trim());
            long timeoutS = clamp(parseLong(read(new File(dir, "timeout")), DEFAULT_TIMEOUT_S));

            List<String> args = new ArrayList<>(argc);
            for (int i = 0; i < argc; i++) args.add(read(new File(dir, "a" + i)));

            if (!isSharedStorage(cwd)) {
                res = new TermuxBridge.Result(TermuxBridge.RC_UNUSABLE, "",
                        tool + ": working directory " + cwd + " is app-private and Termux cannot read it. "
                                + "Run from shared storage (/storage/emulated/0/...) or use the native runtime.\n");
            } else {
                res = TermuxBridge.run(app, tool, args, cwd, timeoutS * 1000L);
            }
        } catch (Throwable t) {
            Log.w(TAG, "bridge request failed: " + t);
            res = new TermuxBridge.Result(TermuxBridge.RC_UNUSABLE, "", "termux bridge error: " + t + "\n");
        }
        try {
            write(new File(dir, "out"), res.stdout);
            write(new File(dir, "err"), res.stderr);
            write(new File(dir, "rc"), Integer.toString(res.exitCode));
            write(new File(dir, "done"), "1"); // last: the shim polls for this
        } catch (IOException e) {
            Log.w(TAG, "cannot write result for " + id + ": " + e.getMessage());
        }
    }

    private static boolean isSharedStorage(String cwd) {
        if (cwd == null || cwd.isEmpty()) return false;
        // Reject traversal tricks; the shim passes $PWD which is already canonical in practice.
        if (cwd.contains("/../") || cwd.endsWith("/..")) return false;
        return cwd.equals("/sdcard") || cwd.startsWith("/sdcard/")
                || cwd.equals("/storage/emulated/0") || cwd.startsWith("/storage/emulated/0/");
    }

    private static long parseLong(String s, long def) {
        try {
            return Long.parseLong(s.trim());
        } catch (Exception e) {
            return def;
        }
    }

    private static long clamp(long s) {
        return Math.max(1, Math.min(MAX_TIMEOUT_S, s));
    }

    private static String read(File f) throws IOException {
        try (InputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            return new String(bo.toByteArray(), UTF8);
        }
    }

    private static void write(File f, String s) throws IOException {
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(s.getBytes(UTF8));
        }
    }
}
