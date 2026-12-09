package com.sagar.sourcepeek.core;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** Rule based "things worth a look" checks for shell scripts, manifests and ELF files. */
public final class RiskScan {
    public static final class Finding {
        public final String sev; // HIGH / MEDIUM / LOW / INFO
        public final String msg, loc;

        Finding(String sev, String msg, String loc) {
            this.sev = sev;
            this.msg = msg;
            this.loc = loc;
        }

        public String line() {
            return String.format("[%-6s] %s%s", sev, msg, loc == null ? "" : "  (" + loc + ")");
        }
    }

    private RiskScan() {}

    private static final Object[][] SHELL = {
            {"\\brm\\s+-rf\\s+/(\\s|$)", "HIGH", "Recursive delete of the filesystem root"},
            {"\\bmkfs(\\.\\w+)?\\b", "HIGH", "Formats a filesystem"},
            {"\\bdd\\s+[^|;]*of=/dev/(block|mmcblk|sd[a-z])", "HIGH", "Raw write to a block device with dd"},
            {"curl[^|;]*\\|\\s*(sudo\\s+)?(sh|bash)\\b", "HIGH", "Downloads a script and pipes it into a shell"},
            {"wget[^|;]*\\|\\s*(sudo\\s+)?(sh|bash)\\b", "HIGH", "Downloads a script and pipes it into a shell"},
            {"base64\\s+-d[^|;]*\\|\\s*(sh|bash)\\b", "HIGH", "Decodes base64 and executes it directly"},
            {"\\bnc\\s+.*-e\\s+/\\S*(sh|bash)", "HIGH", "Spawns a shell through netcat -e"},
            {"\\bsetenforce\\s+0\\b", "MEDIUM", "Disables SELinux enforcement"},
            {"\\bmount\\s+-o\\s+remount,rw\\s+/system", "MEDIUM", "Remounts /system read-write"},
            {"\\biptables\\s+-F\\b", "MEDIUM", "Flushes all firewall rules"},
            {"\\bchmod\\s+(-R\\s+)?0?777\\b", "MEDIUM", "World-writable permissions (777)"},
            {"\\bLD_PRELOAD=", "MEDIUM", "Injects a library with LD_PRELOAD"},
            {"\\bsetprop\\s+ro\\.", "MEDIUM", "Overwrites a read-only system property"},
            {"eval\\s+\\$\\(", "MEDIUM", "eval on a command substitution (hard to audit)"},
            {"\\$\\(curl[^)]*\\)", "MEDIUM", "Executes output fetched over the network"},
            {"\\bresetprop\\b", "LOW", "Changes a system property at runtime (resetprop)"},
            {"\\bpm\\s+(hide|disable|uninstall)\\b", "LOW", "Hides, disables or uninstalls a package"},
            {"\\bappops\\s+set\\b", "LOW", "Changes an AppOps permission"},
            {"history\\s+-c\\b|unset\\s+HISTFILE", "LOW", "Clears or disables shell history"},
            {"\\bsu\\s+(-c|0)\\b", "INFO", "Runs a command as root"},
            {"/data/local/tmp/", "INFO", "Uses the world-writable /data/local/tmp"},
            {"\\bmagiskhide\\b|\\bzygisk\\b", "INFO", "Mentions MagiskHide / Zygisk"},
    };
    private static final Pattern[] SHELL_RE = new Pattern[SHELL.length];

    static {
        for (int i = 0; i < SHELL.length; i++) SHELL_RE[i] = Pattern.compile((String) SHELL[i][0], Pattern.CASE_INSENSITIVE);
    }

    public static List<Finding> shell(String text) {
        List<Finding> out = new ArrayList<>();
        String[] lines = text.split("\n", -1);
        for (int i = 0; i < lines.length && i < 200000; i++) {
            String l = lines[i];
            if (l.trim().startsWith("#")) continue;
            for (int k = 0; k < SHELL.length; k++) {
                if (SHELL_RE[k].matcher(l).find()) {
                    String t = l.trim();
                    out.add(new Finding((String) SHELL[k][1], (String) SHELL[k][2],
                            "line " + (i + 1) + ": " + (t.length() > 70 ? t.substring(0, 70) + "…" : t)));
                }
            }
        }
        return out;
    }

    // ---------------------------------------------------------------- manifest
    private static final String[][] RISKY_PERMS = {
            {"BIND_ACCESSIBILITY_SERVICE", "HIGH", "can read the screen and act for the user"},
            {"BIND_DEVICE_ADMIN", "HIGH", "device administrator"},
            {"SYSTEM_ALERT_WINDOW", "HIGH", "draws over other apps"},
            {"REQUEST_INSTALL_PACKAGES", "HIGH", "can install other APKs"},
            {"QUERY_ALL_PACKAGES", "HIGH", "can list every installed app"},
            {"READ_SMS", "HIGH", "reads SMS"},
            {"RECEIVE_SMS", "HIGH", "intercepts incoming SMS"},
            {"SEND_SMS", "HIGH", "sends SMS"},
            {"BIND_NOTIFICATION_LISTENER_SERVICE", "HIGH", "reads all notifications"},
            {"WRITE_SECURE_SETTINGS", "HIGH", "changes secure system settings"},
            {"MANAGE_EXTERNAL_STORAGE", "MEDIUM", "access to all files"},
            {"REQUEST_DELETE_PACKAGES", "MEDIUM", "can uninstall apps"},
            {"READ_CONTACTS", "MEDIUM", "reads contacts"},
            {"READ_CALL_LOG", "MEDIUM", "reads call log"},
            {"RECORD_AUDIO", "MEDIUM", "records audio"},
            {"CAMERA", "MEDIUM", "uses the camera"},
            {"ACCESS_FINE_LOCATION", "MEDIUM", "precise location"},
            {"ACCESS_BACKGROUND_LOCATION", "MEDIUM", "location in the background"},
            {"READ_PHONE_STATE", "MEDIUM", "reads phone state / identifiers"},
            {"READ_EXTERNAL_STORAGE", "LOW", "reads shared storage"},
            {"WRITE_EXTERNAL_STORAGE", "LOW", "writes shared storage"},
    };

    public static List<Finding> manifest(Axml.Node root) {
        List<Finding> out = new ArrayList<>();
        for (Axml.Node n : root.find("uses-permission")) {
            String name = n.attr("name");
            if (name == null) continue;
            for (String[] r : RISKY_PERMS) {
                if (name.endsWith("." + r[0]) || name.equals(r[0])) out.add(new Finding(r[1], r[0] + ": " + r[2], null));
            }
        }
        List<Axml.Node> apps = root.find("application");
        if (!apps.isEmpty()) {
            Axml.Node app = apps.get(0);
            if ("true".equals(app.attr("debuggable"))) out.add(new Finding("HIGH", "android:debuggable=\"true\" (app can be attached to and its data read)", null));
            String backup = app.attr("allowBackup");
            if (backup == null || "true".equals(backup)) out.add(new Finding("LOW", "android:allowBackup is enabled (adb backup can pull app data)", null));
            if ("true".equals(app.attr("usesCleartextTraffic"))) out.add(new Finding("MEDIUM", "Cleartext HTTP traffic is allowed", null));
            if ("true".equals(app.attr("testOnly"))) out.add(new Finding("MEDIUM", "android:testOnly=\"true\"", null));
        }
        for (String tag : new String[]{"activity", "service", "receiver", "provider"}) {
            for (Axml.Node n : root.find(tag)) {
                String exported = n.attr("exported");
                boolean filter = false;
                for (Axml.Node c : n.children) if (c.name.equals("intent-filter")) filter = true;
                boolean isExp = "true".equals(exported) || (exported == null && filter);
                boolean main = false;
                for (Axml.Node c : n.children) {
                    if (!c.name.equals("intent-filter")) continue;
                    for (Axml.Node a : c.children) if (a.name.equals("action") && "android.intent.action.MAIN".equals(a.attr("name"))) main = true;
                }
                if (isExp && n.attr("permission") == null && !main) {
                    out.add(new Finding(tag.equals("activity") ? "LOW" : "MEDIUM", "Exported " + tag + " without a permission: " + n.attr("name"), null));
                }
            }
        }
        return out;
    }

    // ---------------------------------------------------------------- ELF
    private static final String[][] ELF_IMPORTS = {
            {"ptrace", "MEDIUM", "ptrace: debugging, anti-debug or process injection"},
            {"system", "MEDIUM", "system(): runs a shell command"},
            {"popen", "MEDIUM", "popen(): runs a shell command and reads its output"},
            {"execve", "MEDIUM", "execve(): starts / replaces a process"},
            {"mprotect", "MEDIUM", "mprotect(): changes memory protection (unpacking, RWX)"},
            {"syscall", "MEDIUM", "syscall(): raw syscalls (can dodge libc hooks)"},
            {"dlopen", "LOW", "dlopen(): loads libraries at runtime"},
            {"dlsym", "LOW", "dlsym(): resolves functions at runtime"},
            {"fork", "LOW", "fork(): spawns a child process"},
            {"kill", "LOW", "kill(): sends signals to processes"},
            {"inotify_init", "LOW", "inotify: watches files (anti-tamper)"},
            {"socket", "LOW", "socket(): network access"},
            {"connect", "LOW", "connect(): outbound network connection"},
            {"getaddrinfo", "LOW", "getaddrinfo(): DNS lookup"},
    };
    private static final String[][] ELF_STRINGS = {
            {"frida", "Frida reference"},
            {"xposed", "Xposed reference"},
            {"lsposed", "LSPosed reference"},
            {"magisk", "Magisk reference"},
            {"zygisk", "Zygisk reference"},
            {"kernelsu", "KernelSU reference"},
            {"/system/bin/su", "su binary path (root check)"},
            {"/system/xbin/su", "su binary path (root check)"},
            {"/proc/self/maps", "reads own memory maps (hook / injection detection)"},
            {"tracerpid", "TracerPid anti-debug check"},
            {"test-keys", "test-keys build tag (root / emulator check)"},
            {"ro.debuggable", "debuggable property check"},
    };

    public static List<Finding> elf(Elf e, byte[] data) {
        List<Finding> out = new ArrayList<>();
        Set<String> imports = new HashSet<>(e.importNames());
        for (String[] r : ELF_IMPORTS) if (imports.contains(r[0])) out.add(new Finding(r[1], r[2], null));
        boolean exec = false;
        for (Elf.Segment s : e.segments) if (s.type == 0x6474e551 && (s.flags & 1) != 0) exec = true;
        if (exec) out.add(new Finding("HIGH", "Executable stack (NX disabled)", null));
        if (!imports.contains("__stack_chk_fail")) out.add(new Finding("LOW", "No stack canary detected", null));
        // string hints
        List<String> strs = Hex.strings(data, 6, 300000);
        Set<String> seen = new HashSet<>();
        for (String s : strs) {
            String low = s.toLowerCase();
            for (String[] r : ELF_STRINGS) {
                if (!seen.contains(r[0]) && low.contains(r[0])) {
                    seen.add(r[0]);
                    out.add(new Finding("LOW", r[1], s.length() > 90 ? s.substring(0, 90) : s));
                }
            }
        }
        return out;
    }

    public static List<String> toLines(List<Finding> fs) {
        List<String> out = new ArrayList<>();
        if (fs.isEmpty()) {
            out.add("Nothing suspicious matched. (This is a pattern scan, not a guarantee.)");
            return out;
        }
        java.util.Collections.sort(fs, (a, b) -> rank(a.sev) - rank(b.sev));
        for (Finding f : fs) out.add(f.line());
        return out;
    }

    private static int rank(String s) {
        return s.equals("HIGH") ? 0 : s.equals("MEDIUM") ? 1 : s.equals("LOW") ? 2 : 3;
    }
}
