package com.agy.termux;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;

/**
 * Detects whether Termux is installed and whether this app may call its
 * RUN_COMMAND service. The integration is strictly opt-in: {@link #isEnabled}
 * defaults to false and nothing in this package runs until the user flips it.
 */
public final class TermuxDetector {

    public static final String DEFAULT_PACKAGE = "com.termux";
    public static final String PERMISSION_RUN_COMMAND = "com.termux.permission.RUN_COMMAND";

    private static final String PREFS = "agy_termux_bridge";
    private static final String KEY_ENABLED = "enabled";
    private static final String KEY_PACKAGE = "package";

    public enum State {
        /** Termux package not found. */
        NOT_INSTALLED,
        /** Installed, but this app has not been granted RUN_COMMAND. */
        PERMISSION_MISSING,
        /** Installed and permission granted. allow-external-apps is still unverifiable from here. */
        READY
    }

    private TermuxDetector() {
    }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static boolean isEnabled(Context c) {
        return prefs(c).getBoolean(KEY_ENABLED, false);
    }

    public static void setEnabled(Context c, boolean enabled) {
        prefs(c).edit().putBoolean(KEY_ENABLED, enabled).apply();
        TermuxShims.sync(c);
    }

    /** Package of the Termux build to talk to (forks such as TermuxMod may differ). */
    public static String termuxPackage(Context c) {
        String p = prefs(c).getString(KEY_PACKAGE, DEFAULT_PACKAGE);
        return (p == null || p.isEmpty()) ? DEFAULT_PACKAGE : p;
    }

    public static void setTermuxPackage(Context c, String pkg) {
        prefs(c).edit().putString(KEY_PACKAGE, pkg).apply();
    }

    /** Absolute path of Termux's $PREFIX/bin; only valid as an argument to RUN_COMMAND. */
    public static String termuxBinDir(Context c) {
        return "/data/data/" + termuxPackage(c) + "/files/usr/bin/";
    }

    public static String termuxVersion(Context c) {
        try {
            PackageInfo pi = c.getPackageManager().getPackageInfo(termuxPackage(c), 0);
            return pi.versionName;
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
    }

    public static boolean hasRunCommandPermission(Context c) {
        return c.checkCallingOrSelfPermission(PERMISSION_RUN_COMMAND)
                == PackageManager.PERMISSION_GRANTED;
    }

    public static State detect(Context c) {
        if (termuxVersion(c) == null) return State.NOT_INSTALLED;
        if (!hasRunCommandPermission(c)) return State.PERMISSION_MISSING;
        return State.READY;
    }

    /** Runtime-permission prompt (dangerous-level permission declared by Termux). */
    public static void requestRunCommandPermission(Activity a, int requestCode) {
        if (Build.VERSION.SDK_INT >= 23) {
            a.requestPermissions(new String[]{PERMISSION_RUN_COMMAND}, requestCode);
        }
    }

    /** Human-readable setup hint for the settings screen. */
    public static String hint(State s) {
        switch (s) {
            case NOT_INSTALLED:
                return "Termux is not installed. Antigravity keeps using its own runtime.";
            case PERMISSION_MISSING:
                return "Grant \"Run commands in Termux environment\" to Antigravity in app permissions.";
            default:
                return "In Termux run: mkdir -p ~/.termux && echo 'allow-external-apps=true' >> "
                        + "~/.termux/termux.properties, then restart Termux. "
                        + "Projects must live in shared storage (run termux-setup-storage once).";
        }
    }
}
