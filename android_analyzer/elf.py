"""Static analysis of Android native libraries (.so) and ELF executables using pyelftools."""
import re

from .util import plausible_ip
from elftools.elf.dynamic import DynamicSection
from elftools.elf.elffile import ELFFile
from elftools.elf.sections import SymbolTableSection

# imported symbol -> (severity, why it matters)
SUSPICIOUS_IMPORTS = {
    "ptrace": ("medium", "ptrace: debugging / anti-debug or process injection"),
    "dlopen": ("low", "dlopen: loads libraries at runtime"),
    "dlsym": ("low", "dlsym: resolves functions at runtime (hides real calls)"),
    "system": ("medium", "system(): runs a shell command"),
    "popen": ("medium", "popen(): runs a shell command and reads its output"),
    "execve": ("medium", "execve(): replaces/starts a process"),
    "execl": ("low", "execl(): starts a process"),
    "execv": ("low", "execv(): starts a process"),
    "fork": ("low", "fork(): spawns a child process"),
    "mprotect": ("medium", "mprotect(): changes memory protections (can enable RWX/unpacking)"),
    "mmap": ("info", "mmap(): maps memory/files"),
    "kill": ("low", "kill(): sends signals to processes"),
    "syscall": ("medium", "syscall(): raw syscalls (often used to dodge libc hooks)"),
    "inotify_init": ("low", "inotify: watches files for changes (anti-tamper)"),
    "socket": ("low", "socket(): network access"),
    "connect": ("low", "connect(): outbound network connection"),
    "gethostbyname": ("low", "gethostbyname(): DNS lookup"),
    "getaddrinfo": ("low", "getaddrinfo(): DNS lookup"),
    "__android_log_print": ("info", "writes to logcat"),
    "AAssetManager_open": ("info", "reads packaged assets from native code"),
}

# strings that hint at root/hook/anti-analysis behaviour
KEYWORDS = {
    "frida": "Frida (dynamic instrumentation) reference",
    "xposed": "Xposed framework reference",
    "lsposed": "LSPosed reference",
    "magisk": "Magisk reference",
    "zygisk": "Zygisk reference",
    "kernelsu": "KernelSU reference",
    "/system/bin/su": "su binary path (root check)",
    "/system/xbin/su": "su binary path (root check)",
    "/proc/self/maps": "reads own memory maps (hook / injection detection)",
    "/proc/self/status": "reads own status (TracerPid anti-debug check)",
    "tracerpid": "TracerPid anti-debug check",
    "supersu": "SuperSU reference (root check)",
    "test-keys": "build tag test-keys (root/emulator check)",
    "goldfish": "emulator check",
    "ro.debuggable": "debuggable property check",
}

URL_RE = re.compile(rb"https?://[A-Za-z0-9._~:/?#\[\]@!$&'()*+,;=%-]{4,}")
IP_RE = re.compile(rb"\b(?:\d{1,3}\.){3}\d{1,3}\b")
STRING_RE = re.compile(rb"[\x20-\x7e]{6,}")


def _sym_names(section):
    for sym in section.iter_symbols():
        yield sym


def analyze(path):
    with open(path, "rb") as f:
        data = f.read()
        f.seek(0)
        elf = ELFFile(f)

        header = elf.header
        arch = header["e_machine"]
        bits = elf.elfclass
        endian = "little" if elf.little_endian else "big"
        etype = header["e_type"]

        # needed libs / soname
        needed, soname = [], None
        for sec in elf.iter_sections():
            if isinstance(sec, DynamicSection):
                for tag in sec.iter_tags():
                    if tag.entry.d_tag == "DT_NEEDED":
                        needed.append(tag.needed)
                    elif tag.entry.d_tag == "DT_SONAME":
                        soname = tag.soname

        # symbols
        imports, exports = [], []
        dynsym = elf.get_section_by_name(".dynsym")
        if isinstance(dynsym, SymbolTableSection):
            for sym in dynsym.iter_symbols():
                if not sym.name:
                    continue
                if sym["st_shndx"] == "SHN_UNDEF":
                    imports.append(sym.name)
                else:
                    exports.append((sym.name, sym["st_info"]["type"]))

        has_symtab = elf.get_section_by_name(".symtab") is not None
        has_debug = any(s.name.startswith(".debug") for s in elf.iter_sections())

        # security flags
        has_gnu_stack_nx = True
        has_relro = False
        for seg in elf.iter_segments():
            t = seg["p_type"]
            if t == "PT_GNU_STACK":
                has_gnu_stack_nx = not (seg["p_flags"] & 1)  # PF_X
            elif t == "PT_GNU_RELRO":
                has_relro = True
        canary = "__stack_chk_fail" in imports
        pie = etype == "ET_DYN"

        interp = None
        for seg in elf.iter_segments():
            if seg["p_type"] == "PT_INTERP":
                interp = seg.get_interp_name()

        section_names = [s.name for s in elf.iter_sections() if s.name]

    # ---- build sections ----
    export_funcs = sorted(n for n, t in exports if t == "STT_FUNC")
    jni_exports = [n for n in export_funcs if n.startswith("Java_")]
    has_jni_onload = "JNI_OnLoad" in export_funcs

    sections = []
    sections.append({
        "title": "ELF header",
        "rows": [
            ("Architecture", arch),
            ("Bits / endianness", f"{bits}-bit, {endian}-endian"),
            ("Type", etype + ("  (shared object / PIE)" if pie else "")),
            ("SONAME", soname or "(none)"),
            ("Interpreter", interp or "(none — shared library)"),
            ("Size", f"{len(data):,} bytes"),
            ("Symbols", "stripped (no .symtab)" if not has_symtab else ".symtab present (not stripped)"),
            ("Debug info", "yes" if has_debug else "no"),
        ],
    })

    sec_findings = [
        {"severity": "info" if has_gnu_stack_nx else "high",
         "message": "NX (non-executable stack): " + ("enabled" if has_gnu_stack_nx else "DISABLED")},
        {"severity": "info" if has_relro else "low",
         "message": "RELRO: " + ("present" if has_relro else "missing")},
        {"severity": "info" if canary else "low",
         "message": "Stack canary: " + ("used" if canary else "not detected")},
        {"severity": "info" if pie else "low",
         "message": "PIE / position independent: " + ("yes" if pie else "no")},
    ]
    sections.append({"title": "Hardening", "findings": sec_findings})

    sections.append({
        "title": f"Dependencies (DT_NEEDED) — {len(needed)}",
        "text": "\n".join(needed) if needed else None,
    })

    jni_rows = [("JNI_OnLoad", "present" if has_jni_onload else "absent"),
                ("Exported JNI functions (Java_*)", len(jni_exports))]
    sections.append({"title": "JNI", "rows": jni_rows,
                     "text": "\n".join(jni_exports[:60]) + ("\n…" if len(jni_exports) > 60 else "") if jni_exports else None})

    sections.append({
        "title": f"Exported functions — {len(export_funcs)}",
        "text": "\n".join(export_funcs[:100]) + ("\n…" if len(export_funcs) > 100 else "") if export_funcs else None,
    })

    # suspicious imports
    imp_findings = []
    imp_set = set(imports)
    for name, (sev, why) in SUSPICIOUS_IMPORTS.items():
        if name in imp_set:
            imp_findings.append({"severity": sev, "message": why})
    sections.append({
        "title": f"Imported symbols — {len(imports)} total",
        "findings": imp_findings,
    })

    # strings
    all_strings = [m.group().decode("ascii", "ignore") for m in STRING_RE.finditer(data)]
    lowered = [s.lower() for s in all_strings]
    kw_findings, seen = [], set()
    for key, why in KEYWORDS.items():
        for orig, low in zip(all_strings, lowered):
            if key in low and key not in seen:
                seen.add(key)
                kw_findings.append({"severity": "low", "message": why, "location": orig[:80]})
                break
    sections.append({"title": "Interesting strings (root / hook / anti-debug hints)", "findings": kw_findings})

    urls = sorted({m.group().decode("ascii", "ignore") for m in URL_RE.finditer(data)})
    ips = sorted({m.group().decode() for m in IP_RE.finditer(data) if plausible_ip(m.group().decode())})
    sections.append({"title": "Embedded URLs", "text": "\n".join(urls[:50]) if urls else None})
    sections.append({"title": "Embedded IP addresses", "text": "\n".join(ips[:50]) if ips else None})
    sections.append({
        "title": "Sections",
        "text": ", ".join(section_names),
    })

    risky = sum(1 for f in imp_findings if f["severity"] in ("medium", "high"))
    summary = f"{arch} {bits}-bit, {len(export_funcs)} exports, {len(imports)} imports, {risky} risky import(s)."
    return {"file": path, "kind": "ELF shared object", "summary": summary, "sections": sections}
