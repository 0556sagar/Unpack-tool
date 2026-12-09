package com.sagar.sourcepeek;

import android.app.Activity;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import com.sagar.sourcepeek.core.DexFile;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Searchable list of every class in a DEX file; tap one to read its smali source. */
public class DexListActivity extends Activity {
    static final String X_PATH = "path", X_ENTRY = "entry", X_TITLE = "title";

    private String path, entry, title;
    private DexFile dex;
    private final List<Integer> all = new ArrayList<>();
    private final List<Integer> shown = new ArrayList<>();
    private String[] names;
    private BaseAdapter adapter;
    private TextView status;
    private EditText search;
    private LinearLayout topBar;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        UiKit.styleWindow(this);
        path = getIntent().getStringExtra(X_PATH);
        entry = getIntent().getStringExtra(X_ENTRY);
        title = getIntent().getStringExtra(X_TITLE);
        if (title == null) title = "classes.dex";

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(UiKit.BG);

        TextView strings = UiKit.action(this, "Strings");
        strings.setOnClickListener(v -> ViewerActivity.start(this, "dexstrings", path, entry, title + " strings", null));
        topBar = UiKit.topBar(this, title, "loading…", strings);
        root.addView(topBar, UiKit.lp(-1, -2));

        search = new EditText(this);
        search.setSingleLine(true);
        search.setHint("filter classes, e.g. com.example or Activity");
        search.setHintTextColor(UiKit.MUTED);
        search.setTextColor(UiKit.TEXT);
        search.setTextSize(14);
        search.setBackground(UiKit.box(this, UiKit.PANEL2, 10, UiKit.LINE));
        search.setPadding(UiKit.dp(this, 12), UiKit.dp(this, 8), UiKit.dp(this, 12), UiKit.dp(this, 8));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2);
        slp.setMargins(UiKit.dp(this, 10), UiKit.dp(this, 8), UiKit.dp(this, 10), UiKit.dp(this, 6));
        root.addView(search, slp);

        status = UiKit.mono(this, "Parsing DEX…", 13, UiKit.MUTED);
        status.setPadding(UiKit.dp(this, 14), UiKit.dp(this, 6), UiKit.dp(this, 14), UiKit.dp(this, 6));
        root.addView(status, UiKit.lp(-1, -2));

        ListView list = new ListView(this);
        list.setDivider(null);
        list.setFastScrollEnabled(true);
        list.setBackgroundColor(UiKit.BG);
        list.setCacheColorHint(UiKit.BG);
        adapter = new Adapter();
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, pos, id) -> {
            int ci = shown.get(pos);
            ViewerActivity.start(this, "smali", path, entry, DexFile.pretty(dex.className(ci)), dex.className(ci));
        });
        root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1f));
        setContentView(root);

        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b2, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b2, int c) {}
            @Override public void afterTextChanged(Editable s) { filter(); }
        });

        new Thread(() -> {
            try {
                final DexFile d = DexCache.get(path, entry);
                final String[] n = new String[d.classCount];
                List<Integer> idx = new ArrayList<>();
                for (int i = 0; i < d.classCount; i++) {
                    n[i] = DexFile.pretty(d.className(i));
                    idx.add(i);
                }
                final String[] nn = n;
                Collections.sort(idx, (a, c) -> nn[a].compareToIgnoreCase(nn[c]));
                runOnUiThread(() -> {
                    dex = d;
                    names = n;
                    all.addAll(idx);
                    UiKit.setSubtitle(topBar, d.classCount + " classes · " + d.methodCount + " methods · dex " + d.version());
                    filter();
                });
            } catch (Throwable e) {
                final String msg = e.getClass().getSimpleName() + ": " + e.getMessage();
                runOnUiThread(() -> {
                    status.setText("Could not read DEX: " + msg);
                    status.setTextColor(UiKit.DANGER);
                });
            }
        }).start();
    }

    private void filter() {
        if (names == null) return;
        String q = search.getText().toString().trim().toLowerCase(Locale.ROOT);
        shown.clear();
        for (int i : all) if (q.isEmpty() || names[i].toLowerCase(Locale.ROOT).contains(q)) shown.add(i);
        status.setText(shown.size() + (q.isEmpty() ? " classes" : " matches") + "  ·  tap a class to read its smali");
        status.setTextColor(UiKit.MUTED);
        adapter.notifyDataSetChanged();
    }

    private final class Adapter extends BaseAdapter {
        @Override public int getCount() { return shown.size(); }
        @Override public Object getItem(int i) { return null; }
        @Override public long getItemId(int i) { return i; }

        @Override
        public View getView(int pos, View v, ViewGroup parent) {
            LinearLayout row;
            TextView name, pkg;
            if (v == null) {
                row = new LinearLayout(DexListActivity.this);
                row.setOrientation(LinearLayout.VERTICAL);
                row.setPadding(UiKit.dp(DexListActivity.this, 14), UiKit.dp(DexListActivity.this, 8),
                        UiKit.dp(DexListActivity.this, 14), UiKit.dp(DexListActivity.this, 8));
                name = UiKit.mono(DexListActivity.this, "", 14, UiKit.TEXT);
                name.setSingleLine(true);
                name.setEllipsize(TextUtils.TruncateAt.START);
                pkg = UiKit.mono(DexListActivity.this, "", 11, UiKit.MUTED);
                pkg.setSingleLine(true);
                pkg.setEllipsize(TextUtils.TruncateAt.START);
                row.addView(name);
                row.addView(pkg);
                row.setTag(new TextView[]{name, pkg});
            } else {
                row = (LinearLayout) v;
                TextView[] h = (TextView[]) row.getTag();
                name = h[0];
                pkg = h[1];
            }
            String full = names[shown.get(pos)];
            int dot = full.lastIndexOf('.');
            name.setText(dot < 0 ? full : full.substring(dot + 1));
            pkg.setText(dot < 0 ? "(default package)" : full.substring(0, dot));
            return row;
        }
    }
}
