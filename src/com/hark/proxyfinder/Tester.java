package com.hark.proxyfinder;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import java.security.SecureRandom;
import java.security.cert.X509Certificate;

import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * Live test run from the phone. Each proxy must carry a real request:
 *  http   - GET http://www.gstatic.com/generate_204 through the proxy, expect 204
 *  https  - CONNECT www.gstatic.com:443, TLS handshake + hostname check, GET /generate_204, expect 204;
 *           tried both with TLS to the proxy itself (TLS proxies) and as a plain HTTP proxy
 *  socks4 - SOCKS4 CONNECT (hand-written) to gstatic's IPv4, then HTTP GET, expect 204
 *  socks5 - SOCKS5 no-auth CONNECT by domain name (hand-written), then HTTP GET, expect 204
 * Latency = wall time from the start of the TCP connect to the 204 status line.
 */
public class Tester {
    public static final String HOST = "www.gstatic.com";
    public static final String PATH = "/generate_204";

    public interface Listener { void onProgress(int tested, int total, int alive); }

    private final int timeoutMs;
    private final int threads;
    private volatile boolean stopped;
    private final Set<Socket> open = Collections.synchronizedSet(new HashSet<Socket>());
    private ExecutorService ex;
    private byte[] hostIpv4;

    public Tester(int timeoutMs, int threads) {
        this.timeoutMs = timeoutMs;
        this.threads = threads;
    }

    public void stop() {
        stopped = true;
        synchronized (open) {
            for (Socket s : open) try { s.close(); } catch (Exception ignored) {}
        }
        if (ex != null) ex.shutdownNow();
    }

    public boolean isStopped() { return stopped; }

    /** Blocks until all are tested or stop() is called. */
    public void run(final List<ProxyItem> items, final Listener l) {
        try {
            for (InetAddress a : InetAddress.getAllByName(HOST)) {
                if (a instanceof Inet4Address) { hostIpv4 = a.getAddress(); break; }
            }
        } catch (Exception ignored) {}
        final AtomicInteger tested = new AtomicInteger(), alive = new AtomicInteger();
        final int total = items.size();
        ex = Executors.newFixedThreadPool(Math.max(1, threads));
        for (final ProxyItem p : items) {
            ex.execute(new Runnable() {
                public void run() {
                    if (stopped) return;
                    testOne(p);
                    if (stopped && p.status != ProxyItem.ALIVE) { p.status = ProxyItem.UNTESTED; return; }
                    if (p.status == ProxyItem.ALIVE) alive.incrementAndGet();
                    int t = tested.incrementAndGet();
                    if (l != null) l.onProgress(t, total, alive.get());
                }
            });
        }
        ex.shutdown();
        try {
            while (!ex.awaitTermination(500, TimeUnit.MILLISECONDS)) { if (stopped) break; }
        } catch (InterruptedException ignored) {}
    }

    void testOne(ProxyItem p) {
        try {
            boolean https = "https".equals(p.proto);
            // "https" list entries are of two kinds: plain HTTP proxies that allow CONNECT, and
            // TLS-wrapped proxies (TLS to the proxy, then CONNECT inside). TLS goes first because
            // a plain proxy rejects a ClientHello fast, while a TLS proxy sits silent on plain text.
            boolean[] order = https ? new boolean[]{true, false} : new boolean[]{false};
            boolean ok = false;
            String err = null;
            long t0 = 0;
            for (boolean tls : order) {
                if (stopped) break;
                t0 = System.nanoTime();
                try {
                    ok = attempt(p, tls);
                    if (ok) { p.tlsProxy = tls; break; }
                    err = "bad reply";
                } catch (java.net.ConnectException | java.net.NoRouteToHostException e) {
                    err = e.getClass().getSimpleName(); // TCP itself failed: no point in another mode
                    break;
                } catch (Exception e) {
                    err = e.getClass().getSimpleName();
                }
            }
            if (ok) {
                p.status = ProxyItem.ALIVE;
                p.latencyMs = (System.nanoTime() - t0) / 1_000_000L;
                p.error = null;
            } else {
                fail(p, err);
            }
        } finally {
            p.checkedAt = System.currentTimeMillis();
        }
    }

    private static void fail(ProxyItem p, String err) {
        p.status = ProxyItem.DEAD;
        p.latencyMs = -1;
        p.error = err;
    }

    /** One full test over a fresh socket. tls = wrap the proxy hop itself in TLS (https proxies only). */
    private boolean attempt(ProxyItem p, boolean tls) throws Exception {
        Socket s = new Socket();
        open.add(s);
        Socket hop = s;
        try {
            s.setSoTimeout(timeoutMs);
            s.setTcpNoDelay(true);
            try {
                s.connect(new InetSocketAddress(p.ip, p.port), timeoutMs);
            } catch (java.net.SocketTimeoutException e) {
                throw new java.net.ConnectException("connect timeout");
            }
            if (tls) {
                SSLSocket t = (SSLSocket) trustAllFactory().createSocket(s, p.ip, p.port, true);
                open.add(t);
                hop = t;
                t.setSoTimeout(timeoutMs);
                t.startHandshake();
            }
            if ("http".equals(p.proto)) return viaHttp(hop);
            if ("https".equals(p.proto)) return viaConnect(hop);
            if ("socks4".equals(p.proto)) return viaSocks4(hop);
            return viaSocks5(hop);
        } finally {
            open.remove(s);
            open.remove(hop);
            try { hop.close(); } catch (Exception ignored) {}
            try { s.close(); } catch (Exception ignored) {}
        }
    }

    private static SSLSocketFactory trustAll;

    /**
     * For the hop to a TLS proxy only: these proxies use self-signed certs. The target inside the
     * tunnel (www.gstatic.com) is still verified with the system trust store and hostname check.
     */
    private static synchronized SSLSocketFactory trustAllFactory() throws Exception {
        if (trustAll == null) {
            TrustManager[] tm = {new X509TrustManager() {
                public void checkClientTrusted(X509Certificate[] c, String a) {}
                public void checkServerTrusted(X509Certificate[] c, String a) {}
                public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
            }};
            SSLContext ctx = SSLContext.getInstance("TLS");
            ctx.init(null, tm, new SecureRandom());
            trustAll = ctx.getSocketFactory();
        }
        return trustAll;
    }

    private static String getRequest(boolean absolute) {
        return "GET " + (absolute ? "http://" + HOST + PATH : PATH) + " HTTP/1.1\r\n"
                + "Host: " + HOST + "\r\nUser-Agent: " + Util.UA + "\r\nConnection: close\r\n\r\n";
    }

    private boolean viaHttp(Socket s) throws Exception {
        OutputStream o = s.getOutputStream();
        o.write(getRequest(true).getBytes("US-ASCII"));
        o.flush();
        return statusIs(readLine(s.getInputStream()), 204);
    }

    private boolean viaConnect(Socket s) throws Exception {
        OutputStream o = s.getOutputStream();
        InputStream in = s.getInputStream();
        o.write(("CONNECT " + HOST + ":443 HTTP/1.1\r\nHost: " + HOST + ":443\r\nUser-Agent: " + Util.UA + "\r\n\r\n").getBytes("US-ASCII"));
        o.flush();
        if (!statusIs(readLine(in), 200)) return false;
        String line;
        int guard = 0;
        while ((line = readLine(in)) != null && line.length() > 0) { if (++guard > 50) return false; } // skip headers
        SSLSocketFactory f = (SSLSocketFactory) SSLSocketFactory.getDefault();
        SSLSocket ssl = (SSLSocket) f.createSocket(s, HOST, 443, true);
        open.add(ssl);
        try {
            ssl.setSoTimeout(timeoutMs);
            boolean endpointCheck = false;
            try {
                // API 24+: hostname checked inside the handshake
                SSLParameters sp = ssl.getSSLParameters();
                sp.setEndpointIdentificationAlgorithm("HTTPS");
                ssl.setSSLParameters(sp);
                endpointCheck = true;
            } catch (Throwable ignored) {}
            ssl.startHandshake();
            if (!endpointCheck) {
                HostnameVerifier hv = HttpsURLConnection.getDefaultHostnameVerifier();
                if (!hv.verify(HOST, ssl.getSession())) return false;
            }
            OutputStream so = ssl.getOutputStream();
            so.write(getRequest(false).getBytes("US-ASCII"));
            so.flush();
            return statusIs(readLine(ssl.getInputStream()), 204);
        } finally {
            open.remove(ssl);
        }
    }

    private boolean viaSocks4(Socket s) throws Exception {
        if (hostIpv4 == null) throw new Exception("no IPv4 for " + HOST);
        OutputStream o = s.getOutputStream();
        InputStream in = s.getInputStream();
        byte[] req = new byte[9];
        req[0] = 4; req[1] = 1; req[2] = 0; req[3] = 80;
        System.arraycopy(hostIpv4, 0, req, 4, 4);
        req[8] = 0; // empty user id
        o.write(req);
        o.flush();
        byte[] r = readN(in, 8);
        if (r[1] != 0x5A) return false;
        o.write(getRequest(false).getBytes("US-ASCII"));
        o.flush();
        return statusIs(readLine(in), 204);
    }

    private boolean viaSocks5(Socket s) throws Exception {
        OutputStream o = s.getOutputStream();
        InputStream in = s.getInputStream();
        o.write(new byte[]{5, 1, 0});
        o.flush();
        byte[] g = readN(in, 2);
        if (g[0] != 5 || g[1] != 0) return false;
        byte[] h = HOST.getBytes("US-ASCII");
        byte[] req = new byte[7 + h.length];
        req[0] = 5; req[1] = 1; req[2] = 0; req[3] = 3; req[4] = (byte) h.length;
        System.arraycopy(h, 0, req, 5, h.length);
        req[5 + h.length] = 0; req[6 + h.length] = 80;
        o.write(req);
        o.flush();
        byte[] r = readN(in, 4);
        if (r[0] != 5 || r[1] != 0) return false;
        int skip;
        if (r[3] == 1) skip = 4;
        else if (r[3] == 4) skip = 16;
        else if (r[3] == 3) skip = readN(in, 1)[0] & 0xFF;
        else return false;
        readN(in, skip + 2);
        o.write(getRequest(false).getBytes("US-ASCII"));
        o.flush();
        return statusIs(readLine(in), 204);
    }

    static boolean statusIs(String line, int code) {
        if (line == null || !line.startsWith("HTTP/1.")) return false;
        String[] p = line.split(" ");
        return p.length >= 2 && p[1].equals(String.format(Locale.US, "%d", code));
    }

    static byte[] readN(InputStream in, int n) throws Exception {
        byte[] b = new byte[n];
        int off = 0;
        while (off < n) {
            int r = in.read(b, off, n - off);
            if (r < 0) throw new Exception("EOF");
            off += r;
        }
        return b;
    }

    static String readLine(InputStream in) throws Exception {
        StringBuilder b = new StringBuilder();
        int c;
        while ((c = in.read()) >= 0) {
            if (c == '\n') break;
            if (c != '\r') b.append((char) c);
            if (b.length() > 4096) break;
        }
        if (c < 0 && b.length() == 0) return null;
        return b.toString();
    }
}
