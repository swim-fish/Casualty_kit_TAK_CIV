#!/usr/bin/env python3
"""Device test of DD1380 NOTES wrapping, driven over adb with the plugin's debug broadcasts.

For each notes case it saves the notes on one test card, exports the card as PDF (and PNG unless
--no-png), pulls the files, and checks the NOTES lines on the back page and the continuation pages
from the PDF text layer:

  - no English word is split across two lines,
  - no line starts with a closing mark (。，、；：！？）」 ...),
  - no line ends with an opening mark (（「 ...),

and lists lines that end more than 12 pt short of the page's widest NOTES line.

    python scripts/e2e_dd1380_notes.py [--serial R5CX12QZWLR] [--out build/e2e/dd1380/script]
        [--cases FILE] [--page letter|a4] [--lang en|zh-TW] [--no-png] [--keep-files]
    python scripts/e2e_dd1380_notes.py --check-pdf FILE.pdf --notes-file NOTES.txt

The phone must be unlocked, with ATAK running and the debug build of the plugin loaded. The script
touches only its own test card (uid starting CASKIT-E2E-) and the export files it wrote itself: it
removes both at the end, and stops with an error if any other stored card's event hash changed.
Notes reach the phone as a file in /data/local/tmp, so no shell quoting of the text is needed.

A cases file is UTF-8 text with one case per block, blocks separated by a line holding only "---".
Needs PyMuPDF (import fitz) for the checks.
"""
import argparse
import os
import re
import subprocess
import sys
import time
import unicodedata

ACTION = "io.github.vipersq.casualtykit.DEBUG"
TAG = "CasualtyKitDebug"
ATAK = "com.atakmap.app.civ"
REMOTE_NOTES = "/data/local/tmp/caskit-e2e-notes.txt"

# Kept in step with Dd1380.NO_START / NO_END.
NO_START = "。，、；：！？）」』】〕》〉…．,.;:!?)]}%％"
NO_END = "（「『【〔《〈([{"

BASE = ("傷患於 1420。左腿出血，已綁止血帶「CAT」並持續觀察呼吸與意識狀態，後送前再次檢查止血帶是否鬆脫。"
        "右前臂穿刺傷已{x}加壓包紮（Pressure dressing）；上背部破片傷，無明顯氣胸徵象。"
        "Patient alert, GCS 15, pain 7/10. 1445 給予 TXA 2 g IV，1450 口服止痛藥。"
        "已通知後送直升機，預計 15 分鐘抵達北側降落區（HLZ North）：請準備輸血、保暖毯、二次評估。 "
        "第二次評估（1510）：止血帶仍緊，遠端脈搏消失，屬預期；右前臂敷料無滲血。Vitals stable, SpO2 96%, RR 20. "
        "傷患表示口渴，未給予口服液體；已覆蓋保暖毯並固定於擔架上，等待後送。"
        "第三次評估（1525）：意識清楚，對答切題，疼痛 6/10；止血帶時間已標記於額頭「T 1420」。")
# v1 puts "Vitals" at a line end, v2 "（Pressure" (Re-test 3, 2026-12-19); v3 is mostly English and
# long enough to reach the continuation page.
DEFAULT_CASES = [
    BASE.format(x=""),
    BASE.format(x="立即以彈性繃帶"),
    ("Tourniquet applied high and tight on the left thigh at 1420, bleeding controlled, distal pulse absent. "
     "Hemostatic gauze packed into the right forearm wound and covered with a pressure dressing. "
     "Chest seal on the upper back; no signs of tension pneumothorax. Patient alert and oriented, "
     "GCS 15, pain 7/10, TXA 2 g IV at 1445. 後送直升機預計 15 分鐘抵達（HLZ North）。"
     "Reassessment at 1510: tourniquet still tight, dressing dry, vitals stable, SpO2 96%. "
     "Casualty reports thirst; no oral fluids given. Hypothermia prevention: wrapped in a blanket and "
     "secured to the litter while waiting for the helicopter. Reassessment at 1525: alert, answers "
     "appropriately, pain 6/10, tourniquet time written on the forehead as T 1420. Bilateral breath "
     "sounds present, respiratory rate 20, radial pulse present on the right."),
]


def norm(s):
    """Maps Kangxi radicals (the PDF text layer has 小 as U+2F29) back to the usual characters."""
    return "".join(unicodedata.normalize("NFKC", c) if 0x2E80 <= ord(c) <= 0x2FDF else c for c in s)


def latin(ch):
    return ch.isascii() and ch.isalnum()


# ---- PDF checks -------------------------------------------------------------------------------

def page_lines(page):
    """Text lines of a page as (y, x0, x1, text), joined by baseline so font fallbacks stay on one line."""
    spans = []
    for b in page.get_text("dict")["blocks"]:
        for l in b.get("lines", []):
            for s in l["spans"]:
                if s["text"].strip():
                    spans.append((round(s["origin"][1], 1), s["bbox"][0], s["bbox"][2], s["text"]))
    rows = []
    for y, x0, x1, t in sorted(spans):
        if rows and abs(rows[-1][0] - y) < 1.5:
            r = rows[-1]
            rows[-1] = (r[0], min(r[1], x0), max(r[2], x1), r[3] + [(x0, t)])
        else:
            rows.append((y, x0, x1, [(x0, t)]))
    out = []
    for y, x0, x1, parts in rows:
        text = "".join(t for _, t in sorted(parts))
        out.append((y, x0, x1, norm(text)))
    return out


def check_pdf(pdf, notes):
    """Checks the NOTES lines of every page after the front. Returns (problems, report lines)."""
    try:
        import pymupdf as fitz
    except ImportError:
        import fitz
    want = norm(notes)
    squashed = re.sub(r"\s+", "", want)
    problems, report = [], []
    doc = fitz.open(pdf)
    for pno in range(1, doc.page_count):
        # NOTES lines: the lines whose text, without spaces, is part of the notes.
        lines = [l for l in page_lines(doc[pno])
                 if len(re.sub(r"\s+", "", l[3])) >= 2 and re.sub(r"\s+", "", l[3]) in squashed]
        if not lines:
            continue
        edge = max(l[2] for l in lines)
        report.append("page %d: %d NOTES lines, right edge %.1f pt" % (pno + 1, len(lines), edge))
        pos = 0
        prev = None
        for i, (y, x0, x1, text) in enumerate(lines):
            t = text.strip()
            at = want.find(t, pos)
            if at < 0:
                at = want.find(t)
            mark = ""
            if t[0] in NO_START:
                problems.append("page %d: line starts with %r: %s" % (pno + 1, t[0], t))
                mark += " START"
            if t[-1] in NO_END:
                problems.append("page %d: line ends with %r: %s" % (pno + 1, t[-1], t))
                mark += " END"
            if prev is not None and at >= 0:
                p_at, p_t = prev
                # Split when the two line ends touch in the notes with no space between them.
                gap = want[p_at + len(p_t):at] if p_at >= 0 else " "
                if latin(p_t[-1]) and latin(t[0]) and gap == "":
                    problems.append("page %d: word split: ...%s / %s..." % (pno + 1, p_t[-8:], t[:8]))
                    mark += " SPLIT"
            last = i == len(lines) - 1
            slack = edge - x1
            if not last and slack > 12:
                mark += " short(%.1f)" % slack
            report.append("  %6.1f |%s| %s" % (x1, mark, t if len(t) <= 40 else t[:18] + "…" + t[-18:]))
            if at >= 0:
                pos = at + len(t)
            prev = (at, t)
    return problems, report


# ---- device -----------------------------------------------------------------------------------

class Device:
    def __init__(self, serial):
        self.serial = serial

    def adb(self, *args, check=True, binary=False):
        r = subprocess.run(["adb", "-s", self.serial] + list(args), capture_output=True)
        if check and r.returncode != 0:
            raise RuntimeError("adb %s failed: %s" % (" ".join(args), r.stderr.decode("utf-8", "replace")))
        return r.stdout if binary else r.stdout.decode("utf-8", "replace")

    def shell(self, cmd, check=True):
        return self.adb("shell", cmd, check=check)

    def now(self):
        return float(self.shell("date +%s").strip())

    def broadcast(self, **extras):
        args = " ".join("--es %s %s" % (k, v) for k, v in extras.items())
        self.shell("am broadcast -a %s %s" % (ACTION, args))

    def log_since(self, t0):
        out = self.adb("logcat", "-d", "-v", "epoch", "-s", TAG)
        lines = []
        for l in out.splitlines():
            m = re.match(r"\s*(\d+\.\d+)\s", l)
            if m and float(m.group(1)) >= t0:
                lines.append(l)
        return lines

    def wait_log(self, t0, pattern, timeout=30):
        rx = re.compile(pattern)
        end = time.time() + timeout
        while time.time() < end:
            hits = [l for l in self.log_since(t0) if rx.search(l)]
            if hits:
                return hits, self.log_since(t0)
            time.sleep(1)
        raise RuntimeError("no log line matching %r within %d s" % (pattern, timeout))

    def locked(self):
        s = self.shell("dumpsys deviceidle | grep mScreenLocked; dumpsys window | grep -E 'mDreamingLockscreen|isKeyguardShowing'", check=False)
        return "mScreenLocked=true" in s or "mDreamingLockscreen=true" in s or "isKeyguardShowing=true" in s

    def stored_hashes(self):
        t0 = self.now()
        self.broadcast(op="dump", uid="x")
        _, log = self.wait_log(t0, r"stored cards: \d+")
        cards = {}
        for l in log:
            m = re.search(r"stored (CASKIT-\S+) (\S+) ([0-9a-f]{64})", l)
            if m:
                cards[m.group(1)] = m.group(3)
        return cards


def write_utf8(path, text):
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        f.write(text)


def run(a):
    os.makedirs(a.out, exist_ok=True)
    cases = DEFAULT_CASES
    if a.cases:
        with open(a.cases, encoding="utf-8") as f:
            cases = [c.strip() for c in re.split(r"(?m)^---\s*$", f.read()) if c.strip()]
    if not a.uid.startswith("CASKIT-E2E-"):
        sys.exit("--uid must start with CASKIT-E2E-")

    d = Device(a.serial)
    if d.locked():
        sys.exit("The phone is locked. Unlock it and run again.")
    if not d.shell("pidof %s" % ATAK, check=False).strip():
        sys.exit("ATAK is not running.")

    d.shell("svc power stayon usb")
    written, failed = [], 0
    try:
        before = d.stored_hashes()
        others = {u: h for u, h in before.items() if not u.startswith("CASKIT-E2E-")}
        print("stored cards before: %d (%d not from tests)" % (len(before), len(others)))
        if a.uid in before:
            sys.exit("%s already exists; remove it or pass another --uid" % a.uid)

        t0 = d.now()
        d.broadcast(op="new", uid=a.uid, name="E2E", blood="O+")
        d.wait_log(t0, re.escape("new " + a.uid))
        for n, notes in enumerate(cases, 1):
            case_dir = os.path.join(a.out, "case%d" % n)
            os.makedirs(case_dir, exist_ok=True)
            local = os.path.join(case_dir, "notes.txt")
            write_utf8(local, notes)
            d.adb("push", local, REMOTE_NOTES)
            t0 = d.now()
            d.shell("am broadcast -a %s --es op save --es uid %s --es notes \"$(cat %s)\"" % (ACTION, a.uid, REMOTE_NOTES))
            d.wait_log(t0, re.escape("save " + a.uid))
            pdf = None
            for fmt in ["pdf"] + ([] if a.no_png else ["png"]):
                t0 = d.now()
                d.broadcast(op="dd1380", uid=a.uid, fmt=fmt, page=a.page, lang=a.lang)
                _, log = d.wait_log(t0, r"dd1380 %s .*file\(s\)|dd1380 failed" % re.escape(a.uid))
                if any("dd1380 failed" in l for l in log):
                    raise RuntimeError("export failed:\n" + "\n".join(log))
                for l in log:
                    m = re.search(r"dd1380 wrote (\S+) \(", l)
                    if m:
                        remote = m.group(1)
                        written.append(remote)
                        dst = os.path.join(case_dir, os.path.basename(remote))
                        d.adb("pull", remote, dst)
                        if dst.endswith(".pdf"):
                            pdf = dst
                time.sleep(1.1)  # the next file name gets a new second
            problems, report = check_pdf(pdf, notes)
            failed += bool(problems)
            text = ["case %d: %s" % (n, "PASS" if not problems else "FAIL")] + problems + report
            write_utf8(os.path.join(case_dir, "check.txt"), "\n".join(text) + "\n")
            print("\n".join(text[:1 + len(problems)]))
    finally:
        try:
            d.shell("rm -f %s" % REMOTE_NOTES, check=False)
            if not a.keep_files:
                for f in written:
                    d.shell("rm -f '%s'" % f, check=False)
                left = [f for f in written if d.shell("ls '%s' 2>/dev/null" % f, check=False).strip()]
                print("export files removed: %d of %d" % (len(written) - len(left), len(written)))
            t0 = d.now()
            d.broadcast(op="forget", uid=a.uid)
            d.wait_log(t0, re.escape("removed from this device " + a.uid))
            after = d.stored_hashes()
            changed = [u for u, h in others.items() if after.get(u) != h]
            print("test card removed: %s; other cards unchanged: %s"
                  % (a.uid not in after, "yes" if not changed else "NO: " + ", ".join(changed)))
            if changed:
                failed += 1
        finally:
            d.shell("svc power stayon false", check=False)
    print("files and checks in %s" % a.out)
    return 1 if failed else 0


def main():
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8")
    p = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    p.add_argument("--serial", default=os.environ.get("ANDROID_SERIAL", "R5CX12QZWLR"))
    p.add_argument("--out", default=os.path.join("build", "e2e", "dd1380", "script"))
    p.add_argument("--uid", default="CASKIT-E2E-DDNOTES")
    p.add_argument("--cases", help="UTF-8 file of notes cases separated by lines of ---")
    p.add_argument("--page", default="letter", choices=["letter", "a4"])
    p.add_argument("--lang", default="en", choices=["en", "zh-TW"], help="form language")
    p.add_argument("--no-png", action="store_true", help="export PDF only")
    p.add_argument("--keep-files", action="store_true", help="leave the export files on the phone")
    p.add_argument("--check-pdf", help="only check this PDF, with --notes-file")
    p.add_argument("--notes-file")
    a = p.parse_args()
    if a.check_pdf:
        with open(a.notes_file, encoding="utf-8") as f:
            problems, report = check_pdf(a.check_pdf, f.read().strip())
        print("\n".join(["PASS" if not problems else "FAIL"] + problems + report))
        return 1 if problems else 0
    return run(a)


if __name__ == "__main__":
    sys.exit(main())
