#!/usr/bin/env python3
"""Copy the user-manual screenshots into docs/user_manual/img and place their callouts.

The screenshots come from a capture run on an emulator (see build/manual-shots/index.md):
for every shot there is a cropped png and a uiautomator dump (.xml) of the same moment,
in an English (en) and a Chinese (zh-TW) folder. This script takes the shots the manuals
use, shrinks them to keep the APK small, and writes docs/user_manual/img/<lang>/marks.json
with the position of every numbered callout ("marks") and tap ring ("taps") as fractions
of the image, found by the text of the UI element in the dump. The manuals read that file,
so a reshoot only needs this script run again.

Images are written as <shot>.jpg next to marks.json, and the version each one was captured from
is recorded in figures.json (see manual-figure-versions.py, which lists the figures to retake).

The tablet shots (two columns, full screen) come from a separate capture on a 2800x1752
tablet, in build/manual-shots-tablet/<en|zh-TW>/<shot>.png and .xml, cut by TABLET_CROPS or, if that folder has one,
by the crops of its own index.md.
Either capture can be missing: the entries of shots not found are kept from marks.json.

Usage:
  python scripts/manual-figures.py [--shots build/manual-shots] [--tablet-shots build/manual-shots-tablet]

Needs Pillow.
"""
import argparse
import importlib.util
import json
import os
import re
import sys
import xml.etree.ElementTree as ET

from PIL import Image

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "docs", "user_manual", "img")
LANGS = {"en": "en", "zh": "zh-TW"}  # manual language -> capture folder
PANE = (1238, 204, 1102, 810)  # crop of the plugin pane on the 2340x1080 screen

# Anchors: where on the element a callout goes.
#   L  just left of the element, vertically centred
#   TL inside the top-left corner
#   R  inside the right end, vertically centred
#   C  centre
#   T  above the element, at its left end
ANCHOR_PX = 20

# shot -> list of items
#   ("m", n, locator, anchor[, occurrence])  numbered callout n
#   ("t", locator, anchor[, occurrence])     frame round the element to tap (anchor unused)
# locator: a regex matched against the whole text of a dump node (both languages),
#   ("px", x, y) in screen pixels, or a dict {"en": ..., "zh": ...} of either.
UI = {
    "01_list_1": [
        ("m", 1, r"CASUALTIES|傷患", "L"),
        ("m", 2, r"EXERCISE 1", "TL", 0),
        ("m", 3, r"MAP|地圖", "TL"),
        ("m", 4, r"FILTER|篩選", "TL"),
        ("m", 5, r"A  1", "TL"),
        ("m", 6, r"\+ AT MY POSITION|\+ 在我的位置", "TL"),
        ("m", 7, r"\+ AT MAP CENTRE|\+ 在地圖中心", "TL"),
        ("m", 8, r"9-LINE MEDEVAC REQUEST|9-Line 醫療後送請求", "TL"),
        ("m", 9, r"REQUESTS \(9\)|後送請求（9）", "TL"),
        ("m", 10, r"EXERCISE 1", "TL", 1),
    ],
    "01_list_4": [
        ("m", 1, r"C", "TL"),
        ("m", 2, r"HK4402   HUANG, K\.", "L"),
        ("m", 3, r"PRIORITY .*|優先 .*", "L"),
        ("m", 4, r"HR 94 .*", "L"),
        ("m", 5, r"Injured .*|受傷已 .*", "L", 1),
        ("m", 6, r"1 injury|1 處傷勢", "R", 0),
        ("m", 7, r"TO CONFIRM.*|待確認.*", "L"),
        ("m", 8, r"Handed over to .*|已交接給 .*", "L"),
    ],
    "01c_list_drafts": [
        ("m", 1, r"\d+ cards? being edited.*|編輯中 \d+ 張.*", "TL"),
        ("m", 2, r"EDITING|編輯中", "L"),
        ("m", 3, r"NEW, NOT SAVED|新卡，尚未儲存", "L"),
    ],
    "04c_card_editing": [
        ("m", 1, r"Discard edits|放棄編輯", "TL"),
        ("m", 2, r"‹ Keep draft, go back|‹ 暫存返回", "TL"),
        ("m", 3, r"Draft from .*|.* 的暫存，尚未儲存", "L"),
    ],
    "04_card_top_1": [
        ("m", 1, r"‹ BACK|‹ 返回", "TL"),
        ("m", 2, r"TCCC CARD .*|TCCC 傷患卡 .*", "L"),
        ("m", 3, r"51R.*", "L"),
        ("m", 4, r"Last edited .*|最後修改.*", "L"),
        ("m", 5, r"Card|卡片", "TL"),
        ("m", 6, r"Timeline|時間軸", "TL"),
    ],
    "04_card_top_2": [
        ("m", 1, r"WD1128", "TL"),
        ("m", 2, r"Sex: .*|性別：.*", "TL"),
        ("m", 3, r"WANG, D\.", "TL"),
        ("m", 4, r"1PLT A CO", "TL"),
        ("m", 5, r"Allergies|過敏史", "TL"),
        ("m", 6, r"O\+", "TL"),
        ("m", 7, r"Incident: .*|事故：.*", "L"),
        ("m", 8, r"Precedence: .*|後送優先等級：.*", "TL"),
        ("m", 9, r"Type: .*|運送方式：.*", "TL"),
    ],
    "04b_blood_menu": [
        ("m", 1, r"O\+", "TL"),
        ("m", 2, r"For anything else.*|其他內容.*", "L"),
        ("m", 3, r"Clear|清除", "TL"),
    ],
    "05_card_injuries_1": [
        ("m", 1, r"All injuries|全部傷勢", "TL"),
        ("m", 2, r"Burns|燒燙傷", "TL"),
        ("m", 3, r"Tap the body .*|點選人體圖.*", "L"),
        ("m", 4, ("px", 1580, 760), "C"),
        ("m", 5, ("px", 1990, 760), "C"),
    ],
    "06_card_burns_1": [
        ("m", 1, r"Burns|燒燙傷", "TL"),
        ("m", 2, r"Depth|深度", "L"),
        ("m", 3, r"Menu|選單", "TL"),
        ("m", 4, r"Area|範圍", "L"),
        ("m", 5, r"Tap a region .*|點部位.*", "L"),
    ],
    # The figures are drawn, not text: placed by eye, for a capture scrolled so that FRONT and BACK
    # are centred at y = 258. Partial thickness chest, abdomen, upper back (1/2) and lower back
    # (2%), full thickness left arm.
    "06_card_burns_2": [
        ("m", 1, ("px", 1450, 604), "C"),
        ("m", 2, ("px", 1668, 604), "C"),
        ("m", 3, ("px", 1976, 572), "C"),
        ("m", 4, ("px", 1976, 668), "C"),
    ],
    "06b_burn_menu": [
        ("m", 1, r"Burn: .*|燒燙傷：.*", "L"),
        ("m", 2, r"Whole|整區", "TL"),
        ("m", 3, r"2", "L"),
        ("m", 4, r"Depth \(optional\)|深度（可不填）", "L"),
        ("m", 5, r"Remove|移除", "TL"),
    ],
    "07_vitals_treatments_1": [
        ("m", 1, r"Dec 19, 19:41|12月19日 19:41", "L"),
        ("m", 2, r"HR 124 BP .*", "R"),
        ("m", 3, r"ALERT HR high 124|警示 HR high 124", "L"),
        ("m", 4, r"X", "R", 1),
        ("m", 5, r"Tap a time to change it\.|點時間可修改。", "L"),
        ("m", 6, r"\+ VITALS|\+ 生命徵象", "TL"),
    ],
    "07_vitals_treatments_2": [
        ("m", 1, r"Time of new treatments: .*|新增處置的時間：.*", "L"),
        ("m", 2, r"Time…|時間…", "TL"),
        ("m", 3, r"TOURNIQUET|止血帶", "TL"),
        ("m", 4, r"Dec 19, 19:39|12月19日 19:39", "L"),
        ("m", 5, r"Tourniquet on .*|止血帶已使用 .*", "L"),
    ],
    "08_card_buttons": [
        ("m", 1, r"SAVE \+ SEND|儲存並送出", "TL"),
        ("m", 2, r"SAVE ONLY|只儲存", "TL"),
        ("m", 3, r"MIST REPORT|MIST 報告", "TL"),
        ("m", 4, r"SHOW ON MAP|在地圖上顯示", "TL"),
        ("m", 5, r"Export DD1380…|匯出 DD1380…", "TL"),
        ("m", 6, r"WITHDRAW CARD|撤回傷患卡", "TL"),
    ],
    "09_time_picker": [
        ("m", 1, r"\d+ h \d+ min ago|.*分鐘前", "R"),
        ("m", 2, r"NOW|現在", "TL"),
        ("m", 3, r"Today .*|今天 .*", "TL"),
        ("m", 4, r"19", "TL"),
        ("m", 5, r"40", "TL"),
        ("m", 6, r"OK|確定", "TL"),
    ],
    "10_timeline_3": [
        # The first row that shows the time since injury.
        ("m", 1, r"\w+ \d+, \d+:\d+   \d+ min after injury|\d+月\d+日 \d+:\d+   受傷後 \d+ 分鐘", "L", 0),
        ("m", 2, r"Vitals .*|生命徵象 .*", "L"),
        ("m", 3, r"· LAMPO", "L", 0),
        ("m", 4, ("px", 1316, 440), "C"),
    ],
    "11_handover_1": [
        ("m", 1, r"Handed over to .*|已交接給 .*", "L"),
        ("m", 2, r"MEDIC-2.*", "L"),
        ("m", 3, r"Hand over to another team|交接給其他單位", "TL"),
    ],
    "12_conflict_1": [
        ("m", 1, r"To confirm: .*|待確認：.*", "L"),
        ("m", 2, r"Blood type|血型", "L", 0),
        ("m", 3, r"MEDIC-3.*B-", "R"),
        ("m", 4, r"MEDIC-2.*A-", "R"),
    ],
    "13_card_updated_bar": [
        ("m", 1, r"This card was updated\.|這張卡有新的更新。", "L"),
        ("m", 2, r"Reload .*|重新載入.*", "TL"),
    ],
    "16_requests_1": [
        ("m", 1, r"SIM\.STOCK1", "L"),
        ("m", 2, r"CASEVAC", "T"),
        ("m", 3, r"CasualtyKit", "T", 0),
        ("m", 4, r"Line 3: .*|第 3 行：.*", "L", 0),
        ("m", 5, r"Updated .*|.*前更新", "L", 0),
    ],
    "17_overview_1": [
        ("m", 1, r"Incidents: .*|\d+ 個事故 .*", "L"),
        ("m", 2, r"ALL INCIDENTS|全部事故", "L"),
        ("m", 3, r"A  2", "TL"),
        ("m", 4, r"ACTIVE|現場處置中", "L"),
    ],
    "18_settings_1": [
        ("m", 1, r"Version .*|版本 .*", "R"),
        ("m", 2, r"Language: .*|語言：.*", "TL"),
        ("m", 3, r"Changes the screens .*|只切換.*", "L"),
        ("m", 4, r"Time display: .*|時間顯示：.*", "TL"),
    ],
    "21_settings_data_1": [
        ("m", 1, r"Remove all drafts .*|移除所有暫存.*", "TL"),
        ("m", 2, r"Remove all cards .*|移除全部傷患卡.*", "TL"),
        ("m", 3, r"Remove all card data|完整移除傷患卡資料", "TL"),
    ],
}

FLOW = {
    "flow1-1_list": [("t", r"\+ AT MY POSITION|\+ 在我的位置", "C")],
    "flow1-2_new_card_empty": [("t", r"Battle roster no\..*|戰鬥名冊編號.*", "C")],
    "flow1-4_roster_name_filled": [("t", r"Precedence: .*|後送優先等級：.*", "C")],
    "flow1-5_precedence_picker": [("t", r"A  URGENT|A  緊急", "C")],
    "flow1-7_injury_type_chooser": [("t", r"GSW|槍傷", "C")],
    "flow1-8_injury_marked": [],
    "flow1-10_vitals_dialog_filled": [("t", r"Add|新增", "C")],
    "flow1-11_vitals_added": [],
    "flow1-12_treatments_quick_add": [("t", r"TOURNIQUET|止血帶", "C")],
    "flow1-13_tourniquet_site": [("t", r"L arm|左臂", "C")],
    "flow1-14_tourniquet_added": [],
    "flow1-15_save_send_button": [("t", r"SAVE \+ SEND|儲存並送出", "C")],
    "flow1-17_list_new_row": [("t", r"RC9001   CHANG, R\.", "C")],
    "flow2-1_list": [("t", r"9-LINE MEDEVAC REQUEST|9-Line 醫療後送請求", "C")],
    "flow2-3_casualties_ticked_1": [("t", r"WD1128 .*", "C")],
    "flow2-4_lines_filled_1": [],
    "flow2-4_lines_filled_2": [],
    "flow2-4_lines_filled_4": [("t", r"REVIEW AND SEND|檢查並送出", "C")],
    "flow2-5_review_preview": [("t", r"SEND|送出", "C")],
    "flow3-1_card_handover_section": [("t", r"Hand over to another team|交接給其他單位", "C")],
    "flow3-2_handover_dialog": [("t", r"Choose ▼|選擇 ▼", "C", 0)],
    "flow3-3_choose_team": [("t", r"AMB 3", "C")],
    "flow3-4_choose_place": [("t", r"CCP NORTH", "C")],
    "flow3-5_team_and_place_filled": [("t", r"Add|新增", "C")],
    "flow4-1_card_buttons": [("t", r"Export DD1380…|匯出 DD1380…", "C")],
    "flow4-2_notice": [("t", r"OK|確定", "C")],
    "flow4-3_export_dialog": [],
    "flow4-4_options_set": [("t", r"Export|匯出", "C")],
    "flow4-5_saved": [("t", r"Open|開啟", "C")],
    "flow5-1_vitals_rows": [("t", {"en": r"Dec 19, 19:41", "zh": r"12月19日 19:44"}, "C")],
    "flow5-2_time_picker": [("t", {"en": r"40", "zh": r"43"}, "C")],
    "flow5-3_time_changed": [("t", r"OK|確定", "C")],
    "flow5-4_corrected_row": [],
    "flow5-6_corrected_row_after_save": [("t", r"Time corrected from Dec 19, 19:41.*|時間已更正.*", "C")],
    "flow6-1_settings_share": [("t", r"Export…|匯出…", "C")],
    "flow6-2_export_dialog": [("t", r"Save \.pref|存成 \.pref", "C")],
    "flow7-1_conflict_buttons": [("t", r"MEDIC-3.*B-", "C")],
    "flow7-2_value_tapped": [("t", r"Chosen|已選擇", "C")],
    "flow7-4_list_resolved": [("t", r"HK4402   HUANG, K\.", "C")],
}

# Tablet shots: shot -> items as in UI, cut from the 2800x1752 landscape screen by TABLET_CROPS
# (x, y, w, h): below the status bar and the ATAK toolbar, above the navigation bar.
TABLET = {
    "tab1_half_pane": [("m", 1, r"Full screen|全畫面", "TL")],
    # The photos of a card, in the half pane: one saved, one in the draft, one on another device.
    "07c_card_photos": [
        ("m", 1, {"en": ("px", 1342, 506), "zh": ("px", 1342, 530)}, "C"),
        ("m", 2, {"en": ("px", 1750, 506), "zh": ("px", 1750, 530)}, "C"),
        ("m", 3, r"Not on this device.*|此裝置沒有這張照片.*", "TL"),
        ("m", 4, r"Take photo|拍照", "TL"),
        ("m", 5, r"Choose photo|選擇照片", "TL"),
        ("m", 6, r"Send photos|傳送照片", "TL"),
    ],
    "tab2_full_list": [
        ("m", 1, r"Exit full screen|離開全畫面", "TL"),
        # The hint's view fills the column, so the callout is placed just left of its text.
        ("m", 2, {"en": ("px", 1720, 945), "zh": ("px", 1790, 945)}, "C"),
    ],
    "tab3_full_card": [
        ("m", 1, r"TW1187 +LIN, Y\.", "TL"),
        ("m", 2, r"Close|關閉", "TL"),
        ("m", 3, r"EVACUATION|後送", "L"),
        ("m", 4, r"MECHANISM OF INJURY|受傷機轉", "L"),
    ],
    "tab5_full_card_bottom": [
        ("m", 1, r"NOTES|備註", "L"),
        ("m", 2, r"SAVE \+ SEND|儲存並送出", "TL"),
    ],
    "tab4_draft_kept": [
        ("m", 1, r"TW1187 +LIN, Y\.", "TL"),
        ("m", 2, r"EDITING|編輯中", "L"),
        ("m", 3, r"\d+ cards? being edited.*|編輯中 \d+ 張.*", "TL"),
    ],
}
TABLET_FULL = (0, 170, 2800, 1550)
TABLET_CROPS = {name: TABLET_FULL for name in TABLET}
TABLET_CROPS["tab1_half_pane"] = (1404, 170, 1396, 1550)  # the pane only, not the map beside it
TABLET_CROPS["07c_card_photos"] = (1300, 408, 1240, 668)  # the photos section, on a 2560x1600 tablet
TABLET_WIDTH = 1100  # px of a tablet image

# Map shot: the English capture serves both manuals (the cut shows no plugin text, and
# the zh-TW capture has tiles still loading). It is cut to the map (png pixels of the
# 2204x948 capture), with callouts on markers placed by eye (png pixels).
MAP_SOURCE = "en"
MAP_CROP = (130, 30, 870, 650)
MAP_MARKS = [(600, 500, 1), (410, 222, 2), (250, 548, 3), (770, 85, 4), (740, 320, 5)]

# 03b_marker_menu, the radial menu of a casualty marker, has no capture here: it was taken on a
# phone from a test card placed in Taipei, cut to the ring and saved to both img folders by hand,
# with its callouts written into marks.json. This script leaves the image and its entry alone.
# 16b_request_menu, the radial menu of a 9-line marker, was made the same way from a test request
# placed on the phone's map only (debug op "request"), and is left alone too.
#
# The version callout of 18_settings_1 was moved by hand in marks.json to just after
# its text; do that again after a new capture.
#
# tab3_full_card and tab4_draft_kept are from the phone emulator set to a tablet screen
# (adb shell wm size 1752x2800, wm density 240, wm user-rotation lock 1, then restart ATAK).

# Images are JPEG: the PDF keeps a JPEG as it is, while a PNG is stored decoded (several
# times larger), and the manuals ship inside the APK.
UI_WIDTH = 760    # px of a UI-page image
FLOW_WIDTH = 520  # px of a workflow-step image
QUALITY = 76


def crops(shots):
    """shot -> {capture lang -> (x, y, w, h)} from the capture index."""
    out = {}
    with open(os.path.join(shots, "index.md"), encoding="utf-8") as f:
        for line in f:
            cells = [c.strip() for c in line.split("|")]
            if len(cells) < 6 or not re.match(r"^(\d\d[a-z]?_|flow|tab\d)", cells[1]):
                continue
            name, crop = cells[1], cells[4]
            per = {}
            if "<br>" in crop:
                for part in crop.split("<br>"):
                    lang, nums = part.split(":", 1)
                    per[lang.strip()] = tuple(int(n) for n in nums.split(","))
            else:
                nums = tuple(int(n) for n in crop.split(","))
                per = {"en": nums, "zh-TW": nums}
            out[name] = per
    return out


def nodes(path):
    result = []
    for n in ET.parse(path).getroot().iter("node"):
        text = n.get("text") or ""
        if not text.strip():
            continue
        x1, y1, x2, y2 = map(int, re.findall(r"\d+", n.get("bounds")))
        result.append((text, (x1, y1, x2, y2)))
    return result


def bounds(item_loc, occ, lang, dump, crop):
    """The element's rectangle, clipped to the crop and padded, as fractions of the image."""
    pattern = item_loc[lang] if isinstance(item_loc, dict) else item_loc
    cx, cy, cw, ch = crop
    hits = [b for t, b in dump
            if re.fullmatch(pattern, t, re.S)
            and b[2] > cx and b[0] < cx + cw and b[3] > cy and b[1] < cy + ch]
    if len(hits) <= occ:
        raise LookupError(f"no node {pattern!r} #{occ}")
    x1, y1, x2, y2 = hits[occ]
    pad = 6
    x1, y1 = max(x1 - pad, cx), max(y1 - pad, cy)
    x2, y2 = min(x2 + pad, cx + cw), min(y2 + pad, cy + ch)
    return [round((x1 - cx) / cw, 4), round((y1 - cy) / ch, 4),
            round((x2 - cx) / cw, 4), round((y2 - cy) / ch, 4)]


def locate(item_loc, anchor, occ, lang, dump, crop):
    if isinstance(item_loc, dict):
        item_loc = item_loc[lang]
    if isinstance(item_loc, tuple) and item_loc[0] == "px":
        sx, sy = item_loc[1], item_loc[2]
    else:
        pattern = item_loc
        cx, cy, cw, ch = crop
        hits = [b for t, b in dump
                if re.fullmatch(pattern, t, re.S)
                and b[2] > cx and b[0] < cx + cw and b[3] > cy and b[1] < cy + ch]
        if len(hits) <= occ:
            raise LookupError(f"no node {pattern!r} #{occ}")
        x1, y1, x2, y2 = hits[occ]
        y1, y2 = max(y1, cy), min(y2, cy + ch)
        ym, xm = (y1 + y2) / 2, (x1 + x2) / 2
        sx, sy = {
            "L": (x1 - ANCHOR_PX, ym),
            "TL": (x1 + ANCHOR_PX, y1 + ANCHOR_PX),
            "R": (x2 - ANCHOR_PX, ym),
            "C": (xm, ym),
            "T": (x1 + ANCHOR_PX, y1 - ANCHOR_PX),
        }[anchor]
    cx, cy, cw, ch = crop
    return round((sx - cx) / cw, 4), round((sy - cy) / ch, 4)


def save(img, path, width):
    img = img.convert("RGB")
    if img.width > width:
        img = img.resize((width, round(img.height * width / img.width)), Image.LANCZOS)
    img.save(path, "JPEG", quality=QUALITY, optimize=True)


def versions():
    """The sibling script with a hyphen in its name, as a module."""
    path = os.path.join(ROOT, "scripts", "manual-figure-versions.py")
    spec = importlib.util.spec_from_file_location("manual_figure_versions", path)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--shots", default=os.path.join(ROOT, "build", "manual-shots"))
    ap.add_argument("--tablet-shots", default=os.path.join(ROOT, "build", "manual-shots-tablet"))
    ap.add_argument("--device", default="emulator", help="device of the phone shots, for figures.json")
    ap.add_argument("--tablet-device", default="tablet", help="device of the tablet shots")
    args = ap.parse_args()
    have_phone = os.path.exists(os.path.join(args.shots, "index.md"))
    crop_of = crops(args.shots) if have_phone else {}
    if not have_phone:
        print(f"{args.shots}: no capture; phone shots kept as they are")
    tablet_crops = TABLET_CROPS
    if os.path.exists(os.path.join(args.tablet_shots, "index.md")):
        tablet_crops = {**TABLET_CROPS, **{k: v["en"] for k, v in crops(args.tablet_shots).items()}}
    record = versions()
    figures = record.load()
    errors = 0
    for lang, folder in LANGS.items():
        out_dir = os.path.join(OUT, lang)
        os.makedirs(out_dir, exist_ok=True)
        marks = os.path.join(out_dir, "marks.json")
        data = {}
        if os.path.exists(marks):
            with open(marks, encoding="utf-8") as f:
                data = json.load(f)
        skipped = 0
        groups = [(TABLET, TABLET_WIDTH, args.tablet_shots, tablet_crops)]
        if have_phone:
            groups = [(UI, UI_WIDTH, args.shots, None), (FLOW, FLOW_WIDTH, args.shots, None)] + groups
        for group, width, shots, fixed in groups:
            for shot, items in group.items():
                png = os.path.join(shots, folder, shot + ".png")
                if not os.path.exists(png):
                    skipped += 1
                    continue
                crop = fixed[shot] if fixed else crop_of[shot][folder]
                dump = nodes(os.path.join(shots, folder, shot + ".xml"))
                entry = {"marks": [], "taps": []}
                for item in items:
                    kind = item[0]
                    loc, anchor = (item[2], item[3]) if kind == "m" else (item[1], item[2])
                    occ = item[-1] if isinstance(item[-1], int) and len(item) == (5 if kind == "m" else 4) else 0
                    try:
                        if kind == "m":
                            x, y = locate(loc, anchor, occ, lang, dump, crop)
                            entry["marks"].append([x, y, item[1]])
                        else:
                            entry["taps"].append(bounds(loc, occ, lang, dump, crop))
                    except LookupError as e:
                        print(f"{lang}: {shot}: {e}")
                        errors += 1
                data[shot] = entry
                img = Image.open(png)
                if fixed:
                    x, y, w, h = crop
                    img = img.crop((x, y, x + w, y + h))
                save(img, os.path.join(out_dir, shot + ".jpg"), width)
                device = args.tablet_device if fixed else args.device
                texts = record.screen_texts(os.path.join(shots, folder, shot + ".xml"), crop)
                record.record(lang, shot, device, texts, figures)
        # The map, cut to the map area. A capture of some shots only leaves it as it is.
        if os.path.exists(os.path.join(args.shots, MAP_SOURCE, "03_map.png")):
            x, y, w, h = MAP_CROP
            img = Image.open(os.path.join(args.shots, MAP_SOURCE, "03_map.png")).crop((x, y, x + w, y + h))
            save(img, os.path.join(out_dir, "03_map.jpg"), 640)
            record.record(lang, "03_map", args.device, [], figures)
            data["03_map"] = {"marks": [[round((mx - x) / w, 4), round((my - y) / h, 4), n]
                                        for mx, my, n in MAP_MARKS], "taps": []}
        with open(marks, "w", encoding="utf-8", newline="\n") as f:
            json.dump(data, f, ensure_ascii=False, indent=1, sort_keys=True)
            f.write("\n")
        size = sum(os.path.getsize(os.path.join(out_dir, n)) for n in os.listdir(out_dir))
        print(f"{lang}: {len(data)} images, {size // 1024} KB, {skipped} without a new capture kept as they are")
    record.store(figures)
    return 1 if errors else 0


if __name__ == "__main__":
    sys.exit(main())
