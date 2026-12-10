package com.sagar.sourcepeek;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.TextView;

import com.sagar.sourcepeek.core.ApkTools;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipFile;

/** A project (APK / zip / dex) with the tabs Sources, Assets, SO Analysis, Info and Log. */
public class ProjectActivity extends Activity {
    static final String X_PATH = "path", X_TITLE = "title", X_ZIP = "zip";

    /** Implemented by every tab content view. */
    interface Tab {
        void onReady();
        void onShow();
        boolean onBack();
        void onActivityResult(int req, int res, Intent data);
    }

    private Project project;
    private final List<View> views = new ArrayList<>();
    private final List<TextView> buttons = new ArrayList<>();
    private FrameLayout content;
    private int current = -1;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        UiKit.styleWindow(this);
        String path = getIntent().getStringExtra(X_PATH);
        String title = getIntent().getStringExtra(X_TITLE);
        boolean zip = getIntent().getBooleanExtra(X_ZIP, true);
        if (title == null) title = new File(path).getName();
        try {
            project = Project.open(path, title, zip);
        } catch (IOException e) {
            UiKit.toast(this, "Not a readable file: " + e.getMessage());
            finish();
            return;
        }
        AppLog.add("Opened " + title + " (" + (zip ? "archive" : "dex") + ")");

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(UiKit.BG);

        TextView more = UiKit.action(this, "⋮");
        more.setTextSize(20);
        more.setOnClickListener(this::menu);
        root.addView(UiKit.topBar(this, title, project.sizes.size() + " entries · " + project.dexEntries.size() + " dex", more), UiKit.lp(-1, -2));

        content = new FrameLayout(this);
        root.addView(content, new LinearLayout.LayoutParams(-1, 0, 1f));
        root.addView(UiKit.divider(this));

        LinearLayout nav = new LinearLayout(this);
        nav.setBackgroundColor(UiKit.PANEL);
        String[] labels = {"Sources", "Assets", "SO Analysis", "Info", "Log"};
        String[] glyphs = {"{ }", "▤", "⚙", "ⓘ", "≡"};
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER);
            cell.setPadding(0, UiKit.dp(this, 8), 0, UiKit.dp(this, 8));
            TextView g = UiKit.mono(this, glyphs[i], 16, UiKit.MUTED);
            g.setGravity(Gravity.CENTER);
            TextView t = UiKit.tv(this, labels[i], 11, UiKit.MUTED);
            t.setGravity(Gravity.CENTER);
            cell.addView(g);
            cell.addView(t);
            cell.setTag(new TextView[]{g, t});
            cell.setOnClickListener(v -> show(idx));
            nav.addView(cell, new LinearLayout.LayoutParams(0, -2, 1f));
            buttons.add(g);
            buttons.add(t);
        }
        root.addView(nav, UiKit.lp(-1, -2));
        setContentView(root);

        views.add(new SourcesView(this, project));
        views.add(new AssetsView(this, project));
        views.add(new LibsView(this, project));
        views.add(buildInfo());
        views.add(buildLog());
        show(0);

        if (project.dexEntries.isEmpty()) {
            project.ready = true;
        } else {
            new Thread(null, () -> {
                project.loadClasses();
                runOnUiThread(() -> ((Tab) views.get(0)).onReady());
            }, "index", 64L << 20).start();
        }
    }

    private PlainLinesView infoView, logView;

    private View buildInfo() {
        infoView = new PlainLinesView(this);
        final List<String> loading = new ArrayList<>();
        loading.add("Loading overview…");
        infoView.set(loading, com.sagar.sourcepeek.core.Highlighter.REPORT);
        new Thread(() -> {
            List<String> lines;
            try {
                if (project.isZip) {
                    lines = ApkTools.overview(new File(project.path), project.zip);
                } else {
                    lines = new ArrayList<>();
                    lines.add("== Dex file ==");
                    lines.add("A plain .dex has no manifest. Use the Sources tab to read its classes.");
                }
            } catch (Throwable t) {
                AppLog.error("overview", t);
                lines = new ArrayList<>();
                lines.add("Could not build the overview: " + t.getMessage());
            }
            final List<String> out = lines;
            runOnUiThread(() -> infoView.set(out, com.sagar.sourcepeek.core.Highlighter.REPORT));
        }).start();
        return new InfoHolder(this, infoView);
    }

    private View buildLog() {
        logView = new PlainLinesView(this);
        return new LogHolder(this, logView);
    }

    /** Wraps a lines view so it can act as a Tab. */
    private static class InfoHolder extends FrameLayout implements Tab {
        InfoHolder(Activity a, View inner) {
            super(a);
            addView(inner, new LayoutParams(-1, -1));
        }

        @Override public void onReady() {}
        @Override public void onShow() {}
        @Override public boolean onBack() { return false; }
        @Override public void onActivityResult(int req, int res, Intent data) {}
    }

    private final class LogHolder extends FrameLayout implements Tab {
        LogHolder(Activity a, View inner) {
            super(a);
            addView(inner, new LayoutParams(-1, -1));
        }

        @Override public void onReady() {}
        @Override public boolean onBack() { return false; }
        @Override public void onActivityResult(int req, int res, Intent data) {}

        @Override
        public void onShow() {
            List<String> l = new ArrayList<>();
            l.add("== Engine ==");
            l.add("Decompiler : " + JadxBridge.engineInfo());
            l.add("Project    : " + project.title);
            l.add("Classes    : " + (project.ready ? String.valueOf(project.names.length) : "indexing…"));
            l.add("");
            l.add("== Run log ==");
            List<String> log = AppLog.snapshot();
            if (log.isEmpty()) l.add("(nothing yet)");
            l.addAll(log);
            logView.set(l, com.sagar.sourcepeek.core.Highlighter.REPORT);
        }
    }

    private void show(int idx) {
        if (idx == current) return;
        current = idx;
        content.removeAllViews();
        content.addView(views.get(idx), new FrameLayout.LayoutParams(-1, -1));
        for (int i = 0; i < buttons.size(); i++) {
            boolean sel = i / 2 == idx;
            buttons.get(i).setTextColor(sel ? UiKit.ACCENT : UiKit.MUTED);
        }
        ((Tab) views.get(idx)).onShow();
    }

    private void menu(View anchor) {
        PopupMenu m = new PopupMenu(this, anchor);
        m.getMenu().add(0, 1, 0, "Clear log");
        m.getMenu().add(0, 2, 1, "Release decompiler memory");
        m.setOnMenuItemClickListener(it -> {
            if (it.getItemId() == 1) {
                AppLog.clear();
                if (current == 4) ((Tab) views.get(4)).onShow();
            } else {
                JadxBridge.close();
                AppLog.add("Decompiler memory released");
                UiKit.toast(this, "Released");
            }
            return true;
        });
        m.show();
    }

    @Override
    public void onBackPressed() {
        if (current >= 0 && ((Tab) views.get(current)).onBack()) return;
        super.onBackPressed();
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        for (View v : views) ((Tab) v).onActivityResult(req, res, data);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (project != null) project.close();
    }
}
