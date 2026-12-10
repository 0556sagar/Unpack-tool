# Source Peek

<p align="center"><b>&lt;/&gt;</b> &nbsp;Open an <code>.apk</code>, <code>.so</code> or <code>.sh</code> on your phone and read what is inside, including **decompiled Java**.</p>

No root, no PC. Pick a file (or an installed app) and it becomes a *project* with five tabs:

| Tab | What it does |
|-----|--------------|
| **Sources** | Package tree with class counts. Tap a class to read its **decompiled Java** (jadx) or its exact **smali** bytecode. Search all classes, optional inner classes |
| **Assets** | File manager over everything in the APK. Open text, binary XML (decoded), images, hex. Extract one file or everything to a folder |
| **SO Analysis** | Every native library with ABI, size, exports/imports, JNI and risky-import badges. Tap for sections, symbols, strings, hex, hardening and findings |
| **Info** | Package, version, SDKs, signing v1/v2/v3, permissions, exported components, findings |
| **Log** | What the app did and any decompiler error (so failures are never silent) |

Other files: `.sh` scripts (highlighted + findings), `.dex`, `.so`, text, images, hex. Viewer has line numbers, find, go to line, text size, wrap, long-press to copy a line, copy / share / save the view. It also shows up in "Open with" for APK, `.so`, `.sh` and `.dex`.

The app is a **static viewer**: it never runs the files you open.

## Build

1. Create a GitHub repo and upload this folder (keep `.github`).
2. **Build APK** runs on every push; download the APK from the run's *Artifacts*.
3. For *Releases*: `git tag v1.1 && git push origin v1.1`.

The workflow first builds **with the jadx decompiler**. If that build fails for any reason it automatically builds a **smali-only** APK instead, so you always get an installable app. Check the run log for the warning `jadx build failed`.
Locally: `gradle assembleDebug` (with jadx) or `gradle assembleDebug -Pjadx=false` (without).

## Decompiler

Java source comes from [jadx](https://github.com/skylot/jadx) (Apache-2.0), loaded as a library (`jadx-core` 1.5.1). It decompiles one class at a time when you tap it. First class of an app takes a few seconds (loading), the next ones about a second. Big apps need memory; use *menu > Release decompiler memory* if the phone gets slow. Obfuscated apps give obfuscated names, and some methods can be partly decompiled: jadx marks those in comments.

## Limits (honest list)

- jadx runs on the desktop JVM in my tests, but **this Android build has not been run on a real phone**. If it crashes or fails on your device, the Java tab explains why and the Smali tab still works.
- Native code is not disassembled: symbols, strings and hex only.
- Resources show as references like `@0x7f080105` because `resources.arsc` is not decoded yet.
- Findings are pattern checks that say "look here"; legitimate root apps trigger many of them.

## How it was tested

- Binary XML: 863 of 863 files in Magisk v27 decode.
- DEX: all 14,491 methods of Magisk's `classes.dex` and 103 of a second dex match **androguard** opcode-for-opcode.
- ELF output matches `readelf`.
- Project indexing (2,937 classes) and jadx decompilation of a class were run end to end on the desktop JVM through the same code the app uses.
- The app compiles against the Android 13 SDK stubs, both with and without jadx.

## Layout

```
app/src/main/java/com/sagar/sourcepeek/
  MainActivity, ProjectActivity (tabs), ViewerActivity, AppsActivity      screens
  SourcesView, AssetsView, LibsView, PlainLinesView, Project              tab contents / model
  UiKit, Files, LineSource, DexCache, AppLog                              helpers
  core/  Axml, DexFile, Smali, Elf, Hex, Highlighter, RiskScan, ApkTools  parsing engine (pure Java)
app/src/jadx/java/.../JadxBridge.java      real decompiler (default)
app/src/nojadx/java/.../JadxBridge.java    stub used with -Pjadx=false
```
