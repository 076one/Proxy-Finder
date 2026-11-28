package com.hark.proxyfinder;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.Window;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.List;
import java.util.Locale;

public class SettingsActivity extends Activity {
    private EditText eTimeout, eThreads, eMax, eGeo;
    private LinearLayout customBox;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        if (Build.VERSION.SDK_INT >= 21) getWindow().setStatusBarColor(Ui.PRIMARY_DARK);
        final Context c = this;

        LinearLayout root = Ui.col(c);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        root.setBackgroundColor(Ui.BG);
        LinearLayout top = Ui.row(c);
        top.setBackgroundColor(Ui.PRIMARY);
        top.setPadding(Ui.dp(c, 8), Ui.dp(c, 12), Ui.dp(c, 16), Ui.dp(c, 12));
        TextView back = Ui.text(c, "\u2190", 22, Color.WHITE, true);
        back.setPadding(Ui.dp(c, 10), 0, Ui.dp(c, 14), 0);
        back.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { finish(); } });
        top.addView(back);
        top.addView(Ui.text(c, "Settings", 20, Color.WHITE, true));
        root.addView(top);

        ScrollView sv = new ScrollView(c);
        LinearLayout body = Ui.col(c);
        body.setPadding(Ui.dp(c, 14), Ui.dp(c, 8), Ui.dp(c, 14), Ui.dp(c, 24));
        sv.addView(body);
        root.addView(sv, Ui.lp(-1, 0, 1));

        // --- testing
        section(body, "Live test", "تست زنده");
        eTimeout = numberRow(body, "Timeout (seconds)", "مهلت هر تست (ثانیه) · پیش‌فرض ۶", Store.timeoutS(c));
        eThreads = numberRow(body, "Concurrency (threads)", "تعداد تست هم‌زمان · پیش‌فرض ۶۴", Store.threads(c));
        eMax = numberRow(body, "Max proxies per protocol", "حداکثر پروکسی برای هر پروتکل در هر جستجو", Store.maxTest(c));
        eGeo = numberRow(body, "GeoIP lookups per search", "استعلام کشور (ip-api.com، حدود ۱۵۰۰ در دقیقه)", Store.geoBudget(c));
        TextView save = Ui.button(c, "Save", true);
        save.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { saveNumbers(); } });
        body.addView(save, Ui.margins(c, -1, -2, 0, 0, 8, 0, 0));

        // --- export format
        section(body, "Export format", "قالب خروجی");
        RadioGroup rg = new RadioGroup(c);
        final RadioButton r1 = new RadioButton(c), r2 = new RadioButton(c);
        r1.setText("ip:port");
        r2.setText("scheme://ip:port  (socks5://1.2.3.4:1080)");
        r1.setId(View.generateViewId());
        r2.setId(View.generateViewId());
        rg.addView(r1);
        rg.addView(r2);
        (Store.withScheme(c) ? r2 : r1).setChecked(true);
        rg.setOnCheckedChangeListener(new RadioGroup.OnCheckedChangeListener() {
            public void onCheckedChanged(RadioGroup g, int id) { Store.putBool(SettingsActivity.this, "scheme", id == r2.getId()); }
        });
        body.addView(rg);

        // --- custom sources
        section(body, "Custom sources", "منبع دلخواه (فایل متنی، هر خط ip:port)");
        final EditText url = new EditText(c);
        url.setHint("https://example.com/list.txt");
        url.setSingleLine(true);
        url.setTextDirection(View.TEXT_DIRECTION_LTR);
        body.addView(url);
        LinearLayout addRow = Ui.row(c);
        final Spinner sp = new Spinner(c);
        sp.setAdapter(new ArrayAdapter<>(c, android.R.layout.simple_spinner_dropdown_item, Util.PROTOS));
        addRow.addView(sp, Ui.lp(0, -2, 1));
        TextView add = Ui.button(c, "Add", true);
        add.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                String u = url.getText().toString().trim();
                if (!(u.startsWith("http://") || u.startsWith("https://")) || u.contains("|") || u.contains(" ")) {
                    toast("Enter a full http(s):// URL");
                    return;
                }
                List<String> l = Store.customSources(SettingsActivity.this);
                l.add(Util.PROTOS[sp.getSelectedItemPosition()] + "|" + u);
                Store.setCustomSources(SettingsActivity.this, l);
                url.setText("");
                renderCustom();
            }
        });
        addRow.addView(add);
        body.addView(addRow, Ui.margins(c, -1, -2, 0, 0, 4, 0, 0));
        customBox = Ui.col(c);
        body.addView(customBox);
        renderCustom();

        // --- built-in sources
        section(body, "Built-in sources", "منابع داخلی (assets/sources.json)");
        for (final Sources.Source s : Sources.loadAll(c)) {
            if (s.custom) continue;
            CheckBox cb = new CheckBox(c);
            String label = s.name + "  [" + s.protocol + (s.country != null ? ", " + s.country : "") + "]";
            if (s.note != null) label += "\n" + s.note;
            cb.setText(label);
            cb.setTextSize(13);
            cb.setChecked(s.enabled);
            final boolean def = s.enabled ^ Store.disabledSources(c).contains(s.name);
            cb.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                public void onCheckedChanged(CompoundButton v, boolean on) {
                    Store.setSourceFlipped(SettingsActivity.this, s.name, on != def);
                }
            });
            body.addView(cb);
        }

        // --- maintenance
        section(body, "Data", "داده‌ها");
        TextView clearGeo = Ui.button(c, "Clear GeoIP cache", false);
        clearGeo.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                new File(getFilesDir(), "geo.json").delete();
                toast("GeoIP cache cleared");
            }
        });
        body.addView(clearGeo, Ui.margins(c, -1, -2, 0, 0, 4, 0, 0));
        TextView clearRes = Ui.button(c, "Clear saved results", false);
        clearRes.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                new File(getFilesDir(), "results.json").delete();
                Store.putBool(SettingsActivity.this, "cleared", true);
                toast("Saved results cleared");
            }
        });
        body.addView(clearRes, Ui.margins(c, -1, -2, 0, 0, 8, 0, 0));

        TextView warn = Ui.text(c, "Public proxies are run by unknown people. Don't send passwords or personal data through them unless the site uses HTTPS.", 12, Ui.SUB, false);
        body.addView(warn, Ui.margins(c, -1, -2, 0, 0, 16, 0, 0));
        body.addView(Ui.faHint(c, "پروکسی‌های عمومی را افراد ناشناس اداره می‌کنند؛ اطلاعات حساس را بدون HTTPS نفرستید."));
        section(body, "Update", "به‌روزرسانی");
        TextView upd = Ui.button(c, "Check for updates", false);
        upd.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { new Updater(SettingsActivity.this).check(false); }
        });
        body.addView(upd, Ui.margins(c, -1, -2, 0, 0, 4, 0, 0));
        body.addView(Ui.faHint(c, "نسخه‌ی جدید از GitHub دانلود و نصب می‌شود. برنامه روزی یک بار خودش هم چک می‌کند."));
        body.addView(Ui.text(c, "Proxy Finder " + Updater.currentVersion(this), 12, Ui.SUB, false), Ui.margins(c, -1, -2, 0, 0, 12, 0, 0));

        setContentView(root);
    }

    private void section(LinearLayout body, String en, String fa) {
        TextView t = Ui.text(this, en, 15, Ui.PRIMARY, true);
        body.addView(t, Ui.margins(this, -1, -2, 0, 0, 18, 0, 0));
        body.addView(Ui.faHint(this, fa));
        body.addView(Ui.divider(this), Ui.margins(this, -1, Math.max(1, Ui.dp(this, 1)), 0, 0, 4, 0, 4));
    }

    private EditText numberRow(LinearLayout body, String label, String fa, int value) {
        LinearLayout r = Ui.row(this);
        LinearLayout l = Ui.col(this);
        l.addView(Ui.text(this, label, 14, Ui.TEXT, false));
        l.addView(Ui.faHint(this, fa));
        r.addView(l, Ui.lp(0, -2, 1));
        EditText e = Ui.numberField(this, value);
        e.setMinWidth(Ui.dp(this, 90));
        r.addView(e);
        body.addView(r, Ui.margins(this, -1, -2, 0, 0, 6, 0, 0));
        return e;
    }

    private void saveNumbers() {
        int t = Util.parseIntSafe(eTimeout.getText().toString(), Store.DEF_TIMEOUT_S, 1, 60);
        int th = Util.parseIntSafe(eThreads.getText().toString(), Store.DEF_THREADS, 1, 256);
        int mx = Util.parseIntSafe(eMax.getText().toString(), Store.DEF_MAX_TEST, 10, 100000);
        int g = Util.parseIntSafe(eGeo.getText().toString(), Store.DEF_GEO_BUDGET, 0, 20000);
        Store.putInt(this, "timeout", t);
        Store.putInt(this, "threads", th);
        Store.putInt(this, "maxTest", mx);
        Store.putInt(this, "geoBudget", g);
        eTimeout.setText(String.valueOf(t));
        eThreads.setText(String.valueOf(th));
        eMax.setText(String.valueOf(mx));
        eGeo.setText(String.valueOf(g));
        toast(String.format(Locale.US, "Saved: %ds timeout, %d threads, max %d, GeoIP %d", t, th, mx, g));
    }

    private void renderCustom() {
        customBox.removeAllViews();
        final List<String> l = Store.customSources(this);
        if (l.isEmpty()) {
            customBox.addView(Ui.text(this, "None yet", 13, Ui.SUB, false));
            return;
        }
        for (int i = 0; i < l.size(); i++) {
            final int idx = i;
            String line = l.get(i);
            int bar = line.indexOf('|');
            LinearLayout r = Ui.row(this);
            TextView t = Ui.text(this, line.substring(0, bar).toUpperCase(Locale.US) + "  " + line.substring(bar + 1), 13, Ui.TEXT, false);
            t.setTextDirection(View.TEXT_DIRECTION_LTR);
            r.addView(t, Ui.lp(0, -2, 1));
            TextView x = Ui.text(this, "\u2715", 18, Ui.BAD, true);
            x.setPadding(Ui.dp(this, 12), Ui.dp(this, 6), Ui.dp(this, 6), Ui.dp(this, 6));
            x.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    List<String> cur = Store.customSources(SettingsActivity.this);
                    if (idx < cur.size()) cur.remove(idx);
                    Store.setCustomSources(SettingsActivity.this, cur);
                    renderCustom();
                }
            });
            r.addView(x);
            customBox.addView(r);
        }
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }
}
