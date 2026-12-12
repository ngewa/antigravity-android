package com.agy.termux;

import android.content.Context;
import android.util.Log;

import com.agy.runtime.RuntimePaths;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;

/**
 * Generates tiny {@code /system/bin/sh} wrappers (php, python, node, git, ...) in
 * {@code files/runtime/bin} that forward to Termux.
 *
 * PATH order in this app is {@code $PREFIX/bin:runtime/bin:...}, so:
 *  - a natively installed tool always wins over its shim;
 *  - the shim only answers when the tool is NOT installed natively;
 *  - we never overwrite or delete a file we did not generate (marker check).
 */
public final class TermuxShims {

    private static final String TAG = "TermuxShims";
    private static final String MARKER = "# AGY-TERMUX-SHIM v1";
    private static final Charset UTF8 = Charset.forName("UTF-8");

    private static final String TEMPLATE =
            "#!/system/bin/sh\n"
                    + MARKER + " (generated, do not edit): forwards @TOOL@ to Termux. No stdin, no streaming.\n"
                    + "BASE='@BASE@'\n"
                    + "T=\"${AGY_TERMUX_TIMEOUT:-120}\"\n"
                    + "ID=\"$$-$(date +%s)\"\n"
                    + "REQ=\"$BASE/req/$ID\"\n"
                    + "mkdir -p \"$REQ\" 2>/dev/null || { echo '@TOOL@: cannot create request dir' >&2; exit 126; }\n"
                    + "printf '%s' '@TOOL@' > \"$REQ/tool\"\n"
                    + "printf '%s' \"$PWD\" > \"$REQ/cwd\"\n"
                    + "printf '%s' \"$T\" > \"$REQ/timeout\"\n"
                    + "n=0\n"
                    + "for a in \"$@\"; do printf '%s' \"$a\" > \"$REQ/a$n\"; n=$((n+1)); done\n"
                    + "printf '%s' \"$n\" > \"$REQ/argc\"\n"
                    + "/system/bin/am broadcast --user 0 -n '@PKG@/com.agy.termux.TermuxShimReceiver' "
                    + "-a com.agy.ACTION_TERMUX_RUN --es id \"$ID\" >/dev/null 2>&1 "
                    + "|| { echo '@TOOL@: cannot reach the Termux bridge' >&2; rm -rf \"$REQ\"; exit 126; }\n"
                    + "i=0; max=$(( (T + 10) * 10 ))\n"
                    + "while [ ! -f \"$REQ/done\" ]; do\n"
                    + "  i=$((i+1))\n"
                    + "  if [ \"$i\" -gt \"$max\" ]; then echo '@TOOL@: termux bridge did not answer' >&2; rm -rf \"$REQ\"; exit 124; fi\n"
                    + "  sleep 0.1\n"
                    + "done\n"
                    + "cat \"$REQ/out\" 2>/dev/null\n"
                    + "cat \"$REQ/err\" >&2 2>/dev/null\n"
                    + "rc=$(cat \"$REQ/rc\" 2>/dev/null)\n"
                    + "rm -rf \"$REQ\"\n"
                    + "exit \"${rc:-126}\"\n";

    private TermuxShims() {
    }

    /** Idempotent. Call after toggling the setting and after bridges are (re)generated. */
    public static synchronized void sync(Context ctx) {
        sync(new RuntimePaths(ctx).getBinDir(), ctx);
    }

    public static synchronized void sync(File bin, Context ctx) {
        if (bin == null || ctx == null) return;
        boolean enabled = TermuxDetector.isEnabled(ctx);
        File nativeBin = new File(ctx.getFilesDir(), "usr/bin");
        File reqRoot = TermuxShimReceiver.requestRoot(ctx);

        if (enabled && !reqRoot.isDirectory() && !reqRoot.mkdirs() && !reqRoot.isDirectory()) {
            Log.w(TAG, "cannot create " + reqRoot);
            return;
        }
        if (!bin.isDirectory() && !bin.mkdirs() && !bin.isDirectory()) return;

        for (String tool : TermuxBridge.ALLOWED_TOOLS) {
            File target = new File(bin, tool);
            boolean ours = isOurShim(target);
            boolean nativeInstalled = new File(nativeBin, tool).exists();

            if (enabled && !nativeInstalled && (ours || !target.exists())) {
                String script = TEMPLATE
                        .replace("@TOOL@", tool)
                        .replace("@BASE@", new File(ctx.getFilesDir(), ".agy-termux").getAbsolutePath())
                        .replace("@PKG@", ctx.getPackageName());
                writeExecutable(target, script);
            } else if (ours) {
                // disabled, or a native install now exists: step aside
                //noinspection ResultOfMethodCallIgnored
                target.delete();
            }
        }
    }

    private static boolean isOurShim(File f) {
        if (!f.isFile()) return false;
        byte[] buf = new byte[160];
        try (InputStream in = new FileInputStream(f)) {
            int n = in.read(buf);
            return n > 0 && new String(buf, 0, n, UTF8).contains(MARKER);
        } catch (IOException e) {
            return false;
        }
    }

    private static void writeExecutable(File f, String content) {
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(content.getBytes(UTF8));
        } catch (IOException e) {
            Log.w(TAG, "cannot write shim " + f + ": " + e.getMessage());
            return;
        }
        //noinspection ResultOfMethodCallIgnored
        f.setReadable(true, false);
        //noinspection ResultOfMethodCallIgnored
        f.setExecutable(true, false);
    }
}
