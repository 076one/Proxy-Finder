package com.hark.proxyfinder;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.CheckBox;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public class MainActivity extends Activity {

    private static final String[] TAB_LABELS = {"HTTP", "HTTPS", "SOCKS4", "SOCKS5", "ALL"};
    private static final int REQ_WRITE = 7;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final List<ProxyItem> results = new ArrayList<>();   // every protocol; guarded by itself
    private final List<ProxyItem> shown = new ArrayList<>();     // UI thread only

    private int tab;
    private final Set<String> ispSel = new HashSet<>(); // empty = every ISP
    private volatile boolean running;
    private final boolean[] stopFlag = {false};
    private volatile Tester tester;
    private long lastUiPost;
    private String pendingSaveText;

    private TextView[] tabViews = new TextView[5];
    private CheckBox cbIran, cbLive;
    private TextView btnSearch, btnSearchAll, btnStop, status, count, chipAlive, chipIran, chipGreen, chip200, chip400, chipIsp, chipPick, chipFormat;
    private ProgressBar bar;
    private ListView list;
    private Adapter adapter;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (b == null) {
            final Updater up = new Updater(this);
            new android.os.Handler().postDelayed(new Runnable() { public void run() { if (!isFinishing()) up.autoCheck(); } }, 1500); // once a day, silent unless newer
        }
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        if (Build.VERSION.SDK_INT >= 21) getWindow().setStatusBarColor(Ui.PRIMARY_DARK);
        tab = Store.tab(this);
        buildUi();
        new Thread(new Runnable() {
            public void run() {
                final List<ProxyItem> saved = Store.loadResults(MainActivity.this);
                ui.post(new Runnable() {
                    public void run() {
                        synchronized (results) { results.clear(); results.addAll(saved); }
                        refreshList();
                        if (!saved.isEmpty()) status.setText(String.format(Locale.US, "Loaded %d saved results", saved.size()));
                    }
                });
            }
        }, "load").start();
    }

    // ------------------------------------------------------------------ UI

    private void buildUi() {
        final Context c = this;
        LinearLayout root = Ui.col(c);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_LTR); // fixed structure; Persian hints handle their own direction
        root.setBackgroundColor(Ui.BG);

        // top bar
        LinearLayout top = Ui.row(c);
        top.setBackgroundColor(Ui.PRIMARY);
        top.setPadding(Ui.dp(c, 16), Ui.dp(c, 12), Ui.dp(c, 8), Ui.dp(c, 12));
        LinearLayout titles = Ui.col(c);
        titles.addView(Ui.text(c, "Proxy Finder", 20, Color.WHITE, true));
        TextView sub = Ui.faHint(c, "یابنده‌ی پروکسی · HTTP / HTTPS / SOCKS");
        sub.setTextColor(0xCCFFFFFF);
        titles.addView(sub);
        top.addView(titles, Ui.lp(0, -2, 1));
        TextView gear = Ui.text(c, "\u2699", 24, Color.WHITE, false);
        gear.setPadding(Ui.dp(c, 12), 0, Ui.dp(c, 12), 0);
        gear.setContentDescription("Settings");
        gear.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { startActivity(new Intent(MainActivity.this, SettingsActivity.class)); }
        });
        top.addView(gear);
        root.addView(top);

        LinearLayout body = Ui.col(c);
        body.setPadding(Ui.dp(c, 12), Ui.dp(c, 10), Ui.dp(c, 12), 0);

        // protocol segmented control
        LinearLayout seg = Ui.row(c);
        for (int i = 0; i < 5; i++) {
            final int idx = i;
            TextView t = Ui.chip(c, TAB_LABELS[i]);
            t.setTextSize(12);
            t.setPadding(Ui.dp(c, 4), Ui.dp(c, 8), Ui.dp(c, 4), Ui.dp(c, 8));
            t.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { selectTab(idx); }
            });
            tabViews[i] = t;
            seg.addView(t, Ui.margins(c, 0, -2, 1, 2, 0, 2, 0));
        }
        body.addView(seg);

        // Iran filters
        LinearLayout card = Ui.col(c);
        card.setBackground(Ui.round(c, Ui.CARD, 12, Ui.LINE));
        card.setPadding(Ui.dp(c, 10), Ui.dp(c, 6), Ui.dp(c, 10), Ui.dp(c, 6));
        cbIran = new CheckBox(c);
        cbIran.setText("Server in Iran (offline IP list)");
        cbIran.setTextColor(Ui.TEXT);
        cbIran.setChecked(Store.filterIranServer(c));
        card.addView(cbIran);
        TextView h1 = Ui.faHint(c, "فقط پروکسی‌هایی که سرورشان در ایران است");
        h1.setPadding(Ui.dp(c, 32), 0, 0, Ui.dp(c, 4));
        card.addView(h1);
        cbLive = new CheckBox(c);
        cbLive.setText("Works from my connection (live test)");
        cbLive.setTextColor(Ui.TEXT);
        cbLive.setChecked(Store.filterLiveTest(c));
        card.addView(cbLive);
        TextView h2 = Ui.faHint(c, "تست واقعی از همین گوشی و اینترنت شما");
        h2.setPadding(Ui.dp(c, 32), 0, 0, Ui.dp(c, 2));
        card.addView(h2);
        // two-step flow: Download (with VPN) then Scan (without VPN); the live-test switch is no longer needed
        cbLive.setVisibility(View.GONE);
        h2.setVisibility(View.GONE);
        TextView h3 = Ui.faHint(c, "۱) با VPN دانلود کن  ۲) VPN رو خاموش کن و Scan بزن");
        h3.setPadding(Ui.dp(c, 4), Ui.dp(c, 4), 0, Ui.dp(c, 2));
        card.addView(h3);
        cbIran.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(android.widget.CompoundButton v, boolean on) { Store.putBool(MainActivity.this, "fIran", on); }
        });
        cbLive.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(android.widget.CompoundButton v, boolean on) { Store.putBool(MainActivity.this, "fLive", on); }
        });
        body.addView(card, Ui.margins(c, -1, -2, 0, 0, 10, 0, 0));

        // search buttons
        LinearLayout btns = Ui.row(c);
        btnSearch = Ui.button(c, "Search", true);
        btnSearchAll = Ui.button(c, "Search all", false);
        btnSearch.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                Set<String> p = new HashSet<>();
                if (tab < 4) p.add(Util.PROTOS[tab]); else Collections.addAll(p, Util.PROTOS);
                startSearch(p);
            }
        });
        btnSearchAll.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                Set<String> p = new HashSet<>();
                if (tab < 4) p.add(Util.PROTOS[tab]); else Collections.addAll(p, Util.PROTOS);
                startScan(p);
            }
        });
        btns.addView(btnSearch, Ui.margins(c, 0, -2, 1, 0, 0, 4, 0));
        btns.addView(btnSearchAll, Ui.margins(c, 0, -2, 1, 4, 0, 0, 0));
        body.addView(btns, Ui.margins(c, -1, -2, 0, 0, 10, 0, 0));

        // progress
        LinearLayout prog = Ui.row(c);
        LinearLayout pc = Ui.col(c);
        status = Ui.text(c, "Step 1: Download (VPN on) · Step 2: Scan (VPN off)", 13, Ui.SUB, false);
        pc.addView(status);
        bar = new ProgressBar(c, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        bar.setVisibility(View.GONE);
        pc.addView(bar, Ui.lp(-1, Ui.dp(c, 8), 0));
        prog.addView(pc, Ui.lp(0, -2, 1));
        btnStop = Ui.button(c, "Stop", false);
        btnStop.setTextColor(Ui.BAD);
        btnStop.setVisibility(View.GONE);
        btnStop.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { stopSearch(); }
        });
        prog.addView(btnStop, Ui.margins(c, -2, -2, 0, 8, 0, 0, 0));
        body.addView(prog, Ui.margins(c, -1, -2, 0, 0, 8, 0, 0));

        // chips + actions (scrollable row)
        HorizontalScrollView hs = new HorizontalScrollView(c);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout chips = Ui.row(c);
        chipAlive = Ui.chip(c, "Alive only");
        chipIran = Ui.chip(c, "\uD83C\uDDEE\uD83C\uDDF7 Iran only");
        chipGreen = Ui.chip(c, "Green only");
        chip200 = Ui.chip(c, "\u2264 200 ms");
        chip400 = Ui.chip(c, "\u2264 400 ms");
        chipFormat = Ui.chip(c, "ip:port");
        chipIsp = Ui.chip(c, "Sort by ISP");
        Ui.styleChip(chipIsp, Store.prefs(this).getBoolean("cIsp", false));
        chipIsp.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                boolean on = !chipIsp.isSelected();
                Ui.styleChip(chipIsp, on); Store.putBool(MainActivity.this, "cIsp", on); refreshList();
                if (!on || running) return;
                List<ProxyItem> todo = new ArrayList<>();
                for (ProxyItem p : shown) if (p.status == ProxyItem.ALIVE && p.isp == null) todo.add(p);
                if (!todo.isEmpty()) lookup(todo);
            }
        });
        Ui.styleChip(chipAlive, Store.chipAlive(c));
        Ui.styleChip(chipIran, Store.chipIran(c));
        // one ping filter at a time: green (< 1000 ms), <= 400 ms or <= 200 ms
        int pf = Store.prefs(c).getInt("pingFilter", Store.chipGreen(c) ? 1000 : 0);
        Ui.styleChip(chipGreen, pf == 1000);
        Ui.styleChip(chip200, pf == 200);
        Ui.styleChip(chip400, pf == 400);
        updateFormatChip();
        chipAlive.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                boolean on = !chipAlive.isSelected();
                Ui.styleChip(chipAlive, on); Store.putBool(MainActivity.this, "cAlive", on); refreshList();
            }
        });
        chipIran.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                boolean on = !chipIran.isSelected();
                Ui.styleChip(chipIran, on); Store.putBool(MainActivity.this, "cIran", on); refreshList();
            }
        });
        chipGreen.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { setPingFilter(chipGreen.isSelected() ? 0 : 1000); } });
        chip400.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { setPingFilter(chip400.isSelected() ? 0 : 400); } });
        chip200.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { setPingFilter(chip200.isSelected() ? 0 : 200); } });
        chipFormat.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                Store.putBool(MainActivity.this, "scheme", !Store.withScheme(MainActivity.this));
                updateFormatChip(); adapter.notifyDataSetChanged();
            }
        });
        chips.addView(chipIsp, Ui.margins(c, -2, -2, 0, 0, 0, 6, 0));
        chipPick = Ui.chip(c, "Select ISP");
        chipPick.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { pickIsp(); } });
        chips.addView(chipPick, Ui.margins(c, -2, -2, 0, 0, 0, 6, 0));
        chips.addView(chipAlive, Ui.margins(c, -2, -2, 0, 0, 0, 6, 0));
        chips.addView(chipIran, Ui.margins(c, -2, -2, 0, 0, 0, 6, 0));
        chips.addView(chipGreen, Ui.margins(c, -2, -2, 0, 0, 0, 6, 0));
        chips.addView(chip400, Ui.margins(c, -2, -2, 0, 0, 0, 6, 0));
        chips.addView(chip200, Ui.margins(c, -2, -2, 0, 0, 0, 6, 0));
        chips.addView(chipFormat, Ui.margins(c, -2, -2, 0, 0, 0, 10, 0));
        TextView aCopy = Ui.button(c, "Copy all", false);
        TextView aShare = Ui.button(c, "Share .txt", false);
        TextView aSave = Ui.button(c, "Save to Downloads", false);
        TextView aGeo = Ui.button(c, "ISP / Countries", false);
        aCopy.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { copyAll(); } });
        aShare.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { shareTxt(); } });
        aSave.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { saveToDownloads(); } });
        aGeo.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { lookupShownCountries(); } });
        chips.addView(aCopy, Ui.margins(c, -2, -2, 0, 0, 0, 6, 0));
        chips.addView(aShare, Ui.margins(c, -2, -2, 0, 0, 0, 6, 0));
        chips.addView(aSave, Ui.margins(c, -2, -2, 0, 0, 0, 6, 0));
        chips.addView(aGeo, Ui.margins(c, -2, -2, 0, 0, 0, 6, 0));
        hs.addView(chips);
        body.addView(hs, Ui.margins(c, -1, -2, 0, 0, 8, 0, 0));

        count = Ui.text(c, "", 12, Ui.SUB, false);
        body.addView(count, Ui.margins(c, -1, -2, 0, 2, 6, 0, 4));

        list = new ListView(c);
        list.setDivider(null);
        list.setFastScrollEnabled(true);
        adapter = new Adapter();
        list.setAdapter(adapter);
        list.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            public boolean onItemLongClick(AdapterView<?> parent, View v, int pos, long id) {
                ProxyItem p = shown.get(pos);
                String s = p.format(Store.withScheme(MainActivity.this));
                copy(s);
                toast("Copied " + s);
                return true;
            }
        });
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> parent, View v, int pos, long id) { toast("Long-press to copy · برای کپی نگه دارید"); }
        });
        body.addView(list, Ui.lp(-1, 0, 1));
        root.addView(body, Ui.lp(-1, 0, 1));
        setContentView(root);
        selectTab(tab);
    }

    private void updateFormatChip() {
        boolean s = Store.withScheme(this);
        chipFormat.setText(s ? "scheme://ip:port" : "ip:port");
        Ui.styleChip(chipFormat, s);
    }

    private void selectTab(int i) {
        tab = i;
        Store.putInt(this, "tab", i);
        for (int k = 0; k < 5; k++) Ui.styleChip(tabViews[k], k == i);
        btnSearch.setText(i < 4 ? "1 · Download " + TAB_LABELS[i] : "1 · Download all");
        btnSearchAll.setText(i < 4 ? "2 · Scan " + TAB_LABELS[i] : "2 · Scan all");
        btnSearchAll.setVisibility(View.VISIBLE);
        refreshList();
    }

    private void setRunning(boolean on) {
        running = on;
        btnSearch.setEnabled(!on);
        btnSearchAll.setEnabled(!on);
        btnStop.setVisibility(on ? View.VISIBLE : View.GONE);
        bar.setVisibility(on ? View.VISIBLE : View.GONE);
    }

    private void refreshList() {
        boolean alive = chipAlive.isSelected(), iran = chipIran.isSelected();
        int maxMs = pingFilter();
        boolean green = maxMs > 0;
        shown.clear();
        int aliveN = 0, total = 0;
        synchronized (results) {
            for (ProxyItem p : results) {
                if (tab < 4 && !p.proto.equals(Util.PROTOS[tab])) continue;
                total++;
                if (p.status == ProxyItem.ALIVE) aliveN++;
                if (alive && p.status != ProxyItem.ALIVE) continue;
                if (iran && !p.isIran()) continue;
                if (green && !fasterThan(p, maxMs)) continue;
                if (!ispSel.isEmpty() && (p.status != ProxyItem.ALIVE || !ispSel.contains(ispName(p)))) continue;
                shown.add(p);
            }
        }
        Collections.sort(shown, grouped() ? BY_ISP : ORDER);
        Ui.styleChip(chipPick, !ispSel.isEmpty());
        chipPick.setText(ispSel.isEmpty() ? "Select ISP" : "Select ISP (" + ispSel.size() + ")");
        adapter.notifyDataSetChanged();
        count.setText(String.format(Locale.US, "Showing %d of %d · alive %d", shown.size(), total, aliveN)
                + (maxMs == GREEN_MS ? String.format(Locale.US, " · green (< %d ms)", GREEN_MS) : green ? String.format(Locale.US, " · \u2264 %d ms", maxMs) : ""));
    }

    private boolean grouped() { return chipIsp.isSelected() || !ispSel.isEmpty(); }

    private static String ispName(ProxyItem p) { return p.isp != null ? p.isp : "Unknown ISP"; }

    /** Multi-choice list of the ISPs of working proxies (current tab and filters), with counts. */
    private void pickIsp() {
        final java.util.TreeMap<String, Integer> n = new java.util.TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        boolean iran = chipIran.isSelected();
        int maxMs = pingFilter();
        synchronized (results) {
            for (ProxyItem p : results) {
                if (p.status != ProxyItem.ALIVE || (tab < 4 && !p.proto.equals(Util.PROTOS[tab]))) continue;
                if ((iran && !p.isIran()) || (maxMs > 0 && !fasterThan(p, maxMs))) continue;
                Integer k = n.get(ispName(p));
                n.put(ispName(p), k == null ? 1 : k + 1);
            }
        }
        for (String s : ispSel) if (!n.containsKey(s)) n.put(s, 0); // keep earlier picks removable
        if (n.isEmpty()) { toast("No working proxies yet — Scan first · اول اسکن کن"); return; }
        final String[] names = n.keySet().toArray(new String[0]);
        String[] labels = new String[names.length];
        final boolean[] on = new boolean[names.length];
        for (int i = 0; i < names.length; i++) {
            labels[i] = names[i] + " (" + n.get(names[i]) + ")";
            on[i] = ispSel.contains(names[i]);
        }
        new android.app.AlertDialog.Builder(this)
                .setTitle("Select ISP · انتخاب سرویس‌دهنده")
                .setMultiChoiceItems(labels, on, new android.content.DialogInterface.OnMultiChoiceClickListener() {
                    public void onClick(android.content.DialogInterface d, int i, boolean checked) { on[i] = checked; }
                })
                .setPositiveButton("OK", new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface d, int w) {
                        ispSel.clear();
                        for (int i = 0; i < names.length; i++) if (on[i]) ispSel.add(names[i]);
                        refreshList();
                    }
                })
                .setNeutralButton("All · همه", new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface d, int w) { ispSel.clear(); refreshList(); }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    /** Same threshold that colours a ping green (Ui.GOOD) in the list. */
    static final int GREEN_MS = 1000;

    static boolean isGreen(ProxyItem p) { return p.status == ProxyItem.ALIVE && p.latencyMs >= 0 && p.latencyMs < GREEN_MS; }

    /** Green (< 1000 ms) or the strict 400 / 200 ms filters (inclusive). */
    static boolean fasterThan(ProxyItem p, int maxMs) {
        if (maxMs == GREEN_MS) return isGreen(p);
        return p.status == ProxyItem.ALIVE && p.latencyMs >= 0 && p.latencyMs <= maxMs;
    }

    int pingFilter() { return chip200.isSelected() ? 200 : chip400.isSelected() ? 400 : chipGreen.isSelected() ? GREEN_MS : 0; }

    void setPingFilter(int ms) {
        Ui.styleChip(chipGreen, ms == GREEN_MS);
        Ui.styleChip(chip400, ms == 400);
        Ui.styleChip(chip200, ms == 200);
        Store.prefs(this).edit().putInt("pingFilter", ms).putBoolean("cGreen", ms == GREEN_MS).apply();
        refreshList();
    }

    /** Alive by latency, then untested, then dead; ties: listed by more sources first. */
    static final Comparator<ProxyItem> ORDER = new Comparator<ProxyItem>() {
        public int compare(ProxyItem a, ProxyItem b) {
            int ra = rank(a), rb = rank(b);
            if (ra != rb) return ra - rb;
            if (ra == 0 && a.latencyMs != b.latencyMs) return a.latencyMs < b.latencyMs ? -1 : 1;
            return b.sources - a.sources;
        }
        int rank(ProxyItem p) { return p.status == ProxyItem.ALIVE ? 0 : p.status == ProxyItem.UNTESTED ? 1 : 2; }
    };

    /** Alive first, grouped by ISP name (unknown last), fastest first inside each group. */
    static final Comparator<ProxyItem> BY_ISP = new Comparator<ProxyItem>() {
        public int compare(ProxyItem a, ProxyItem b) {
            boolean la = a.status == ProxyItem.ALIVE, lb = b.status == ProxyItem.ALIVE;
            if (la != lb) return la ? -1 : 1;
            if (a.isp == null || b.isp == null) {
                if (a.isp != b.isp) return a.isp == null ? 1 : -1;
            } else {
                int n = a.isp.compareToIgnoreCase(b.isp);
                if (n != 0) return n;
            }
            return ORDER.compare(a, b);
        }
    };

    // ------------------------------------------------------------------ search

    private boolean online() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            NetworkInfo ni = cm.getActiveNetworkInfo();
            return ni != null && ni.isConnected();
        } catch (Exception e) {
            return true; // don't block on a permission quirk
        }
    }

    private void setStatus(final String s, final int progressPermille) {
        ui.post(new Runnable() {
            public void run() {
                status.setText(s);
                if (progressPermille >= 0) { bar.setIndeterminate(false); bar.setProgress(progressPermille); }
                else bar.setIndeterminate(true);
            }
        });
    }

    private boolean throttle() {
        long now = System.currentTimeMillis();
        if (now - lastUiPost < 200) return true;
        lastUiPost = now;
        return false;
    }

    private void startSearch(final Set<String> protos) {
        if (running) return;
        if (!online()) { toast("No network connection · اتصال اینترنت برقرار نیست"); return; }
        final boolean iranServer = cbIran.isChecked();
        final boolean live = false; // download only; scanning is step 2
        final int timeoutMs = Store.timeoutS(this) * 1000;
        final int threads = Store.threads(this);
        final int maxTest = Store.maxTest(this);
        final int geoBudget = Store.geoBudget(this);
        stopFlag[0] = false;
        setRunning(true);
        setStatus("Step 1 · Downloading lists…", -1);
        final Context app = getApplicationContext();
        new Thread(new Runnable() {
            public void run() {
                String summary;
                try {
                    summary = doSearch(app, protos, iranServer, live, timeoutMs, threads, maxTest, geoBudget);
                } catch (Throwable t) {
                    summary = "Error: " + t.getClass().getSimpleName() + (t.getMessage() != null ? " " + t.getMessage() : "");
                }
                final String fin = summary;
                ui.post(new Runnable() {
                    public void run() {
                        setRunning(false);
                        tester = null;
                        status.setText(fin);
                        refreshList();
                    }
                });
            }
        }, "search").start();
    }

    private String doSearch(Context app, Set<String> protos, boolean iranServer, boolean live, int timeoutMs,
                            int threads, int maxTest, int geoBudget) {
        List<String> log = new ArrayList<>();
        Map<String, ProxyItem> found = Sources.collect(app, protos, stopFlag, new Sources.Progress() {
            public void onSource(int done, int total, String name, int n) {
                if (done < total && throttle()) return;
                setStatus(String.format(Locale.US, "Sources %d/%d · %s (%d)", done, total, name, n), total == 0 ? 0 : done * 1000 / total);
            }
        }, log);
        if (stopFlag[0]) return "Stopped";
        int failed = 0;
        for (String l : log) if (l.contains(": failed")) failed++;
        List<ProxyItem> cand = new ArrayList<>(found.values());
        if (cand.isEmpty()) return String.format(Locale.US, "No proxies found (%d sources failed). Check Settings › Sources.", failed);

        GeoIp geo = new GeoIp(app);
        geo.fill(cand, 0, stopFlag, null); // cache only
        IranIp.tag(app, cand); // offline list, no internet needed
        if (iranServer) {
            List<ProxyItem> ir = new ArrayList<>();
            for (ProxyItem p : cand) if (p.isIran()) ir.add(p);
            cand = ir;
            if (cand.isEmpty()) return "No Iranian proxies found this time. Try again later.";
        }
        if (stopFlag[0]) return "Stopped";

        Collections.sort(cand, BY_SOURCES);
        // cap per protocol (Iranian first, then the ones listed by the most sources)
        int dropped = 0;
        Map<String, Integer> perProto = new java.util.HashMap<>();
        List<ProxyItem> capped = new ArrayList<>();
        for (ProxyItem p : cand) {
            Integer n = perProto.get(p.proto);
            int k = n == null ? 0 : n;
            if (k >= maxTest) { dropped++; continue; }
            perProto.put(p.proto, k + 1);
            capped.add(p);
        }
        cand = capped;

        int alive = 0;
        boolean stopped = false;
        if (live) {
            final int total = cand.size();
            setStatus(String.format(Locale.US, "Testing 0/%d · alive 0", total), 0);
            Tester t = new Tester(timeoutMs, threads);
            tester = t;
            if (stopFlag[0]) t.stop();
            t.run(cand, new Tester.Listener() {
                public void onProgress(int tested, int tot, int al) {
                    if (tested < tot && throttle()) return;
                    setStatus(String.format(Locale.US, "Testing %d/%d · alive %d", tested, tot, al), tot == 0 ? 0 : tested * 1000 / tot);
                }
            });
            stopped = t.isStopped();
            for (ProxyItem p : cand) if (p.status == ProxyItem.ALIVE) alive++;
            // countries for the working ones (usually a few hundred at most)
            List<ProxyItem> al = new ArrayList<>();
            for (ProxyItem p : cand) if (p.status == ProxyItem.ALIVE && p.country == null) al.add(p);
            if (!al.isEmpty() && !stopped && geoBudget > 0) {
                setStatus("Looking up countries of working proxies…", -1);
                geo.fill(al, geoBudget, stopFlag, null);
            }
        }

        synchronized (results) {
            for (int i = results.size() - 1; i >= 0; i--) if (protos.contains(results.get(i).proto)) results.remove(i);
            results.addAll(cand);
            Store.saveResults(app, new ArrayList<>(results));
        }
        String ps = protos.size() == 4 ? "all protocols" : protos.iterator().next().toUpperCase(Locale.US);
        String s = live
                ? String.format(Locale.US, "%s: %d working of %d tested", ps, alive, cand.size())
                : String.format(Locale.US, "Step 1 done · %s: %d downloaded. Turn VPN off, then press Scan.", ps, cand.size());
        if (dropped > 0) s += String.format(Locale.US, " · %d over the limit skipped", dropped);
        if (failed > 0) s += String.format(Locale.US, " · %d sources failed", failed);
        if (stopped) s = "Stopped · " + s;
        return s;
    }

    static final Comparator<ProxyItem> BY_SOURCES = new Comparator<ProxyItem>() {
        public int compare(ProxyItem a, ProxyItem b) {
            boolean ia = a.isIran(), ib = b.isIran();
            if (ia != ib) return ia ? -1 : 1;
            return b.sources - a.sources;
        }
    };

    private void startScan(final Set<String> protos) {
        if (running) return;
        if (!online()) { toast("No network connection · اتصال اینترنت برقرار نیست"); return; }
        final List<ProxyItem> orig = new ArrayList<>();
        final List<ProxyItem> todo = new ArrayList<>(); // scanned on copies so the list on screen never changes mid-sort
        synchronized (results) {
            for (ProxyItem p : results) if (protos.contains(p.proto)) {
                try { todo.add(ProxyItem.fromJson(p.toJson())); orig.add(p); } catch (Exception e) { }
            }
        }
        if (todo.isEmpty()) { toast("Nothing to scan — press Download first · اول دانلود کن"); return; }
        final int timeoutMs = Store.timeoutS(this) * 1000;
        final int threads = Store.threads(this);
        final int geoBudget = Store.geoBudget(this);
        stopFlag[0] = false;
        setRunning(true);
        final Context app = getApplicationContext();
        new Thread(new Runnable() {
            public void run() {
                String summary;
                try {
                    for (ProxyItem p : todo) { p.status = ProxyItem.UNTESTED; p.latencyMs = -1; }
                    final int total = todo.size();
                    setStatus(String.format(Locale.US, "Step 2 · Scanning 0/%d · alive 0", total), 0);
                    Tester t = new Tester(timeoutMs, threads);
                    tester = t;
                    if (stopFlag[0]) t.stop();
                    t.run(todo, new Tester.Listener() {
                        public void onProgress(int tested, int tot, int al) {
                            if (tested < tot && throttle()) return;
                            setStatus(String.format(Locale.US, "Step 2 · Scanning %d/%d · alive %d", tested, tot, al), tot == 0 ? 0 : tested * 1000 / tot);
                        }
                    });
                    boolean stopped = t.isStopped();
                    int alive = 0;
                    List<ProxyItem> al = new ArrayList<>();
                    for (ProxyItem p : todo) if (p.status == ProxyItem.ALIVE) { alive++; al.add(p); }
                    IranIp.tag(app, al);
                    boolean ispFailed = false;
                    if (!al.isEmpty() && !stopped && geoBudget > 0) {
                        setStatus("Looking up ISP and country of working proxies…", -1);
                        GeoIp geo = new GeoIp(app);
                        geo.fill(al, geoBudget, stopFlag, null); // gives up at once without VPN
                        ispFailed = geo.lastError;
                    }
                    synchronized (results) {
                        for (int i = 0; i < orig.size(); i++) {
                            ProxyItem o = orig.get(i), n = todo.get(i);
                            o.status = n.status; o.latencyMs = n.latencyMs; o.checkedAt = n.checkedAt;
                            o.tlsProxy = n.tlsProxy; if (n.country != null) o.country = n.country;
                            if (n.isp != null) o.isp = n.isp;
                        }
                        Store.saveResults(app, new ArrayList<>(results));
                    }
                    String ps = protos.size() == 4 ? "all protocols" : protos.iterator().next().toUpperCase(Locale.US);
                    summary = String.format(Locale.US, "%s: %d working of %d scanned", ps, alive, total);
                    if (stopped) summary = "Stopped · " + summary;
                    if (ispFailed) summary += " · ISP lookup failed: turn VPN on, tap ISP / Countries";
                } catch (Throwable th) {
                    summary = "Error: " + th.getClass().getSimpleName() + (th.getMessage() != null ? " " + th.getMessage() : "");
                }
                final String fin = summary;
                ui.post(new Runnable() {
                    public void run() { setRunning(false); tester = null; status.setText(fin); refreshList(); }
                });
            }
        }, "scan").start();
    }

    private void stopSearch() {
        stopFlag[0] = true;
        Tester t = tester;
        if (t != null) t.stop();
        status.setText("Stopping…");
    }

    private void lookupShownCountries() {
        if (running) { toast("Busy — wait for the current search"); return; }
        final List<ProxyItem> todo = new ArrayList<>();
        for (ProxyItem p : shown) if (p.country == null || p.isp == null) todo.add(p);
        if (todo.isEmpty()) { toast("All shown proxies already have ISP and country"); return; }
        lookup(todo);
    }

    private void lookup(final List<ProxyItem> todo) {
        stopFlag[0] = false;
        setRunning(true);
        final Context app = getApplicationContext();
        final int budget = Math.max(100, Store.geoBudget(this));
        new Thread(new Runnable() {
            public void run() {
                final GeoIp geo = new GeoIp(app);
                geo.fill(todo, budget, stopFlag, new GeoIp.Progress() {
                    public void onGeo(int done, int total) {
                        setStatus(String.format(Locale.US, "GeoIP %d/%d", done, total), total == 0 ? 0 : done * 1000 / total);
                    }
                });
                synchronized (results) { Store.saveResults(app, new ArrayList<>(results)); }
                ui.post(new Runnable() {
                    public void run() { setRunning(false); status.setText(geo.lastError ? "Lookup failed · VPN رو روشن کن و دوباره ISP / Countries رو بزن" : "ISP and countries updated"); refreshList(); }
                });
            }
        }, "geo").start();
    }

    // ------------------------------------------------------------------ export

    /** headers: put a "# ISP name" line above each group (files only, when grouped by ISP). */
    private String exportText(boolean headers) {
        boolean s = Store.withScheme(this);
        StringBuilder b = new StringBuilder();
        String last = null;
        for (ProxyItem p : shown) {
            if (headers && grouped() && !ispName(p).equalsIgnoreCase(last)) {
                last = ispName(p);
                b.append("# ").append(last).append('\n');
            }
            b.append(p.format(s)).append('\n');
        }
        return b.toString();
    }

    private String fileName() {
        String p = tab < 4 ? Util.PROTOS[tab] : "all";
        int ms = pingFilter();
        if (ms == GREEN_MS) return String.format(Locale.US, "proxies-%s-green.txt", p);
        if (ms > 0) return String.format(Locale.US, "proxies-%s-%dms.txt", p, ms);
        return "proxies-" + p + "-" + new SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(new Date()) + ".txt";
    }

    private void copy(String s) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        cm.setPrimaryClip(ClipData.newPlainText("proxies", s));
    }

    private void copyAll() {
        if (shown.isEmpty()) { toast("Nothing to copy"); return; }
        String t = exportText(false);
        if (t.length() > 400_000) { toast("List too large for the clipboard — use Share or Save"); return; }
        copy(t);
        toast(String.format(Locale.US, "Copied %d proxies", shown.size()));
    }

    private void shareTxt() {
        if (shown.isEmpty()) { toast("Nothing to share"); return; }
        final String text = exportText(true);
        final String name = fileName();
        final int n = shown.size();
        new Thread(new Runnable() {
            public void run() {
                try {
                    File dir = new File(getCacheDir(), "share");
                    dir.mkdirs();
                    File[] old = dir.listFiles();
                    if (old != null) for (File f : old) f.delete();
                    File f = new File(dir, name);
                    FileOutputStream fo = new FileOutputStream(f);
                    fo.write(text.getBytes("UTF-8"));
                    fo.close();
                    final Uri u = FilesProvider.uriFor(f);
                    ui.post(new Runnable() {
                        public void run() {
                            Intent i = new Intent(Intent.ACTION_SEND);
                            i.setType("text/plain");
                            i.putExtra(Intent.EXTRA_STREAM, u);
                            i.putExtra(Intent.EXTRA_SUBJECT, name);
                            if (text.length() < 100_000) i.putExtra(Intent.EXTRA_TEXT, text);
                            i.setClipData(ClipData.newUri(getContentResolver(), name, u));
                            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                            startActivity(Intent.createChooser(i, String.format(Locale.US, "Share %d proxies", n)));
                        }
                    });
                } catch (final Exception e) {
                    ui.post(new Runnable() { public void run() { toast("Share failed: " + e.getMessage()); } });
                }
            }
        }, "share").start();
    }

    private void saveToDownloads() {
        if (shown.isEmpty()) { toast("Nothing to save"); return; }
        String text = exportText(true);
        if (Build.VERSION.SDK_INT < 29 && Build.VERSION.SDK_INT >= 23
                && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            pendingSaveText = text;
            requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_WRITE);
            return;
        }
        doSave(text);
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        if (req == REQ_WRITE) {
            if (res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED && pendingSaveText != null) doSave(pendingSaveText);
            else toast("Storage permission denied");
            pendingSaveText = null;
        }
    }

    private void doSave(final String text) {
        final String name = fileName();
        new Thread(new Runnable() {
            public void run() {
                String msg;
                try {
                    if (Build.VERSION.SDK_INT >= 29) {
                        ContentResolver cr = getContentResolver();
                        ContentValues v = new ContentValues();
                        v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
                        v.put(MediaStore.MediaColumns.MIME_TYPE, "text/plain");
                        v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
                        v.put(MediaStore.MediaColumns.IS_PENDING, 1);
                        Uri u = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                        if (u == null) throw new Exception("MediaStore insert failed");
                        OutputStream os = cr.openOutputStream(u);
                        os.write(text.getBytes("UTF-8"));
                        os.close();
                        v.clear();
                        v.put(MediaStore.MediaColumns.IS_PENDING, 0);
                        cr.update(u, v, null, null);
                    } else {
                        File d = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
                        d.mkdirs();
                        FileOutputStream fo = new FileOutputStream(new File(d, name));
                        fo.write(text.getBytes("UTF-8"));
                        fo.close();
                    }
                    msg = "Saved Downloads/" + name;
                } catch (Exception e) {
                    msg = "Save failed: " + e.getMessage();
                }
                final String m = msg;
                ui.post(new Runnable() { public void run() { toast(m); } });
            }
        }, "save").start();
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    @Override
    protected void onDestroy() {
        if (isFinishing()) stopSearch();
        super.onDestroy();
    }

    // ------------------------------------------------------------------ list

    private class Adapter extends BaseAdapter {
        public int getCount() { return shown.size(); }
        public Object getItem(int i) { return shown.get(i); }
        public long getItemId(int i) { return i; }

        public View getView(int pos, View v, ViewGroup parent) {
            Holder h;
            Context c = MainActivity.this;
            if (v == null) {
                h = new Holder();
                LinearLayout row = Ui.row(c);
                row.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
                row.setPadding(Ui.dp(c, 12), Ui.dp(c, 9), Ui.dp(c, 12), Ui.dp(c, 9));
                row.setBackground(Ui.round(c, Ui.CARD, 10, Ui.LINE));
                LinearLayout left = Ui.col(c);
                h.addr = Ui.text(c, "", 15, Ui.TEXT, true);
                h.addr.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
                h.addr.setTextDirection(View.TEXT_DIRECTION_LTR);
                h.meta = Ui.text(c, "", 12, Ui.SUB, false);
                left.addView(h.addr);
                left.addView(h.meta);
                row.addView(left, Ui.lp(0, -2, 1));
                h.lat = Ui.text(c, "", 14, Ui.TEXT, true);
                h.lat.setGravity(Gravity.END);
                row.addView(h.lat);
                LinearLayout wrap = new LinearLayout(c);
                wrap.setPadding(0, Ui.dp(c, 3), 0, Ui.dp(c, 3));
                wrap.addView(row, Ui.lp(-1, -2, 1));
                v = wrap;
                v.setTag(h);
            } else {
                h = (Holder) v.getTag();
            }
            ProxyItem p = shown.get(pos);
            String cc = p.country != null ? Util.flag(p.country) + " " + p.country : "??";
            h.addr.setText(p.format(Store.withScheme(c)));
            String st = p.status == ProxyItem.ALIVE ? "alive" : p.status == ProxyItem.DEAD ? "dead" : "untested";
            String kind = p.proto.toUpperCase(Locale.US);
            if ("https".equals(p.proto) && p.status == ProxyItem.ALIVE) kind += p.tlsProxy ? " (TLS)" : " (CONNECT)";
            h.meta.setText(String.format(Locale.US, "%s · %s · %s · checked %s", cc, kind, st, Util.ago(p.checkedAt))
                    + (p.isp != null ? "\n" + p.isp : ""));
            if (p.status == ProxyItem.ALIVE) {
                h.lat.setText(String.format(Locale.US, "%d ms", p.latencyMs));
                h.lat.setTextColor(p.latencyMs < GREEN_MS ? Ui.GOOD : p.latencyMs < 4000 ? Ui.WARN : Ui.BAD);
            } else {
                h.lat.setText(p.status == ProxyItem.DEAD ? "\u2715" : "–");
                h.lat.setTextColor(p.status == ProxyItem.DEAD ? Ui.BAD : Ui.SUB);
            }
            return v;
        }
    }

    private static class Holder { TextView addr, meta, lat; }

    @Override
    protected void onResume() {
        super.onResume();
        if (Store.prefs(this).getBoolean("cleared", false)) {
            Store.putBool(this, "cleared", false);
            if (!running) synchronized (results) { results.clear(); }
        }
        if (adapter != null) { updateFormatChip(); refreshList(); }
    }

}
