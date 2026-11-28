package com.hark.proxyfinder;

import android.content.Context;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;

/** Offline check: is this IPv4 address in an Iranian range (RIPE delegated stats, bundled)? */
public final class IranIp {
    private static long[] starts, ends;

    private static synchronized void load(Context c) {
        if (starts != null) return;
        List<long[]> r = new ArrayList<>();
        try {
            BufferedReader br = new BufferedReader(new InputStreamReader(c.getAssets().open("ir_ranges.txt"), "UTF-8"));
            String l;
            while ((l = br.readLine()) != null) {
                l = l.trim();
                if (l.isEmpty() || l.startsWith("#")) continue;
                int sp = l.indexOf(' ');
                if (sp < 0) continue;
                long s = Long.parseLong(l.substring(0, sp));
                long n = Long.parseLong(l.substring(sp + 1).trim());
                r.add(new long[]{s, s + n - 1});
            }
            br.close();
        } catch (Exception e) { /* empty list */ }
        starts = new long[r.size()];
        ends = new long[r.size()];
        for (int i = 0; i < r.size(); i++) { starts[i] = r.get(i)[0]; ends[i] = r.get(i)[1]; }
    }

    static long toLong(String ip) {
        String[] p = ip.split("\\.");
        if (p.length != 4) return -1;
        long v = 0;
        try {
            for (String s : p) {
                int b = Integer.parseInt(s);
                if (b < 0 || b > 255) return -1;
                v = (v << 8) | b;
            }
        } catch (Exception e) { return -1; }
        return v;
    }

    public static boolean isIran(Context c, String ip) {
        load(c);
        long v = toLong(ip);
        if (v < 0 || starts.length == 0) return false;
        int lo = 0, hi = starts.length - 1, f = -1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (starts[mid] <= v) { f = mid; lo = mid + 1; } else hi = mid - 1;
        }
        return f >= 0 && v <= ends[f];
    }

    /** Tags every proxy without a country whose IP is in an Iranian range. Returns how many were tagged. */
    public static int tag(Context c, List<ProxyItem> items) {
        int n = 0;
        for (ProxyItem p : items) {
            if (p.country == null && isIran(c, p.ip)) { p.country = "IR"; n++; }
        }
        return n;
    }
}
