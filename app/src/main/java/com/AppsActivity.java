package com.sagar.sourcepeek;

import android.app.Activity;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Lists installed apps; tap one to open its base.apk in the explorer. */
public class AppsActivity extends Activity {
    private static final class App {
        String label, pkg, apk;
        Drawable icon;
        boolean system;
        long size;
    }

    private final List<App> all = new ArrayList<>();
    private final List<App> shown = new ArrayList<>();
    private BaseAdapter adapter;
    private EditText search;
    private TextView status, sysChip;
    private boolean showSystem = false;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        UiKit.styleWindow(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(UiKit.BG);
        root.addView(UiKit.topBar(this, "Installed apps", "open any app's APK and read its code"), UiKit.lp(-1, -2));

        search = new EditText(this);
        search.setSingleLine(true);
        search.setHint("search by name or package…");
        search.setHintTextColor(UiKit.MUTED);
        search.setTextColor(UiKit.TEXT);
        search.setTextSize(14);
        search.setBackground(UiKit.box(this, UiKit.PANEL2, 10, UiKit.LINE));
        search.setPadding(UiKit.dp(this, 12), UiKit.dp(this, 8), UiKit.dp(this, 12), UiKit.dp(this, 8));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2);
        slp.setMargins(UiKit.dp(this, 10), UiKit.dp(this, 8), UiKit.dp(this, 10), UiKit.dp(this, 4));
        root.addView(search, slp);

        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(UiKit.dp(this, 10), UiKit.dp(this, 2), UiKit.dp(this, 10), UiKit.dp(this, 6));
        sysChip = UiKit.chip(this, "System apps: hidden", false);
        sysChip.setOnClickListener(v -> {
            showSystem = !showSystem;
            sysChip.setText("System apps: " + (showSystem ? "shown" : "hidden"));
            filter();
        });
        bar.addView(sysChip);
        status = UiKit.mono(this, "Loading…", 12, UiKit.MUTED);
        status.setPadding(UiKit.dp(this, 12), 0, 0, 0);
        bar.addView(status);
        root.addView(bar, UiKit.lp(-1, -2));
        root.addView(UiKit.divider(this));

        ListView list = new ListView(this);
        list.setDivider(null);
        list.setFastScrollEnabled(true);
        list.setBackgroundColor(UiKit.BG);
        list.setCacheColorHint(UiKit.BG);
        adapter = new Adapter();
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, pos, id) -> {
            App a = shown.get(pos);
            File f = new File(a.apk);
            if (!f.canRead()) {
                UiKit.toast(this, "This APK is not readable on this device");
                return;
            }
            startActivity(new android.content.Intent(this, ProjectActivity.class)
                    .putExtra(ProjectActivity.X_PATH, a.apk).putExtra(ProjectActivity.X_TITLE, a.label)
                    .putExtra(ProjectActivity.X_ZIP, true));
        });
        root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1f));
        setContentView(root);

        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b2, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b2, int c) {}
            @Override public void afterTextChanged(Editable s) { filter(); }
        });

        new Thread(() -> {
            PackageManager pm = getPackageManager();
            List<App> tmp = new ArrayList<>();
            for (ApplicationInfo ai : pm.getInstalledApplications(0)) {
                App a = new App();
                a.pkg = ai.packageName;
                a.apk = ai.sourceDir;
                a.label = String.valueOf(pm.getApplicationLabel(ai));
                a.system = (ai.flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0;
                a.size = new File(ai.sourceDir).length();
                try {
                    a.icon = pm.getApplicationIcon(ai);
                } catch (Exception ignored) {
                }
                tmp.add(a);
            }
            Collections.sort(tmp, (x, y) -> x.label.compareToIgnoreCase(y.label));
            runOnUiThread(() -> {
                all.addAll(tmp);
                filter();
            });
        }).start();
    }

    private void filter() {
        String q = search.getText().toString().trim().toLowerCase(Locale.ROOT);
        shown.clear();
        for (App a : all) {
            if (a.system && !showSystem && q.isEmpty()) continue;
            if (q.isEmpty() || a.label.toLowerCase(Locale.ROOT).contains(q) || a.pkg.toLowerCase(Locale.ROOT).contains(q)) shown.add(a);
        }
        status.setText(shown.size() + " apps");
        adapter.notifyDataSetChanged();
    }

    private final class Adapter extends BaseAdapter {
        @Override public int getCount() { return shown.size(); }
        @Override public Object getItem(int i) { return null; }
        @Override public long getItemId(int i) { return i; }

        @Override
        public View getView(int pos, View v, ViewGroup parent) {
            LinearLayout row;
            ImageView icon;
            TextView name, pkg, size;
            if (v == null) {
                row = new LinearLayout(AppsActivity.this);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(UiKit.dp(AppsActivity.this, 14), UiKit.dp(AppsActivity.this, 8),
                        UiKit.dp(AppsActivity.this, 14), UiKit.dp(AppsActivity.this, 8));
                icon = new ImageView(AppsActivity.this);
                row.addView(icon, new LinearLayout.LayoutParams(UiKit.dp(AppsActivity.this, 40), UiKit.dp(AppsActivity.this, 40)));
                LinearLayout col = new LinearLayout(AppsActivity.this);
                col.setOrientation(LinearLayout.VERTICAL);
                name = UiKit.tv(AppsActivity.this, "", 15, UiKit.TEXT);
                name.setSingleLine(true);
                pkg = UiKit.mono(AppsActivity.this, "", 11, UiKit.MUTED);
                pkg.setSingleLine(true);
                col.addView(name);
                col.addView(pkg);
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, -2, 1f);
                clp.leftMargin = UiKit.dp(AppsActivity.this, 12);
                row.addView(col, clp);
                size = UiKit.mono(AppsActivity.this, "", 11, UiKit.MUTED);
                row.addView(size);
                row.setTag(new View[]{icon, name, pkg, size});
            } else {
                row = (LinearLayout) v;
                View[] h = (View[]) row.getTag();
                icon = (ImageView) h[0];
                name = (TextView) h[1];
                pkg = (TextView) h[2];
                size = (TextView) h[3];
            }
            App a = shown.get(pos);
            icon.setImageDrawable(a.icon);
            name.setText(a.label);
            pkg.setText(a.pkg);
            size.setText(AssetsView.human(a.size));
            return row;
        }
    }
}
