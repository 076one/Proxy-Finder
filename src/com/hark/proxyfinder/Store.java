package com.hark.proxyfinder;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Settings (SharedPreferences) and persisted results (files/results.json). */
public final class Store {
    private Store() {}

    public static final int DEF_TIMEOUT_S = 6, DEF_THREADS = 64, DEF_MAX_TEST = 5000, DEF_GEO_BUDGET = 1000;

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("pf", Context.MODE_PRIVATE); }

    public static int timeoutS(Context c) { return prefs(c).getInt("timeout", DEF_TIMEOUT_S); }
    public static int threads(Context c) { return prefs(c).getInt("threads", DEF_THREADS); }
    public static int maxTest(Context c) { return prefs(c).getInt("maxTest", DEF_MAX_TEST); }
    public static int geoBudget(Context c) { return prefs(c).getInt("geoBudget", DEF_GEO_BUDGET); }
    public static boolean withScheme(Context c) { return prefs(c).getBoolean("scheme", false); }
    public static boolean filterIranServer(Context c) { return prefs(c).getBoolean("fIran", false); }
    public static boolean filterLiveTest(Context c) { return prefs(c).getBoolean("fLive", true); }
    public static boolean chipAlive(Context c) { return prefs(c).getBoolean("cAlive", false); }
    public static boolean chipIran(Context c) { return prefs(c).getBoolean("cIran", false); }
    public static boolean chipGreen(Context c) { return prefs(c).getBoolean("cGreen", false); }
    public static int tab(Context c) { return prefs(c).getInt("tab", 0); }

    public static void putInt(Context c, String k, int v) { prefs(c).edit().putInt(k, v).apply(); }
    public static void putBool(Context c, String k, boolean v) { prefs(c).edit().putBoolean(k, v).apply(); }

    /** Names of built-in sources whose enabled state differs from the asset default. */
    public static Set<String> disabledSources(Context c) {
        return new HashSet<>(prefs(c).getStringSet("srcFlip", Collections.<String>emptySet()));
    }

    public static void setSourceFlipped(Context c, String name, boolean flipped) {
        Set<String> s = disabledSources(c);
        if (flipped) s.add(name); else s.remove(name);
        prefs(c).edit().putStringSet("srcFlip", s).apply();
    }

    /** Lines "proto|url". */
    public static List<String> customSources(Context c) {
        List<String> out = new ArrayList<>();
        String raw = prefs(c).getString("custom", "");
        for (String l : raw.split("\n")) if (l.trim().length() > 0) out.add(l.trim());
        return out;
    }

    public static void setCustomSources(Context c, List<String> lines) {
        StringBuilder b = new StringBuilder();
        for (String l : lines) b.append(l).append('\n');
        prefs(c).edit().putString("custom", b.toString()).apply();
    }

    // ---- results ----

    public static synchronized void saveResults(Context c, List<ProxyItem> items) {
        try {
            JSONArray a = new JSONArray();
            for (ProxyItem p : items) a.put(p.toJson());
            File tmp = new File(c.getFilesDir(), "results.json.tmp");
            FileOutputStream fo = new FileOutputStream(tmp);
            fo.write(a.toString().getBytes("UTF-8"));
            fo.close();
            tmp.renameTo(new File(c.getFilesDir(), "results.json"));
        } catch (Exception ignored) {}
    }

    public static synchronized List<ProxyItem> loadResults(Context c) {
        List<ProxyItem> out = new ArrayList<>();
        try {
            File f = new File(c.getFilesDir(), "results.json");
            if (!f.exists()) return out;
            JSONArray a = new JSONArray(Util.readCapped(new FileInputStream(f), 50_000_000));
            for (int i = 0; i < a.length(); i++) out.add(ProxyItem.fromJson(a.getJSONObject(i)));
        } catch (Exception ignored) {}
        return out;
    }

    // ---- GeoIP cache: ip -> "CC|epochMs" ----

    public static synchronized JSONObject loadGeoCache(Context c) {
        try {
            File f = new File(c.getFilesDir(), "geo.json");
            if (f.exists()) return new JSONObject(Util.readCapped(new FileInputStream(f), 20_000_000));
        } catch (Exception ignored) {}
        return new JSONObject();
    }

    public static synchronized void saveGeoCache(Context c, JSONObject o) {
        try {
            FileOutputStream fo = new FileOutputStream(new File(c.getFilesDir(), "geo.json"));
            fo.write(o.toString().getBytes("UTF-8"));
            fo.close();
        } catch (Exception ignored) {}
    }
}
