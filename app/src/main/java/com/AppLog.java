package com.sagar.sourcepeek;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Small in-memory log shown on the "Run Log" tab. */
public final class AppLog {
    private static final List<String> LINES = new ArrayList<>();
    private static final SimpleDateFormat FMT = new SimpleDateFormat("HH:mm:ss", Locale.US);

    private AppLog() {}

    public static synchronized void add(String msg) {
        LINES.add(FMT.format(new Date()) + "  " + msg);
        while (LINES.size() > 2000) LINES.remove(0);
    }

    public static synchronized void error(String what, Throwable t) {
        add("ERROR " + what + ": " + t.getClass().getSimpleName() + ": " + t.getMessage());
        StackTraceElement[] st = t.getStackTrace();
        for (int i = 0; i < Math.min(6, st.length); i++) add("    at " + st[i]);
    }

    public static synchronized List<String> snapshot() {
        return new ArrayList<>(LINES);
    }

    public static synchronized void clear() {
        LINES.clear();
    }
}
