# android-analyzer

One command-line tool to statically analyze the three file types you meet most in Android modding:

| File | What it checks |
|------|----------------|
| `.apk` | package / version / SDKs, signing (v1/v2/v3, debug cert), permissions (flags risky ones), exported components, `debuggable` / `allowBackup` / cleartext flags, bundled native libs, embedded `.sh` / `.jar` / `.apk`, DEX code scan (Runtime.exec, DexClassLoader, SMS, reflection, trust-all TLS, device IDs, ...), URLs and IPs in code |
| `.so`  | ELF header (arch, bits, PIE), SONAME, DT_NEEDED, exported functions, JNI (`JNI_OnLoad`, `Java_*`), risky imports (ptrace, system, dlopen, mprotect, syscall, ...), NX / RELRO / stack canary, root / Frida / Xposed / anti-debug strings, URLs and IPs |
| `.sh`  | shebang, `bash -n` syntax check, dangerous patterns (`curl \| sh`, `rm -rf /`, `setenforce 0`, `mount -o remount,rw /system`, `chmod 777`, `LD_PRELOAD`, `resetprop`, ...), functions, URLs and IPs |

The file type is detected from its magic bytes, so a wrongly named file still works.

## Install

```bash
pip install -r requirements.txt        # or: pip install .
```

`.so` and `.sh` analysis only needs `pyelftools`. `androguard` is imported only when you analyze an APK.

On Termux: `pkg install python` then `pip install pyelftools androguard`.

## Usage

```bash
python3 analyze.py app.apk
python3 analyze.py libfoo.so script.sh              # several files at once
python3 analyze.py app.apk --json > report.json     # machine-readable
python3 analyze.py app.apk --html reports/          # writes reports/app.apk.html
python3 analyze.py big.apk --no-deep                # skip DEX scan (about 7x faster)
```

If you installed it with `pip install .`, use `android-analyzer <file>` instead.

Findings are tagged `HIGH`, `MEDIUM`, `LOW` or `INFO`. Exit code is 1 if a file could not be analyzed.

## Try it

```bash
gcc -shared -fPIC -o /tmp/native_sample.so tests/samples/native_sample.c -ldl
python3 analyze.py /tmp/native_sample.so tests/samples/suspicious_sample.sh
```

## Limits

- This is **static pattern analysis**, not a decompiler or a verdict. A finding means "look here", and legitimate root apps (Magisk, for example) trigger many of them.
- It does not decompile DEX to Java or disassemble native code. Use jadx / Ghidra for that.
- Obfuscated or packed apps hide API calls from the DEX scan.
- Shell checks are regex based: they can miss indirect forms and can match inside comments.
