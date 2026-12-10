package com.sagar.sourcepeek;

/** Used when the app is built without jadx (-Pjadx=false): decompilation is reported as unavailable. */
public final class JadxBridge {
    private JadxBridge() {}

    public static boolean available() {
        return false;
    }

    public static String engineInfo() {
        return "none (built without jadx)";
    }

    public static String decompile(String apkPath, String className) {
        throw new UnsupportedOperationException("This build does not include the jadx decompiler");
    }

    public static void close() {
    }
}
