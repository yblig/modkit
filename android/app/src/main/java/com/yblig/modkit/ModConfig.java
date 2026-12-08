package com.yblig.modkit;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Locale;
import java.util.Set;

/** Shared config written by the UI (JSON) and read by the services. */
public final class ModConfig {
    static final String PREFS = "modkit";
    private static JSONObject cache;

    private ModConfig() {}

    static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static synchronized JSONObject get(Context c) {
        if (cache == null) {
            try { cache = new JSONObject(prefs(c).getString("config", "{}")); }
            catch (Exception e) { cache = new JSONObject(); }
        }
        return cache;
    }

    static synchronized void set(Context c, String json) {
        try { cache = new JSONObject(json); } catch (Exception e) { return; }
        prefs(c).edit().putString("config", json).apply();
    }

    static JSONObject global(Context c) {
        JSONObject g = get(c).optJSONObject("global");
        return g != null ? g : new JSONObject();
    }

    /** Per-app mods, or null when the app has none. */
    static JSONObject app(Context c, String pkg) {
        if (pkg == null) return null;
        JSONObject a = get(c).optJSONObject("apps");
        if (a == null) return null;
        JSONObject o = a.optJSONObject(pkg);
        if (o == null || o.length() == 0) return null;
        return o;
    }

    static Set<String> appsWith(Context c, String key) {
        Set<String> out = new HashSet<>();
        JSONObject a = get(c).optJSONObject("apps");
        if (a == null) return out;
        Iterator<String> it = a.keys();
        while (it.hasNext()) {
            String pkg = it.next();
            JSONObject o = a.optJSONObject(pkg);
            if (o != null && isOn(o, key)) out.add(pkg);
        }
        return out;
    }

    static boolean isOn(JSONObject o, String key) {
        if (o == null || !o.has(key)) return false;
        Object v = o.opt(key);
        if (v instanceof Boolean) return (Boolean) v;
        if (v instanceof Number) return true;
        if (v instanceof String) return ((String) v).length() > 0;
        return v != null && v != JSONObject.NULL;
    }

    static boolean gOn(Context c, String key) { return isOn(global(c), key); }

    static String today() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
    }

    // ---------- notification log ----------
    static synchronized void logNotif(Context c, String pkg, String title, String text) {
        try {
            JSONArray arr = new JSONArray(prefs(c).getString("notiflog", "[]"));
            JSONObject o = new JSONObject();
            o.put("pkg", pkg); o.put("title", title); o.put("text", text); o.put("t", System.currentTimeMillis());
            JSONArray out = new JSONArray();
            out.put(o);
            for (int i = 0; i < arr.length() && i < 399; i++) out.put(arr.get(i));
            prefs(c).edit().putString("notiflog", out.toString()).apply();
        } catch (Exception ignored) {}
    }

    static String notifLog(Context c) { return prefs(c).getString("notiflog", "[]"); }

    static void clearNotifLog(Context c) { prefs(c).edit().putString("notiflog", "[]").apply(); }
}
