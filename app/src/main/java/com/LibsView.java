package com.sagar.sourcepeek;

import android.app.Activity;
import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import com.sagar.sourcepeek.core.ApkTools;
import com.sagar.sourcepeek.core.Elf;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/** "SO Analysis" tab: every native library with a quick ELF summary; tap for the full analysis. */
final class LibsView extends LinearLayout implements ProjectActivity.Tab {
    private static final class Lib {
        String entry, name, abi, info = "analysing…";
        long size;
        int risky = -1;
        boolean jni;
    }

    private static final Set<String> RISKY = new HashSet<>(java.util.Arrays.asList(
            "ptrace", "system", "popen", "execve", "mprotect", "syscall", "dlopen", "fork"));

    private final Activity host;
    private final Project project;
    private final List<Lib> libs = new ArrayList<>();
    private final BaseAdapter adapter;
    private final TextView summary;
    private volatile boolean started;

    LibsView(Activity host, Project project) {
        super(host);
        this.host = host;
        this.project = project;
        setOrientation(VERTICAL);

        for (java.util.Map.Entry<String, Long> e : project.sizes.entrySet()) {
            String n = e.getKey();
            if (!n.toLowerCase().endsWith(".so")) continue;
            Lib l = new Lib();
            l.entry = n;
            l.size = e.getValue();
            int s = n.lastIndexOf('/');
            l.name = s < 0 ? n : n.substring(s + 1);
            String[] p = n.split("/");
            l.abi = n.startsWith("lib/") && p.length > 2 ? p[1] : "other";
            libs.add(l);
        }
        Collections.sort(libs, (a, b) -> a.abi.equals(b.abi) ? a.name.compareToIgnoreCase(b.name) : a.abi.compareTo(b.abi));

        TreeSet<String> abis = new TreeSet<>();
        for (Lib l : libs) abis.add(l.abi);
        summary = UiKit.mono(host, libs.isEmpty() ? "No native libraries in this file." :
                libs.size() + " native libraries · ABIs: " + android.text.TextUtils.join(", ", abis) + "\ntap one for symbols, strings, hex and findings", 12, UiKit.MUTED);
        summary.setPadding(UiKit.dp(host, 14), UiKit.dp(host, 12), UiKit.dp(host, 14), UiKit.dp(host, 10));
        addView(summary, new LayoutParams(-1, -2));
        addView(UiKit.divider(host));

        ListView list = new ListView(host);
        list.setDivider(null);
        list.setFastScrollEnabled(true);
        list.setBackgroundColor(UiKit.BG);
        list.setCacheColorHint(UiKit.BG);
        adapter = new BaseAdapter() {
            @Override public int getCount() { return libs.size(); }
            @Override public Object getItem(int i) { return null; }
            @Override public long getItemId(int i) { return i; }

            @Override
            public View getView(int pos, View v, ViewGroup parent) {
                Context c = LibsView.this.host;
                LinearLayout row;
                TextView name, info, badge;
                if (v == null) {
                    row = new LinearLayout(c);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setPadding(UiKit.dp(c, 14), UiKit.dp(c, 10), UiKit.dp(c, 14), UiKit.dp(c, 10));
                    LinearLayout col = new LinearLayout(c);
                    col.setOrientation(VERTICAL);
                    name = UiKit.mono(c, "", 14, UiKit.TEXT);
                    name.setSingleLine(true);
                    info = UiKit.mono(c, "", 11, UiKit.MUTED);
                    col.addView(name);
                    col.addView(info);
                    row.addView(col, new LayoutParams(0, -2, 1f));
                    badge = UiKit.mono(c, "", 11, UiKit.WARN);
                    row.addView(badge);
                    row.setTag(new TextView[]{name, info, badge});
                } else {
                    row = (LinearLayout) v;
                    TextView[] h = (TextView[]) row.getTag();
                    name = h[0];
                    info = h[1];
                    badge = h[2];
                }
                Lib l = libs.get(pos);
                name.setText(l.name);
                info.setText(l.abi + " · " + AssetsView.human(l.size) + " · " + l.info);
                String b = (l.jni ? "JNI " : "") + (l.risky > 0 ? "⚠" + l.risky : "");
                badge.setText(b);
                return row;
            }
        };
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, pos, id) -> {
            Lib l = libs.get(pos);
            ViewerActivity.start(host, "elf", project.path, l.entry, l.name, null);
        });
        addView(list, new LayoutParams(-1, 0, 1f));
    }

    @Override
    public void onShow() {
        if (started || libs.isEmpty()) return;
        started = true;
        new Thread(() -> {
            for (Lib l : new ArrayList<>(libs)) {
                try {
                    if (l.size > 24L * 1024 * 1024) {
                        l.info = "too large for the quick scan";
                    } else {
                        byte[] d = ApkTools.read(project.zip, l.entry);
                        Elf e = new Elf(d);
                        int imp = 0, exp = 0, risky = 0;
                        for (Elf.Symbol s : e.symbols) {
                            if (!s.dynamic) continue;
                            if (s.isImport()) {
                                imp++;
                                if (RISKY.contains(s.name)) risky++;
                            } else if (s.name != null && !s.name.isEmpty() && s.shndx != 0) {
                                exp++;
                                if (s.name.equals("JNI_OnLoad") || s.name.startsWith("Java_")) l.jni = true;
                            }
                        }
                        l.risky = risky;
                        l.info = e.machineName() + " · " + exp + " exp / " + imp + " imp";
                    }
                } catch (Throwable t) {
                    l.info = "not a valid ELF";
                }
                host.runOnUiThread(adapter::notifyDataSetChanged);
            }
        }, "libs-scan").start();
    }

    @Override public void onReady() {}
    @Override public boolean onBack() { return false; }
    @Override public void onActivityResult(int req, int res, android.content.Intent data) {}
}
