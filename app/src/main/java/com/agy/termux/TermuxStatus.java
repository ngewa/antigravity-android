package com.agy.termux;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;

/** Builds the JSON the Settings -> Termux section renders. Read-only, no side effects. */
public final class TermuxStatus {

    private TermuxStatus() {
    }

    public static String json(Context ctx) {
        JSONObject o = new JSONObject();
        try {
            TermuxDetector.State st = TermuxDetector.detect(ctx);
            o.put("enabled", TermuxDetector.isEnabled(ctx));
            o.put("state", st.name());
            o.put("package", TermuxDetector.termuxPackage(ctx));
            String v = TermuxDetector.termuxVersion(ctx);
            o.put("version", v == null ? "" : v);
            o.put("hint", TermuxDetector.hint(st));

            File nativeBin = new File(ctx.getFilesDir(), "usr/bin");
            File rbin = new com.agy.runtime.RuntimePaths(ctx).getBinDir();
            JSONArray tools = new JSONArray();
            for (String t : TermuxBridge.ALLOWED_TOOLS) {
                String where;
                if (new File(nativeBin, t).exists()) {
                    where = "native";
                } else if (new File(rbin, t).exists()) {
                    where = "termux"; // only our shim can be here for these names
                } else {
                    where = "missing";
                }
                JSONObject row = new JSONObject();
                row.put("name", t);
                row.put("source", where);
                tools.put(row);
            }
            o.put("tools", tools);
        } catch (JSONException e) {
            return "{\"enabled\":false,\"state\":\"NOT_INSTALLED\",\"tools\":[]}";
        }
        return o.toString();
    }
}
