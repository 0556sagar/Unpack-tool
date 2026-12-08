"""Static analysis of APK files: manifest, permissions, components, signing, native libs and DEX code."""
import hashlib
import logging
import os
import re
import tempfile
import zipfile

from .util import plausible_ip

DANGEROUS_PERMISSIONS = {
    "READ_SMS", "SEND_SMS", "RECEIVE_SMS", "READ_CONTACTS", "WRITE_CONTACTS", "READ_CALL_LOG",
    "WRITE_CALL_LOG", "CALL_PHONE", "READ_PHONE_STATE", "READ_PHONE_NUMBERS", "RECORD_AUDIO", "CAMERA",
    "ACCESS_FINE_LOCATION", "ACCESS_COARSE_LOCATION", "ACCESS_BACKGROUND_LOCATION",
    "READ_EXTERNAL_STORAGE", "WRITE_EXTERNAL_STORAGE", "MANAGE_EXTERNAL_STORAGE", "READ_CALENDAR",
    "BODY_SENSORS", "GET_ACCOUNTS",
}
HIGH_RISK_PERMISSIONS = {
    "BIND_ACCESSIBILITY_SERVICE": "can read the screen and act on the user's behalf",
    "BIND_DEVICE_ADMIN": "device administrator",
    "SYSTEM_ALERT_WINDOW": "draw over other apps (overlay attacks)",
    "REQUEST_INSTALL_PACKAGES": "can install other APKs",
    "QUERY_ALL_PACKAGES": "can list every installed app",
    "READ_SMS": "reads SMS messages",
    "RECEIVE_SMS": "intercepts incoming SMS",
    "SEND_SMS": "sends SMS (possible premium-rate abuse)",
    "REQUEST_DELETE_PACKAGES": "can uninstall apps",
    "WRITE_SECURE_SETTINGS": "changes secure system settings",
    "INSTALL_PACKAGES": "silent app install (system apps only)",
    "MOUNT_UNMOUNT_FILESYSTEMS": "mounts filesystems",
    "BIND_NOTIFICATION_LISTENER_SERVICE": "reads all notifications",
    "MANAGE_EXTERNAL_STORAGE": "access to all files on shared storage",
}

# (class regex, method regex, severity, description)
API_CHECKS = [
    (r"Ljava/lang/Runtime;", r"^exec$", "medium", "Runs shell commands via Runtime.exec"),
    (r"Ljava/lang/ProcessBuilder;", r"^start$", "medium", "Starts a process via ProcessBuilder"),
    (r"Ldalvik/system/DexClassLoader;", r"^<init>$", "medium", "Loads extra DEX code at runtime (DexClassLoader)"),
    (r"Ldalvik/system/InMemoryDexClassLoader;", r"^<init>$", "medium", "Loads DEX code straight from memory"),
    (r"Ldalvik/system/PathClassLoader;", r"^<init>$", "low", "Custom PathClassLoader"),
    (r"Ljava/lang/System;", r"^(load|loadLibrary)$", "info", "Loads a native library"),
    (r"Ljava/lang/reflect/Method;", r"^invoke$", "low", "Reflection: Method.invoke"),
    (r"Ljava/lang/Class;", r"^forName$", "low", "Reflection: Class.forName"),
    (r"Landroid/telephony/SmsManager;", r"^(sendTextMessage|sendMultipartTextMessage)$", "high", "Sends SMS messages"),
    (r"Landroid/telephony/TelephonyManager;", r"^(getDeviceId|getImei|getSubscriberId|getLine1Number|getSimSerialNumber)$", "medium", "Reads device / SIM identifiers"),
    (r"Landroid/provider/Settings\$Secure;", r"^getString$", "low", "Reads secure settings (e.g. ANDROID_ID)"),
    (r"Landroid/app/admin/DevicePolicyManager;", r".", "medium", "Uses device admin APIs"),
    (r"Landroid/accessibilityservice/AccessibilityService;", r"^performGlobalAction$|^dispatchGesture$", "medium", "Performs actions through an accessibility service"),
    (r"Landroid/webkit/WebView;", r"^(addJavascriptInterface)$", "medium", "Exposes Java objects to JavaScript in a WebView"),
    (r"Landroid/webkit/WebSettings;", r"^setJavaScriptEnabled$", "info", "Enables JavaScript in a WebView"),
    (r"Landroid/content/pm/PackageManager;", r"^(getInstalledPackages|getInstalledApplications)$", "low", "Lists installed apps"),
    (r"Landroid/content/pm/PackageManager;", r"^(setComponentEnabledSetting)$", "low", "Enables/disables components at runtime"),
    (r"Ljavax/crypto/Cipher;", r"^getInstance$", "info", "Uses javax.crypto ciphers"),
    (r"Ljava/security/MessageDigest;", r"^getInstance$", "info", "Computes hashes"),
    (r"Landroid/util/Base64;", r"^decode$", "info", "Decodes Base64 data (obfuscation / payloads)"),
    (r"Ljavax/net/ssl/HostnameVerifier;", r".", "medium", "Custom HostnameVerifier (check it does not accept all hosts)"),
    (r"Ljavax/net/ssl/X509TrustManager;", r".", "medium", "Custom X509TrustManager (check it does not accept all certs)"),
    (r"Landroid/os/Debug;", r"^isDebuggerConnected$", "low", "Anti-debug check"),
]

URL_RE = re.compile(r"https?://[^\s\"'<>]{4,}")
IP_RE = re.compile(r"\b(?:\d{1,3}\.){3}\d{1,3}\b")


def _fmt_cert(cert):
    try:
        return {
            "subject": cert.subject.human_friendly,
            "issuer": cert.issuer.human_friendly,
            "sha256": hashlib.sha256(cert.dump()).hexdigest(),
            "valid_from": str(cert["tbs_certificate"]["validity"]["not_before"].native),
            "valid_to": str(cert["tbs_certificate"]["validity"]["not_after"].native),
        }
    except Exception:
        return None


def analyze(path, deep=True):
    from androguard.core.apk import APK

    logging.getLogger("androguard").setLevel(logging.ERROR)
    try:
        from loguru import logger
        logger.remove()
    except Exception:
        pass

    apk = APK(path)
    sections = []

    # ---- basic info ----
    with open(path, "rb") as f:
        raw = f.read()
    sections.append({
        "title": "APK info",
        "rows": [
            ("Package", apk.get_package()),
            ("App name", apk.get_app_name()),
            ("Version", f"{apk.get_androidversion_name()} ({apk.get_androidversion_code()})"),
            ("Min SDK", apk.get_min_sdk_version()),
            ("Target SDK", apk.get_target_sdk_version()),
            ("Main activity", apk.get_main_activity()),
            ("Size", f"{len(raw):,} bytes"),
            ("SHA-256", hashlib.sha256(raw).hexdigest()),
        ],
    })

    # ---- signing ----
    sign_rows = []
    sign_find = []
    schemes = []
    if apk.is_signed_v1():
        schemes.append("v1")
    if apk.is_signed_v2():
        schemes.append("v2")
    if apk.is_signed_v3():
        schemes.append("v3")
    sign_rows.append(("Signature schemes", ", ".join(schemes) if schemes else "NONE (unsigned)"))
    if not schemes:
        sign_find.append({"severity": "high", "message": "APK is not signed and cannot be installed as-is"})
    elif schemes == ["v1"]:
        sign_find.append({"severity": "medium", "message": "Only the legacy v1 (JAR) signature — vulnerable to Janus-style tampering on old Android"})
    try:
        certs = apk.get_certificates()
    except Exception:
        certs = []
    for i, cert in enumerate(certs):
        info = _fmt_cert(cert)
        if info:
            for k, v in info.items():
                sign_rows.append((f"Cert {i + 1} {k}", v))
            if "Android Debug" in info["subject"]:
                sign_find.append({"severity": "medium", "message": "Signed with the Android debug certificate"})
    sections.append({"title": "Signing", "rows": sign_rows, "findings": sign_find})

    # ---- permissions ----
    perms = sorted(apk.get_permissions())
    perm_find = []
    for p in perms:
        short = p.split(".")[-1]
        if short in HIGH_RISK_PERMISSIONS:
            perm_find.append({"severity": "high", "message": f"{short}: {HIGH_RISK_PERMISSIONS[short]}"})
        elif short in DANGEROUS_PERMISSIONS:
            perm_find.append({"severity": "medium", "message": f"{short}: dangerous (runtime) permission"})
    sections.append({
        "title": f"Permissions — {len(perms)} requested",
        "findings": perm_find,
        "text": "\n".join(perms) if perms else None,
    })

    # ---- components ----
    comp_find = []
    comp_rows = []
    kinds = [
        ("Activities", apk.get_activities(), "activity"),
        ("Services", apk.get_services(), "service"),
        ("Receivers", apk.get_receivers(), "receiver"),
        ("Providers", apk.get_providers(), "provider"),
    ]
    xml = apk.get_android_manifest_xml()
    ns = "{http://schemas.android.com/apk/res/android}"
    for label, items, tag in kinds:
        comp_rows.append((label, len(items)))
        for el in xml.iter(tag):
            name = el.get(ns + "name") or el.get("name")
            exported = el.get(ns + "exported")
            has_filter = el.find("intent-filter") is not None
            perm = el.get(ns + "permission")
            is_exported = (exported == "true") or (exported is None and has_filter)
            if is_exported and not perm and name != apk.get_main_activity():
                sev = "medium" if tag in ("service", "receiver", "provider") else "low"
                comp_find.append({"severity": sev, "message": f"Exported {tag} without a permission: {name}"})
    app_el = xml.find("application")
    if app_el is not None:
        if app_el.get(ns + "debuggable") == "true":
            comp_find.append({"severity": "high", "message": "android:debuggable=\"true\" — app can be debugged and its data read"})
        if app_el.get(ns + "allowBackup") in (None, "true"):
            comp_find.append({"severity": "low", "message": "android:allowBackup is enabled — app data can be pulled via adb backup"})
        if app_el.get(ns + "usesCleartextTraffic") == "true":
            comp_find.append({"severity": "medium", "message": "Cleartext (HTTP) traffic is allowed"})
        if app_el.get(ns + "testOnly") == "true":
            comp_find.append({"severity": "medium", "message": "android:testOnly=\"true\""})
    sections.append({"title": "Components & manifest flags", "rows": comp_rows, "findings": comp_find})

    # ---- files / native libs ----
    files = apk.get_files()
    libs = sorted(f for f in files if f.startswith("lib/") and f.endswith(".so"))
    abis = sorted({f.split("/")[1] for f in libs})
    dex_files = sorted(f for f in files if re.match(r"classes\d*\.dex$", f))
    assets = [f for f in files if f.startswith("assets/")]
    interesting = [f for f in files if f.lower().endswith((".sh", ".jar", ".dex", ".apk", ".bin", ".so", ".elf"))
                   and not f.startswith("lib/") and not re.match(r"classes\d*\.dex$", f)]
    file_find = []
    for f in interesting:
        file_find.append({"severity": "low", "message": f"Embedded executable-like file: {f}"})
    sections.append({
        "title": "Contents",
        "rows": [
            ("Total files", len(files)),
            ("DEX files", ", ".join(dex_files) or "(none)"),
            ("Native ABIs", ", ".join(abis) or "(none)"),
            ("Native libraries", len(libs)),
            ("Assets", len(assets)),
        ],
        "findings": file_find,
        "text": ("Native libs:\n" + "\n".join(libs[:80])) if libs else None,
    })

    # ---- code analysis ----
    code_find = []
    strings_urls, strings_ips = set(), set()
    dex_summary = []
    if deep:
        try:
            from androguard.core.dex import DEX
            from androguard.core.analysis.analysis import Analysis

            dx = Analysis()
            total_classes = total_methods = 0
            for name in dex_files:
                d = DEX(apk.get_file(name))
                dx.add(d)
                total_classes += len(d.get_classes())
                total_methods += len(d.get_methods())
                for s in d.get_strings():
                    s = str(s)
                    for u in URL_RE.findall(s):
                        strings_urls.add(u)
                    for ip in IP_RE.findall(s):
                        if plausible_ip(ip):
                            strings_ips.add(ip)
            dx.create_xref()
            dex_summary = [("Classes", total_classes), ("Methods", total_methods)]

            for cls_re, meth_re, sev, desc in API_CHECKS:
                callers = set()
                try:
                    for m in dx.find_methods(classname=cls_re, methodname=meth_re):
                        for ref_cls, ref_meth, _off in m.get_xref_from():
                            callers.add(str(ref_cls.name))
                except Exception:
                    continue
                if callers:
                    sample = sorted(callers)[:3]
                    more = f" +{len(callers) - 3} more" if len(callers) > 3 else ""
                    code_find.append({"severity": sev, "message": desc,
                                      "location": f"{len(callers)} caller class(es): " + ", ".join(sample) + more})
        except Exception as e:
            code_find.append({"severity": "info", "message": f"DEX analysis incomplete: {e}"})
    sections.append({"title": "Code analysis (DEX)", "rows": dex_summary, "findings": code_find})

    # ---- embedded shell scripts ----
    sh_files = sorted(f for f in files if f.lower().endswith(".sh"))
    sh_find = []
    if sh_files:
        from . import shell
        with tempfile.TemporaryDirectory() as tmp:
            for name in sh_files[:40]:
                target = os.path.join(tmp, name.replace("/", "__"))
                with open(target, "wb") as out:
                    out.write(apk.get_file(name))
                r = shell.analyze(target)
                fs = [x for s_ in r["sections"] for x in s_.get("findings", [])]
                worst = "info"
                for x in fs:
                    if x["severity"] == "high":
                        worst = "high"
                        break
                    if x["severity"] == "medium":
                        worst = "medium"
                n_high = sum(1 for x in fs if x["severity"] == "high")
                n_med = sum(1 for x in fs if x["severity"] == "medium")
                sh_find.append({"severity": worst if worst != "info" else "info",
                                "message": f"{name}: {len(fs)} finding(s), {n_high} high, {n_med} medium"})
    sections.append({"title": "Embedded shell scripts (.sh)", "findings": sh_find})

    sections.append({
        "title": "Embedded URLs found in code",
        "text": "\n".join(sorted(strings_urls)[:60]) if strings_urls else None,
    })
    sections.append({
        "title": "Embedded IP addresses found in code",
        "text": "\n".join(sorted(strings_ips)[:40]) if strings_ips else None,
    })

    # ---- analyze bundled .so files with the ELF analyzer ----
    so_summaries = []
    if libs:
        from . import elf
        with zipfile.ZipFile(path) as z, tempfile.TemporaryDirectory() as tmp:
            for lib in libs[:40]:
                try:
                    target = os.path.join(tmp, lib.replace("/", "__"))
                    with open(target, "wb") as out:
                        out.write(z.read(lib))
                    r = elf.analyze(target)
                    so_summaries.append(f"{lib}: {r['summary']}")
                except Exception as e:
                    so_summaries.append(f"{lib}: could not parse ({e})")
    sections.append({"title": "Bundled native libraries (quick scan)",
                     "text": "\n".join(so_summaries) if so_summaries else None})

    n_high = sum(1 for s in sections for f in s.get("findings", []) if f["severity"] == "high")
    n_med = sum(1 for s in sections for f in s.get("findings", []) if f["severity"] == "medium")
    summary = f"{apk.get_package()} v{apk.get_androidversion_name()}: {n_high} high, {n_med} medium findings."
    return {"file": path, "kind": "Android APK", "summary": summary, "sections": sections}
