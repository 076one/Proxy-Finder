package com.hark.proxyfinder;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;

public final class Util {
    private Util() {}

    public static final String UA = "Mozilla/5.0 (Linux; Android 10) ProxyFinder/0.2.2";
    public static final String[] PROTOS = {"http", "https", "socks4", "socks5"};

    /** Persian (U+06F0..) and Arabic-Indic (U+0660..) digits to ASCII, drops anything else that is not 0-9. */
    public static String normalizeDigits(String s) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= '\u06F0' && c <= '\u06F9') b.append((char) ('0' + (c - '\u06F0')));
            else if (c >= '\u0660' && c <= '\u0669') b.append((char) ('0' + (c - '\u0660')));
            else if (c >= '0' && c <= '9') b.append(c);
        }
        return b.toString();
    }

    public static int parseIntSafe(String s, int def, int min, int max) {
        try {
            int v = Integer.parseInt(normalizeDigits(s));
            return Math.max(min, Math.min(max, v));
        } catch (Exception e) {
            return def;
        }
    }

    /** Regional-indicator flag emoji for an ISO-2 code; empty when unknown. */
    public static String flag(String cc) {
        if (cc == null || cc.length() != 2) return "";
        String u = cc.toUpperCase(Locale.US);
        char a = u.charAt(0), b = u.charAt(1);
        if (a < 'A' || a > 'Z' || b < 'A' || b > 'Z') return "";
        return new String(Character.toChars(0x1F1E6 + (a - 'A'))) + new String(Character.toChars(0x1F1E6 + (b - 'A')));
    }

    public static boolean validIp(String ip) {
        String[] p = ip.split("\\.");
        if (p.length != 4) return false;
        for (String s : p) {
            if (s.isEmpty() || s.length() > 3) return false;
            int v;
            try { v = Integer.parseInt(s); } catch (Exception e) { return false; }
            if (v < 0 || v > 255) return false;
        }
        return !ip.startsWith("0.") && !ip.startsWith("127.") && !ip.startsWith("10.") && !ip.startsWith("192.168.");
    }

    /** GET with a size cap. Throws on HTTP errors. */
    public static String httpGet(String url, int timeoutMs, int maxBytes) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setConnectTimeout(timeoutMs);
            c.setReadTimeout(timeoutMs);
            c.setInstanceFollowRedirects(true);
            c.setRequestProperty("User-Agent", UA);
            c.setRequestProperty("Accept", "*/*");
            int code = c.getResponseCode();
            if (code != 200) throw new Exception("HTTP " + code);
            return readCapped(c.getInputStream(), maxBytes);
        } finally {
            c.disconnect();
        }
    }

    public static String httpPost(String url, String body, int timeoutMs, int[] rlOut) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setConnectTimeout(timeoutMs);
            c.setReadTimeout(timeoutMs);
            c.setDoOutput(true);
            c.setRequestMethod("POST");
            c.setRequestProperty("User-Agent", UA);
            c.setRequestProperty("Content-Type", "application/json");
            OutputStream os = c.getOutputStream();
            os.write(body.getBytes("UTF-8"));
            os.close();
            int code = c.getResponseCode();
            if (rlOut != null) {
                rlOut[0] = parseIntSafe(c.getHeaderField("X-Rl"), -1, -1, 100000);
                rlOut[1] = parseIntSafe(c.getHeaderField("X-Ttl"), -1, -1, 100000);
                rlOut[2] = code;
            }
            if (code != 200) throw new Exception("HTTP " + code);
            return readCapped(c.getInputStream(), 2_000_000);
        } finally {
            c.disconnect();
        }
    }

    public static String readCapped(InputStream in, int max) throws Exception {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        try {
            while ((n = in.read(buf)) > 0) {
                bo.write(buf, 0, n);
                if (bo.size() >= max) break;
            }
        } finally {
            in.close();
        }
        return bo.toString("UTF-8");
    }

    public static String ago(long t) {
        if (t <= 0) return "never";
        long s = (System.currentTimeMillis() - t) / 1000;
        if (s < 60) return String.format(Locale.US, "%ds ago", Math.max(0, s));
        if (s < 3600) return String.format(Locale.US, "%dm ago", s / 60);
        if (s < 86400) return String.format(Locale.US, "%dh ago", s / 3600);
        return String.format(Locale.US, "%dd ago", s / 86400);
    }
}
