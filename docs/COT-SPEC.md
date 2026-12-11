# CasualtyKit CoT format, schema v1

This is the contract shared by the ATAK and WinTAK plugins. Both must read and write exactly this.

## Casualty card

- Event type `b-m-p-s-m` (spot marker), so clients without the plugin still show a marker.
- `<contact callsign>` is the battle roster number, or `CAS-xxxx` if none is set.
- `<color argb>` follows evacuation precedence: red urgent, amber priority, green routine. For a dead
  casualty it is near-black.
- `status` is one of `ACTIVE`, `EVAC_REQUESTED`, `EVACUATED`, `RETURNED_TO_DUTY`, `DECEASED` (civilian)
  or `KIA` (military, added in v0.4). A reader must treat an unknown status as `ACTIVE`.
- `<remarks>` holds the MIST report as text, readable on any client.
- `<__casualtykit v="1">` holds the full DD Form 1380 content. Only the plugin reads it.

| Element | Attributes |
|---|---|
| `__casualtykit` | `v`, `rev`, `updated` (epoch ms), `editor`, `status`, `precedence`, `type`, `firstResponder` |
| `patient` | `roster`, `name`, `unit`, `nationality`, `allergies`, `blood` |
| `injury` | `time` (epoch ms), `moi` (comma list), `moiOther`; children `wound loc kind` with optional `view` (`FRONT` or `BACK`), `x`, `y` |
| `vitals` (repeated) | `time`, optional `pulse sys dia rr spo2 pain avpu src` |
| `tx` (repeated) | `time`, `group` (M A R C H MEDS OTHER), `code`, `detail` |
| `notes` | text |

Conflict rule: the record with the higher `rev` wins; on a tie the later `updated`; on a further tie the
greater `editor` string. Every device applies the same rule, so all devices converge.

### Injury position on the body diagram

`view`, `x` and `y` are optional and were added in plugin v0.2. `x` and `y` are 0..1 within a view box
100 wide by 220 high (see `BodyMap` in `core/`). The front view is drawn facing the casualty, so the
casualty's right side is at low `x`; the back view is mirrored. A reader that does not know these
attributes ignores them, and a wound without them is simply not drawn on the diagram.

## 9-line request

- Event type `b-r-f-h-c` with the stock `_medevac_` detail, attribute names identical to the ATAK
  CASEVAC tool (checked against ATAK-CIV 4.6.0.5 `MedicalDetailHandler`). Stock ATAK and WinTAK open
  it in their own 9-line form.
- `security` and `hlz_marking` are list indexes, as in the stock tool.
- Line 3 writes one count per category, as ATAK 5 does: `urgent` (A), `urgent_surgical` (B),
  `priority` (C), `routine` (D) and `convenience` (E). A zero count is left out. Plugin 0.4 and
  earlier folded B into `urgent` and E into `routine`; readers still take the exact split from
  `<__casualtykit9 precedence>` when it is present.
- `zMistsMap/zMist` carries one MIST per casualty, most urgent first, titled `ZMIST1` to `ZMIST9`.
  At most nine are written: stock ATAK sorts the titles as text when it opens a 9-line and renumbers
  them in place, so with ten or more `ZMIST10` sorts before `ZMIST2` and entries overwrite each
  other. The labels of the casualties left out are appended to `medline_remarks` as
  `[+N MIST on casualty cards: label, label]`, and every casualty is still linked by `casualty uid`.
  Readers strip that note from the remarks.
- `medline_remarks`, `freq`, `hlz_other`, `equipment_detail` and `terrain_other_detail` are always
  written, empty if need be. On receipt ATAK resets the Line 3, 4, 5, 8 and 9 counts and flags but
  keeps any other attribute that an update leaves out, so an emptied text field must be sent empty.
- Line 3 when reading: `<__casualtykit9 precedence>` is used only for a request from plugin 0.4 or
  earlier, recognised by having no `urgent_surgical` or `convenience` attribute and stock counts equal
  to the folded split (A+B, C, D+E). Otherwise the stock attributes win, so a Line 3 edited in the
  stock 9-line form after sending is read correctly.
- `casevac` is kept as read, and `_medevac_` attributes the plugin does not model (for example
  `obstacles` or `zone_prot_selection` from the stock tool) are written back unchanged when a request
  is edited and re-sent.
- New requests write `casevac="false"` and default the title to `MED.<day>.<HHmmss>` (device time),
  as the stock tool does. Stock ATAK (checked on 5.8.0.12) offers no MEDEVAC/CASEVAC choice and
  always writes `false`, so `false` means "not stated", not MEDEVAC.

### Requests on the map

The plugin lists every `b-r-f-h-c` marker on the map, including requests made with the stock CASEVAC
tool, by reading the marker back as CoT. The marker is the record: nothing is stored separately.
Editing a request re-sends it with the same UID and `rev` one higher. Before sending, the plugin
reads the marker again; if it changed since the form was opened, the user chooses between reloading
and overwriting.
- `<__casualtykit9>` adds what the stock schema lacks: `callsign`, `grid`, `nbc`, the exact A to E
  precedence split, and `casualty uid` links back to the cards.
