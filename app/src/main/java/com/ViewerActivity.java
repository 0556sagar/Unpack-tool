package com.sagar.sourcepeek;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.PopupMenu;
import android.widget.TextView;

import com.sagar.sourcepeek.core.ApkTools;
import com.sagar.sourcepeek.core.Axml;
import com.sagar.sourcepeek.core.DexFile;
import com.sagar.sourcepeek.core.Elf;
import com.sagar.sourcepeek.core.Highlighter;
import com.sagar.sourcepeek.core.RiskScan;
import com.sagar.sourcepeek.core.Smali;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipFile;

/** Shows files as numbered, syntax highlighted, searchable lines with tabs for the different views. */
public class ViewerActivity extends Activity {
    static final String X_KIND = "kind", X_PATH = "path", X_ENTRY = "entry", X_TITLE = "title", X_CLASS = "cls";
    private static final int REQ_SAVE = 41;

    static void start(Context c, String kind, String path, String entry, String title, String cls) {
        Intent i = new Intent(c, ViewerActivity.class)
                .putExtra(X_KIND, kind).putExtra(X_PATH, path).putExtra(X_TITLE, title);
        if (entry != null) i.putExtra(X_ENTRY, entry);
        if (cls != null) i.putExtra(X_CLASS, cls);
        c.startActivity(i);
    }

    private interface Loader {
        LineSource load() throws Exception;
    }

    private static final class Tab {
        final String name;
        final int lang;
        final Loader loader;
        LineSource cached;

        Tab(String name, int lang, Loader loader) {
            this.name = name;
            this.lang = lang;
            this.loader = loader;
        }
    }

    private String kind, path, entry, title, cls;
    private LinearLayout topBar, tabRow, findBar;
    private ListView list;
    private TextView progress, findStatus, statusBar;
    private EditText findInput;
    private FrameLayout body;
    private final List<Tab> tabs = new ArrayList<>();
    private final List<TextView> tabViews = new ArrayList<>();
    private int current = -1;
    private LinesAdapter adapter;
    private float fontSp = 12f;
    private boolean wrap = true;
    private int matchLine = -1;
    private byte[] data;      // raw bytes for text/elf/hex kinds
    private Elf elf;
    private volatile int loadToken = 0;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        UiKit.styleWindow(this);
        kind = getIntent().getStringExtra(X_KIND);
        path = getIntent().getStringExtra(X_PATH);
        entry = getIntent().getStringExtra(X_ENTRY);
        title = getIntent().getStringExtra(X_TITLE);
        cls = getIntent().getStringExtra(X_CLASS);
        if (title == null) title = "Viewer";
        fontSp = getSharedPreferences("prefs", MODE_PRIVATE).getFloat("fs", 12f);
        wrap = getSharedPreferences("prefs", MODE_PRIVATE).getBoolean("wrap", true);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(UiKit.BG);

        TextView find = UiKit.action(this, "Find");
        find.setOnClickListener(v -> toggleFind());
        TextView more = UiKit.action(this, "⋮");
        more.setTextSize(20);
        more.setOnClickListener(this::showMenu);
        String sub = entry != null ? entry : kind;
        topBar = UiKit.topBar(this, title, sub, find, more);
        root.addView(topBar, UiKit.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.setBackgroundColor(UiKit.PANEL);
        tabRow = new LinearLayout(this);
        tabRow.setOrientation(LinearLayout.HORIZONTAL);
        tabRow.setPadding(UiKit.dp(this, 10), UiKit.dp(this, 4), UiKit.dp(this, 10), UiKit.dp(this, 8));
        hs.addView(tabRow);
        hs.setVisibility(View.GONE);
        tabRow.setTag(hs);
        root.addView(hs, UiKit.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(UiKit.divider(this));

        body = new FrameLayout(this);
        list = new ListView(this);
        list.setDivider(null);
        list.setFastScrollEnabled(true);
        list.setBackgroundColor(UiKit.BG);
        list.setCacheColorHint(UiKit.BG);
        adapter = new LinesAdapter();
        list.setAdapter(adapter);
        list.setOnItemLongClickListener((p, v, pos, id) -> {
            copyText(adapter.src.get(pos));
            UiKit.toast(this, "Line " + (pos + 1) + " copied");
            return true;
        });
        body.addView(list, new FrameLayout.LayoutParams(-1, -1));
        progress = UiKit.mono(this, "Loading…", 13, UiKit.MUTED);
        body.addView(progress, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        root.addView(body, new LinearLayout.LayoutParams(-1, 0, 1f));

        statusBar = UiKit.mono(this, "", 11, UiKit.MUTED);
        statusBar.setBackgroundColor(UiKit.PANEL);
        statusBar.setPadding(UiKit.dp(this, 14), UiKit.dp(this, 5), UiKit.dp(this, 14), UiKit.dp(this, 5));
        root.addView(statusBar, UiKit.lp(-1, -2));

        findBar = new LinearLayout(this);
        findBar.setOrientation(LinearLayout.HORIZONTAL);
        findBar.setGravity(Gravity.CENTER_VERTICAL);
        findBar.setBackgroundColor(UiKit.PANEL);
        findBar.setPadding(UiKit.dp(this, 8), UiKit.dp(this, 4), UiKit.dp(this, 8), UiKit.dp(this, 4));
        findInput = new EditText(this);
        findInput.setSingleLine(true);
        findInput.setHint("find text…");
        findInput.setHintTextColor(UiKit.MUTED);
        findInput.setTextColor(UiKit.TEXT);
        findInput.setTextSize(14);
        findInput.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        findInput.setOnEditorActionListener((v, a, e) -> {
            find(true);
            return true;
        });
        findBar.addView(findInput, UiKit.weight(1));
        TextView prev = UiKit.action(this, "▲");
        prev.setOnClickListener(v -> find(false));
        TextView next = UiKit.action(this, "▼");
        next.setOnClickListener(v -> find(true));
        TextView close = UiKit.action(this, "✕");
        close.setOnClickListener(v -> toggleFind());
        findBar.addView(prev);
        findBar.addView(next);
        findBar.addView(close);
        findBar.setVisibility(View.GONE);
        findStatus = UiKit.tv(this, "", 11, UiKit.MUTED);
        findStatus.setPadding(UiKit.dp(this, 14), 0, UiKit.dp(this, 14), UiKit.dp(this, 4));
        findStatus.setBackgroundColor(UiKit.PANEL);
        findStatus.setVisibility(View.GONE);
        root.addView(findStatus, UiKit.lp(-1, -2));
        root.addView(findBar, UiKit.lp(-1, -2));

        setContentView(root);
        init();
    }

    // ------------------------------------------------------------------ loading

    private void init() {
        new Thread(() -> {
            try {
                buildTabs();
                runOnUiThread(() -> {
                    if (kind.equals("image")) {
                        showImage();
                        return;
                    }
                    if (tabs.size() > 1) {
                        for (int i = 0; i < tabs.size(); i++) {
                            final int idx = i;
                            TextView t = UiKit.chip(this, tabs.get(i).name, false);
                            t.setOnClickListener(v -> select(idx));
                            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
                            lp.rightMargin = UiKit.dp(this, 8);
                            tabRow.addView(t, lp);
                            tabViews.add(t);
                        }
                        ((View) tabRow.getTag()).setVisibility(View.VISIBLE);
                    }
                    select(0);
                });
            } catch (Throwable e) {
                final String msg = e.getClass().getSimpleName() + ": " + e.getMessage();
                runOnUiThread(() -> {
                    progress.setText("Could not open:\n" + msg);
                    progress.setTextColor(UiKit.DANGER);
                });
            }
        }).start();
    }

    /** Java source from jadx; on failure returns an explanatory comment so the tab is never blank. */
    private String decompile(String dotted) {
        long t = System.currentTimeMillis();
        try {
            AppLog.add("Decompiling " + dotted + " …");
            String code = JadxBridge.decompile(path, dotted);
            AppLog.add("Decompiled " + dotted + " in " + (System.currentTimeMillis() - t) + " ms");
            return code;
        } catch (Throwable e) {
            AppLog.error("decompile " + dotted, e);
            return "/* Could not decompile this class with " + JadxBridge.engineInfo() + ":\n * "
                    + e.getClass().getSimpleName() + ": " + e.getMessage()
                    + "\n *\n * The Smali tab still shows the exact bytecode.\n * Details are on the project's Log tab. */\n";
        }
    }

    private String simpleName() {
        String n = entry != null ? entry : title;
        int s = n.lastIndexOf('/');
        return s >= 0 ? n.substring(s + 1) : n;
    }

    private void buildTabs() throws Exception {
        switch (kind) {
            case "overview": {
                final File f = new File(path);
                tabs.add(new Tab("Overview", Highlighter.REPORT, () -> {
                    try (ZipFile z = new ZipFile(f)) {
                        return new LineSource.ListSource(ApkTools.overview(f, z));
                    }
                }));
                break;
            }
            case "java": {
                final String dotted = DexFile.pretty(cls);
                if (JadxBridge.available()) {
                    tabs.add(new Tab("Java", Highlighter.JAVA, () -> LineSource.ListSource.ofText(decompile(dotted))));
                }
                tabs.add(new Tab("Smali", Highlighter.SMALI, () -> {
                    DexFile d = DexCache.get(path, entry);
                    int idx = d.findClass(cls);
                    if (idx < 0) throw new IOException("class not found: " + cls);
                    return LineSource.ListSource.ofText(Smali.disassembleClass(d, idx));
                }));
                break;
            }
            case "smali": {
                final DexFile d = DexCache.get(path, entry);
                final int idx = d.findClass(cls);
                if (idx < 0) throw new IOException("class not found: " + cls);
                tabs.add(new Tab("Smali", Highlighter.SMALI, () -> LineSource.ListSource.ofText(Smali.disassembleClass(d, idx))));
                break;
            }
            case "dexstrings": {
                final DexFile d = DexCache.get(path, entry);
                tabs.add(new Tab("Strings (" + d.stringCount + ")", Highlighter.PLAIN, () -> {
                    List<String> l = new ArrayList<>(d.stringCount);
                    for (int i = 0; i < d.stringCount; i++) l.add(i + "  " + d.string(i).replace("\n", "\\n").replace("\r", "\\r"));
                    return new LineSource.ListSource(l);
                }));
                break;
            }
            case "image":
                data = Files.bytes(path, entry);
                break;
            case "elf": {
                data = Files.bytes(path, entry);
                elf = new Elf(data);
                tabs.add(new Tab("Info", Highlighter.PLAIN, () -> new LineSource.ListSource(elf.infoLines())));
                tabs.add(new Tab("Sections", Highlighter.PLAIN, () -> new LineSource.ListSource(elf.sectionLines())));
                tabs.add(new Tab("Segments", Highlighter.PLAIN, () -> new LineSource.ListSource(elf.segmentLines())));
                tabs.add(new Tab("Symbols", Highlighter.SYMBOLS, () -> new LineSource.ListSource(elf.symbolLines())));
                tabs.add(new Tab("Strings", Highlighter.PLAIN, () -> new LineSource.ListSource(com.sagar.sourcepeek.core.Hex.strings(data, 5, 300000))));
                tabs.add(new Tab("Hex", Highlighter.PLAIN, () -> new LineSource.HexSource(data)));
                tabs.add(new Tab("Findings", Highlighter.REPORT, () -> new LineSource.ListSource(RiskScan.toLines(RiskScan.elf(elf, data)))));
                break;
            }
            case "hex": {
                data = Files.bytes(path, entry);
                tabs.add(new Tab("Hex", Highlighter.PLAIN, () -> new LineSource.HexSource(data)));
                tabs.add(new Tab("Strings", Highlighter.PLAIN, () -> new LineSource.ListSource(com.sagar.sourcepeek.core.Hex.strings(data, 5, 300000))));
                break;
            }
            default: { // text
                data = Files.bytes(path, entry);
                final boolean axml = Axml.looksLikeAxml(data);
                final String name = simpleName();
                int lang = Highlighter.langFor(name);
                final String text;
                Axml.Node manifestRoot = null;
                if (axml) {
                    text = Axml.toXml(data);
                    lang = Highlighter.XML;
                    if (name.equals("AndroidManifest.xml")) manifestRoot = Axml.parse(data);
                } else {
                    text = new String(data, StandardCharsets.UTF_8);
                    if (lang == Highlighter.PLAIN && text.startsWith("#!")) lang = Highlighter.SHELL;
                    if (lang == Highlighter.PLAIN && text.trim().startsWith("<?xml")) lang = Highlighter.XML;
                    if (lang == Highlighter.PLAIN && (text.trim().startsWith("{") || text.trim().startsWith("["))) lang = Highlighter.JSON;
                }
                tabs.add(new Tab(axml ? "Decoded XML" : "Source", lang, () -> LineSource.ListSource.ofText(text)));
                if (lang == Highlighter.SHELL) {
                    tabs.add(new Tab("Findings", Highlighter.REPORT, () -> new LineSource.ListSource(RiskScan.toLines(RiskScan.shell(text)))));
                }
                if (manifestRoot != null) {
                    final Axml.Node mr = manifestRoot;
                    tabs.add(new Tab("Findings", Highlighter.REPORT, () -> new LineSource.ListSource(RiskScan.toLines(RiskScan.manifest(mr)))));
                }
                tabs.add(new Tab("Hex", Highlighter.PLAIN, () -> new LineSource.HexSource(data)));
            }
        }
    }

    private void select(final int idx) {
        if (idx < 0 || idx >= tabs.size()) return;
        current = idx;
        matchLine = -1;
        for (int i = 0; i < tabViews.size(); i++) {
            boolean sel = i == idx;
            TextView t = tabViews.get(i);
            t.setTextColor(sel ? 0xFF04120A : UiKit.MUTED);
            t.setTypeface(sel ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            t.setBackground(UiKit.box(this, sel ? UiKit.ACCENT : UiKit.PANEL2, 18, sel ? 0 : UiKit.LINE));
        }
        final Tab tab = tabs.get(idx);
        final int token = ++loadToken;
        if (tab.cached != null) {
            apply(tab, tab.cached);
            return;
        }
        progress.setText("Loading…");
        progress.setTextColor(UiKit.MUTED);
        progress.setVisibility(View.VISIBLE);
        adapter.set(new LineSource.ListSource(new ArrayList<String>()), Highlighter.PLAIN);
        new Thread(null, () -> {
            try {
                final LineSource s = tab.loader.load();
                tab.cached = s;
                runOnUiThread(() -> {
                    if (token == loadToken) apply(tab, s);
                });
            } catch (Throwable e) {
                final String msg = e.getClass().getSimpleName() + ": " + e.getMessage();
                runOnUiThread(() -> {
                    progress.setText("Could not load this view:\n" + msg);
                    progress.setTextColor(UiKit.DANGER);
                });
            }
        }, "loader", 128L << 20).start();   // big stack: jadx recurses deeply
    }

    private void apply(Tab tab, LineSource s) {
        adapter.set(s, tab.lang);
        progress.setVisibility(s.count() == 0 ? View.VISIBLE : View.GONE);
        if (s.count() == 0) progress.setText("(empty)");
        UiKit.setSubtitle(topBar, (entry != null ? entry : kind) + " · " + String.format("%,d", s.count()) + " lines");
        statusBar.setText(Highlighter.langName(tab.lang) + "  ·  UTF-8  ·  " + String.format("%,d", s.count()) + " lines"
                + (data != null ? "  ·  " + AssetsView.human(data.length) : ""));
        list.setSelection(0);
    }

    private void showImage() {
        progress.setVisibility(View.GONE);
        list.setVisibility(View.GONE);
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, o);
            int sample = 1;
            while (o.outWidth / sample > 2048 || o.outHeight / sample > 2048) sample *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = sample;
            Bitmap bm = BitmapFactory.decodeByteArray(data, 0, data.length, o2);
            if (bm == null) throw new IOException("unsupported image");
            ImageView iv = new ImageView(this);
            iv.setImageBitmap(bm);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            iv.setBackgroundColor(0xFF1B2227);
            body.addView(iv, new FrameLayout.LayoutParams(-1, -1));
            UiKit.setSubtitle(topBar, bm.getWidth() * sample + " × " + bm.getHeight() * sample + " · " + data.length + " bytes");
        } catch (Throwable t) {
            progress.setVisibility(View.VISIBLE);
            progress.setText("Cannot show image: " + t.getMessage());
        }
    }

    // ------------------------------------------------------------------ adapter

    private final class LinesAdapter extends BaseAdapter {
        LineSource src = new LineSource.ListSource(new ArrayList<String>());
        int lang = Highlighter.PLAIN;
        int gutter;

        void set(LineSource s, int l) {
            src = s;
            lang = l;
            gutter = UiKit.dp(ViewerActivity.this, 12 + 8 * String.valueOf(Math.max(1, s.count())).length());
            notifyDataSetChanged();
        }

        @Override
        public int getCount() {
            return src.count();
        }

        @Override
        public Object getItem(int i) {
            return null;
        }

        @Override
        public long getItemId(int i) {
            return i;
        }

        @Override
        public View getView(int pos, View v, ViewGroup parent) {
            LinearLayout row;
            TextView num, code;
            if (v == null) {
                row = new LinearLayout(ViewerActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                num = UiKit.mono(ViewerActivity.this, "", 11, 0xFF4B5A63);
                num.setGravity(Gravity.END);
                num.setPadding(0, UiKit.dp(ViewerActivity.this, 1), UiKit.dp(ViewerActivity.this, 8), 0);
                code = UiKit.mono(ViewerActivity.this, "", 12, UiKit.TEXT);
                row.addView(num, new LinearLayout.LayoutParams(gutter, -2));
                row.addView(code, new LinearLayout.LayoutParams(0, -2, 1f));
                row.setTag(new TextView[]{num, code});
            } else {
                row = (LinearLayout) v;
                TextView[] h = (TextView[]) row.getTag();
                num = h[0];
                code = h[1];
            }
            num.getLayoutParams().width = gutter;
            num.setText(String.valueOf(pos + 1));
            code.setTextSize(fontSp);
            num.setTextSize(Math.max(9f, fontSp - 1f));
            code.setSingleLine(!wrap);
            code.setEllipsize(wrap ? null : TextUtils.TruncateAt.END);
            String line = src.get(pos);
            if (lang == Highlighter.PLAIN || line.length() > 2000) {
                code.setText(line);
            } else {
                SpannableString s = new SpannableString(line);
                int[] t = Highlighter.tokens(line, lang);
                for (int i = 0; i + 2 < t.length; i += 3) {
                    s.setSpan(new ForegroundColorSpan(UiKit.tokenColor(t[i + 2])), t[i], t[i + 1], Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
                code.setText(s);
            }
            row.setBackgroundColor(pos == matchLine ? 0x443DDC84 : 0);
            return row;
        }
    }

    // ------------------------------------------------------------------ find

    private void toggleFind() {
        boolean show = findBar.getVisibility() != View.VISIBLE;
        findBar.setVisibility(show ? View.VISIBLE : View.GONE);
        findStatus.setVisibility(show ? View.VISIBLE : View.GONE);
        if (show) {
            findInput.requestFocus();
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            imm.showSoftInput(findInput, 0);
        } else {
            matchLine = -1;
            adapter.notifyDataSetChanged();
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            imm.hideSoftInputFromWindow(findInput.getWindowToken(), 0);
        }
    }

    private void find(final boolean forward) {
        final String q = findInput.getText().toString().toLowerCase();
        if (q.isEmpty()) return;
        final LineSource src = adapter.src;
        final int n = src.count();
        if (n == 0) return;
        final int start = matchLine >= 0 ? matchLine : (forward ? -1 : n);
        findStatus.setText("searching…");
        new Thread(() -> {
            int found = -1;
            for (int k = 1; k <= n; k++) {
                int i = forward ? (start + k) % n : (((start - k) % n) + n) % n;
                if (src.get(i).toLowerCase().contains(q)) {
                    found = i;
                    break;
                }
            }
            final int f = found;
            runOnUiThread(() -> {
                if (src != adapter.src) return;
                if (f < 0) {
                    findStatus.setText("not found");
                } else {
                    matchLine = f;
                    list.setSelection(Math.max(0, f - 2));
                    adapter.notifyDataSetChanged();
                    findStatus.setText("line " + (f + 1) + " of " + n);
                }
            });
        }).start();
    }

    // ------------------------------------------------------------------ menu / actions

    private void showMenu(View anchor) {
        PopupMenu m = new PopupMenu(this, anchor);
        m.getMenu().add(0, 1, 0, "Copy all");
        m.getMenu().add(0, 2, 1, "Share as text");
        m.getMenu().add(0, 3, 2, "Save as file…");
        m.getMenu().add(0, 4, 3, "Go to line…");
        m.getMenu().add(0, 5, 4, "Text size +");
        m.getMenu().add(0, 6, 5, "Text size −");
        m.getMenu().add(0, 7, 6, wrap ? "Wrap lines: on" : "Wrap lines: off");
        m.setOnMenuItemClickListener(it -> {
            switch (it.getItemId()) {
                case 1: copyAll(); break;
                case 2: shareAll(); break;
                case 3: saveAs(); break;
                case 4: gotoLine(); break;
                case 5: setFont(fontSp + 1); break;
                case 6: setFont(fontSp - 1); break;
                case 7:
                    wrap = !wrap;
                    getSharedPreferences("prefs", MODE_PRIVATE).edit().putBoolean("wrap", wrap).apply();
                    adapter.notifyDataSetChanged();
                    break;
                default:
            }
            return true;
        });
        m.show();
    }

    private void setFont(float v) {
        fontSp = Math.max(8f, Math.min(24f, v));
        getSharedPreferences("prefs", MODE_PRIVATE).edit().putFloat("fs", fontSp).apply();
        adapter.notifyDataSetChanged();
    }

    private void copyText(String s) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        cm.setPrimaryClip(ClipData.newPlainText("Source Peek", s));
    }

    private String joinLines(int maxChars) {
        LineSource s = adapter.src;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.count(); i++) {
            sb.append(s.get(i)).append('\n');
            if (sb.length() > maxChars) return null;
        }
        return sb.toString();
    }

    private void copyAll() {
        String t = joinLines(400_000);
        if (t == null) {
            UiKit.toast(this, "Too large to copy. Use “Save as file…”");
            return;
        }
        copyText(t);
        UiKit.toast(this, "Copied " + adapter.src.count() + " lines");
    }

    private void shareAll() {
        String t = joinLines(300_000);
        if (t == null) {
            UiKit.toast(this, "Too large to share as text. Use “Save as file…”");
            return;
        }
        Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, t);
        startActivity(Intent.createChooser(i, "Share"));
    }

    private void saveAs() {
        String base = simpleName();
        String tabName = current >= 0 ? tabs.get(current).name.toLowerCase().replaceAll("[^a-z0-9]+", "_") : "view";
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("text/plain")
                .putExtra(Intent.EXTRA_TITLE, base + "." + tabName + ".txt");
        startActivityForResult(i, REQ_SAVE);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_SAVE || res != RESULT_OK || data == null || data.getData() == null) return;
        final Uri uri = data.getData();
        final LineSource s = adapter.src;
        new Thread(() -> {
            try (OutputStream os = getContentResolver().openOutputStream(uri)) {
                if (os == null) throw new IOException("cannot write");
                for (int i = 0; i < s.count(); i++) os.write((s.get(i) + "\n").getBytes(StandardCharsets.UTF_8));
                runOnUiThread(() -> UiKit.toast(this, "Saved"));
            } catch (Exception e) {
                runOnUiThread(() -> UiKit.toast(this, "Save failed: " + e.getMessage()));
            }
        }).start();
    }

    private void gotoLine() {
        final EditText in = new EditText(this);
        in.setInputType(InputType.TYPE_CLASS_NUMBER);
        in.setHint("1 – " + adapter.src.count());
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Go to line").setView(in)
                .setPositiveButton("Go", (d, w) -> {
                    try {
                        int n = Integer.parseInt(in.getText().toString().trim());
                        n = Math.max(1, Math.min(adapter.src.count(), n));
                        matchLine = n - 1;
                        list.setSelection(Math.max(0, n - 3));
                        adapter.notifyDataSetChanged();
                    } catch (NumberFormatException ignored) {
                    }
                })
                .setNegativeButton("Cancel", null).show();
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK && findBar.getVisibility() == View.VISIBLE) {
            toggleFind();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }
}
