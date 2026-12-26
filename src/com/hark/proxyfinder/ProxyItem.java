package com.hark.proxyfinder;

import org.json.JSONException;
import org.json.JSONObject;

/** One proxy candidate / result. Protocol is one of http, https, socks4, socks5. */
public class ProxyItem {
    public static final int UNTESTED = 0, ALIVE = 1, DEAD = 2;

    public final String ip;
    public final int port;
    public final String proto;
    public String country;      // ISO-2, or null when unknown
    public boolean countryFromSource;
    public String isp;          // provider of the proxy server, or null when unknown
    public int sources = 1;     // how many lists carried it (used to test the most-listed first)
    public int status = UNTESTED;
    public long latencyMs = -1;
    public long checkedAt = 0;  // epoch ms of the last live test
    public String error;
    public boolean tlsProxy;    // https entry that needs TLS to the proxy itself

    public ProxyItem(String ip, int port, String proto) {
        this.ip = ip;
        this.port = port;
        this.proto = proto;
    }

    public String key() { return proto + "://" + ip + ":" + port; }

    public String hostPort() { return ip + ":" + port; }

    /** URL scheme a client should use: a tested https entry that is a plain proxy with CONNECT is http://. */
    public String scheme() {
        if ("https".equals(proto) && status == ALIVE && !tlsProxy) return "http";
        return proto;
    }

    public String format(boolean withScheme) { return withScheme ? scheme() + "://" + hostPort() : hostPort(); }

    public boolean isIran() { return "IR".equals(country); }

    public JSONObject toJson() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("ip", ip); o.put("port", port); o.put("p", proto);
        if (country != null) o.put("c", country);
        if (isp != null) o.put("i", isp);
        o.put("s", status); o.put("l", latencyMs); o.put("t", checkedAt); o.put("n", sources);
        if (tlsProxy) o.put("tls", true);
        return o;
    }

    public static ProxyItem fromJson(JSONObject o) {
        ProxyItem p = new ProxyItem(o.optString("ip"), o.optInt("port"), o.optString("p"));
        p.country = o.has("c") ? o.optString("c") : null;
        p.isp = o.has("i") ? o.optString("i") : null;
        p.status = o.optInt("s"); p.latencyMs = o.optLong("l", -1); p.checkedAt = o.optLong("t"); p.sources = o.optInt("n", 1);
        p.tlsProxy = o.optBoolean("tls");
        return p;
    }
}
