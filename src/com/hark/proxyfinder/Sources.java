package com.hark.proxyfinder;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Proxy sources: built-in list from assets/sources.json plus user-added plain-text URLs. */
public class Sources {

    public static class Source {
        public String name, url, protocol, format, country, note;
        public boolean enabled, custom;

        /** Does this source carry proxies of protocol p? */
        public boolean serves(String p) { return "mixed".equals(protocol) || p.equals(protocol); }
    }

    public interface Progress { void onSource(int done, int total, String name, int found); }

    private static final Pattern IP_PORT = Pattern.compile(
            "(?<![0-9.])((?:\\d{1,3}\\.){3}\\d{1,3})(?:\\s*:\\s*|</td>\\s*<td[^>]*>\\s*)(\\d{2,5})(?![0-9])");
    private static final Pattern SCHEME_LINE = Pattern.compile(
            "(https?|socks4a?|socks5h?)://((?:\\d{1,3}\\.){3}\\d{1,3}):(\\d{2,5})", Pattern.CASE_INSENSITIVE);

    public static List<Source> loadAll(Context ctx) {
        List<Source> out = new ArrayList<>();
        Set<String> disabled = Store.disabledSources(ctx);
        try {
            InputStream in = ctx.getAssets().open("sources.json");
            JSONArray a = new JSONObject(Util.readCapped(in, 1_000_000)).getJSONArray("sources");
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Source s = new Source();
                s.name = o.getString("name");
                s.url = o.getString("url");
                s.protocol = o.optString("protocol", "http");
                s.format = o.optString("format", "txt");
                s.country = o.has("country") ? o.getString("country") : null;
                s.note = o.has("note") ? o.getString("note") : null;
                boolean def = o.optBoolean("enabled", true);
                // a source's state is stored only when the user flips it away from its default
                s.enabled = disabled.contains(s.name) ? !def : def;
                out.add(s);
            }
        } catch (Exception e) {
            // a broken asset should not crash the app; custom sources still load
        }
        for (String line : Store.customSources(ctx)) {
            int bar = line.indexOf('|');
            if (bar <= 0) continue;
            Source s = new Source();
            s.protocol = line.substring(0, bar);
            s.url = line.substring(bar + 1);
            s.name = "Custom: " + s.url;
            s.format = "txt";
            s.enabled = true;
            s.custom = true;
            out.add(s);
        }
        return out;
    }

    /** raw.githubusercontent.com is filtered on some networks; jsDelivr mirrors the same files. */
    static String jsdelivrMirror(String url) {
        String pre = "https://raw.githubusercontent.com/";
        if (!url.startsWith(pre)) return null;
        String[] p = url.substring(pre.length()).split("/", 4);
        if (p.length < 4) return null;
        return "https://cdn.jsdelivr.net/gh/" + p[0] + "/" + p[1] + "@" + p[2] + "/" + p[3];
    }

    /**
     * Fetches every enabled source that serves one of protos, in parallel. Returns unique proxies
     * keyed by proto://ip:port. stopFlag[0] aborts.
     */
    public static Map<String, ProxyItem> collect(Context ctx, final Set<String> protos, final boolean[] stopFlag,
                                                 final Progress prog, final List<String> log) {
        final List<Source> todo = new ArrayList<>();
        for (Source s : loadAll(ctx)) {
            if (!s.enabled) continue;
            for (String p : protos) if (s.serves(p)) { todo.add(s); break; }
        }
        final Map<String, ProxyItem> all = Collections.synchronizedMap(new LinkedHashMap<String, ProxyItem>());
        final AtomicInteger done = new AtomicInteger();
        ExecutorService ex = Executors.newFixedThreadPool(8);
        for (final Source s : todo) {
            ex.execute(new Runnable() {
                public void run() {
                    int found = 0;
                    if (!stopFlag[0]) {
                        String body = null;
                        String err = null;
                        try {
                            body = Util.httpGet(s.url, 15000, 4_000_000);
                        } catch (Exception e) {
                            err = e.getMessage();
                            String m = jsdelivrMirror(s.url);
                            if (m != null) {
                                try { body = Util.httpGet(m, 15000, 4_000_000); err = null; } catch (Exception e2) { err = err + " / mirror: " + e2.getMessage(); }
                            }
                        }
                        if (body != null) {
                            List<ProxyItem> items = parse(s, body, protos);
                            found = items.size();
                            synchronized (all) {
                                for (ProxyItem p : items) {
                                    ProxyItem old = all.get(p.key());
                                    if (old == null) all.put(p.key(), p);
                                    else {
                                        old.sources++;
                                        if (old.country == null && p.country != null) { old.country = p.country; old.countryFromSource = true; }
                                    }
                                }
                            }
                        }
                        if (log != null) synchronized (log) {
                            log.add(err == null ? String.format(Locale.US, "%s: %d", s.name, found) : s.name + ": failed (" + err + ")");
                        }
                    }
                    if (prog != null) prog.onSource(done.incrementAndGet(), todo.size(), s.name, found);
                }
            });
        }
        ex.shutdown();
        try { ex.awaitTermination(3, TimeUnit.MINUTES); } catch (InterruptedException ignored) {}
        ex.shutdownNow();
        return all;
    }

    static String normProto(String p) {
        p = p.toLowerCase(Locale.US);
        if (p.startsWith("socks4")) return "socks4";
        if (p.startsWith("socks5")) return "socks5";
        if (p.equals("https")) return "https";
        if (p.equals("http")) return "http";
        return null;
    }

    static List<ProxyItem> parse(Source s, String body, Set<String> protos) {
        List<ProxyItem> out = new ArrayList<>();
        try {
            if ("geonode".equals(s.format)) {
                JSONArray a = new JSONObject(body).getJSONArray("data");
                for (int i = 0; i < a.length(); i++) {
                    JSONObject o = a.getJSONObject(i);
                    JSONArray ps = o.optJSONArray("protocols");
                    if (ps == null) continue;
                    for (int j = 0; j < ps.length(); j++) {
                        String p = normProto(ps.optString(j));
                        if (p == null || !protos.contains(p)) continue;
                        if (!"mixed".equals(s.protocol) && !p.equals(s.protocol)) continue;
                        add(out, o.optString("ip"), o.optString("port"), p, o.optString("country", null), s);
                    }
                }
                return out;
            }
            if ("proxyscrape_json".equals(s.format)) {
                JSONArray a = new JSONObject(body).getJSONArray("proxies");
                for (int i = 0; i < a.length(); i++) {
                    JSONObject o = a.getJSONObject(i);
                    String p = normProto(o.optString("protocol"));
                    if (p == null || !protos.contains(p)) continue;
                    JSONObject g = o.optJSONObject("ip_data");
                    String cc = g != null ? g.optString("countryCode", null) : null;
                    add(out, o.optString("ip"), String.valueOf(o.optInt("port")), p, cc, s);
                }
                return out;
            }
        } catch (Exception e) {
            // fall through to the plain regex below: a changed API format still yields something
        }
        if ("txt_scheme".equals(s.format)) {
            Matcher m = SCHEME_LINE.matcher(body);
            boolean any = false;
            while (m.find()) {
                any = true;
                String p = normProto(m.group(1));
                if (p == null || !protos.contains(p)) continue;
                if (!"mixed".equals(s.protocol) && !p.equals(s.protocol)) continue;
                add(out, m.group(2), m.group(3), p, null, s);
            }
            if (any) return out;
        }
        if ("mixed".equals(s.protocol)) return out; // unknown protocol per line: don't guess
        if (!protos.contains(s.protocol)) return out;
        // plain ip:port per line (also matches "ip:port:Country" and HTML <td>ip</td><td>port</td>)
        for (String line : body.split("\n")) {
            Matcher m = IP_PORT.matcher(line);
            while (m.find()) {
                String cc = null;
                String rest = line.substring(m.end()).trim().toLowerCase(Locale.US);
                if (rest.startsWith(":iran")) cc = "IR";
                add(out, m.group(1), m.group(2), s.protocol, cc, s);
            }
        }
        return out;
    }

    private static void add(List<ProxyItem> out, String ip, String port, String proto, String cc, Source s) {
        if (ip == null || !Util.validIp(ip)) return;
        int pt = Util.parseIntSafe(port, -1, -1, 70000);
        if (pt < 1 || pt > 65535) return;
        ProxyItem p = new ProxyItem(ip, pt, proto);
        if (cc == null || cc.length() != 2) cc = s.country;
        if (cc != null && cc.length() == 2) { p.country = cc.toUpperCase(Locale.US); p.countryFromSource = true; }
        out.add(p);
    }
}
