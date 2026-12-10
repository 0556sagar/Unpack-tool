package com.sagar.sourcepeek;

import android.app.Activity;
import android.content.Context;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import com.sagar.sourcepeek.core.DexFile;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/** "Sources" tab: package tree with class counts; tap a class to read its decompiled Java. */
final class SourcesView extends LinearLayout implements ProjectActivity.Tab {
    private static final class Row {
        String label, sub;
        boolean dir;
        int count, classIdx = -1;
        String pkg;
    }

    private final Project project;
    private final Activity host;
    private final EditText search;
    private final TextView crumb, status, innerChip;
    private final ListView list;
    private final List<Row> rows = new ArrayList<>();
    private final BaseAdapter adapter;
    private String prefix = "";
    private boolean showInner = false;

    SourcesView(Activity host, Project project) {
        super(host);
        this.host = host;
        this.project = project;
        setOrientation(VERTICAL);

        search = new EditText(host);
        search.setSingleLine(true);
        search.setHint("search classes, e.g. okhttp or MainActivity");
        search.setHintTextColor(UiKit.MUTED);
        search.setTextColor(UiKit.TEXT);
        search.setTextSize(14);
        search.setBackground(UiKit.box(host, UiKit.PANEL2, 10, UiKit.LINE));
        search.setPadding(UiKit.dp(host, 12), UiKit.dp(host, 8), UiKit.dp(host, 12), UiKit.dp(host, 8));
        LayoutParams slp = new LayoutParams(-1, -2);
        slp.setMargins(UiKit.dp(host, 10), UiKit.dp(host, 8), UiKit.dp(host, 10), UiKit.dp(host, 4));
        addView(search, slp);

        LinearLayout bar = new LinearLayout(host);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(UiKit.dp(host, 10), UiKit.dp(host, 2), UiKit.dp(host, 10), UiKit.dp(host, 6));
        crumb = UiKit.mono(host, "", 12, UiKit.ACCENT);
        crumb.setSingleLine(true);
        crumb.setEllipsize(TextUtils.TruncateAt.START);
        bar.addView(crumb, new LayoutParams(0, -2, 1f));
        innerChip = UiKit.chip(host, "inner: hidden", false);
        innerChip.setOnClickListener(v -> {
            showInner = !showInner;
            innerChip.setText("inner: " + (showInner ? "shown" : "hidden"));
            rebuild();
        });
        bar.addView(innerChip);
        addView(bar, new LayoutParams(-1, -2));

        status = UiKit.mono(host, "", 12, UiKit.MUTED);
        status.setPadding(UiKit.dp(host, 14), 0, UiKit.dp(host, 14), UiKit.dp(host, 6));
        addView(status, new LayoutParams(-1, -2));
        addView(UiKit.divider(host));

        list = new ListView(host);
        list.setDivider(null);
        list.setFastScrollEnabled(true);
        list.setBackgroundColor(UiKit.BG);
        list.setCacheColorHint(UiKit.BG);
        adapter = new RowAdapter();
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, pos, id) -> click(rows.get(pos)));
        addView(list, new LayoutParams(-1, 0, 1f));

        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) { rebuild(); }
        });
        rebuild();
    }

    @Override
    public void onReady() {
        rebuild();
    }

    @Override
    public boolean onBack() {
        if (search.getText().length() > 0) {
            search.setText("");
            return true;
        }
        if (!prefix.isEmpty()) {
            int i = prefix.lastIndexOf('.', prefix.length() - 2);
            prefix = i < 0 ? "" : prefix.substring(0, i + 1);
            rebuild();
            return true;
        }
        return false;
    }

    @Override public void onShow() {}
    @Override public void onActivityResult(int req, int res, android.content.Intent data) {}

    private void click(Row r) {
        if (r.dir) {
            prefix = r.pkg;
            if (search.getText().length() > 0) search.setText("");
            else rebuild();
            return;
        }
        if (r.classIdx < 0) return;
        int i = r.classIdx;
        String simple = project.names[i].substring(project.names[i].lastIndexOf('.') + 1);
        ViewerActivity.start(host, "java", project.path, project.dexEntry(i), simple, project.descs[i]);
    }

    private void rebuild() {
        rows.clear();
        if (!project.ready) {
            status.setText("Indexing classes…");
            adapter.notifyDataSetChanged();
            return;
        }
        if (project.loadError != null) {
            status.setText("Could not read DEX: " + project.loadError);
            status.setTextColor(UiKit.DANGER);
            adapter.notifyDataSetChanged();
            return;
        }
        if (project.names.length == 0) {
            status.setText("No classes.dex in this file, so there is no code to decompile.");
            adapter.notifyDataSetChanged();
            return;
        }
        String q = search.getText().toString().trim().toLowerCase(Locale.ROOT);
        String[] names = project.names;
        if (!q.isEmpty()) {
            crumb.setText("search results");
            int n = 0;
            for (int i = 0; i < names.length && n < 2000; i++) {
                if (!showInner && names[i].indexOf('$') >= 0) continue;
                if (names[i].toLowerCase(Locale.ROOT).contains(q)) {
                    Row r = new Row();
                    int dot = names[i].lastIndexOf('.');
                    r.label = names[i].substring(dot + 1);
                    r.sub = dot < 0 ? "" : names[i].substring(0, dot);
                    r.classIdx = i;
                    rows.add(r);
                    n++;
                }
            }
            status.setText(n + (n >= 2000 ? "+" : "") + " matches");
        } else {
            crumb.setText(prefix.isEmpty() ? "/" : "/" + prefix.replace('.', '/'));
            if (!prefix.isEmpty()) {
                Row up = new Row();
                up.dir = true;
                up.label = "..";
                int i = prefix.lastIndexOf('.', prefix.length() - 2);
                up.pkg = i < 0 ? "" : prefix.substring(0, i + 1);
                rows.add(up);
            }
            TreeMap<String, Integer> dirs = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
            List<Row> classes = new ArrayList<>();
            int total = 0;
            for (int i = 0; i < names.length; i++) {
                String nm = names[i];
                if (!nm.startsWith(prefix)) continue;
                if (!showInner && nm.indexOf('$') >= 0) continue;
                total++;
                String rest = nm.substring(prefix.length());
                int dot = rest.indexOf('.');
                if (dot >= 0) {
                    String d = rest.substring(0, dot);
                    Integer c = dirs.get(d);
                    dirs.put(d, c == null ? 1 : c + 1);
                } else {
                    Row r = new Row();
                    r.label = rest;
                    r.classIdx = i;
                    classes.add(r);
                }
            }
            for (Map.Entry<String, Integer> e : dirs.entrySet()) {
                Row r = new Row();
                r.dir = true;
                r.label = e.getKey() + "/";
                r.pkg = prefix + e.getKey() + ".";
                r.count = e.getValue();
                rows.add(r);
            }
            rows.addAll(classes);
            status.setText(total + " classes here · " + project.names.length + " total · "
                    + (JadxBridge.available() ? "decompiled with " + JadxBridge.engineInfo() : "smali only (no jadx in this build)"));
        }
        status.setTextColor(UiKit.MUTED);
        adapter.notifyDataSetChanged();
    }

    private final class RowAdapter extends BaseAdapter {
        @Override public int getCount() { return rows.size(); }
        @Override public Object getItem(int i) { return null; }
        @Override public long getItemId(int i) { return i; }

        @Override
        public View getView(int pos, View v, ViewGroup parent) {
            Context c = host;
            LinearLayout row;
            TextView icon, name, sub, count;
            if (v == null) {
                row = new LinearLayout(c);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(UiKit.dp(c, 14), UiKit.dp(c, 9), UiKit.dp(c, 14), UiKit.dp(c, 9));
                icon = UiKit.mono(c, "", 15, UiKit.ACCENT);
                icon.setGravity(Gravity.CENTER);
                row.addView(icon, new LayoutParams(UiKit.dp(c, 34), -2));
                LinearLayout col = new LinearLayout(c);
                col.setOrientation(VERTICAL);
                name = UiKit.mono(c, "", 14, UiKit.TEXT);
                name.setSingleLine(true);
                name.setEllipsize(TextUtils.TruncateAt.END);
                sub = UiKit.mono(c, "", 11, UiKit.MUTED);
                sub.setSingleLine(true);
                sub.setEllipsize(TextUtils.TruncateAt.START);
                col.addView(name);
                col.addView(sub);
                row.addView(col, new LayoutParams(0, -2, 1f));
                count = UiKit.mono(c, "", 11, UiKit.MUTED);
                count.setBackground(UiKit.box(c, UiKit.PANEL2, 8, 0));
                count.setPadding(UiKit.dp(c, 8), UiKit.dp(c, 2), UiKit.dp(c, 8), UiKit.dp(c, 2));
                row.addView(count);
                row.setTag(new TextView[]{icon, name, sub, count});
            } else {
                row = (LinearLayout) v;
                TextView[] h = (TextView[]) row.getTag();
                icon = h[0];
                name = h[1];
                sub = h[2];
                count = h[3];
            }
            Row r = rows.get(pos);
            icon.setText(r.dir ? "▸" : "{}");
            icon.setTextColor(r.dir ? UiKit.CYAN : UiKit.ACCENT);
            name.setText(r.label);
            name.setTextColor(r.dir ? UiKit.CYAN : UiKit.TEXT);
            sub.setText(r.sub == null ? "" : r.sub);
            sub.setVisibility(r.sub == null || r.sub.isEmpty() ? View.GONE : View.VISIBLE);
            count.setText(r.dir && r.count > 0 ? String.valueOf(r.count) : "");
            count.setVisibility(r.dir && r.count > 0 ? View.VISIBLE : View.GONE);
            return row;
        }
    }
}
