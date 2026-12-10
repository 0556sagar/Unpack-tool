package com.sagar.sourcepeek;

import com.sagar.sourcepeek.core.DexFile;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** An opened APK / zip / jar / plain .dex shared by all the tabs of ProjectActivity. */
final class Project {
    final String path, title;
    final boolean isZip;
    ZipFile zip;
    final Map<String, Long> sizes = new LinkedHashMap<>();
    final List<String> dexEntries = new ArrayList<>();   // entry names; a plain .dex has one null entry

    // all classes, sorted by name
    String[] names = new String[0];   // com.foo.Bar$Baz
    String[] descs = new String[0];   // Lcom/foo/Bar$Baz;
    int[] dexIdx = new int[0];        // index into dexEntries
    volatile boolean ready;
    volatile String loadError;

    private Project(String path, String title, boolean isZip) {
        this.path = path;
        this.title = title;
        this.isZip = isZip;
    }

    static Project open(String path, String title, boolean isZip) throws IOException {
        Project p = new Project(path, title, isZip);
        if (isZip) {
            p.zip = new ZipFile(path);
            Enumeration<? extends ZipEntry> en = p.zip.entries();
            while (en.hasMoreElements()) {
                ZipEntry e = en.nextElement();
                p.sizes.put(e.getName(), e.isDirectory() ? -2L : e.getSize());
                if (e.getName().matches("classes\\d*\\.dex")) p.dexEntries.add(e.getName());
            }
            Collections.sort(p.dexEntries);
        } else {
            p.dexEntries.add(null);
        }
        return p;
    }

    /** Reads the class tables of every dex file (blocking; run on a worker thread). */
    void loadClasses() {
        try {
            List<String> n = new ArrayList<>(), d = new ArrayList<>();
            List<Integer> x = new ArrayList<>();
            for (int k = 0; k < dexEntries.size(); k++) {
                DexFile dex = new DexFile(Files.bytes(path, dexEntries.get(k)));
                for (int i = 0; i < dex.classCount; i++) {
                    String desc = dex.className(i);
                    n.add(DexFile.pretty(desc));
                    d.add(desc);
                    x.add(k);
                }
            }
            Integer[] order = new Integer[n.size()];
            for (int i = 0; i < order.length; i++) order[i] = i;
            final List<String> nn = n;
            java.util.Arrays.sort(order, (a, b) -> nn.get(a).compareToIgnoreCase(nn.get(b)));
            names = new String[order.length];
            descs = new String[order.length];
            dexIdx = new int[order.length];
            for (int i = 0; i < order.length; i++) {
                names[i] = n.get(order[i]);
                descs[i] = d.get(order[i]);
                dexIdx[i] = x.get(order[i]);
            }
            AppLog.add("Indexed " + names.length + " classes in " + dexEntries.size() + " dex file(s) of " + title);
        } catch (Throwable t) {
            loadError = t.getClass().getSimpleName() + ": " + t.getMessage();
            AppLog.error("indexing " + title, t);
        }
        ready = true;
    }

    String dexEntry(int classIdx) {
        return dexEntries.get(dexIdx[classIdx]);
    }

    void close() {
        JadxBridge.close();
        try {
            if (zip != null) zip.close();
        } catch (IOException ignored) {
        }
    }
}
