package com.sagar.sourcepeek.core;

import java.util.ArrayList;
import java.util.List;

/** Hex-dump and printable-string helpers. */
public final class Hex {
    private Hex() {}

    public static int lineCount(int len) {
        return (len + 15) / 16;
    }

    /** One xxd-style row: offset, 16 hex bytes, ASCII. */
    public static String line(byte[] d, int row) {
        int start = row * 16;
        StringBuilder sb = new StringBuilder(80);
        sb.append(String.format("%08x  ", start));
        for (int i = 0; i < 16; i++) {
            if (start + i < d.length) sb.append(String.format("%02x ", d[start + i] & 0xff));
            else sb.append("   ");
            if (i == 7) sb.append(' ');
        }
        sb.append(" |");
        for (int i = 0; i < 16 && start + i < d.length; i++) {
            int c = d[start + i] & 0xff;
            sb.append(c >= 0x20 && c < 0x7f ? (char) c : '.');
        }
        return sb.append('|').toString();
    }

    /** ASCII strings of at least minLen printable characters, as "offset  text". */
    public static List<String> strings(byte[] d, int minLen, int max) {
        List<String> out = new ArrayList<>();
        int start = -1;
        for (int i = 0; i <= d.length; i++) {
            int c = i < d.length ? d[i] & 0xff : 0;
            boolean printable = (c >= 0x20 && c < 0x7f) || c == '\t';
            if (printable) {
                if (start < 0) start = i;
            } else {
                if (start >= 0 && i - start >= minLen) {
                    out.add(String.format("%08x  %s", start, new String(d, start, i - start, java.nio.charset.StandardCharsets.ISO_8859_1)));
                    if (out.size() >= max) return out;
                }
                start = -1;
            }
        }
        return out;
    }

    /** Heuristic: true if the data looks like human readable text. */
    public static boolean looksLikeText(byte[] d, int len) {
        int n = Math.min(len, 4096);
        if (n == 0) return true;
        int bad = 0;
        for (int i = 0; i < n; i++) {
            int c = d[i] & 0xff;
            if (c == 0) return false;
            if (c < 0x09 || (c > 0x0d && c < 0x20)) bad++;
        }
        return bad * 100 / n < 5;
    }
}
