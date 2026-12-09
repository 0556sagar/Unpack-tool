package com.sagar.sourcepeek.core;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Helpers around the APK (zip) container plus the text "overview" report. */
public final class ApkTools {
    private ApkTools() {}

    public static final long MAX_ENTRY = 96L * 1024 * 1024;

    public static byte[] read(ZipFile z, String name) throws IOException {
        ZipEntry e = z.getEntry(name);
        if (e == null) throw new IOException("entry not found: " + name);
        if (e.getSize() > MAX_ENTRY) throw new IOException("entry too large to open (" + e.getSize() + " bytes)");
        try (InputStream in = z.getInputStream(e)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream(Math.max(32, (int) Math.min(e.getSize(), MAX_ENTRY)));
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                if (out.size() > MAX_ENTRY) throw new IOException("entry too large");
            }
            return out.toByteArray();
        }
    }

    public static byte[] readHead(ZipFile z, String name, int max) throws IOException {
        ZipEntry e = z.getEntry(name);
        if (e == null) throw new IOException("entry not found: " + name);
        try (InputStream in = z.getInputStream(e)) {
            byte[] buf = new byte[max];
            int total = 0, n;
            while (total < max && (n = in.read(buf, total, max - total)) > 0) total += n;
            return java.util.Arrays.copyOf(buf, total);
        }
    }

    public static List<String> names(ZipFile z) {
        List<String> out = new ArrayList<>();
        Enumeration<? extends ZipEntry> en = z.entries();
        while (en.hasMoreElements()) out.add(en.nextElement().getName());
        return out;
    }

    /** IDs of the blocks inside the APK Signing Block (v2 / v3 / v3.1 ...), or empty. */
    public static List<Integer> signingBlockIds(File f) {
        List<Integer> ids = new ArrayList<>();
        try (RandomAccessFile r = new RandomAccessFile(f, "r")) {
            long len = r.length();
            int tail = (int) Math.min(len, 65557);
            byte[] t = new byte[tail];
            r.seek(len - tail);
            r.readFully(t);
            int eocd = -1;
            for (int i = tail - 22; i >= 0; i--) {
                if (t[i] == 0x50 && t[i + 1] == 0x4b && t[i + 2] == 5 && t[i + 3] == 6) {
                    eocd = i;
                    break;
                }
            }
            if (eocd < 0) return ids;
            long cd = (t[eocd + 16] & 0xffL) | ((t[eocd + 17] & 0xffL) << 8) | ((t[eocd + 18] & 0xffL) << 16) | ((t[eocd + 19] & 0xffL) << 24);
            if (cd < 32) return ids;
            byte[] magic = new byte[16];
            r.seek(cd - 16);
            r.readFully(magic);
            if (!new String(magic, java.nio.charset.StandardCharsets.ISO_8859_1).equals("APK Sig Block 42")) return ids;
            byte[] sz = new byte[8];
            r.seek(cd - 24);
            r.readFully(sz);
            long size = 0;
            for (int i = 7; i >= 0; i--) size = (size << 8) | (sz[i] & 0xff);
            long start = cd - size - 8;
            long pos = start + 8;
            long end = cd - 24;
            while (pos + 12 <= end) {
                byte[] h = new byte[12];
                r.seek(pos);
                r.readFully(h);
                long plen = 0;
                for (int i = 7; i >= 0; i--) plen = (plen << 8) | (h[i] & 0xff);
                int id = (h[8] & 0xff) | ((h[9] & 0xff) << 8) | ((h[10] & 0xff) << 16) | ((h[11] & 0xff) << 24);
                ids.add(id);
                if (plen < 4) break;
                pos += 8 + plen;
            }
        } catch (Exception ignored) {
        }
        return ids;
    }

    public static String describeSigning(File f, ZipFile z) {
        List<Integer> ids = signingBlockIds(f);
        List<String> schemes = new ArrayList<>();
        boolean v1 = false;
        for (String n : names(z)) {
            String u = n.toUpperCase();
            if (u.startsWith("META-INF/") && (u.endsWith(".RSA") || u.endsWith(".DSA") || u.endsWith(".EC"))) v1 = true;
        }
        if (v1) schemes.add("v1 (JAR)");
        if (ids.contains(0x7109871a)) schemes.add("v2");
        if (ids.contains(0xf05368c0)) schemes.add("v3");
        if (ids.contains(0x1b93ad61)) schemes.add("v3.1");
        if (ids.contains(0x2146444e)) schemes.add("Play (source stamp / metadata)");
        return schemes.isEmpty() ? "NOT SIGNED" : android(schemes);
    }

    private static String android(List<String> l) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < l.size(); i++) sb.append(i == 0 ? "" : ", ").append(l.get(i));
        return sb.toString();
    }

    /** Full text report for the Overview tab. */
    public static List<String> overview(File apk, ZipFile z) throws IOException {
        List<String> o = new ArrayList<>();
        List<RiskScan.Finding> findings = new ArrayList<>();
        Axml.Node root = null;
        try {
            root = Axml.parse(read(z, "AndroidManifest.xml"));
        } catch (Exception e) {
            o.add("Could not decode AndroidManifest.xml: " + e.getMessage());
        }
        o.add("== App ==");
        if (root != null) {
            o.add("Package        : " + root.attr("package"));
            o.add("Version name   : " + root.attr("versionName"));
            o.add("Version code   : " + root.attr("versionCode"));
            List<Axml.Node> sdk = root.find("uses-sdk");
            if (!sdk.isEmpty()) {
                o.add("Min SDK        : " + sdk.get(0).attr("minSdkVersion"));
                o.add("Target SDK     : " + sdk.get(0).attr("targetSdkVersion"));
            }
            List<Axml.Node> app = root.find("application");
            if (!app.isEmpty()) {
                o.add("App label      : " + app.get(0).attr("label") + "   (resource reference, resolved only with resources.arsc)");
                o.add("Application cls: " + app.get(0).attr("name"));
            }
        }
        o.add("File size      : " + String.format("%,d", apk.length()) + " bytes");
        o.add("Signing        : " + describeSigning(apk, z));
        o.add("");

        // contents
        List<String> names = names(z);
        TreeMap<String, Integer> abis = new TreeMap<>();
        List<String> dex = new ArrayList<>();
        List<String> embedded = new ArrayList<>();
        for (String n : names) {
            if (n.startsWith("lib/") && n.endsWith(".so")) {
                String[] p = n.split("/");
                if (p.length > 2) abis.merge(p[1], 1, Integer::sum);
            } else if (n.matches("classes\\d*\\.dex")) {
                dex.add(n);
            } else if (!n.startsWith("lib/") && n.toLowerCase().matches(".*\\.(sh|jar|apk|bin|elf|dex)$")) {
                embedded.add(n);
            }
        }
        Collections.sort(dex);
        o.add("== Contents ==");
        o.add("Files          : " + names.size());
        for (String d : dex) {
            try {
                byte[] h = readHead(z, d, 0x70);
                int[] c = DexFile.headerCounts(h);
                if (c == null) throw new IOException("bad header");
                o.add(String.format("%-14s : %,d classes, %,d methods, %,d strings (dex %s)", d, c[0], c[1], c[2],
                        new String(h, 4, 3, java.nio.charset.StandardCharsets.ISO_8859_1)));
            } catch (Exception e) {
                o.add(d + " : unreadable header");
            }
        }
        for (String a : abis.keySet()) o.add("Native " + a + " : " + abis.get(a) + " libraries");
        if (abis.isEmpty()) o.add("Native libs    : none");
        for (String e : embedded) {
            findings.add(new RiskScan.Finding("LOW", "Embedded executable-like file: " + e, null));
        }
        o.add("");

        if (root != null) {
            o.add("== Permissions ==");
            List<String> perms = new ArrayList<>();
            for (Axml.Node n : root.find("uses-permission")) if (n.attr("name") != null) perms.add(n.attr("name"));
            Collections.sort(perms);
            if (perms.isEmpty()) o.add("(none)");
            for (String p : perms) o.add("  " + p);
            o.add("");
            o.add("== Components ==");
            for (String tag : new String[]{"activity", "service", "receiver", "provider"}) {
                List<Axml.Node> l = root.find(tag);
                o.add((tag.equals("activity") ? "activities" : tag + "s") + ": " + l.size());
                for (Axml.Node n : l) {
                    String exp = n.attr("exported");
                    boolean filter = false;
                    for (Axml.Node c : n.children) if (c.name.equals("intent-filter")) filter = true;
                    boolean isExp = "true".equals(exp) || (exp == null && filter);
                    o.add("  " + (isExp ? "[exported] " : "           ") + n.attr("name"));
                }
            }
            o.add("");
            findings.addAll(RiskScan.manifest(root));
        }

        // embedded shell scripts
        for (String n : names) {
            if (n.toLowerCase().endsWith(".sh")) {
                try {
                    List<RiskScan.Finding> sf = RiskScan.shell(new String(read(z, n), java.nio.charset.StandardCharsets.UTF_8));
                    int h = 0, m = 0;
                    for (RiskScan.Finding f : sf) {
                        if (f.sev.equals("HIGH")) h++;
                        else if (f.sev.equals("MEDIUM")) m++;
                    }
                    findings.add(new RiskScan.Finding(h > 0 ? "HIGH" : m > 0 ? "MEDIUM" : "INFO",
                            "Script " + n + ": " + sf.size() + " finding(s), " + h + " high, " + m + " medium", null));
                } catch (Exception ignored) {
                }
            }
        }
        o.add("== Findings ==");
        o.addAll(RiskScan.toLines(findings));
        return o;
    }
}
