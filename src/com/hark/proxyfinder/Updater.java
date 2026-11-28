package com.hark.proxyfinder;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;

/** In-app update from the GitHub releases of 076one/Proxy-Finder. */
public final class Updater {
    static final String API = "https://api.github.com/repos/076one/Proxy-Finder/releases/latest";
    static final String PAGE = "https://github.com/076one/Proxy-Finder/releases/latest";
    static final String FILE = "update.apk";
    private static final long DAY = 24L * 3600 * 1000;

    private final Activity a;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private volatile boolean cancel;

    public Updater(Activity a) { this.a = a; }

    public static String currentVersion(Activity a) {
        try { return a.getPackageManager().getPackageInfo(a.getPackageName(), 0).versionName; } catch (Exception e) { return "0"; }
    }

    /** -1 if x<y, 0 equal, 1 if x>y ("v0.2.10" > "0.2.9"). */
    static int cmp(String x, String y) {
        String[] p = x.replaceAll("[^0-9.]", "").split("\\.");
        String[] q = y.replaceAll("[^0-9.]", "").split("\\.");
        for (int i = 0; i < Math.max(p.length, q.length); i++) {
            int u = i < p.length ? Util.parseIntSafe(p[i], 0, 0, 1_000_000) : 0;
            int v = i < q.length ? Util.parseIntSafe(q[i], 0, 0, 1_000_000) : 0;
            if (u != v) return u < v ? -1 : 1;
        }
        return 0;
    }

    /** Silent check at most once a day; shows a dialog only when a newer version exists. */
    public void autoCheck() {
        long last = a.getSharedPreferences("upd", 0).getLong("last", 0);
        if (System.currentTimeMillis() - last < DAY) return;
        a.getSharedPreferences("upd", 0).edit().putLong("last", System.currentTimeMillis()).apply();
        check(true);
    }

    public void check(final boolean silent) {
        if (!silent) toast("Checking for updates… · در حال بررسی");
        new Thread(new Runnable() {
            public void run() {
                try {
                    JSONObject o = new JSONObject(Util.httpGet(API, 15000, 500_000));
                    final String tag = o.optString("tag_name", "");
                    final String notes = o.optString("body", "");
                    String url = null;
                    long size = -1;
                    JSONArray as = o.optJSONArray("assets");
                    if (as != null) for (int i = 0; i < as.length(); i++) {
                        JSONObject x = as.getJSONObject(i);
                        if (x.optString("name", "").toLowerCase(Locale.US).endsWith(".apk")) {
                            url = x.optString("browser_download_url"); size = x.optLong("size", -1); break;
                        }
                    }
                    final String cur = currentVersion(a);
                    final String fu = url;
                    final long fs = size;
                    ui.post(new Runnable() {
                        public void run() {
                            if (a.isFinishing()) return;
                            if (tag.isEmpty() || cmp(tag, cur) <= 0) {
                                if (!silent) toast("You have the latest version (" + cur + ") · نسخه‌ی شما به‌روز است");
                                return;
                            }
                            offer(tag, cur, notes, fu, fs);
                        }
                    });
                } catch (final Exception e) {
                    if (!silent) ui.post(new Runnable() {
                        public void run() { toast("Update check failed (" + e.getMessage() + "). Try with VPN on · با VPN دوباره امتحان کن"); }
                    });
                }
            }
        }, "upd-check").start();
    }

    private void offer(final String tag, String cur, String notes, final String url, final long size) {
        String msg = "Installed: " + cur + "\nNew: " + tag
                + (size > 0 ? String.format(Locale.US, " (%.1f MB)", size / 1048576.0) : "")
                + "\n\n" + (notes.length() > 600 ? notes.substring(0, 600) + "…" : notes);
        AlertDialog.Builder b = new AlertDialog.Builder(a)
                .setTitle("New version · نسخه‌ی جدید")
                .setMessage(msg)
                .setNegativeButton("Later", null);
        if (url != null && Build.VERSION.SDK_INT >= 24) {
            b.setPositiveButton("Update", new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface d, int w) { download(url, size); }
            });
        } else {
            b.setPositiveButton("Open GitHub", new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface d, int w) { openPage(); }
            });
        }
        b.show();
    }

    private void download(final String url, final long size) {
        cancel = false;
        final ProgressDialog pd = new ProgressDialog(a);
        pd.setTitle("Downloading update · در حال دانلود");
        pd.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
        pd.setMax(100);
        pd.setCancelable(false);
        pd.setButton(DialogInterface.BUTTON_NEGATIVE, "Cancel", new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface d, int w) { cancel = true; }
        });
        pd.show();
        new Thread(new Runnable() {
            public void run() {
                File dir = new File(a.getCacheDir(), "share");
                dir.mkdirs();
                final File f = new File(dir, FILE);
                String err = null;
                HttpURLConnection c = null;
                try {
                    String u = url;
                    for (int hop = 0; ; hop++) { // follow GitHub's redirect to its download host
                        c = (HttpURLConnection) new URL(u).openConnection();
                        c.setInstanceFollowRedirects(false);
                        c.setConnectTimeout(20000);
                        c.setReadTimeout(30000);
                        c.setRequestProperty("User-Agent", "ProxyFinder");
                        int code = c.getResponseCode();
                        if (code >= 300 && code < 400 && hop < 5) {
                            u = new URL(new URL(u), c.getHeaderField("Location")).toString();
                            c.disconnect();
                            continue;
                        }
                        if (code != 200) throw new Exception("HTTP " + code);
                        break;
                    }
                    long total = c.getContentLength() > 0 ? c.getContentLength() : size;
                    InputStream in = c.getInputStream();
                    FileOutputStream out = new FileOutputStream(f);
                    byte[] buf = new byte[16384];
                    long got = 0;
                    int n, lastPct = -1;
                    while ((n = in.read(buf)) > 0) {
                        if (cancel) throw new Exception("cancelled");
                        out.write(buf, 0, n);
                        got += n;
                        if (total > 0) {
                            final int pct = (int) (got * 100 / total);
                            if (pct != lastPct) { lastPct = pct; ui.post(new Runnable() { public void run() { pd.setProgress(pct); } }); }
                        }
                    }
                    out.close();
                    in.close();
                    if (size > 0 && got != size) throw new Exception("incomplete download");
                } catch (Exception e) {
                    err = e.getMessage();
                    f.delete();
                } finally {
                    if (c != null) c.disconnect();
                }
                final String fe = err;
                ui.post(new Runnable() {
                    public void run() {
                        try { pd.dismiss(); } catch (Exception ignored) { }
                        if (fe != null) {
                            if (!"cancelled".equals(fe)) toast("Download failed (" + fe + ") · دانلود نشد");
                            return;
                        }
                        install(f);
                    }
                });
            }
        }, "upd-dl").start();
    }

    private void install(File f) {
        if (Build.VERSION.SDK_INT >= 26 && !a.getPackageManager().canRequestPackageInstalls()) {
            toast("Allow \"Install unknown apps\" for Proxy Finder, then press Update again · اجازه‌ی نصب را بده");
            try {
                a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + a.getPackageName())));
            } catch (Exception ignored) { }
            return;
        }
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(FilesProvider.uriFor(f), "application/vnd.android.package-archive");
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        try { a.startActivity(i); } catch (Exception e) { openPage(); }
    }

    private void openPage() {
        try { a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(PAGE))); } catch (Exception ignored) { }
    }

    private void toast(String s) { Toast.makeText(a, s, Toast.LENGTH_LONG).show(); }
}
