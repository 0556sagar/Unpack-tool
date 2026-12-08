"""Static analysis for shell scripts (Magisk/KernelSU service scripts, installers, CI scripts, etc)."""
import re
import shutil
import subprocess

from .util import plausible_ip

# (regex, severity, message) — matched per line, case-insensitive unless noted.
PATTERNS = [
    (r"\brm\s+-rf\s+/(\s|$)", "high", "Recursive delete of the filesystem root"),
    (r"\bmkfs(\.\w+)?\b", "high", "Formats a block device/filesystem"),
    (r"\bdd\s+[^|;]*of=/dev/(block|mmcblk|sd[a-z])", "high", "Raw write to a block device with dd"),
    (r"curl[^|;]*\|\s*(sudo\s+)?(sh|bash)\b", "high", "Downloads a script and pipes it straight into a shell"),
    (r"wget[^|;]*\|\s*(sudo\s+)?(sh|bash)\b", "high", "Downloads a script and pipes it straight into a shell"),
    (r"base64\s+-d[^|;]*\|\s*(sh|bash)\b", "high", "Decodes base64 and executes the result directly"),
    (r"\bnc\s+.*-e\s+/bin/(sh|bash)", "high", "Spawns a reverse/bind shell via netcat -e"),
    (r"\b(/system/bin/)?toybox\s+nc\b.*-e\b", "high", "Spawns a shell via netcat -e"),
    (r"\bsetenforce\s+0\b", "medium", "Disables SELinux enforcement"),
    (r"\bmount\s+-o\s+remount,rw\s+/system", "medium", "Remounts /system read-write"),
    (r"\biptables\s+-F\b", "medium", "Flushes all firewall rules"),
    (r"\bchmod\s+(-R\s+)?0?777\b", "medium", "Sets world-writable/executable permissions"),
    (r"\bchmod\s+(-R\s+)?a\+(rwx|x)\b", "low", "Grants broad permissions to all users"),
    (r"\bsu\s+-c\b", "info", "Escalates to root to run a command"),
    (r"\bsu\s+0\b", "info", "Escalates to root (uid 0)"),
    (r"\bLD_PRELOAD=", "medium", "Injects a shared library via LD_PRELOAD"),
    (r"\bresetprop\b", "low", "Modifies a system property at runtime (Magisk resetprop)"),
    (r"\bsetprop\s+ro\.", "medium", "Overwrites a read-only system property"),
    (r"\bpm\s+(hide|disable|uninstall)\b", "low", "Hides, disables or uninstalls a package via pm"),
    (r"\bappops\s+set\b", "low", "Changes an app's AppOps permission state"),
    (r"\bam\s+start\b.*-n\s", "info", "Launches a specific component via am start"),
    (r"/data/local/tmp/", "info", "References the world-writable /data/local/tmp"),
    (r"\bmagiskhide\b|\bzygisk\b", "info", "References MagiskHide/Zygisk (root hiding)"),
    (r"\bxbin\b|/system/(bin|xbin)/su\b", "low", "References a su binary path"),
    (r"eval\s+\$\(", "medium", "Uses eval on a command substitution (hard to audit)"),
    (r"\$\(curl[^)]*\)", "medium", "Executes output fetched over the network"),
    (r"history\s+-c\b|unset\s+HISTFILE", "low", "Clears or disables shell history"),
    (r"\bexport\s+PATH=", "info", "Modifies PATH for subsequent commands"),
]

URL_RE = re.compile(r"https?://[^\s\"'`<>]+")
IP_RE = re.compile(r"\b(?:\d{1,3}\.){3}\d{1,3}\b")


def _bash_syntax_check(path):
    if not shutil.which("bash"):
        return None
    try:
        p = subprocess.run(["bash", "-n", path], capture_output=True, text=True, timeout=10)
        if p.returncode == 0:
            return True, ""
        return False, p.stderr.strip()
    except Exception as e:  # pragma: no cover
        return None, str(e)


def analyze(path):
    with open(path, "r", errors="replace") as f:
        lines = f.readlines()
    text = "".join(lines)

    shebang = lines[0].strip() if lines and lines[0].startswith("#!") else None

    findings = []
    for lineno, line in enumerate(lines, 1):
        for pattern, severity, message in PATTERNS:
            if re.search(pattern, line, re.IGNORECASE):
                findings.append({
                    "severity": severity,
                    "message": message,
                    "location": f"line {lineno}: {line.strip()[:90]}",
                })

    urls = sorted(set(URL_RE.findall(text)))
    ips = sorted(set(ip for ip in IP_RE.findall(text) if plausible_ip(ip)))

    funcs = sorted(set(re.findall(r"^\s*(?:function\s+)?([A-Za-z_][A-Za-z0-9_]*)\s*\(\)\s*\{", text, re.M)))
    syntax_ok, syntax_err = (None, None)
    check = _bash_syntax_check(path)
    if check is not None:
        syntax_ok, syntax_err = check

    sections = []
    sections.append({
        "title": "Script info",
        "rows": [
            ("Shebang", shebang or "(none — will run with the invoking shell)"),
            ("Lines", len(lines)),
            ("Functions defined", ", ".join(funcs) if funcs else "(none)"),
            ("bash -n syntax check",
             "OK" if syntax_ok else (f"FAILED: {syntax_err}" if syntax_ok is False else "skipped (bash not found)")),
        ],
    })

    sections.append({"title": "Suspicious / notable patterns", "findings": findings})

    sections.append({
        "title": "Embedded URLs",
        "text": "\n".join(urls) if urls else None,
    })
    sections.append({
        "title": "Embedded IP addresses",
        "text": "\n".join(ips) if ips else None,
    })

    high = sum(1 for f in findings if f["severity"] == "high")
    medium = sum(1 for f in findings if f["severity"] == "medium")
    summary = f"{len(findings)} finding(s): {high} high, {medium} medium severity."

    return {
        "file": path,
        "kind": "shell script",
        "summary": summary,
        "sections": sections,
    }
