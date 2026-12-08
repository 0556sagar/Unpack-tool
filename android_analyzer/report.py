"""Rendering helpers shared by every analyzer: plain text, JSON and a static HTML report."""
import html
import json


class C:
    """ANSI colour codes, auto-disabled when stdout is not a terminal."""
    RESET = "\033[0m"
    BOLD = "\033[1m"
    RED = "\033[31m"
    YEL = "\033[33m"
    GRN = "\033[32m"
    CYN = "\033[36m"
    DIM = "\033[2m"

    def __init__(self, enabled=True):
        self.enabled = enabled

    def __call__(self, code, text):
        if not self.enabled:
            return text
        return f"{code}{text}{self.RESET}"


SEVERITY_ORDER = {"high": 0, "medium": 1, "low": 2, "info": 3}
SEVERITY_COLOR = {"high": "RED", "medium": "YEL", "low": "CYN", "info": "DIM"}


def severity_sort(findings):
    return sorted(findings, key=lambda f: SEVERITY_ORDER.get(f.get("severity", "info"), 9))


def render_text(result, color=True):
    c = C(color)
    out = []
    out.append(c(C.BOLD, f"=== {result['file']}  ({result['kind']}) ===") + "\n")

    for section in result["sections"]:
        out.append(c(C.BOLD + C.CYN, f"\n[{section['title']}]"))
        rows = section.get("rows")
        text = section.get("text")
        findings = section.get("findings")
        if rows:
            for k, v in rows:
                out.append(f"  {k}: {v}")
        if findings:
            for f in severity_sort(findings):
                sev = f.get("severity", "info")
                color_code = getattr(C, SEVERITY_COLOR.get(sev, "DIM"))
                tag = c(color_code, f"[{sev.upper():6}]")
                loc = f" ({f['location']})" if f.get("location") else ""
                out.append(f"  {tag} {f['message']}{loc}")
        if text:
            out.append(text)
        if not text and not rows and not findings:
            out.append(c(C.DIM, "  (nothing found)"))
    out.append("")
    return "\n".join(out)


def render_json(result):
    return json.dumps(result, indent=2, default=str)


def render_html(result):
    def esc(s):
        return html.escape(str(s))

    parts = [
        "<!DOCTYPE html><html><head><meta charset='utf-8'>",
        f"<title>Analysis: {esc(result['file'])}</title>",
        "<style>",
        "body{background:#0b0e10;color:#d8e1e6;font-family:ui-monospace,Menlo,Consolas,monospace;"
        "max-width:980px;margin:30px auto;padding:0 16px;line-height:1.55}",
        "h1{font-size:1.3rem;border-bottom:1px solid #2a3338;padding-bottom:10px}",
        "h2{font-size:1rem;color:#5fd3a4;margin-top:28px}",
        "table{width:100%;border-collapse:collapse;font-size:.92rem}",
        "td{padding:4px 8px;border-bottom:1px solid #1d2428;vertical-align:top}",
        "td:first-child{color:#8aa0ab;white-space:nowrap}",
        ".finding{padding:4px 8px;border-left:3px solid #444;margin:4px 0;font-size:.9rem}",
        ".high{border-color:#ff5b5b;background:#2a1414}",
        ".medium{border-color:#ffb02e;background:#2a2114}",
        ".low{border-color:#3dd0ff;background:#13232a}",
        ".info{border-color:#555;color:#9aa7ad}",
        ".tag{font-weight:700;margin-right:6px}",
        ".loc{color:#8aa0ab}",
        "pre{white-space:pre-wrap;background:#12171a;padding:10px;border-radius:6px;font-size:.85rem}",
        "</style></head><body>",
        f"<h1>{esc(result['file'])} <span style='color:#8aa0ab'>({esc(result['kind'])})</span></h1>",
    ]
    for section in result["sections"]:
        parts.append(f"<h2>{esc(section['title'])}</h2>")
        if section.get("text"):
            parts.append(f"<pre>{esc(section['text'])}</pre>")
        if section.get("rows"):
            parts.append("<table>")
            for k, v in section["rows"]:
                parts.append(f"<tr><td>{esc(k)}</td><td>{esc(v)}</td></tr>")
            parts.append("</table>")
        if section.get("findings"):
            for f in severity_sort(section["findings"]):
                sev = f.get("severity", "info")
                loc = f" <span class='loc'>({esc(f['location'])})</span>" if f.get("location") else ""
                parts.append(
                    f"<div class='finding {sev}'><span class='tag'>{sev.upper()}</span>"
                    f"{esc(f['message'])}{loc}</div>"
                )
        if not section.get("text") and not section.get("rows") and not section.get("findings"):
            parts.append("<p style='color:#8aa0ab'>(nothing found)</p>")
    parts.append("</body></html>")
    return "\n".join(parts)
