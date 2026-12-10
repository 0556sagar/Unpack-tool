package com.sagar.sourcepeek;

import java.io.File;

import jadx.api.JadxArgs;
import jadx.api.JadxDecompiler;
import jadx.api.JavaClass;

/**
 * Full DEX -> Java decompilation through jadx-core (https://github.com/skylot/jadx, Apache-2.0).
 * One decompiler instance is kept per APK so tapping through classes only pays the load cost once.
 */
public final class JadxBridge {
    private static JadxDecompiler dec;
    private static String loadedPath;

    private JadxBridge() {}

    public static boolean available() {
        return true;
    }

    public static String engineInfo() {
        return "jadx-core 1.5.1";
    }

    private static void ensure(String path) {
        if (dec != null && path.equals(loadedPath)) return;
        close();
        JadxArgs args = new JadxArgs();
        args.setInputFile(new File(path));
        args.setSkipResources(true);          // resources are handled by the Assets tab
        args.setShowInconsistentCode(true);   // show best effort code instead of giving up on a method
        args.setThreadsCount(1);
        JadxDecompiler d = new JadxDecompiler(args);
        d.load();
        dec = d;
        loadedPath = path;
        AppLog.add("jadx loaded " + new File(path).getName() + ": " + d.getClassesWithInners().size() + " classes");
    }

    /** Decompiles the class with this original (dex) name, e.g. com.foo.Bar or com.foo.Bar$Inner. */
    public static synchronized String decompile(String apkPath, String className) {
        ensure(apkPath);
        JavaClass c = dec.searchJavaClassByOrigFullName(className);
        if (c == null && className.indexOf('$') > 0) {
            // jadx names inner classes with dots; as a last resort fall back to the outermost class
            c = dec.searchJavaClassByOrigFullName(className.replace('$', '.'));
            if (c == null) c = dec.searchJavaClassByOrigFullName(className.substring(0, className.indexOf('$')));
        }
        if (c == null) throw new IllegalStateException("class not found by jadx: " + className);
        JavaClass top = c.getTopParentClass();
        String code = (top != null ? top : c).getCode();
        if (code == null || code.isEmpty()) throw new IllegalStateException("jadx returned no code for " + className);
        return code;
    }

    public static synchronized void close() {
        if (dec != null) {
            try {
                dec.close();
            } catch (Throwable ignored) {
            }
            dec = null;
            loadedPath = null;
        }
    }
}
