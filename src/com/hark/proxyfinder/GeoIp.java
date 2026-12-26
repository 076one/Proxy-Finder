package com.hark.proxyfinder;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Country lookup through ip-api.com batch (POST http://ip-api.com/batch, max 100 IPs per request).
 * Free tier: ~15 requests/minute. We space requests >= 4.2 s apart, honour X-Rl / X-Ttl, back off
 * on HTTP 429, and cache every answer on disk for 30 days.
 */
public class GeoIp {
    private static final long CACHE_MS = 30L * 24 * 3600 * 1000;
    private static final long MIN_GAP_MS = 4200;
    private static long lastRequest = 0;
    private static final int PAUSE_S = 15;
    /** true when the last fill() gave up because ip-api.com could not be reached */
    public boolean lastError = false;

    public interface Progress { void onGeo(int done, int total); }

    private final Context ctx;
    private final JSONObject cache;

    public GeoIp(Context ctx) {
        this.ctx = ctx.getApplicationContext();
        this.cache = Store.loadGeoCache(this.ctx);
    }

    public String cached(String ip) {
        String v = cache.optString(ip, null);
        if (v == null) return null;
        int bar = v.indexOf('|');
        if (bar < 0) return null;
        try {
            long t = Long.parseLong(v.substring(bar + 1));
            if (System.currentTimeMillis() - t > CACHE_MS) return null;
        } catch (Exception e) { return null; }
        return v.substring(0, bar);
    }

    /** Cached provider name; "" = looked up but unknown, null = never looked up. */
    private String cachedIsp(String ip) { return cached("isp:" + ip); }

    /** Fills country and ISP from cache, then looks up at most budget unknown IPs online. */
    public void fill(Collection<ProxyItem> items, int budget, boolean[] stop, Progress prog) {
        Set<String> unknown = new LinkedHashSet<>();
        for (ProxyItem p : items) {
            String c = cached(p.ip);
            if (p.country == null && c != null && c.length() == 2) p.country = c;
            String s = cachedIsp(p.ip);
            if (p.isp == null && s != null && s.length() > 0) p.isp = s;
            if ((p.country == null && c == null) || (p.isp == null && s == null)) unknown.add(p.ip);
        }
        lastError = false;
        if (budget <= 0 || unknown.isEmpty()) return;
        List<String> ips = new ArrayList<>(unknown);
        if (ips.size() > budget) ips = ips.subList(0, budget);
        Map<String, String> found = new HashMap<>();
        Map<String, String> foundIsp = new HashMap<>();
        int done = 0;
        boolean anyOk = false;
        for (int i = 0; i < ips.size() && !stop[0]; i += 100) {
            List<String> chunk = ips.subList(i, Math.min(ips.size(), i + 100));
            int tries = 0;
            boolean ok = false;
            while (tries++ < 3 && !stop[0]) {
                waitTurn(stop);
                int[] rl = new int[]{-1, -1, -1};
                try {
                    JSONArray req = new JSONArray();
                    for (String ip : chunk) {
                        JSONObject q = new JSONObject();
                        q.put("query", ip);
                        q.put("fields", "status,countryCode,isp,query");
                        req.put(q);
                    }
                    String body = Util.httpPost("http://ip-api.com/batch", req.toString(), 8000, rl);
                    JSONArray a = new JSONArray(body);
                    long now = System.currentTimeMillis();
                    synchronized (cache) {
                        for (int k = 0; k < a.length(); k++) {
                            JSONObject o = a.getJSONObject(k);
                            String ip = o.optString("query");
                            String cc = "success".equals(o.optString("status")) ? o.optString("countryCode", "") : "";
                            cache.put(ip, cc + "|" + now);
                            found.put(ip, cc);
                            String isp = o.optString("isp", "").replace('|', '/').trim();
                            cache.put("isp:" + ip, isp + "|" + now);
                            foundIsp.put(ip, isp);
                        }
                    }
                    ok = true; anyOk = true;
                    if (rl[0] == 0 && rl[1] > 0) sleep(Math.min(rl[1], PAUSE_S) * 1000L + 500, stop);
                    break;
                } catch (Exception e) {
                    // ip-api unreachable (e.g. no VPN) and nothing worked yet: give up at once
                    if (!anyOk) { lastError = true; break; }
                    // 429 or a hiccup: pause 15 s and retry
                    sleep(PAUSE_S * 1000L, stop);
                }
            }
            if (!ok && !anyOk) break;
            done += chunk.size();
            if (prog != null) prog.onGeo(done, ips.size());
        }
        synchronized (cache) { Store.saveGeoCache(ctx, cache); }
        for (ProxyItem p : items) {
            if (p.country == null) {
                String c = found.get(p.ip);
                if (c != null && c.length() == 2) p.country = c;
            }
            if (p.isp == null) {
                String s = foundIsp.get(p.ip);
                if (s != null && s.length() > 0) p.isp = s;
            }
        }
    }

    private static void waitTurn(boolean[] stop) {
        long wait;
        synchronized (GeoIp.class) {
            long now = System.currentTimeMillis();
            wait = lastRequest + MIN_GAP_MS - now;
            lastRequest = Math.max(now, lastRequest + MIN_GAP_MS);
        }
        if (wait > 0) sleep(wait, stop);
    }

    private static void sleep(long ms, boolean[] stop) {
        long end = System.currentTimeMillis() + ms;
        while (!stop[0] && System.currentTimeMillis() < end) {
            try { Thread.sleep(Math.min(250, Math.max(1, end - System.currentTimeMillis()))); } catch (InterruptedException e) { return; }
        }
    }

    /** Drops cache entries older than the cache window (keeps the file small). */
    public void prune() {
        synchronized (cache) {
            Iterator<String> it = cache.keys();
            List<String> old = new ArrayList<>();
            while (it.hasNext()) { String k = it.next(); if (cached(k) == null) old.add(k); }
            for (String k : old) cache.remove(k);
            Store.saveGeoCache(ctx, cache);
        }
    }
}
