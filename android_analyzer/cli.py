"""Command line entry point: analyze .apk, .so and .sh files."""
import argparse
import os
import sys

from . import __version__
from .report import render_html, render_json, render_text


def detect_kind(path):
    """Detect by magic bytes first, then fall back to the extension."""
    try:
        with open(path, "rb") as f:
            head = f.read(4)
    except OSError as e:
        raise SystemExit(f"error: cannot read {path}: {e}")
    if head == b"\x7fELF":
        return "elf"
    if head[:2] == b"PK":
        return "apk"
    if head[:2] == b"#!":
        return "sh"
    ext = os.path.splitext(path)[1].lower()
    return {".apk": "apk", ".so": "elf", ".sh": "sh"}.get(ext)


def run(path, deep=True):
    kind = detect_kind(path)
    if kind == "apk":
        from . import apk
        return apk.analyze(path, deep=deep)
    if kind == "elf":
        from . import elf
        return elf.analyze(path)
    if kind == "sh":
        from . import shell
        return shell.analyze(path)
    raise SystemExit(f"error: {path}: unsupported file type (expected .apk, .so or .sh)")


def main(argv=None):
    p = argparse.ArgumentParser(
        prog="android-analyzer",
        description="Static analyzer for Android .apk, native .so and shell .sh files.",
    )
    p.add_argument("files", nargs="+", help="one or more .apk / .so / .sh files")
    p.add_argument("--json", action="store_true", help="print JSON instead of text")
    p.add_argument("--html", metavar="DIR", help="also write an HTML report per file into DIR")
    p.add_argument("--no-deep", action="store_true", help="APK: skip DEX code analysis (faster)")
    p.add_argument("--no-color", action="store_true", help="disable coloured output")
    p.add_argument("-V", "--version", action="version", version=f"%(prog)s {__version__}")
    args = p.parse_args(argv)

    if args.html:
        os.makedirs(args.html, exist_ok=True)

    exit_code = 0
    results = []
    for path in args.files:
        try:
            result = run(path, deep=not args.no_deep)
        except SystemExit:
            raise
        except Exception as e:
            print(f"error: failed to analyze {path}: {e}", file=sys.stderr)
            exit_code = 1
            continue
        results.append(result)
        if args.html:
            out = os.path.join(args.html, os.path.basename(path) + ".html")
            with open(out, "w", encoding="utf-8") as f:
                f.write(render_html(result))
            print(f"HTML report: {out}", file=sys.stderr)
        if not args.json:
            print(render_text(result, color=sys.stdout.isatty() and not args.no_color))

    if args.json:
        import json
        payload = results[0] if len(results) == 1 else results
        print(json.dumps(payload, indent=2, default=str))
    return exit_code


if __name__ == "__main__":
    sys.exit(main())
