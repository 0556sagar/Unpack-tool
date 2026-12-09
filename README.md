# Source Peek

<p align="center"><b>&lt;/&gt;</b> &nbsp;An Android app that opens <code>.apk</code>, <code>.so</code> and <code>.sh</code> files and shows you what is inside.</p>

No root, no PC, no network. Pick a file (or an installed app) and read its code.

## What you can do

| Open | You get |
|------|---------|
| **APK** (or any zip/jar) | Browse every file like a file manager, search all entries, extract one file or everything to a folder, overview + findings (package, SDKs, signing v1/v2/v3, permissions, exported components, `debuggable`, embedded scripts) |
| **AndroidManifest.xml / res/\*.xml** | Binary XML decoded back to readable, highlighted XML |
| **classes.dex** | Searchable list of every class. Tap one to read its **smali** source (fields, methods, Dalvik bytecode with labels, switches and try/catch). Also a full strings list |
| **.so / ELF** | Info and hardening (NX, RELRO, canary, PIE), sections, segments, imported / exported symbols, JNI functions, strings, hex view, findings (ptrace, system, dlopen, Frida / Magisk / su strings ...) |
| **.sh scripts** | Syntax highlighted source plus findings (`curl \| sh`, `rm -rf /`, `setenforce 0`, `remount,rw /system`, `chmod 777`, `LD_PRELOAD` ...) |
| **Anything else** | Text view, image view, or hex + strings |

Viewer features: line numbers, find with next / previous, go to line, text size, wrap on/off, long-press a line to copy it, copy / share / save the whole view. It also appears in "Open with" for APK, `.so`, `.sh` and `.dex` files, and has an **Installed apps** list so you can read the code of any app on the phone.

The app is a **static viewer**: it never runs the files you open.

## Build

There is nothing to install: the app has **no third-party dependencies**.

1. Create a GitHub repo and upload this folder (keep the `.github` folder).
2. The **Build APK** workflow runs on every push. Download the APK from the run's *Artifacts*.
3. To publish it under *Releases*: `git tag v1.0 && git push origin v1.0`.

Locally: `gradle assembleDebug` (Gradle 8.9, JDK 17, Android SDK 35).

## Limits (honest list)

- Code is shown as **smali**, not Java. Turning DEX back into Java needs a full decompiler such as jadx.
- Native code is not disassembled; you get symbols, strings and hex.
- Resources are shown as references like `@0x7f080105`, because `resources.arsc` is not decoded yet.
- Debug info and annotations are not printed in smali.
- Findings are pattern checks that say "look here". Legitimate root apps trigger many of them.

## How it was tested

The parsing engine (`core/`) is plain Java and was checked on a real APK (Magisk v27):

- 863 of 863 binary XML files decode without error.
- All 14,491 methods in `classes.dex` and 103 methods in a second dex give the **same opcode sequence as androguard**, with 0 decode errors.
- ELF output matches `readelf` on a test library and on real arm64 libraries.
- The whole app compiles against the Android 13 SDK stubs.

It has not been run on a physical device by the author of this code, so please report any crash with the screen you were on.

## Layout

```
app/src/main/java/com/sagar/sourcepeek/
  MainActivity, ExplorerActivity, DexListActivity, ViewerActivity, AppsActivity   screens
  UiKit, Files, LineSource, DexCache                                              helpers
  core/  Axml, DexFile, Smali, Elf, Hex, Highlighter, RiskScan, ApkTools          parsing engine (pure Java)
```
