package com.sagar.sourcepeek;

import com.sagar.sourcepeek.core.DexFile;

import java.io.IOException;

/** Keeps the most recently parsed DEX so tapping through classes is instant. */
final class DexCache {
    private static String key;
    private static DexFile dex;

    private DexCache() {}

    static synchronized DexFile get(String path, String entry) throws IOException {
        String k = path + "|" + entry;
        if (dex == null || !k.equals(key)) {
            dex = new DexFile(Files.bytes(path, entry));
            key = k;
        }
        return dex;
    }
}
