package com.sagar.sourcepeek;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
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
import android.widget.TextView;

import com.sagar.sourcepeek.core.ApkTools;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;

/** "Assets" tab: file-manager style browser over everything inside the archive. */
final class AssetsView extends LinearLayout implements ProjectActivity.Tab {
    private static final int REQ_ONE = 51, REQ_ALL = 52;

    private static final class Row {
        String label, full, icon;
        boolean dir;
        long size = -1;
    }

    private final Activity host;
    private final Project project;
    private final EditText search;
    private final TextView crumb;
    private final List<Row> rows = new ArrayList<>();
    private final BaseAdapter adapter;
    private String prefix = "";
    private String pendingEntry;

    AssetsView(Activity host, Project project) {
        super(host);
        this.host = host;
        this.project = project;
        setOrientation(VERTICAL);

        search = new EditText(host);
        search.setSingleLine(true);
        search.setHint("search every file in this archive…");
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
        bar.setPadding(UiKit.dp(host, 14), UiKit.dp(host, 2), UiKit.dp(host, 10), UiKit.dp(host, 6));
        crumb = UiKit.mono(host, "/", 12, UiKit.ACCENT);
        crumb.setSingleLine(true);
        crumb.setEllipsize(TextUtils.TruncateAt.START);
        bar.addView(crumb, new LayoutParams(0, -2, 1f));
        TextView all = UiKit.chip(host, "Extract all", false);
        all.setOnClickListener(v -> host.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), REQ_ALL));
        bar.addView(all);
        addView(bar, new LayoutParams(-1, -2));
        addView(UiKit.divider(host));

        ListView list = new ListView(host);
        list.setDivider(null);
        list.setFastScrollEnabled(true);
        list.setBackgroundColor(UiKit.BG);
        list.setCacheColorHint(UiKit.BG);
        adapter = new RowAdapter();
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, pos, id) -> open(rows.get(pos)));
        list.setOnItemLongClickListener((p, v, pos, id) -> {
            Row r = rows.get(pos);
            if (!r.dir) longPress(r);
            return true;
        });
        addView(list, new LayoutParams(-1, 0, 1f));

        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) { rebuild(); }
        });
        rebuild();
    }

    @Override public void onReady() {}
    @Override public void onShow() {}

    @Override
    public boolean onBack() {
        if (search.getText().length() > 0) {
            search.setText("");
            return true;
        }
        if (!prefix.isEmpty()) {
            goUp();
            return true;
        }
        return false;
    }

    private void goUp() {
        int i = prefix.lastIndexOf('/', prefix.length() - 2);
        prefix = i < 0 ? "" : prefix.substring(0, i + 1);
        rebuild();
    }

    private void rebuild() {
        rows.clear();
        if (!project.isZip) {
            crumb.setText("a plain .dex file has no other assets");
            adapter.notifyDataSetChanged();
            return;
        }
        String q = search.getText().toString().trim().toLowerCase(Locale.ROOT);
        if (!q.isEmpty()) {
            crumb.setText("search results");
            int n = 0;
            for (Map.Entry<String, Long> e : project.sizes.entrySet()) {
                if (e.getValue() == -2L) continue;
                if (e.getKey().toLowerCase(Locale.ROOT).contains(q)) {
                    Row r = new Row();
                    r.full = e.getKey();
                    r.label = e.getKey();
                    r.size = e.getValue();
                    r.icon = iconFor(r.full);
                    rows.add(r);
                    if (++n >= 2000) break;
                }
            }
        } else {
            crumb.setText("/" + prefix);
            if (!prefix.isEmpty()) {
                Row up = new Row();
                up.dir = true;
                up.label = "..";
                up.full = "..";
                up.icon = "↩";
                rows.add(up);
            }
            TreeSet<String> dirs = new TreeSet<>();
            List<Row> files = new ArrayList<>();
            for (Map.Entry<String, Long> e : project.sizes.entrySet()) {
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
                    r.icon = iconFor(rest);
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

    private static String iconFor(String name) {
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

    private static String shortName(String full) {
        int s = full.lastIndexOf('/');
        return s >= 0 ? full.substring(s + 1) : full;
    }

    private void open(Row r) {
        if (r.dir) {
            if (r.full.equals("..")) goUp();
            else {
                prefix = r.full;
                rebuild();
            }
            return;
        }
        try {
            if (r.full.toLowerCase(Locale.ROOT).endsWith(".dex")) {
                ViewerActivity.start(host, "dexstrings", project.path, r.full, shortName(r.full) + " strings", null);
                return;
            }
            byte[] head = ApkTools.readHead(project.zip, r.full, 4096);
            String view;
            switch (Files.sniff(head)) {
                case "elf": view = "elf"; break;
                case "image": view = "image"; break;
                case "axml":
                case "text": view = "text"; break;
                case "dex": view = "dexstrings"; break;
                default: view = "hex";
            }
            ViewerActivity.start(host, view, project.path, r.full, shortName(r.full), null);
        } catch (IOException e) {
            UiKit.toast(host, "Cannot open: " + e.getMessage());
        }
    }

    private void longPress(final Row r) {
        final String[] items = {"Open as text", "Open as hex", "Extract this file…"};
        new AlertDialog.Builder(host, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(shortName(r.full))
                .setItems(items, (d, which) -> {
                    if (which == 0) ViewerActivity.start(host, "text", project.path, r.full, shortName(r.full), null);
                    else if (which == 1) ViewerActivity.start(host, "hex", project.path, r.full, shortName(r.full), null);
                    else {
                        pendingEntry = r.full;
                        host.startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                                .setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE, shortName(r.full)), REQ_ONE);
                    }
                }).show();
    }

    // ------------------------------------------------------------------ extraction

    @Override
    public void onActivityResult(int req, int res, Intent data) {
        if (res != Activity.RESULT_OK || data == null || data.getData() == null) return;
        final Uri uri = data.getData();
        if (req == REQ_ONE && pendingEntry != null) {
            final String name = pendingEntry;
            new Thread(() -> {
                try (InputStream in = project.zip.getInputStream(project.zip.getEntry(name));
                     OutputStream os = host.getContentResolver().openOutputStream(uri)) {
                    copy(in, os);
                    host.runOnUiThread(() -> UiKit.toast(host, "Extracted"));
                } catch (Exception e) {
                    host.runOnUiThread(() -> UiKit.toast(host, "Extract failed: " + e.getMessage()));
                }
            }).start();
        } else if (req == REQ_ALL) {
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
        if (!project.isZip) return;
        final TextView msg = UiKit.tv(host, "Starting…", 14, UiKit.TEXT);
        msg.setPadding(UiKit.dp(host, 24), UiKit.dp(host, 16), UiKit.dp(host, 24), UiKit.dp(host, 8));
        final AlertDialog dlg = new AlertDialog.Builder(host, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Extracting").setView(msg).setCancelable(false).create();
        dlg.show();
        new Thread(() -> {
            int done = 0, failed = 0;
            final int total = project.sizes.size();
            try {
                Uri root = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree));
                String base = project.title.replaceAll("[^A-Za-z0-9._-]", "_") + "_extracted";
                Uri top = DocumentsContract.createDocument(host.getContentResolver(), root, DocumentsContract.Document.MIME_TYPE_DIR, base);
                Map<String, Uri> dirs = new HashMap<>();
                dirs.put("", top);
                for (String name : new ArrayList<>(project.sizes.keySet())) {
                    try {
                        if (name.endsWith("/")) {
                            ensureDir(dirs, name.substring(0, name.length() - 1));
                            continue;
                        }
                        int slash = name.lastIndexOf('/');
                        Uri parent = ensureDir(dirs, slash < 0 ? "" : name.substring(0, slash));
                        Uri file = DocumentsContract.createDocument(host.getContentResolver(), parent, "application/octet-stream",
                                slash < 0 ? name : name.substring(slash + 1));
                        try (InputStream in = project.zip.getInputStream(project.zip.getEntry(name));
                             OutputStream os = host.getContentResolver().openOutputStream(file)) {
                            copy(in, os);
                        }
                    } catch (Exception e) {
                        failed++;
                    }
                    done++;
                    if (done % 25 == 0) {
                        final int d = done;
                        host.runOnUiThread(() -> msg.setText(d + " / " + total));
                    }
                }
            } catch (Exception e) {
                final String m = e.getMessage();
                host.runOnUiThread(() -> UiKit.toast(host, "Extract failed: " + m));
            }
            final int f = failed, d = done;
            host.runOnUiThread(() -> {
                dlg.dismiss();
                UiKit.toast(host, "Extracted " + (d - f) + " files" + (f > 0 ? " (" + f + " failed)" : ""));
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
            made = DocumentsContract.createDocument(host.getContentResolver(), parent, DocumentsContract.Document.MIME_TYPE_DIR,
                    slash < 0 ? path : path.substring(slash + 1));
        } catch (java.io.FileNotFoundException e) {
            throw new IOException(e);
        }
        dirs.put(path, made);
        return made;
    }

    // ------------------------------------------------------------------ adapter

    private final class RowAdapter extends BaseAdapter {
        @Override public int getCount() { return rows.size(); }
        @Override public Object getItem(int i) { return null; }
        @Override public long getItemId(int i) { return i; }

        @Override
        public View getView(int pos, View v, ViewGroup parent) {
            Context c = host;
            LinearLayout row;
            TextView icon, name, size;
            if (v == null) {
                row = new LinearLayout(c);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(UiKit.dp(c, 14), UiKit.dp(c, 10), UiKit.dp(c, 14), UiKit.dp(c, 10));
                icon = UiKit.tv(c, "", 18, UiKit.TEXT);
                name = UiKit.mono(c, "", 13, UiKit.TEXT);
                name.setSingleLine(true);
                name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
                size = UiKit.mono(c, "", 11, UiKit.MUTED);
                row.addView(icon, new LayoutParams(UiKit.dp(c, 32), -2));
                row.addView(name, new LayoutParams(0, -2, 1f));
                LayoutParams slp = new LayoutParams(-2, -2);
                slp.leftMargin = UiKit.dp(c, 8);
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
            name.setTextColor(r.dir ? UiKit.CYAN : UiKit.TEXT);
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
