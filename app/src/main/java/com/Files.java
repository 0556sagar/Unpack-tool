package com.sagar.sourcepeek;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;

import com.sagar.sourcepeek.core.ApkTools;
import com.sagar.sourcepeek.core.Axml;
import com.sagar.sourcepeek.core.Elf;
import com.sagar.sourcepeek.core.Hex;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.zip.ZipFile;

/** File import, sniffing and routing helpers. */
final class Files {
    private Files() {}

    static File importDir(Context c) {
        File d = new File(c.getCacheDir(), "imports");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    /** Removes imported copies older than a day so the cache does not grow forever. */
    static void clearOldCache(Context c) {
        File[] fs = importDir(c).listFiles();
        if (fs == null) return;
        long cutoff = System.currentTimeMillis() - 24L * 3600 * 1000;
        for (File f : fs) if (f.lastModified() < cutoff) f.delete();
    }

    static String displayName(Context c, Uri uri) {
        String name = null;
        if ("content".equals(uri.getScheme())) {
            try (Cursor cur = c.getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                if (cur != null && cur.moveToFirst()) name = cur.getString(0);
            } catch (Exception ignored) {
            }
        }
        if (name == null) name = uri.getLastPathSegment();
        if (name == null) name = "file";
        int slash = name.lastIndexOf('/');
        if (slash >= 0) name = name.substring(slash + 1);
        return name;
    }

    static File copyToCache(Context c, Uri uri, String name) throws IOException {
        String safe = name.replaceAll("[^A-Za-z0-9._-]", "_");
        File out = new File(importDir(c), System.currentTimeMillis() % 100000 + "_" + safe);
        ContentResolver cr = c.getContentResolver();
        try (InputStream in = cr.openInputStream(uri); OutputStream os = new FileOutputStream(out)) {
            if (in == null) throw new IOException("cannot open " + uri);
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
        }
        return out;
    }

    /** Loads a whole file, or one entry of a zip/apk when entry != null. */
    static byte[] bytes(String path, String entry) throws IOException {
        if (entry != null) {
            try (ZipFile z = new ZipFile(path)) {
                return ApkTools.read(z, entry);
            }
        }
        File f = new File(path);
        if (f.length() > ApkTools.MAX_ENTRY) throw new IOException("file too large to open fully (" + f.length() + " bytes)");
        try (FileInputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream((int) Math.max(32, f.length()));
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toByteArray();
        }
    }

    static byte[] head(File f, int max) throws IOException {
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] b = new byte[max];
            int total = 0, n;
            while (total < max && (n = in.read(b, total, max - total)) > 0) total += n;
            return java.util.Arrays.copyOf(b, total);
        }
    }

    /** zip | elf | dex | axml | image | text | bin */
    static String sniff(byte[] h) {
        if (h.length >= 4 && h[0] == 'P' && h[1] == 'K') return "zip";
        if (Elf.isElf(h)) return "elf";
        if (h.length >= 4 && h[0] == 'd' && h[1] == 'e' && h[2] == 'x' && h[3] == '\n') return "dex";
        if (Axml.looksLikeAxml(h)) return "axml";
        if (h.length >= 8 && (h[0] & 0xff) == 0x89 && h[1] == 'P' && h[2] == 'N' && h[3] == 'G') return "image";
        if (h.length >= 3 && (h[0] & 0xff) == 0xff && (h[1] & 0xff) == 0xd8) return "image";
        if (h.length >= 4 && h[0] == 'G' && h[1] == 'I' && h[2] == 'F') return "image";
        if (h.length >= 12 && h[0] == 'R' && h[1] == 'I' && h[2] == 'F' && h[3] == 'F' && h[8] == 'W' && h[9] == 'E') return "image";
        return Hex.looksLikeText(h, h.length) ? "text" : "bin";
    }

    /** Opens a local file in the right screen. */
    static void open(Activity a, File f, String name) {
        try {
            String kind = sniff(head(f, 4096));
            String path = f.getAbsolutePath();
            switch (kind) {
                case "zip":
                    a.startActivity(new Intent(a, ProjectActivity.class)
                            .putExtra(ProjectActivity.X_PATH, path).putExtra(ProjectActivity.X_TITLE, name)
                            .putExtra(ProjectActivity.X_ZIP, true));
                    break;
                case "dex":
                    a.startActivity(new Intent(a, ProjectActivity.class)
                            .putExtra(ProjectActivity.X_PATH, path).putExtra(ProjectActivity.X_TITLE, name)
                            .putExtra(ProjectActivity.X_ZIP, false));
                    break;
                case "elf":
                    ViewerActivity.start(a, "elf", path, null, name, null);
                    break;
                case "axml":
                case "text":
                    ViewerActivity.start(a, "text", path, null, name, null);
                    break;
                case "image":
                    ViewerActivity.start(a, "image", path, null, name, null);
                    break;
                default:
                    ViewerActivity.start(a, "hex", path, null, name, null);
            }
        } catch (IOException e) {
            UiKit.toast(a, "Cannot open: " + e.getMessage());
        }
    }
}
