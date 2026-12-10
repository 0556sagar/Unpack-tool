package com.sagar.sourcepeek;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** Home screen: pick a file, pick an installed app, or reopen a recent file. */
public class MainActivity extends Activity {
    private static final int REQ_OPEN = 11;
    private LinearLayout recentBox;
    private TextView busy;
    private SharedPreferences prefs;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        UiKit.styleWindow(this);
        prefs = getSharedPreferences("prefs", MODE_PRIVATE);
        Files.clearOldCache(this);

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(UiKit.BG);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = UiKit.dp(this, 20);
        root.setPadding(pad, UiKit.dp(this, 36), pad, pad);
        sv.addView(root);

        TextView logo = UiKit.mono(this, "</>", 40, UiKit.ACCENT);
        logo.setTypeface(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD);
        root.addView(logo);
        TextView name = UiKit.bold(this, "Source Peek", 30, UiKit.TEXT);
        root.addView(name);
        TextView sub = UiKit.tv(this, "Open an APK, .so or .sh and read what is inside: decompiled Java, smali, manifest, native symbols, scripts, raw hex.", 14, UiKit.MUTED);
        sub.setPadding(0, UiKit.dp(this, 6), 0, UiKit.dp(this, 22));
        root.addView(sub);

        root.addView(bigCard("Open a file", "Pick an .apk, .so, .sh, .dex or any file", UiKit.ACCENT, v -> pick()));
        root.addView(spacer(12));
        root.addView(bigCard("Installed apps", "Decompile any app on this phone", UiKit.CYAN,
                v -> startActivity(new Intent(this, AppsActivity.class))));

        busy = UiKit.mono(this, "", 13, UiKit.ACCENT);
        busy.setPadding(0, UiKit.dp(this, 16), 0, 0);
        root.addView(busy);

        TextView rh = UiKit.bold(this, "RECENT", 12, UiKit.MUTED);
        rh.setPadding(0, UiKit.dp(this, 26), 0, UiKit.dp(this, 8));
        root.addView(rh);
        recentBox = new LinearLayout(this);
        recentBox.setOrientation(LinearLayout.VERTICAL);
        root.addView(recentBox);

        TextView foot = UiKit.tv(this, "Static viewer. Nothing is uploaded and no file is ever executed.", 12, 0xFF4B5A63);
        foot.setPadding(0, UiKit.dp(this, 30), 0, 0);
        root.addView(foot);

        setContentView(sv);
        renderRecents();
        handleIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        handleIntent(i);
    }

    private View spacer(int dp) {
        View v = new View(this);
        v.setLayoutParams(UiKit.lp(1, UiKit.dp(this, dp)));
        return v;
    }

    private View bigCard(String title, String desc, int color, View.OnClickListener l) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(UiKit.box(this, UiKit.PANEL, 16, UiKit.LINE));
        c.setPadding(UiKit.dp(this, 18), UiKit.dp(this, 16), UiKit.dp(this, 18), UiKit.dp(this, 16));
        c.addView(UiKit.bold(this, title, 18, color));
        TextView d = UiKit.tv(this, desc, 13, UiKit.MUTED);
        d.setPadding(0, UiKit.dp(this, 3), 0, 0);
        c.addView(d);
        c.setOnClickListener(l);
        return c;
    }

    private void pick() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
        startActivityForResult(i, REQ_OPEN);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_OPEN && res == RESULT_OK && data != null && data.getData() != null) {
            Uri u = data.getData();
            try {
                getContentResolver().takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Exception ignored) {
            }
            importAndOpen(u, true);
        }
    }

    private void handleIntent(Intent i) {
        if (i != null && Intent.ACTION_VIEW.equals(i.getAction()) && i.getData() != null) {
            Uri u = i.getData();
            i.setAction(Intent.ACTION_MAIN); // do not re-handle on rotation
            if ("file".equals(u.getScheme()) && u.getPath() != null) {
                File f = new File(u.getPath());
                if (f.canRead()) {
                    Files.open(this, f, f.getName());
                    return;
                }
            }
            importAndOpen(u, false);
        }
    }

    private void importAndOpen(final Uri uri, final boolean remember) {
        busy.setText("Opening…");
        new Thread(() -> {
            try {
                String name = Files.displayName(this, uri);
                File f = Files.copyToCache(this, uri, name);
                runOnUiThread(() -> {
                    busy.setText("");
                    if (remember) addRecent(name, uri);
                    Files.open(this, f, name);
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    busy.setText("");
                    UiKit.toast(this, "Could not open: " + e.getMessage());
                });
            }
        }).start();
    }

    // ------------------------------------------------------------------ recents

    private List<String[]> loadRecents() {
        List<String[]> out = new ArrayList<>();
        String s = prefs.getString("recents", "");
        for (String line : s.split("\n")) {
            String[] p = line.split("\t");
            if (p.length == 2) out.add(p);
        }
        return out;
    }

    private void addRecent(String name, Uri uri) {
        List<String[]> l = loadRecents();
        for (int i = l.size() - 1; i >= 0; i--) if (l.get(i)[1].equals(uri.toString())) l.remove(i);
        l.add(0, new String[]{name.replace("\t", " ").replace("\n", " "), uri.toString()});
        while (l.size() > 8) l.remove(l.size() - 1);
        StringBuilder sb = new StringBuilder();
        for (String[] p : l) sb.append(p[0]).append('\t').append(p[1]).append('\n');
        prefs.edit().putString("recents", sb.toString()).apply();
        renderRecents();
    }

    private void renderRecents() {
        recentBox.removeAllViews();
        List<String[]> l = loadRecents();
        if (l.isEmpty()) {
            recentBox.addView(UiKit.tv(this, "Files you open will show up here.", 13, 0xFF4B5A63));
            return;
        }
        for (final String[] p : l) {
            TextView t = UiKit.mono(this, p[0], 13, UiKit.TEXT);
            t.setSingleLine(true);
            t.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
            t.setGravity(Gravity.CENTER_VERTICAL);
            t.setBackground(UiKit.box(this, UiKit.PANEL, 10, 0));
            t.setPadding(UiKit.dp(this, 14), UiKit.dp(this, 12), UiKit.dp(this, 14), UiKit.dp(this, 12));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = UiKit.dp(this, 6);
            t.setOnClickListener(v -> importAndOpen(Uri.parse(p[1]), false));
            recentBox.addView(t, lp);
        }
    }
}
