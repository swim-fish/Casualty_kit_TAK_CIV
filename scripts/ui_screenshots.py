#!/usr/bin/env python3
"""Capture every CasualtyKit screen in each UI language, for manuals and translation review.

The script drives ATAK over adb. It finds buttons by the text in the plugin's own
strings.xml files, so the same walk works in every language, and it switches the
language through the plugin's SETTINGS screen.

Before running:
  - ATAK runs on the device with the plugin loaded.
  - The CasualtyKit pane is open on its main list (tap the tool icon once).
  - At least one casualty card exists if you want the card list to show a row.

Usage:
  python scripts/ui_screenshots.py [--serial emulator-5554] [--langs en,zh-TW] [--out build/ui-screenshots]

Output: <out>/<lang>/<NN>_<screen>.png plus the matching uiautomator .xml, and
<out>/index.md, a table with one row per screen and one column per language.
The walk only opens screens and dialogs and leaves them with the plugin's own
BACK and Cancel buttons (the Android back key would close the pane): it never
saves, sends or deletes anything. It ends in the --current language, so a plugin
set to follow ATAK is left on that explicit language.
"""
import argparse
import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

SETTLE = 4.0  # seconds to let the (slow) UI redraw after a tap or swipe
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RES = os.path.join(ROOT, "app", "src", "main", "res")
LANG_DIRS = {"en": "values", "zh-TW": "values-zh-rTW"}
# Name shown in the language picker for each tag (strings.xml language_*).
LANG_KEYS = {"en": "language_en", "zh-TW": "language_zh_tw"}


def load_strings(folder):
    path = os.path.join(RES, folder, "strings.xml")
    out = {}
    for el in ET.parse(path).getroot():
        if el.tag == "string" and el.text is not None:
            out[el.get("name")] = el.text.replace("\\'", "'").replace("\\u0020", " ")
    return out


BASE = load_strings("values")
STRINGS = {lang: {**BASE, **load_strings(folder)} for lang, folder in LANG_DIRS.items()}


class Device:
    def __init__(self, serial):
        self.serial = serial
        self.env = dict(os.environ, MSYS_NO_PATHCONV="1")

    def adb(self, *args, binary=False):
        cmd = ["adb"] + (["-s", self.serial] if self.serial else []) + list(args)
        r = subprocess.run(cmd, capture_output=True, env=self.env)
        if r.returncode != 0:
            raise RuntimeError("adb %s failed: %s" % (" ".join(args), r.stderr.decode(errors="replace")))
        return r.stdout if binary else r.stdout.decode("utf-8", errors="replace")

    def screen_size(self):
        """(width, height) of the screen as it is now (landscape-aware), from a screencap header."""
        png = self.adb("exec-out", "screencap", "-p", binary=True)
        return int.from_bytes(png[16:20], "big"), int.from_bytes(png[20:24], "big")

    def keyboard_shown(self):
        return "mInputShown=true" in self.adb("shell", "dumpsys", "input_method")

    def raw_dump(self):
        """uiautomator dump, retried: the slow UI often makes it fail with 'could not get idle state'."""
        last = ""
        for attempt in range(8):
            try:
                self.adb("shell", "rm", "-f", "/sdcard/ck_ui.xml")
                self.adb("shell", "uiautomator", "dump", "/sdcard/ck_ui.xml")
                xml = self.adb("shell", "cat", "/sdcard/ck_ui.xml")
                if "<hierarchy" in xml:
                    return xml
                last = xml
            except RuntimeError as e:
                last = str(e)
            time.sleep(2.0 + attempt)
        raise RuntimeError("uiautomator dump kept failing: %s" % last[:200])

    def dump(self):
        """Current UI as a list of (text, x, y, bounds) for every node with text, plus the raw XML."""
        xml = self.raw_dump()
        nodes = []
        for m in re.finditer(r'<node [^>]*?text="([^"]*)"[^>]*?bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', xml):
            text = (m.group(1).replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
                    .replace("&quot;", '"').replace("&#10;", "\n"))
            x1, y1, x2, y2 = map(int, m.groups()[1:])
            nodes.append((text, (x1 + x2) // 2, (y1 + y2) // 2, (x1, y1, x2, y2)))
        return nodes, xml

    def tap(self, x, y):
        self.adb("shell", "input", "tap", str(x), str(y))
        time.sleep(SETTLE)

    def swipe(self, x, y1, y2):
        self.adb("shell", "input", "swipe", str(x), str(y1), str(x), str(y2), "500")
        time.sleep(SETTLE)

    def screenshot(self, path):
        png = self.adb("exec-out", "screencap", "-p", binary=True)
        with open(path, "wb") as f:
            f.write(png)


class Walk:
    def __init__(self, dev, out):
        self.dev = dev
        self.out = out
        self.lang = None
        self.n = 0
        self.shots = []  # (name, lang) in capture order
        self.pane_x = None
        self.y_low = 800
        self.y_high = 400

    def s(self, key, lang=None):
        return STRINGS[lang or self.lang][key]

    def find(self, key, prefix=False, lang=None):
        """Node whose text is the string (or starts with it, for 'Label: value' pickers)."""
        # Collapse runs of whitespace: the UI text may render "‹  BACK" with a single space.
        want = " ".join(self.s(key, lang).split())
        nodes, _ = self.dev.dump()
        for text, x, y, b in nodes:
            t = " ".join(text.split())
            # A picker reads "Label: value"; a section title with the same word must not match.
            if (t == want and not prefix) or (prefix and t.startswith(want) and len(t) > len(want)):
                return x, y, b
        return None

    def find_wait(self, key, prefix=False, lang=None, tries=4):
        """find(), polled: the slow UI may need several seconds before the text shows up."""
        for i in range(tries):
            hit = self.find(key, prefix, lang)
            if hit:
                return hit
            time.sleep(2.0)
        return None

    def tap_key(self, key, prefix=False, scroll=True, lang=None):
        for _ in range(12):
            hit = self.find_wait(key, prefix, lang, tries=4 if not scroll else 2)
            if hit:
                self.dev.tap(hit[0], hit[1])
                return True
            # A button hidden behind the soft keyboard: close the keyboard (only when it is up,
            # because the Android back key would otherwise close the pane) and look again.
            if self.dev.keyboard_shown():
                self.dev.adb("shell", "input", "keyevent", "4")
                time.sleep(SETTLE)
                continue
            if not scroll or not self.scroll(down=True):
                break
        raise RuntimeError("could not find '%s' (%s)" % (self.s(key, lang), key))

    def locate_pane(self):
        hit = self.find("casualties") or self.find("settings_title")
        if not hit:
            raise RuntimeError("open the CasualtyKit pane on its main list first")
        self.pane_x = hit[2][0] + 60
        w, h = self.dev.screen_size()
        # Swipe inside the pane, between 80% and 35% of the screen height (the pane sits under the toolbar).
        self.y_low, self.y_high = int(h * 0.80), int(h * 0.35)

    def scroll(self, down):
        """Scroll the pane one step; returns False when the screen did not change."""
        before = self.dev.dump()[1]
        if down:
            self.dev.swipe(self.pane_x, self.y_low, self.y_high)
        else:
            self.dev.swipe(self.pane_x, self.y_high, self.y_low)
        return self.dev.dump()[1] != before

    def to_top(self):
        for _ in range(15):
            if not self.scroll(down=False):
                return

    def shot(self, name):
        self.n += 1
        d = os.path.join(self.out, self.lang)
        os.makedirs(d, exist_ok=True)
        base = "%02d_%s" % (self.n, name)
        self.dev.screenshot(os.path.join(d, base + ".png"))
        with open(os.path.join(d, base + ".xml"), "w", encoding="utf-8") as f:
            f.write(self.dev.dump()[1])
        self.shots.append((base, self.lang))
        print("  ", self.lang, base)

    def shot_scrolling(self, name, limit=14):
        """Screenshot a long screen from the top, one page at a time."""
        self.to_top()
        for page in range(1, limit + 1):
            self.shot("%s_%d" % (name, page))
            if not self.scroll(down=True):
                return

    def set_language(self, lang, current):
        """Switch through SETTINGS. 'current' is the language the UI shows now."""
        self.lang = current
        self.to_top()
        self.tap_key("settings")
        self.tap_key("language", prefix=True, scroll=False)
        self.tap_key(LANG_KEYS[lang], scroll=False)
        self.lang = lang
        if not self.find("settings_title"):
            raise RuntimeError("settings screen did not redraw in %s" % lang)
        self.tap_key("back", scroll=False)

    def ensure_main_list(self):
        """A previous aborted run may have left the pane on SETTINGS; return to the main list."""
        if self.find("settings_title") and not self.find("casualties"):
            self.tap_key("back", scroll=False)

    def run_language(self):
        self.n = 0
        self.ensure_main_list()
        self.to_top()
        self.shot_scrolling("list")

        self.tap_key("settings")
        self.shot("settings")
        self.tap_key("language", prefix=True, scroll=False)
        self.shot("settings_language_picker")
        self.tap_key("cancel", scroll=False)
        self.tap_key("back", scroll=False)

        self.to_top()
        self.tap_key("add_at_map_centre")
        self.shot_scrolling("card_new")
        self.to_top()
        self.tap_key("label_precedence", prefix=True)
        self.shot("card_precedence_picker")
        self.tap_key("cancel", scroll=False)
        self.tap_key("quick_tourniquet")
        self.shot("card_tourniquet_sites")
        self.tap_key("cancel", scroll=False)
        self.tap_key("add_vitals")
        self.shot("card_vitals_dialog")
        self.tap_key("cancel", scroll=False)
        self.to_top()
        self.tap_key("back_discard", scroll=False)

        self.to_top()
        self.tap_key("nine_line_request")
        self.shot_scrolling("nine_line")
        self.to_top()
        self.tap_key("back", scroll=False)


def write_index(out, walk, langs):
    names = []
    for base, _ in walk.shots:
        name = base.split("_", 1)[1]
        if name not in names:
            names.append(name)
    by = {(b.split("_", 1)[1], l): "%s/%s.png" % (l, b) for b, l in walk.shots}
    lines = ["# CasualtyKit UI screenshots", "",
             "Generated by `scripts/ui_screenshots.py` on %s." % time.strftime("%Y-%m-%d %H:%M"), "",
             "| Screen | " + " | ".join(langs) + " |", "|---|" + "---|" * len(langs)]
    for name in names:
        cells = ['<img src="%s" width="320">' % by[(name, l)] if (name, l) in by else "-" for l in langs]
        lines.append("| %s | %s |" % (name, " | ".join(cells)))
    with open(os.path.join(out, "index.md"), "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(lines) + "\n")


def main():
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    ap.add_argument("--serial", default=os.environ.get("ANDROID_SERIAL", ""))
    ap.add_argument("--langs", default="en,zh-TW", help="comma-separated, from: " + ", ".join(LANG_DIRS))
    ap.add_argument("--out", default=os.path.join(ROOT, "build", "ui-screenshots"))
    ap.add_argument("--current", default="en", help="language the plugin shows when the script starts")
    a = ap.parse_args()
    langs = [l.strip() for l in a.langs.split(",") if l.strip()]
    for l in langs + [a.current]:
        if l not in LANG_DIRS:
            sys.exit("unknown language %s" % l)

    walk = Walk(Device(a.serial), a.out)
    walk.lang = a.current
    walk.locate_pane()
    current = a.current
    for lang in langs:
        if lang != current:
            walk.set_language(lang, current)
            current = lang
        walk.lang = lang
        print("capturing", lang)
        walk.run_language()
    if current != a.current:
        walk.set_language(a.current, current)
    write_index(a.out, walk, langs)
    print("wrote", os.path.join(a.out, "index.md"))


if __name__ == "__main__":
    main()
