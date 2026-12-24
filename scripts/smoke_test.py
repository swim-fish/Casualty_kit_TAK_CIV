#!/usr/bin/env python3
"""Smoke test of a debug build on one device: install, start, settings, DD1380 preview, memory, crashes.

    python scripts/smoke_test.py [--serial emulator-5554] [--apk FILE] [--out build/smoke]

Steps (docs/testing/android-test-plan.md, phase 2):
  1. the device runs ATAK's developer build, which is the one that loads a debug plugin
  2. install the APK (the newest debug build unless --apk is given) and start ATAK
  3. the plugin answers, and its installed version is the one of the APK
  4. the pane opens on the list, and Settings shows that version and build number
  5. a test card (CASKIT-SMOKE-...) opens; its DD1380 dialog draws both languages
  6. the bitmap memory is back near where it was once the dialog is closed
  7. the test card gets ten photos and shows them; closed again, the bitmap memory is back near where it was
  8. the test card is removed; every other stored card is byte for byte what it was
  9. ATAK did not crash or restart meanwhile

The test card is saved with "send false", and an emulator is put in airplane mode for the run (and set
back after it): ATAK's mesh would carry test cards to other devices on the network.

By default only an emulator is used. A phone or tablet has to be named with --serial and confirmed. There
the script never changes the airplane mode, accepts no notice and does not unlock the screen.

The crash log is read from the start of the run and never cleared. Only crashes of ATAK fail the test;
those of other apps, such as the emulator's keyboard, are listed.

Exit codes: 0 = passed, 1 = a check failed, 2 = the test could not be run.
"""
import argparse
import json
import os
import re
import shutil
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RES = os.path.join(ROOT, "app", "src", "main", "res")
APK_DIR = os.path.join(ROOT, "app", "build", "outputs", "apk", "civ", "debug")
ATAK = "com.atakmap.app.civ"
PLUGIN = "io.github.vipersq.casualtykit.atak"
ACTION = "io.github.vipersq.casualtykit.DEBUG"
TAG = "CasualtyKitDebug"
CARD = "CASKIT-SMOKE-0001"
DUMP = "/sdcard/ck_smoke.xml"
MB = 1024.0
# One decoded side of the form is 14.4 MB, so one left behind is well over this.
TOLERANCE_MB = 8.0
# One photo opened over the pane is 7.3 MB, the ten tiles together about 1 MB.
PHOTO_TOLERANCE_MB = 3.0


class Failed(Exception):
    """A check of the plugin failed."""


class CannotRun(Exception):
    """The device or the build is not ready for the test."""


def find_adb():
    exe = "adb.exe" if os.name == "nt" else "adb"
    for home in (os.environ.get("ANDROID_HOME"), os.environ.get("ANDROID_SDK_ROOT"),
                 os.path.join(os.environ.get("LOCALAPPDATA", ""), "Android", "Sdk")):
        if home and os.path.isfile(os.path.join(home, "platform-tools", exe)):
            return os.path.join(home, "platform-tools", exe)
    found = shutil.which("adb")
    if not found:
        raise CannotRun("adb was not found")
    return found


def strings(name):
    """The text of a string resource in every language of the plugin."""
    out = []
    for folder in ("values", "values-zh-rTW"):
        for el in ET.parse(os.path.join(RES, folder, "strings.xml")).getroot():
            if el.tag == "string" and el.get("name") == name:
                out.append(re.sub(r"\s+", " ", (el.text or "").replace("\\'", "'")).strip())
    if not out:
        raise CannotRun("no string resource " + name)
    return out


class Device:
    def __init__(self, adb, serial):
        self.adb_exe, self.serial = adb, serial
        self.env = dict(os.environ, MSYS_NO_PATHCONV="1")

    def adb(self, *args, binary=False, timeout=90):
        r = subprocess.run([self.adb_exe, "-s", self.serial, *args], capture_output=True, env=self.env, timeout=timeout)
        return r.stdout if binary else (r.stdout + r.stderr).decode("utf-8", "replace")

    def sh(self, command):
        return self.adb("shell", command)

    def debug(self, extras):
        self.sh("am broadcast -a %s %s" % (ACTION, extras))

    def pid(self):
        return self.sh("pidof " + ATAK).strip()

    def log(self, pattern, since):
        """This run's lines of the plugin's debug commands that match."""
        text = self.sh("logcat -d -v epoch -T %.3f -s %s:*" % (since, TAG))
        return [l for l in text.splitlines() if re.search(pattern, l)]

    def now(self):
        return float(self.sh("date +%s.%N").strip()[:14])

    def nodes(self):
        """Every node on screen: (text, bounds, scrollable)."""
        for _ in range(6):
            raw = self.adb("exec-out", "rm -f %s; uiautomator dump %s >/dev/null 2>&1; cat %s" % (DUMP, DUMP, DUMP), binary=True)
            if raw.startswith(b"<?xml"):
                out = []
                for n in ET.fromstring(raw).iter("node"):
                    text = re.sub(r"\s+", " ", n.get("text") or "").strip()
                    out.append((text, tuple(map(int, re.findall(r"\d+", n.get("bounds")))), n.get("scrollable") == "true"))
                return out
            time.sleep(0.7)
        raise CannotRun("uiautomator gives no screen")

    def tap(self, b):
        self.sh("input tap %d %d" % ((b[0] + b[2]) // 2, (b[1] + b[3]) // 2))
        time.sleep(0.8)

    def picture(self, path):
        with open(path, "wb") as f:
            f.write(self.adb("exec-out", "screencap", "-p", binary=True))


def match(nodes, texts):
    """Bounds of the first node with one of these texts; a regular expression when it starts with ^."""
    for text, b, _ in nodes:
        for t in texts:
            if (re.search(t, text) if t.startswith("^") else text == t) and b[2] > b[0] and b[3] > b[1]:
                return b
    return None


class Smoke:
    def __init__(self, dev, apk, version, out):
        self.dev, self.apk, self.version, self.out = dev, apk, version, out
        self.emulator = dev.serial.startswith("emulator-")
        self.t0 = time.time()

    def say(self, text):
        print("[%5.1f s] %s" % (time.time() - self.t0, text), flush=True)

    def nodes(self):
        """What is on screen; on an emulator, notices that another app stopped are closed first."""
        for _ in range(4):
            nodes = self.dev.nodes()
            notice = [t for t, _, _ in nodes if re.search(r" (keeps stopping|has stopped|isn't responding)$", t.replace("\u2019", "'"))]
            close = match(nodes, ["Close app"])
            if not (notice and close) or notice[0].startswith("ATAK") or not self.emulator:
                break
            self.dev.tap(close)
        return nodes

    def wait(self, what, texts, seconds=12):
        end = time.time() + seconds
        while True:
            nodes = self.nodes()
            b = match(nodes, texts)
            if b:
                return b
            if time.time() > end:
                raise Failed("%s: none of %s on screen; there is: %s" % (what, texts, " | ".join(t for t, _, _ in nodes if t)[:400]))
            time.sleep(0.5)

    def seek(self, what, texts):
        """
        Finds a button near the end of a scrolling area, the rightmost area first: down to the end in
        flings, then back up in steps, until the button is well inside the area.
        """
        nodes = self.nodes()
        areas = sorted({b for _, b, s in nodes if s and b[3] - b[1] > 200}, key=lambda b: -b[0])
        b = match(nodes, texts)
        if b and not any(a[0] < b[2] and b[0] < a[2] and a[1] < b[3] and b[1] < a[3] for a in areas):
            return b  # everything fits, so nothing scrolls there
        for a in areas:
            x, top, h = a[0] + 24, a[1], a[3] - a[1]
            low, high = top + int(h * .85), top + int(h * .25)
            fling = "; ".join(["input swipe %d %d %d %d 90" % (x, low, x, high)] * 5)
            step = "input swipe %d %d %d %d 500" % (x, high, x, high + int(h * .4))
            for turn, most in ((fling, 12), (step, 8)):
                before = None
                for _ in range(most):
                    nodes = self.nodes()
                    b = match(nodes, texts)
                    if b and b[1] >= a[1] and b[3] <= a[3]:
                        return b
                    shown = [(t, r) for t, r, _ in nodes if t]
                    if shown == before:
                        break
                    before = shown
                    self.dev.sh(turn)
                    time.sleep(0.8)
        raise Failed("%s: none of %s after scrolling" % (what, texts))

    def cards(self):
        """The stored cards: uid and hash of the event, as the plugin logs them."""
        since = self.dev.now()
        self.dev.debug("--es op dump")
        for _ in range(3):
            time.sleep(0.6)
            lines = self.dev.log("stored ", since)
            if any("stored cards: " in l for l in lines):
                rows = (re.search(r"stored (\S+) \S+ ([0-9a-f]{64})", l) for l in lines)
                return {m.group(1): m.group(2) for m in rows if m}
        return None

    def bitmaps(self):
        """MB in bitmaps, or None on an Android version whose meminfo does not say."""
        m = re.search(r"Bitmap \(malloced\):\s+\d+\s+(\d+)", self.dev.sh("dumpsys meminfo " + ATAK))
        return int(m.group(1)) / MB if m else None

    # ------------------------------------------------------------------ steps

    def check_device(self):
        d = self.dev
        info = d.sh("dumpsys package " + ATAK)
        m = re.search(r"versionName=(\S+)", info)
        if not m:
            raise CannotRun("ATAK-CIV is not installed; install atak.apk of the SDK")
        if "DEBUGGABLE" not in info:
            raise CannotRun("ATAK is not the developer build of the SDK, so a debug plugin does not load")
        if "isKeyguardShowing=true" in d.sh("dumpsys window"):
            raise CannotRun("the screen is locked")
        self.say("device %s, Android %s, ATAK %s" % (d.serial, d.sh("getprop ro.build.version.release").strip(), m.group(1)))

    def start(self):
        d = self.dev
        d.sh("am force-stop " + ATAK)
        said = d.adb("install", "-r", self.apk, timeout=180)
        if "Success" not in said:
            raise Failed("install: " + said.strip()[-300:])
        self.begin = d.now()
        d.sh("am start -n %s/com.atakmap.app.ATAKActivity" % ATAK)
        end, asked = time.time() + 150, time.time()
        self.before = None
        while self.before is None:
            if time.time() > end:
                raise Failed("the plugin did not answer within 150 s of starting ATAK")
            # ATAK remembers a plugin that was unloaded or removed while it ran, and leaves it out.
            if re.search(re.escape(PLUGIN) + r".*will NOT load", d.sh("logcat -d -v epoch -T %.3f -s AtakPluginRegistry:*" % self.begin)):
                raise CannotRun("CasualtyKit is turned off in ATAK's plugin list; load it there once")
            time.sleep(2)
            self.before = self.cards()
            if self.before is None and time.time() > asked + 12:
                asked = time.time()
                self.answer_atak()
        self.pid = d.pid()
        # The markers are put back after the cards are loaded; the pane opens once the map is there.
        time.sleep(6)
        info = d.sh("dumpsys package " + PLUGIN)
        name, code = re.search(r"versionName=(.+)", info).group(1).strip(), int(re.search(r"versionCode=(\d+)", info).group(1))
        if (name, code) != self.version:
            raise Failed("installed is %s (%d), the APK is %s (%d)" % ((name, code) + self.version))
        self.say("plugin %s build %d is loaded, %d stored cards" % (name, code, len(self.before)))
        if CARD in self.before:
            d.debug("--es op forget --es uid " + CARD)
            time.sleep(1)
            self.before = self.cards()

    def answer_atak(self):
        """ATAK stopped while it was starting asks at the next start whether to load the plugins."""
        nodes = self.nodes()
        if match(nodes, ["Load Plugins?"]):
            if not self.emulator:
                raise CannotRun("ATAK asks whether to load the plugins; answer it on the device first")
            self.say("ATAK asks whether to load the plugins after an unclean exit: yes")
            self.dev.tap(match(nodes, ["Load Plugins"]))

    def settings(self):
        d = self.dev
        d.debug("--es op showpane")
        self.wait("the list", strings("add_at_map_centre"), 20)
        d.tap(self.seek("the Settings button", strings("settings")))
        name, code = self.version
        texts = [t.replace("%1$s", name).replace("%2$d", str(code)) for t in strings("settings_version")]
        self.wait("the version in Settings", texts)
        d.picture(os.path.join(self.out, "settings.png"))
        self.say("Settings shows the version and the build number")

    def dd1380(self):
        d = self.dev
        d.debug("--es op new --es uid %s --es name TEST-SMOKE --es precedence ROUTINE --ez send false" % CARD)
        time.sleep(1.5)
        d.debug("--es op showpane --es uid " + CARD)
        self.wait("the test card", ["TEST-SMOKE"])
        button = self.seek("the DD1380 button", strings("dd1380_export"))
        base = self.bitmaps()
        d.tap(button)
        title = ["^" + re.escape(t.replace("%1$s", "")).rstrip("\\ ") for t in strings("dd1380_title_card")]
        try:
            self.wait("the DD1380 dialog", title, 6)
        except Failed:
            if not match(self.nodes(), strings("dd1380_notice")):
                raise
            if not self.emulator:
                raise CannotRun("the DD1380 privacy notice is showing; read and accept it on the device first")
            d.tap(self.wait("the notice", strings("ok")))
            self.wait("the DD1380 dialog", title)
        time.sleep(2)
        nodes = self.nodes()
        langs = [match(nodes, strings(n)) for n in ("dd1380_lang_en", "dd1380_lang_zh")]
        cancel = match(nodes, strings("cancel"))
        if not all(langs) or not cancel:
            raise Failed("the DD1380 dialog has no language choice or no Cancel")
        most = self.bitmaps()
        for _ in range(2):
            for b in langs:
                d.tap(b)
                time.sleep(1)
                if most is not None:
                    most = max(most, self.bitmaps())
        d.picture(os.path.join(self.out, "dd1380.png"))
        d.tap(cancel)
        time.sleep(2)
        if match(self.nodes(), title):
            raise Failed("the DD1380 dialog did not close")
        if base is None:
            self.say("NOTE: this Android version does not report bitmap memory; that check was left out")
            return
        # A preview still being drawn when the dialog closed gives its images back when it is done.
        end = time.time() + 10
        after = self.bitmaps()
        while after - base > TOLERANCE_MB and time.time() < end:
            time.sleep(1)
            after = self.bitmaps()
        said = "bitmaps %.1f MB before the dialog, at most %.1f MB in it, %.1f MB after it" % (base, most, after)
        if most - base < 10:
            raise Failed("no preview was drawn: " + said)
        if after - base > TOLERANCE_MB:
            raise Failed("memory is not given back: " + said)
        self.say(said)

    def photos(self):
        """The test card is open, without photos."""
        d = self.dev
        base = self.bitmaps()
        d.debug("--es op attmany --es uid %s --ei n 10" % CARD)
        end = time.time() + 30
        while "attmany %s saved 10" % CARD not in d.sh("logcat -d -v epoch -T %.3f -s CasualtyKitProbe:*" % self.begin):
            if time.time() > end:
                raise Failed("ten photos were not made within 30 s")
            time.sleep(1)
        d.debug("--es op showpane --es uid " + CARD)
        full = [re.sub(r"%\d\$d", "10", t) for t in strings("photo_count")]
        self.seek("the ten photos", ["^" + re.escape(t) for t in full])
        time.sleep(1)
        tiles = self.bitmaps()
        # The photos are above the count, so they can be just out of view.
        d.tap(self.seek("the first photo", ["TEST PHOTO 1"]))
        close = self.wait("the photo over the pane", strings("photo_close"))
        time.sleep(1)
        most = self.bitmaps()
        d.picture(os.path.join(self.out, "photo.png"))
        d.tap(close)
        d.picture(os.path.join(self.out, "photos.png"))
        # The button back is at the top of the card.
        area = max((b for _, b, sc in self.nodes() if sc), key=lambda b: (b[3] - b[1], b[0]))
        x, top, h = area[0] + 24, area[1], area[3] - area[1]
        d.sh("; ".join(["input swipe %d %d %d %d 90" % (x, top + int(h * .25), x, top + int(h * .85))] * 8))
        time.sleep(1)
        d.tap(self.wait("the button back", strings("back") + strings("close_detail")))
        self.wait("the list", strings("add_at_map_centre"))
        if base is None:
            return
        end = time.time() + 10
        after = self.bitmaps()
        while after - base > PHOTO_TOLERANCE_MB and time.time() < end:
            time.sleep(1)
            after = self.bitmaps()
        said = "bitmaps %.1f MB without photos, %.1f MB with ten, %.1f MB with one opened, %.1f MB with the card closed" % (base, tiles, most, after)
        if most - tiles < 5 or tiles - base < 0.3:
            raise Failed("the photos were not shown: " + said)
        if after - base > PHOTO_TOLERANCE_MB:
            raise Failed("memory is not given back: " + said)
        self.say(said)

    def clean(self):
        self.dev.debug("--es op forgetprefix --es uid CASKIT-SMOKE-")
        time.sleep(1.5)
        after = self.cards()
        if after is None:
            raise Failed("the plugin no longer answers")
        if after != self.before:
            changed = sorted(set(after.items()) ^ set(self.before.items()))
            raise Failed("stored cards differ from before the test: %d row(s)" % len(changed))
        self.say("test card removed, the %d other stored cards are unchanged" % len(after))

    def crashes(self):
        text = self.dev.sh("logcat -b crash -d -v epoch -T %.3f" % self.begin)
        who = re.findall(r"Process: ([\w.:]+)", text) + re.findall(r">>> ([\w.:]+) <<<", text)
        others = sorted(set(w for w in who if not w.startswith(ATAK)))
        if others:
            self.say("NOTE: other apps crashed meanwhile: " + ", ".join("%s (%d)" % (w, who.count(w)) for w in others))
        if any(w.startswith(ATAK) for w in who):
            with open(os.path.join(self.out, "crash.txt"), "w", encoding="utf-8") as f:
                f.write(text)
            raise Failed("ATAK crashed; see crash.txt")
        if self.dev.pid() != self.pid:
            raise Failed("ATAK was restarted during the test")
        self.say("ATAK did not crash")

    def run(self):
        d = self.dev
        self.check_device()
        air = d.sh("settings get global airplane_mode_on").strip()
        self.before = None
        try:
            if self.emulator and air != "1":
                d.sh("cmd connectivity airplane-mode enable")
            self.start()
            try:
                self.settings()
                self.dd1380()
                self.photos()
            except Failed:
                d.picture(os.path.join(self.out, "failed.png"))
                raise
            finally:
                self.clean()
            self.crashes()
        finally:
            d.sh("rm -f " + DUMP)
            if self.emulator and air != "1":
                d.sh("cmd connectivity airplane-mode disable")


def pick_serial(adb, wanted):
    text = subprocess.run([adb, "devices"], capture_output=True).stdout.decode()
    ready = re.findall(r"^(\S+)\tdevice\s*$", text, re.M)
    if wanted:
        if wanted not in ready:
            raise CannotRun("%s is not connected" % wanted)
        return wanted
    emulators = [s for s in ready if s.startswith("emulator-")]
    if len(emulators) != 1:
        raise CannotRun("%d emulators are running; start one, or name a device with --serial" % len(emulators))
    return emulators[0]


def main():
    ap = argparse.ArgumentParser(description="Smoke test of a debug build on one device.")
    ap.add_argument("--serial", help="device to use; needed for a phone or tablet")
    ap.add_argument("--apk", help="debug APK; the newest build unless given")
    ap.add_argument("--out", default=os.path.join(ROOT, "build", "smoke"), help="where screenshots go")
    ap.add_argument("--yes", action="store_true", help="do not ask before using a phone or tablet")
    a = ap.parse_args()
    try:
        with open(os.path.join(APK_DIR, "output-metadata.json"), encoding="utf-8") as f:
            built = json.load(f)["elements"][0]
        apk = a.apk or os.path.join(APK_DIR, built["outputFile"])
        if not os.path.isfile(apk):
            raise CannotRun("no APK at " + apk)
        if a.apk and os.path.basename(a.apk) != built["outputFile"]:
            raise CannotRun("--apk is not the build described by output-metadata.json")
        adb = find_adb()
        serial = pick_serial(adb, a.serial)
        if not serial.startswith("emulator-") and not a.yes:
            print("%s is not an emulator. ATAK on it will be stopped and the plugin replaced." % serial)
            if input("Type the serial to go on: ").strip() != serial:
                raise CannotRun("not confirmed")
        out = os.path.join(a.out, serial)
        os.makedirs(out, exist_ok=True)
        for old in ("failed.png", "crash.txt"):
            if os.path.exists(os.path.join(out, old)):
                os.remove(os.path.join(out, old))
        Smoke(Device(adb, serial), apk, (built["versionName"], built["versionCode"]), out).run()
    except Failed as e:
        print("FAILED: %s" % e)
        return 1
    except (CannotRun, OSError, subprocess.TimeoutExpired) as e:
        print("CANNOT RUN: %s" % e)
        return 2
    print("PASSED")
    return 0


if __name__ == "__main__":
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    sys.exit(main())
