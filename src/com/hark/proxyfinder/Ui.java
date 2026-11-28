package com.hark.proxyfinder;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.text.method.NumberKeyListener;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Plain-View helpers for a light Material-like look (no AppCompat, no XML layouts). */
public final class Ui {
    private Ui() {}

    public static final int PRIMARY = 0xFF1976D2, PRIMARY_DARK = 0xFF0D47A1, ACCENT = 0xFFFFC107;
    public static final int BG = 0xFFF5F7FA, CARD = 0xFFFFFFFF, TEXT = 0xFF1B1F24, SUB = 0xFF5F6B7A, LINE = 0xFFE1E6EC;
    public static final int GOOD = 0xFF2E7D32, WARN = 0xFFEF6C00, BAD = 0xFFC62828;

    public static int dp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics()));
    }

    public static GradientDrawable round(Context c, int color, float radiusDp, int strokeColor) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(c, radiusDp));
        if (strokeColor != 0) g.setStroke(dp(c, 1), strokeColor);
        return g;
    }

    public static TextView text(Context c, String s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return t;
    }

    /** Short Persian hint line; RTL-aware so it renders correctly inside an LTR layout. */
    public static TextView faHint(Context c, String s) {
        TextView t = text(c, s, 12, SUB, false);
        t.setTextDirection(View.TEXT_DIRECTION_ANY_RTL);
        t.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        return t;
    }

    public static TextView button(Context c, String label, boolean filled) {
        TextView b = text(c, label, 14, filled ? Color.WHITE : PRIMARY, true);
        b.setGravity(Gravity.CENTER);
        int ph = dp(c, 14), pv = dp(c, 9);
        b.setPadding(ph, pv, ph, pv);
        StateListDrawable sl = new StateListDrawable();
        sl.addState(new int[]{android.R.attr.state_pressed}, round(c, filled ? PRIMARY_DARK : 0xFFE3F2FD, 20, filled ? 0 : PRIMARY));
        sl.addState(new int[]{-android.R.attr.state_enabled}, round(c, 0xFFB0BEC5, 20, 0));
        sl.addState(new int[]{}, round(c, filled ? PRIMARY : CARD, 20, filled ? 0 : PRIMARY));
        b.setBackground(sl);
        b.setClickable(true);
        b.setFocusable(true);
        return b;
    }

    /** Toggle chip / segment: call styleChip after changing the selected state. */
    public static TextView chip(Context c, String label) {
        TextView t = text(c, label, 13, TEXT, true);
        t.setGravity(Gravity.CENTER);
        int ph = dp(c, 12), pv = dp(c, 7);
        t.setPadding(ph, pv, ph, pv);
        t.setClickable(true);
        styleChip(t, false);
        return t;
    }

    public static void styleChip(TextView t, boolean on) {
        Context c = t.getContext();
        t.setSelected(on);
        t.setTextColor(on ? Color.WHITE : TEXT);
        t.setBackground(round(c, on ? PRIMARY : CARD, 18, on ? 0 : LINE));
    }

    public static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    public static LinearLayout col(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    public static LinearLayout.LayoutParams lp(int w, int h, float weight) {
        return new LinearLayout.LayoutParams(w, h, weight);
    }

    public static LinearLayout.LayoutParams margins(Context c, int w, int h, float weight, int l, int t, int r, int b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h, weight);
        p.setMargins(dp(c, l), dp(c, t), dp(c, r), dp(c, b));
        return p;
    }

    /**
     * Number field that accepts ASCII, Persian (U+06F0) and Arabic-Indic (U+0660) digits and
     * rewrites them to ASCII as they are typed (a plain TYPE_CLASS_NUMBER field would silently
     * drop Persian digits from some keyboards).
     */
    public static EditText numberField(Context c, int value) {
        final EditText e = new EditText(c);
        e.setSingleLine(true);
        e.setKeyListener(new NumberKeyListener() {
            @Override protected char[] getAcceptedChars() {
                return "0123456789\u06F0\u06F1\u06F2\u06F3\u06F4\u06F5\u06F6\u06F7\u06F8\u06F9\u0660\u0661\u0662\u0663\u0664\u0665\u0666\u0667\u0668\u0669".toCharArray();
            }
            @Override public int getInputType() { return InputType.TYPE_CLASS_NUMBER; }
        });
        e.setText(String.valueOf(value));
        e.setTextDirection(View.TEXT_DIRECTION_LTR);
        e.addTextChangedListener(new TextWatcher() {
            boolean busy;
            public void beforeTextChanged(CharSequence s, int a, int b, int d) {}
            public void onTextChanged(CharSequence s, int a, int b, int d) {}
            public void afterTextChanged(Editable s) {
                if (busy) return;
                String n = Util.normalizeDigits(s.toString());
                if (!n.equals(s.toString())) {
                    busy = true;
                    s.replace(0, s.length(), n);
                    busy = false;
                }
            }
        });
        return e;
    }

    public static View divider(Context c) {
        View v = new View(c);
        v.setBackgroundColor(LINE);
        v.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, dp(c, 1) / 2 + 1)));
        return v;
    }
}
