package com.sagar.sourcepeek;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.DocumentsContract;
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
import android.widget.PopupMenu;
import android.widget.TextView;

import com.sagar.sourcepeek.core.ApkTools;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** File-manager style browser for the inside of an APK / zip / jar. */
public class ExplorerActivity extends Activity {
    static final String X_PATH = "path", X_TITLE = "title";
    private static final int REQ_EXTRACT_ONE = 51, REQ_EXTRACT_ALL = 52;

    private static final class Row {
        String label, full;
        boolean dir, special;
        long size = -1;
        String icon;
    }

    private String apkPath, title;
    private ZipFile zip;
    private final Map<String, Long> sizes = new LinkedHashMap<>();
    private String prefix = "";
    private final List<Row> rows = new ArrayList<>();
    private RowAdapter adapter;
    private TextView crumb;
    private EditText search;
    private LinearLayout topBar;
    private String pendingEntry;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        UiKit.styleWindow(this);
        apkPath = getIntent().getStringExtra(X_PATH);
        title = getIntent().getStringExtra(X_TITLE);
        if (title == null) title = new File(apkPath).getName();
        try {
            zip = new ZipFile(apkPath);
            Enumeration<? extends ZipEntry> en = zip.entries();
            while (en.hasMoreElements()) {
                ZipEntry e = en.nextElement();
                sizes.put(e.getName(), e.isDirectory() ? -2L : e.getSize());
            }
        } catch (IOException e) {
            UiKit.toast(this, "Not a readable archive: " + e.getMessage());
            finish();
            return;
        }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(UiKit.BG);

        TextView more = UiKit.action(this, "⋮");
        more.setTextSize(20);
        more.setOnClickListener(this::menu);
        topBar = UiKit.topBar(this, title, sizes.size() + " entries", more);
        root.addView(topBar, UiKit.lp(-1, -2));

        search = new EditText(this);
        search.setSingleLine(true);
        search.setHint("search all files in this archive…");
        search.setHintTextColor(UiKit.MUTED);
        search.setTextColor(UiKit.TEXT);
        search.setTextSize(14);
        search.setBackground(UiKit.box(this, UiKit.PANEL2, 10, UiKit.LINE));
        search.setPadding(UiKit.dp(this, 12), UiKit.dp(this, 8), UiKit.dp(this, 12), UiKit.dp(this, 8));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2);
        slp.setMargins(UiKit.dp(this, 10), UiKit.dp(this, 8), UiKit.dp(this, 10), UiKit.dp(this, 4));
        root.addView(search, slp);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b2, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b2, int c) {}
            @Override public void afterTextChanged(Editable s) { rebuild(); }
        });

        crumb = UiKit.mono(this, "/", 12, UiKit.ACCENT);
        crumb.setPadding(UiKit.dp(this, 14), UiKit.dp(this, 4), UiKit.dp(this, 14), UiKit.dp(this, 6));
        crumb.setSingleLine(true);
        crumb.setEllipsize(TextUtils.TruncateAt.START);
        root.addView(crumb, UiKit.lp(-1, -2));
        root.addView(UiKit.divider(this));

        ListView list = new ListView(this);
        list.setDivider(null);
        list.setFastScrollEnabled(true);
        list.setBackgroundColor(UiKit.BG);
        list.setCacheColorHint(UiKit.BG);
        adapter = new RowAdapter();
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, pos, id) -> open(rows.get(pos)));
        list.setOnItemLongClickListener((p, v, pos, id) -> {
            Row r = rows.get(pos);
            if (!r.dir && !r.special) longPress(r);
            return true;
        });
        root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1f));
        setContentView(root);
        rebuild();
    }

    // ------------------------------------------------------------------ listing

    private void rebuild() {
        rows.clear();
        String q = search.getText().toString().trim().toLowerCase(Locale.ROOT);
        if (!q.isEmpty()) {
            crumb.setText("search results");
            int n = 0;
            for (Map.Entry<String, Long> e : sizes.entrySet()) {
                if (e.getValue() == -2L) continue;
                if (e.getKey().toLowerCase(Locale.ROOT).contains(q)) {
                    Row r = new Row();
                    r.full = e.getKey();
                    r.label = e.getKey();
                    r.size = e.getValue();
                    r.icon = iconFor(r.full, false);
                    rows.add(r);
                    if (++n >= 2000) break;
                }
            }
        } else {
            crumb.setText("/" + prefix);
            if (prefix.isEmpty()) {
                Row r = new Row();
                r.special = true;
                r.label = "Overview & findings";
                r.icon = "🔎";
                rows.add(r);
            } else {
                Row up = new Row();
                up.special = true;
                up.dir = true;
                up.label = "..";
                up.icon = "↩";
                up.full = "..";
                rows.add(up);
            }
            TreeSet<String> dirs = new TreeSet<>();
            List<Row> files = new ArrayList<>();
            for (Map.Entry<String, Long> e : sizes.entrySet()) {
                String name = e.getKey();
                if (!name.startsWith(prefix) || name.length() == prefix.length()) continue;
                String rest = name.substring(prefix.length());
                int slash = rest.indexOf('/');
                if (slash >= 0) {
                    dirs.add(rest.substring(0, slash));
                } else if (e.getValue() != -2L) {
                    Row r = new Row();
                    r.full = name;
                    r.label = rest;
                    r.size = e.getValue();
                    r.icon = iconFor(rest, false);
                    files.add(r);
                }
            }
            for (String d : dirs) {
                Row r = new Row();
                r.dir = true;
                r.label = d + "/";
                r.full = prefix + d + "/";
                r.icon = "📁";
                rows.add(r);
            }
            Collections.sort(files, (a, c) -> a.label.compareToIgnoreCase(c.label));
            rows.addAll(files);
        }
        adapter.notifyDataSetChanged();
    }

    private static String iconFor(String name, boolean dir) {
        String n = name.toLowerCase(Locale.ROOT);
        if (n.endsWith(".dex")) return "🧩";
        if (n.endsWith(".so")) return "⚙";
        if (n.endsWith(".xml")) return "📝";
        if (n.endsWith(".sh")) return "💲";
        if (n.endsWith(".png") || n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".webp") || n.endsWith(".gif")) return "🖼";
        if (n.endsWith(".arsc")) return "🗂";
        if (n.endsWith(".apk") || n.endsWith(".jar") || n.endsWith(".zip")) return "📦";
        return "📄";
    }

    private void open(Row r) {
        if (r.special && !r.dir) {
            ViewerActivity.start(this, "overview", apkPath, null, title, null);
            return;
        }
        if (r.dir) {
            if (r.full.equals("..")) {
                goUp();
            } else {
                prefix = r.full;
                rebuild();
            }
            return;
        }
        String lower = r.full.toLowerCase(Locale.ROOT);
        try {
            if (lower.endsWith(".dex")) {
                startActivity(new Intent(this, DexListActivity.class).putExtra(DexListActivity.X_PATH, apkPath)
                        .putExtra(DexListActivity.X_ENTRY, r.full).putExtra(DexListActivity.X_TITLE, shortName(r.full)));
                return;
            }
            byte[] head = ApkTools.readHead(zip, r.full, 4096);
            String kind = Files.sniff(head);
            String view;
            switch (kind) {
                case "elf": view = "elf"; break;
                case "image": view = "image"; break;
                case "axml":
                case "text": view = "text"; break;
                case "dex":
                    startActivity(new Intent(this, DexListActivity.class).putExtra(DexListActivity.X_PATH, apkPath)
                            .putExtra(DexListActivity.X_ENTRY, r.full).putExtra(DexListActivity.X_TITLE, shortName(r.full)));
                    return;
                default: view = "hex";
            }
            ViewerActivity.start(this, view, apkPath, r.full, shortName(r.full), null);
        } catch (IOException e) {
            UiKit.toast(this, "Cannot open: " + e.getMessage());
        }
    }

    private static String shortName(String full) {
        int s = full.lastIndexOf('/');
        return s >= 0 ? full.substring(s + 1) : full;
    }

    private void goUp() {
        if (prefix.isEmpty()) return;
        int i = prefix.lastIndexOf('/', prefix.length() - 2);
        prefix = i < 0 ? "" : prefix.substring(0, i + 1);
        rebuild();
    }

    @Override
    public void onBackPressed() {
        if (search.getText().length() > 0) {
            search.setText("");
        } else if (!prefix.isEmpty()) {
            goUp();
        } else {
            super.onBackPressed();
        }
    }

    // ------------------------------------------------------------------ long press / extract

    private void longPress(final Row r) {
        final String[] items = {"Open as text", "Open as hex", "Extract this file…"};
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(shortName(r.full))
                .setItems(items, (d, which) -> {
                    if (which == 0) ViewerActivity.start(this, "text", apkPath, r.full, shortName(r.full), null);
                    else if (which == 1) ViewerActivity.start(this, "hex", apkPath, r.full, shortName(r.full), null);
                    else {
                        pendingEntry = r.full;
                        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                                .setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE, shortName(r.full));
                        startActivityForResult(i, REQ_EXTRACT_ONE);
                    }
                }).show();
    }

    private void menu(View anchor) {
        PopupMenu m = new PopupMenu(this, anchor);
        m.getMenu().add(0, 1, 0, "Overview & findings");
        m.getMenu().add(0, 2, 1, "Extract everything to a folder…");
        m.setOnMenuItemClickListener(it -> {
            if (it.getItemId() == 1) ViewerActivity.start(this, "overview", apkPath, null, title, null);
            else startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), REQ_EXTRACT_ALL);
            return true;
        });
        m.show();
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK || data == null || data.getData() == null) return;
        final Uri uri = data.getData();
        if (req == REQ_EXTRACT_ONE && pendingEntry != null) {
            final String name = pendingEntry;
            new Thread(() -> {
                try (InputStream in = zip.getInputStream(zip.getEntry(name));
                     OutputStream os = getContentResolver().openOutputStream(uri)) {
                    copy(in, os);
                    runOnUiThread(() -> UiKit.toast(this, "Extracted"));
                } catch (Exception e) {
                    runOnUiThread(() -> UiKit.toast(this, "Extract failed: " + e.getMessage()));
                }
            }).start();
        } else if (req == REQ_EXTRACT_ALL) {
            extractAll(uri);
        }
    }

    private static void copy(InputStream in, OutputStream os) throws IOException {
        if (in == null || os == null) throw new IOException("stream unavailable");
        byte[] buf = new byte[1 << 16];
        int n;
        while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
    }

    private void extractAll(final Uri tree) {
        final TextView msg = UiKit.tv(this, "Starting…", 14, UiKit.TEXT);
        msg.setPadding(UiKit.dp(this, 24), UiKit.dp(this, 16), UiKit.dp(this, 24), UiKit.dp(this, 8));
        final AlertDialog dlg = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Extracting").setView(msg).setCancelable(false).create();
        dlg.show();
        new Thread(() -> {
            int done = 0, failed = 0;
            final int total = sizes.size();
            try {
                Uri root = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree));
                // put everything in a sub folder named after the archive
                String base = shortName(apkPath).replaceAll("[^A-Za-z0-9._-]", "_") + "_extracted";
                Uri top = DocumentsContract.createDocument(getContentResolver(), root, DocumentsContract.Document.MIME_TYPE_DIR, base);
                Map<String, Uri> dirs = new HashMap<>();
                dirs.put("", top);
                for (String name : new ArrayList<>(sizes.keySet())) {
                    try {
                        if (name.endsWith("/")) {
                            ensureDir(dirs, name.substring(0, name.length() - 1));
                            continue;
                        }
                        int slash = name.lastIndexOf('/');
                        Uri parent = ensureDir(dirs, slash < 0 ? "" : name.substring(0, slash));
                        Uri file = DocumentsContract.createDocument(getContentResolver(), parent, "application/octet-stream",
                                slash < 0 ? name : name.substring(slash + 1));
                        try (InputStream in = zip.getInputStream(zip.getEntry(name));
                             OutputStream os = getContentResolver().openOutputStream(file)) {
                            copy(in, os);
                        }
                    } catch (Exception e) {
                        failed++;
                    }
                    done++;
                    if (done % 25 == 0) {
                        final int d = done;
                        runOnUiThread(() -> msg.setText(d + " / " + total));
                    }
                }
            } catch (Exception e) {
                final String m = e.getMessage();
                runOnUiThread(() -> UiKit.toast(this, "Extract failed: " + m));
            }
            final int f = failed, d = done;
            runOnUiThread(() -> {
                dlg.dismiss();
                UiKit.toast(this, "Extracted " + (d - f) + " files" + (f > 0 ? " (" + f + " failed)" : ""));
            });
        }).start();
    }

    private Uri ensureDir(Map<String, Uri> dirs, String path) throws IOException {
        Uri have = dirs.get(path);
        if (have != null) return have;
        int slash = path.lastIndexOf('/');
        Uri parent = ensureDir(dirs, slash < 0 ? "" : path.substring(0, slash));
        Uri made;
        try {
            made = DocumentsContract.createDocument(getContentResolver(), parent, DocumentsContract.Document.MIME_TYPE_DIR,
                    slash < 0 ? path : path.substring(slash + 1));
        } catch (java.io.FileNotFoundException e) {
            throw new IOException(e);
        }
        dirs.put(path, made);
        return made;
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        try {
            if (zip != null) zip.close();
        } catch (IOException ignored) {
        }
    }

    // ------------------------------------------------------------------ adapter

    private final class RowAdapter extends BaseAdapter {
        @Override public int getCount() { return rows.size(); }
        @Override public Object getItem(int i) { return rows.get(i); }
        @Override public long getItemId(int i) { return i; }

        @Override
        public View getView(int pos, View v, ViewGroup parent) {
            LinearLayout row;
            TextView icon, name, size;
            if (v == null) {
                row = new LinearLayout(ExplorerActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(UiKit.dp(ExplorerActivity.this, 14), UiKit.dp(ExplorerActivity.this, 10),
                        UiKit.dp(ExplorerActivity.this, 14), UiKit.dp(ExplorerActivity.this, 10));
                icon = UiKit.tv(ExplorerActivity.this, "", 18, UiKit.TEXT);
                name = UiKit.mono(ExplorerActivity.this, "", 13, UiKit.TEXT);
                name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
                name.setSingleLine(true);
                size = UiKit.mono(ExplorerActivity.this, "", 11, UiKit.MUTED);
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(UiKit.dp(ExplorerActivity.this, 32), -2);
                row.addView(icon, ilp);
                row.addView(name, new LinearLayout.LayoutParams(0, -2, 1f));
                LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-2, -2);
                slp.leftMargin = UiKit.dp(ExplorerActivity.this, 8);
                row.addView(size, slp);
                row.setTag(new TextView[]{icon, name, size});
            } else {
                row = (LinearLayout) v;
                TextView[] h = (TextView[]) row.getTag();
                icon = h[0];
                name = h[1];
                size = h[2];
            }
            Row r = rows.get(pos);
            icon.setText(r.icon);
            name.setText(r.label);
            name.setTextColor(r.dir || r.special ? UiKit.ACCENT : UiKit.TEXT);
            size.setText(r.size >= 0 ? human(r.size) : "");
            return row;
        }
    }

    static String human(long b) {
        if (b < 1024) return b + " B";
        if (b < 1024 * 1024) return String.format(Locale.US, "%.1f KB", b / 1024.0);
        return String.format(Locale.US, "%.1f MB", b / 1048576.0);
    }
}
