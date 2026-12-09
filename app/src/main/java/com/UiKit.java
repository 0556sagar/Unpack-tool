package com.sagar.sourcepeek;

import android.app.Activity;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/** Tiny programmatic UI toolkit so the app needs no layout files or support libraries. */
final class UiKit {
    private UiKit() {}

    static final int BG = 0xFF0A0D0F, PANEL = 0xFF11161A, PANEL2 = 0xFF171E23, LINE = 0xFF222C33,
            TEXT = 0xFFD7E2E8, MUTED = 0xFF7F929C, ACCENT = 0xFF3DDC84, ACCENT_DIM = 0xFF16382A,
            DANGER = 0xFFFF5B5B, WARN = 0xFFFFB02E, CYAN = 0xFF35D0FF;

    static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    static void styleWindow(Activity a) {
        a.getWindow().setStatusBarColor(BG);
        a.getWindow().setNavigationBarColor(BG);
        a.getWindow().getDecorView().setBackgroundColor(BG);
    }

    static GradientDrawable box(Context c, int fill, float radiusDp, int stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(c, radiusDp));
        if (stroke != 0) g.setStroke(dp(c, 1), stroke);
        return g;
    }

    static TextView tv(Context c, CharSequence t, float sp, int color) {
        TextView v = new TextView(c);
        v.setText(t);
        v.setTextSize(sp);
        v.setTextColor(color);
        return v;
    }

    static TextView bold(Context c, CharSequence t, float sp, int color) {
        TextView v = tv(c, t, sp, color);
        v.setTypeface(Typeface.DEFAULT_BOLD);
        return v;
    }

    static TextView mono(Context c, CharSequence t, float sp, int color) {
        TextView v = tv(c, t, sp, color);
        v.setTypeface(Typeface.MONOSPACE);
        return v;
    }

    static LinearLayout.LayoutParams lp(int w, int h) {
        return new LinearLayout.LayoutParams(w, h);
    }

    static LinearLayout.LayoutParams weight(float w) {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, w);
    }

    static View divider(Context c) {
        View v = new View(c);
        v.setBackgroundColor(LINE);
        v.setLayoutParams(lp(ViewGroup.LayoutParams.MATCH_PARENT, 1));
        return v;
    }

    /** Header bar: back arrow, title/subtitle and optional action views on the right. */
    static LinearLayout topBar(final Activity a, CharSequence title, CharSequence sub, View... actions) {
        LinearLayout bar = new LinearLayout(a);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(PANEL);
        bar.setPadding(dp(a, 4), dp(a, 6), dp(a, 6), dp(a, 6));

        TextView back = tv(a, "←", 22, TEXT);
        back.setGravity(Gravity.CENTER);
        back.setPadding(dp(a, 14), 0, dp(a, 14), 0);
        back.setOnClickListener(v -> a.onBackPressed());
        bar.addView(back, lp(ViewGroup.LayoutParams.WRAP_CONTENT, dp(a, 44)));

        LinearLayout titles = new LinearLayout(a);
        titles.setOrientation(LinearLayout.VERTICAL);
        TextView t = bold(a, title, 16, TEXT);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        titles.addView(t);
        if (sub != null) {
            TextView s = tv(a, sub, 12, MUTED);
            s.setSingleLine(true);
            s.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            s.setId(View.generateViewId());
            titles.addView(s);
            titles.setTag(s);
        }
        bar.addView(titles, weight(1));
        bar.setTag(titles);
        for (View v : actions) bar.addView(v);
        return bar;
    }

    static void setSubtitle(LinearLayout bar, CharSequence text) {
        View titles = (View) bar.getTag();
        if (titles != null && titles.getTag() instanceof TextView) ((TextView) titles.getTag()).setText(text);
    }

    static TextView action(Context c, String label) {
        TextView v = bold(c, label, 14, ACCENT);
        v.setGravity(Gravity.CENTER);
        v.setPadding(dp(c, 12), 0, dp(c, 12), 0);
        v.setMinimumHeight(dp(c, 44));
        return v;
    }

    static TextView chip(Context c, CharSequence label, boolean selected) {
        TextView v = tv(c, label, 13, selected ? 0xFF04120A : MUTED);
        v.setTypeface(selected ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        v.setBackground(box(c, selected ? ACCENT : PANEL2, 18, selected ? 0 : LINE));
        v.setPadding(dp(c, 14), dp(c, 7), dp(c, 14), dp(c, 7));
        return v;
    }

    static int tokenColor(int type) {
        switch (type) {
            case 1: return 0xFF6B7F8A;  // comment
            case 2: return 0xFFE6C07B;  // string
            case 3: return 0xFFC792EA;  // keyword
            case 4: return 0xFFF78C6C;  // number
            case 5: return 0xFF82AAFF;  // variable / attribute
            case 6: return ACCENT;      // heading / directive / label
            case 7: return 0xFF89DDFF;  // type
            case 8: return DANGER;
            case 9: return WARN;
            case 10: return CYAN;
            case 11: return 0xFF9AA7AD;
            default: return TEXT;
        }
    }

    static void toast(Context c, String msg) {
        Toast.makeText(c, msg, Toast.LENGTH_SHORT).show();
    }
}
