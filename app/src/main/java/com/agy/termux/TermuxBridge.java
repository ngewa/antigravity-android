package com.agy.termux;

import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;

import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Runs one command inside Termux through its RUN_COMMAND service.
 *
 * Contract (MVP):
 *  - structured executable + argument array, never a shell string;
 *  - background mode: result arrives once, after the process exits (NO streaming, NO stdin);
 *  - hard timeout, after which the caller gets exit code 124 (the Termux process is not killed;
 *    RUN_COMMAND has no cancel API).
 */
public final class TermuxBridge {

    static final String SERVICE_CLASS = "com.termux.app.RunCommandService";
    static final String ACTION_RUN = "com.termux.RUN_COMMAND";
    static final String EXTRA_PATH = "com.termux.RUN_COMMAND_PATH";
    static final String EXTRA_ARGS = "com.termux.RUN_COMMAND_ARGUMENTS";
    static final String EXTRA_WORKDIR = "com.termux.RUN_COMMAND_WORKDIR";
    static final String EXTRA_BACKGROUND = "com.termux.RUN_COMMAND_BACKGROUND";
    static final String EXTRA_PENDING = "com.termux.RUN_COMMAND_PENDING_INTENT";
    /** Result bundle extra and its keys, as sent back by Termux. */
    static final String RESULT_BUNDLE = "result";

    /** Extra on our own result intent, correlates the Termux callback with the waiting caller. */
    static final String EXTRA_CALL_ID = "agy.call_id";

    public static final int RC_TIMEOUT = 124;
    public static final int RC_UNUSABLE = 126;
    public static final int RC_NOT_FOUND = 127;

    public static final class Result {
        public final int exitCode;
        public final String stdout;
        public final String stderr;

        Result(int exitCode, String stdout, String stderr) {
            this.exitCode = exitCode;
            this.stdout = stdout == null ? "" : stdout;
            this.stderr = stderr == null ? "" : stderr;
        }
    }

    private static final class Pending {
        final CountDownLatch latch = new CountDownLatch(1);
        volatile Result result;
    }

    private static final ConcurrentHashMap<String, Pending> PENDING = new ConcurrentHashMap<>();
    private static final AtomicInteger SEQ = new AtomicInteger();

    private TermuxBridge() {
    }

    /** Only these tools may be forwarded. The shim list and the receiver both use it. */
    public static final String[] ALLOWED_TOOLS = {
            "php", "python", "python3", "pip", "pip3", "node", "npm", "npx", "git"
    };

    public static boolean isAllowedTool(String name) {
        for (String t : ALLOWED_TOOLS) {
            if (t.equals(name)) return true;
        }
        return false;
    }

    /**
     * Blocking call; never run on the main thread.
     *
     * @param cwd shared-storage directory or null for Termux's $HOME
     */
    public static Result run(Context ctx, String tool, List<String> args, String cwd, long timeoutMs) {
        Context app = ctx.getApplicationContext();
        if (!TermuxDetector.isEnabled(app)) {
            return new Result(RC_UNUSABLE, "", "termux bridge is disabled\n");
        }
        if (!isAllowedTool(tool)) {
            return new Result(RC_UNUSABLE, "", "tool not allowed: " + tool + "\n");
        }
        TermuxDetector.State st = TermuxDetector.detect(app);
        if (st != TermuxDetector.State.READY) {
            return new Result(RC_UNUSABLE, "", TermuxDetector.hint(st) + "\n");
        }

        String callId = Long.toString(System.nanoTime(), 36) + "-" + SEQ.incrementAndGet();
        Pending p = new Pending();
        PENDING.put(callId, p);
        try {
            String termuxPkg = TermuxDetector.termuxPackage(app);

            Intent cb = new Intent(app, TermuxResultReceiver.class);
            cb.setData(Uri.parse("agy-termux://call/" + callId)); // makes the PendingIntent unique
            cb.putExtra(EXTRA_CALL_ID, callId);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 31) flags |= 0x02000000; // FLAG_MUTABLE: Termux adds the result extras
            PendingIntent pi = PendingIntent.getBroadcast(app, SEQ.get(), cb, flags);

            Intent i = new Intent(ACTION_RUN);
            i.setComponent(new ComponentName(termuxPkg, SERVICE_CLASS));
            i.putExtra(EXTRA_PATH, TermuxDetector.termuxBinDir(app) + tool);
            i.putExtra(EXTRA_ARGS, args.toArray(new String[0]));
            if (cwd != null) i.putExtra(EXTRA_WORKDIR, cwd);
            i.putExtra(EXTRA_BACKGROUND, true);
            i.putExtra(EXTRA_PENDING, pi);

            try {
                if (Build.VERSION.SDK_INT >= 26) app.startForegroundService(i);
                else app.startService(i);
            } catch (SecurityException e) {
                return new Result(RC_UNUSABLE, "",
                        "Termux refused the call (permission / allow-external-apps): " + e.getMessage() + "\n");
            } catch (IllegalStateException e) {
                return new Result(RC_UNUSABLE, "",
                        "Android blocked starting Termux from the background: " + e.getMessage() + "\n");
            }

            try {
                if (!p.latch.await(timeoutMs, TimeUnit.MILLISECONDS)) {
                    return new Result(RC_TIMEOUT, "", "termux bridge timeout after " + timeoutMs + " ms\n");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return new Result(RC_TIMEOUT, "", "interrupted\n");
            }
            return p.result;
        } finally {
            PENDING.remove(callId);
        }
    }

    /** Called by {@link TermuxResultReceiver} with the intent Termux sent back. */
    static void deliver(Intent intent) {
        String callId = intent.getStringExtra(EXTRA_CALL_ID);
        Pending p = callId == null ? null : PENDING.get(callId);
        if (p == null) return; // late result after timeout: drop

        Bundle r = intent.getBundleExtra(RESULT_BUNDLE);
        if (r == null) {
            p.result = new Result(RC_UNUSABLE, "", "empty result from Termux\n");
        } else {
            String errmsg = r.getString("errmsg");
            if (errmsg != null && !errmsg.isEmpty()) {
                p.result = new Result(RC_NOT_FOUND, "", errmsg + "\n");
            } else {
                String out = r.getString("stdout", "");
                String err = r.getString("stderr", "");
                int origOut = r.getInt("stdout_original_length", -1);
                if (origOut > 0 && out != null && origOut > out.length()) {
                    err += "\n[agy-termux] stdout truncated by Termux (" + out.length() + "/" + origOut + " chars)\n";
                }
                p.result = new Result(r.getInt("exitCode", 0), out, err);
            }
        }
        p.latch.countDown();
    }
}
