#!/usr/bin/env python3
"""Record which plugin version each user-manual figure shows, and list figures to retake.

docs/user_manual/img/figures.json holds one record per image and language: the plugin version,
build and commit it was captured from, the date, the device, a hash of the image, and the UI
texts readable on it (string resource name -> text at the time). FIGURES.md, next to it, is the
same record as a table for people; it is generated, do not edit it.

  check   (default) A figure needs a retake when a text on it is worded differently now, when it
          shows the plugin version and that has changed, or when its image was replaced without
          a new record. Exits 1 if there is any. It compares texts only: a changed icon, color
          or layout is not noticed, so also look at the figures of the screens you changed.
  record  Record new captures: SHOT [SHOT ...] --lang en|zh --device "..." reads the texts from
          the uiautomator dump of the capture. manual-figures.py does this for every image it
          writes. Use it by hand, with --keep-texts, for an image cut by hand.
  table   Rewrite FIGURES.md.

Needs git for the commit of a new record, nothing else.
"""
import argparse
import datetime
import hashlib
import json
import os
import re
import subprocess
import sys
import xml.etree.ElementTree as ET

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
IMG = os.path.join(ROOT, "docs", "user_manual", "img")
RECORD = os.path.join(IMG, "figures.json")
TABLE = os.path.join(IMG, "FIGURES.md")
RES = os.path.join(ROOT, "app", "src", "main", "res")
VALUES = {"en": ["values"], "zh": ["values", "values-zh-rTW"]}
VERSION_TEXT = "settings_version"  # the string that shows the plugin version
FORMAT = re.compile(r"%(?:\d+\$)?[-0-9.,]*[sdcf]|%%")
# Texts used by more than one resource: the first of these that matches is recorded.
UNLIKELY = re.compile(r"^(sync_f_|timeline_|hint_)")


def parse_strings(xml_text):
    out = {}

    def text(e):
        s = "".join(e.itertext()).strip()
        if len(s) > 1 and s[0] == s[-1] == '"':
            s = s[1:-1]
        return re.sub(r"\\(['\"@?])", r"\1", s.replace("\\u0020", " ").replace("\\n", "\n"))

    for e in ET.fromstring(xml_text):
        name = e.get("name")
        if e.tag == "string":
            out[name] = text(e)
        elif e.tag in ("string-array", "plurals"):
            for i, item in enumerate(e):
                out[f"{name}[{item.get('quantity') or i}]"] = text(item)
    return out


def strings(lang, commit=None):
    """The UI texts of a manual language, now or at a commit."""
    out = {}
    for folder in VALUES[lang]:
        if commit:
            data = subprocess.run(
                ["git", "show", f"{commit}:app/src/main/res/{folder}/strings.xml"],
                cwd=ROOT, capture_output=True, check=True).stdout
        else:
            with open(os.path.join(RES, folder, "strings.xml"), "rb") as f:
                data = f.read()
        out.update(parse_strings(data))
    return out


def squash(s):
    return re.sub(r"\s+", " ", s).strip()


def resolve(texts, table):
    """Resource names of the texts seen on a screen -> their value in table, and the texts not found."""
    patterns = {}
    for name, value in table.items():
        parts = FORMAT.split(squash(value))
        fixed = len(re.sub(r"[\W_]", "", "".join(parts)))
        if fixed:
            patterns[name] = (fixed, re.compile(".*?".join(map(re.escape, parts)), re.S))

    def names_of(seen):
        # ATAK's button style shows English labels in capitals.
        exact = [n for n in patterns if squash(table[n]).upper() == seen.upper()]
        if not exact:
            hits = [(p[0], n) for n, p in patterns.items()
                    if FORMAT.search(table[n]) and p[1].fullmatch(seen)]
            best = max((h[0] for h in hits), default=0)
            exact = [n for size, n in hits if size == best]
        return sorted(exact, key=lambda n: (bool(UNLIKELY.match(n)), "[" in n))[:1]

    found, unknown = {}, []
    for seen in map(squash, texts):
        # A button such as "Sex: Male" is made of two texts, the label and the value.
        names = names_of(seen) or [n for part in re.split(r"[:：]", seen, maxsplit=1) if "：" in seen or ": " in seen
                                   for n in names_of(part.strip())]
        if not names:
            unknown.append(seen)
        for name in names:
            found[name] = table[name]
    return dict(sorted(found.items())), unknown


def screen_texts(dump, crop=None):
    """Texts of a uiautomator dump whose element is inside crop (x, y, w, h) by at least half."""
    out = []
    for n in ET.parse(dump).iter("node"):
        s = n.get("text")
        m = re.findall(r"-?\d+", n.get("bounds", ""))
        if not s or len(m) != 4:
            continue
        x1, y1, x2, y2 = map(int, m)
        if crop:
            cx, cy, cw, ch = crop
            seen = min(y2, cy + ch) - max(y1, cy)
            if x2 <= cx or x1 >= cx + cw or seen * 2 < y2 - y1:
                continue
        out.append(s)
    return out


def load():
    if not os.path.exists(RECORD):
        return {"en": {}, "zh": {}}
    with open(RECORD, encoding="utf-8") as f:
        return json.load(f)


def store(data):
    with open(RECORD, "w", encoding="utf-8", newline="\n") as f:
        json.dump(data, f, ensure_ascii=False, indent=1, sort_keys=True)
        f.write("\n")
    with open(TABLE, "w", encoding="utf-8", newline="\n") as f:
        f.write(table(data))


def sha(lang, shot):
    with open(os.path.join(IMG, lang, shot + ".jpg"), "rb") as f:
        return hashlib.sha256(f.read()).hexdigest()[:16]


def version_now():
    with open(os.path.join(ROOT, "app", "build.gradle"), encoding="utf-8") as f:
        version = re.search(r'PLUGIN_VERSION = "([^"]+)"', f.read()).group(1)
    with open(os.path.join(ROOT, "gradle.properties"), encoding="utf-8") as f:
        build = int(re.search(r"^takStaticVersion=(\d+)", f.read(), re.M).group(1))
    return version, build


def record(lang, shot, device, texts, data):
    """Put a new record for one image into data. texts None keeps the names recorded before."""
    version, build = version_now()
    commit = subprocess.run(["git", "rev-parse", "--short=7", "HEAD"], cwd=ROOT,
                            capture_output=True, text=True, check=True).stdout.strip()
    now = strings(lang)
    if texts is None:
        old = data[lang].get(shot, {}).get("texts", {})
        found = {n: now[n] for n in old if n in now}
    else:
        found, _ = resolve(texts, now)
    data[lang][shot] = {
        "version": version, "build": build, "commit": commit,
        "date": datetime.date.today().isoformat(), "device": device,
        "image": sha(lang, shot), "texts": found,
    }


def table(data):
    out = ["# Manual figures", "",
           "Generated by `scripts/manual-figure-versions.py` from `figures.json`. Do not edit.", "",
           "Each figure with the plugin version (build) and commit it was captured from. A figure stays",
           "valid for later versions as long as `python scripts/manual-figure-versions.py` does not list it.", "",
           "| Figure | English | Chinese (zh-TW) |", "| --- | --- | --- |"]
    for shot in sorted(set(data["en"]) | set(data["zh"])):
        cells = []
        for lang in ("en", "zh"):
            r = data[lang].get(shot)
            cells.append(f"{r['version']} ({r['build']}), `{r['commit']}`, {r['date']}, {r['device']}" if r else "-")
        out.append(f"| `{shot}` | {cells[0]} | {cells[1]} |")
    return "\n".join(out) + "\n"


def check(data):
    version, build = version_now()
    problems = 0
    total = 0
    for lang in ("en", "zh"):
        now = strings(lang)
        images = {n[:-4] for n in os.listdir(os.path.join(IMG, lang)) if n.endswith(".jpg")}
        for shot in sorted(images | set(data[lang])):
            total += 1
            r = data[lang].get(shot)
            why = []
            if r is None:
                why.append("no record of its version")
            elif shot not in images:
                why.append("recorded, but there is no image")
            else:
                if sha(lang, shot) != r["image"]:
                    why.append("the image was replaced without a new record")
                for name, was in r["texts"].items():
                    if name == VERSION_TEXT and (r["version"], r["build"]) != (version, build):
                        why.append(f"shows version {r['version']} ({r['build']}), now {version} ({build})")
                    if name not in now:
                        why.append(f"{name}: {was!r} is no longer in the plugin")
                    elif now[name] != was:
                        why.append(f"{name}: {was!r} is now {now[name]!r}")
            if why:
                problems += 1
                print(f"{lang}/{shot}" + (f" (from {r['version']})" if r else ""))
                for w in why:
                    print(f"    {w}")
    with open(TABLE, encoding="utf-8") as f:
        if f.read() != table(data):
            problems += 1
            print("FIGURES.md does not match figures.json: run manual-figure-versions.py table")
    print(f"{total} figures, {problems} to look at")
    return 1 if problems else 0


def main():
    sys.stdout.reconfigure(encoding="utf-8")
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = ap.add_subparsers(dest="cmd")
    sub.add_parser("check")
    sub.add_parser("table")
    rec = sub.add_parser("record")
    rec.add_argument("shots", nargs="+")
    rec.add_argument("--lang", choices=("en", "zh"), required=True)
    rec.add_argument("--device", required=True)
    rec.add_argument("--dump", help="uiautomator dump of the capture (one shot only)")
    rec.add_argument("--keep-texts", action="store_true", help="the same texts as recorded before, as worded now")
    args = ap.parse_args()
    data = load()
    if args.cmd in (None, "check"):
        return check(data)
    if args.cmd == "record":
        if bool(args.dump) == args.keep_texts or (args.dump and len(args.shots) > 1):
            ap.error("record needs --dump for one shot, or --keep-texts")
        for shot in args.shots:
            record(args.lang, shot, args.device, screen_texts(args.dump) if args.dump else None, data)
    store(data)
    return 0


if __name__ == "__main__":
    sys.exit(main())
