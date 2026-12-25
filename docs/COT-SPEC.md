# CasualtyKit CoT formats

This is the contract shared by the ATAK and WinTAK plugins. Both must read and write exactly this.

XML schemas of these events, of the settings file and of the settings data package, with examples
and a validator, are in [cot-schema/](cot-schema/README.md). The core tests check that what the
codecs write still matches them.

## Casualty card

- Event type `b-m-p-s-m` (spot marker), so clients without the plugin still show a marker.
- `<contact callsign>` is the battle roster number, or `CAS-xxxx` if none is set.
- `<color argb>` follows evacuation precedence: red urgent, amber priority, green routine. For a dead
  casualty it is near-black.
- `status` is one of `ACTIVE`, `EVAC_REQUESTED`, `EVACUATED`, `RETURNED_TO_DUTY`, `DECEASED` (civilian)
  or `KIA` (military, added in v0.4). A reader must treat an unknown status as `ACTIVE`.
- `<remarks>` holds the MIST report as text, readable on any client.
- The card itself is `<__casualtykit_crdt v="2">` (see "Merged card" below). Plugin versions up to
  0.6.1 wrote `<__casualtykit v="1">` instead, described here because 0.7 still reads it from cards
  an earlier version stored on a device. 0.7 does not write it and does not work with 0.6.1 devices.

| Element | Attributes |
|---|---|
| `__casualtykit` | `v`, `rev`, `updated` (epoch ms), `editor`, `status`, `precedence`, `type`, `firstResponder`, optional `incident` |
| `patient` | `roster`, `name`, `unit`, `nationality`, `allergies`, `blood`, optional `country` (ISO 3166 alpha-2, e.g. `TW`; only with `NONUS_MILITARY` or `NONUS_CIVILIAN`), optional `sex` (`M` or `F`, left out when not known; an event without it never clears the card's value) |
| `injury` | `time` (epoch ms), `moi` (comma list), `moiOther`, optional `tbsa`; children `wound loc kind` with optional `view` (`FRONT` or `BACK`), `x`, `y`, and for burns `pct`, `depth` |
| `vitals` (repeated) | `time`, optional `pulse sys dia rr spo2 pain avpu src` |
| `tx` (repeated) | `time`, `group` (M A R C H MEDS OTHER), `code`, `detail` |
| `notes` | text |

Conflict rule for this element on its own, as versions up to 0.6.1 apply it: the record with the higher
`rev` wins; on a tie the later `updated`; on a further tie the greater `editor` string. Later versions
merge cards instead; see "Merged card" below.

### Injury position on the body diagram

`view`, `x` and `y` are optional and were added in plugin v0.2. `x` and `y` are 0..1 within a view box
100 wide by 220 high (see `BodyMap` in `core/`). The front view is drawn facing the casualty, so the
casualty's right side is at low `x`; the back view is mirrored. A reader that does not know these
attributes ignores them, and a wound without them is simply not drawn on the diagram.

### Incident

Added in plugin v0.6. `incident` on `__casualtykit` names the incident (a disaster, an exercise or a
mission) the card belongs to. It is free text, set when the card is created and not changed
afterwards; it is left out when none was set. It only labels the card for filtering the list: every
device that receives the event still gets the card. Readers trim it; versions before 0.6 drop it when
they save the card again.

### Burns

Added in plugin v0.6. A burn is a `wound` with `kind="Burn"`; there is at most one per `loc`.

- `pct`: share of the whole body surface in percent, decimal with a dot (`4.75`). Readers clamp it
  to 0..100 and to the region's adult share below.
- `depth`: `SUPERFICIAL`, `PARTIAL` or `FULL`; absent when not assessed.
- `tbsa` on `injury`: total burned area entered directly (for example by the palm method), 0..100.
  When present it is reported instead of the sum of the burns.

TBSA is the sum of `pct` over burns that are not `SUPERFICIAL`; a burn without `depth` counts. MIST
reports it on the I line, e.g. `Burns 8.25% TBSA adult (PT 3.5, depth UNK 4.75)`, with `est` when
`tbsa` is used.

Region shares are the adult column of the Lund and Browder chart as printed in Hettiaratchy and
Papini, BMJ 2004;329:101, figure 2, split evenly between front and back: head 3.5, neck 1, upper
arm 2, forearm 1.5, thigh 4.75, lower leg 3.5, foot 1.75 per side and view; anterior and posterior
trunk 13 each; buttocks 5; genitalia (front `Pelvis`) 1. That figure marks each hand 1.5 front and
back, which totals 101; the plugin uses the common 2.5 per hand (1.25 per side) so the regions add up
to 100. The chart does not split the trunk: `Chest`/`Abdomen` and `Upper back`/`Lower back` take 7
and 6 of 13 by this plugin's choice. Children's proportions differ and are not modelled.

Plugin versions before 0.6 read a burn as a plain wound and drop `pct`, `depth` and `tbsa` when
they save the card again.

### Merged card (`__casualtykit_crdt`, schema v2)

From 0.7 the event carries the card as a state-based CRDT in `__casualtykit_crdt`, beside the stock
`contact`, `color` and `remarks`. It carries no `__casualtykit` element, so plugin versions up to
0.6.1 do not read these cards; teams do not mix 0.6.1 and 0.7. Decoding must not depend on the
order of elements or attributes: stock ATAK reorders attributes when it sends an event on.

```xml
<__casualtykit_crdt v="2" uid="CASKIT-..." rev0="5">
  <vv><d id="a1b2c3d4e5" n="14" cs="MEDIC-1"/><d id="0f9e8d7c6b" n="6"/></vv>
  <f n="blood" d="a1b2c3d4e5:4" t="1765332960000" v="O+"/>
  <f n="blood" d="0f9e8d7c6b:2" t="1765332990000" v="A+"/>
  <vitals d="a1b2c3d4e5:5" t="1765333020000" pulse="118" sys="92" dia="60"/>
  <assess d="0f9e8d7c6b:3" t="1765333200000" what="precedence" v="URGENT" over="a1b2c3d4e5:2"/>
  <void d="0f9e8d7c6b:5" t="1765333300000" target="a1b2c3d4e5:5" reason="removed"/>
  <tx t="1765333080000" group="M" code="TQ-EXTREMITY" detail="L leg"/>
  <fobs t="1765333400000" n="pos" v="25.0341200,121.5650100"/>
</__casualtykit_crdt>
```

| Element | Meaning |
|---|---|
| root | `v` schema, `uid` must equal the event uid, `rev0` see Revision below. A reader that finds a higher `v` must neither merge the card nor send it on. `held` and `saw` (0.8.1) see Values lost on the way below |
| `vv` / `d` | Version vector: device `id` has made `n` edits on this card, all of which this card has seen. `cs` is the callsign the device edits under, for display |
| `f` | One value of field `n`, written as edit `d` (`device:counter`) at clock time `t`. Two `f` with the same `n` are values written without sight of each other. `over` lists `fobs` ids this value replaces |
| any other element | A record. The element name is its kind: `vitals`, `tx`, `wound`, `burn`, `assess`, `void`, `handover`, `att`, `fobs`. `d` is its dot, `t` its time; a record without `d` is identified by a hash of its content |

Fields: `pos` (`lat,lon[,hae]`), `roster`, `name`, `unit`, `allergies`, `blood`, `nat`
(`NATIONALITY|country`), `ptype`, `toi`, `moi` (`A,B|other`), `notes`, `responder`, `incident`,
`sex` (`M`, `F` or empty).

Records:

- `vitals`, `tx`, `wound`: attributes as in `__casualtykit`. Never changed once written.
- `burn`: `loc`, `pct`, `depth`, optional `view x y`, and `over`, the ids of the assessments of that
  region it replaces. A region with two assessments not replaced by another has a conflict.
- `assess`: `what` is `status`, `precedence` or `tbsa`, `v` the value, `over` the assessments it
  replaces, `auto="1"` when the plugin made it by itself (EVAC_REQUESTED on sending a 9-line, ACTIVE
  when a card is taken out of its last request).
- `void`: `target` is the id of the record withdrawn, or `card` for the whole card. A voided record
  stays in the card and cannot be restored. A voided assessment gives way to the one it replaced.
- `handover`: `to` team, optional `at` place, optional `touid` (the uid of the receiving device when
  the team was picked from the online contacts), and `over`, the ids of the handovers it replaces.
  Two not replaced by another were made at the same time; the next handover replaces both. Not part
  of `__casualtykit`.
- `att` (plugin v0.8): a reference to a photo, never the image. `sha` is the SHA-256 of the file (64
  lower-case hex digits), `size` its bytes, `mime` `image/jpeg`, `kind` `photo`, `w` and `h` its
  pixels, `cap` an optional caption of one line and at most 80 characters, `t` when it was taken or
  picked. A reader keeps an `att` of another `kind` or `mime`, or with a `sha` it cannot use, and
  does not show it. Never changed once written. A new caption is a new `att` with the same `sha` and
  `t` that names the old one in `over`, which is voided with `reason="caption"`. Removing a photo
  voids every `att` of its `sha` on the card, also those a caption change replaced, with
  `reason="removed"`. 0.7 keeps `att` and passes it on.
- `fobs`: a field value taken over without a dot: `n` field, `v` value. Written when a card is taken
  over from a version without `__casualtykit_crdt`, and for a marker found away from the card's
  position.

Merge of two cards with the same uid:

1. `vv`: per device the greater `n`. `rev0`: the greater. `cs`: the greater string.
2. Records: the union by id. Two different records under one id: keep the one whose content hash
   (SHA-256 of the canonical text, defined in
   [cot-schema/INTEGRATION.md](cot-schema/INTEGRATION.md), section 5) is smaller.
3. Each field: a value is kept if both cards hold it, or if the card that does not hold it has not
   seen its dot (`vv` of that card is below the dot's counter). A value one card has seen and no
   longer holds was replaced there. A dot in `held` counts as a value the card holds (0.8.1).
4. When no value of a field would be kept, all values of both cards are kept (0.8.1). A field is only
   ever written again, never taken off a card, so one of the cards lost its value on the way.

Values lost on the way (plugin v0.8.1). WinTAK 5.8 leaves out an element when an attribute of it has a
character outside the Basic Multilingual Plane, such as an emoji or a rare Han character, when it
sends a marker on. The `vv` arrives whole, so the missing value would look replaced, and every device
would delete it. The writer therefore names such elements in two attributes of the root, in plain
ASCII. They are left out when there is nothing to name:

- `held`: for each such `f`, `field=dot`, separated by spaces, as in `held="name=a1b2c3d4e5:3"`. A
  reader that finds a dot here and no `f` for it holds that value by its dot only. It shows nothing for
  it, keeps the dot, writes it in `held` again, and takes the value from the next copy that has it.
- `saw`: for each such `d` of `vv` (its callsign has the character), `device:n`. A reader takes it as
  part of `vv`.

Versions before 0.8.1 ignore both, and do not write them. They still delete such a value when they
take in a copy that lost it.

What every device shows:

- A field: the value with the latest `t` among its `f` values and the `fobs` not named in an `over`;
  on a tie the greater id.
  The field is in conflict, and shown as to confirm, when its `f` values differ. An `fobs` never
  makes a conflict: it is another side's whole-card copy, and the latest by time is shown.
- Status: among the assessments in force (not voided, not named in the `over` of one that is not
  voided), the latest one made by a person. With only automatic ones, the one furthest along
  (ACTIVE, then EVAC_REQUESTED, then the rest).
- Precedence: the most urgent of the assessments in force.
- Burn of a region: the latest assessment in force. `tbsa`: the latest in force; empty means none.
- A corrected time: a `vitals` or `tx` record whose `over` names another is a correction of it
  and replaces it. When two devices corrected the same record without sight of each other, only
  the correction written last (the latest `t` of the `void` with `reason="retime"` the same device
  wrote with it, else its own `t`; then the greater id) is shown, on every device; the
  other is not shown and makes no conflict. Decided 2026-12-19: corrections of one record at the
  same time are rare, and the original time stays visible on the record.
- Photos: the `att` in force, oldest first. One is not in force when it, or any `att` it replaced
  through `over`, was voided with a reason other than `caption`: removing a photo wins over a caption
  changed meanwhile, or the photo would come back. Two in force with the same `sha` are shown once.
  One whose caption was given or changed goes before one never given a caption; then the caption
  written last counts, as for a corrected time (the latest `t` of the `void` with `reason="caption"`
  the same device wrote with it, else its own `t`; then the greater id). It makes no conflict.

Editing: an edit made from a screen replaces what that screen showed. A field write removes only the
values the screen had; an assessment names in `over` only the assessments the screen had in force.
The next dot of a device on a card is its `n` in that card's `vv` plus one. When `n` is already the
largest 64-bit integer, which only a faulty or hostile sender writes, the device goes on as
`<device id>-2`, then `-3` and so on, each counting from 1.

Revision: the card's revision is `rev0` plus the sum of `n` over `vv`, so it grows with every edit
and every merge that brings one in. A card made on a device from a casualty an earlier version
stored there takes that casualty's records as records without a dot, and `rev0` above its `rev`.

### Photo package (plugin v0.8)

The images of `att` records travel apart from the card, in a Mission Package sent to contacts the
user picks; nothing is sent by itself. Its configuration has `onReceiveImport` `false`,
`onReceiveDelete` `true`, `onReceiveAction` `io.github.vipersq.casualtykit.ATTACHMENTS_RECEIVED` and
`casualtykitCard`, the uid of the card, and `casualtykitSender`, the device uid of the sender. Its `uid`
is a random UUID. Its contents are the files, named `<sha>.jpg`, and nothing
else: the card is not in it.

A receiver goes by the SHA-256 of the bytes, not by the name. It takes a JPEG of at most
2,000,000 bytes and 4096 pixels an edge, and does not write it anew, as that would change its hash. It
keeps one that an `att` in force here names; keeps one that nothing names yet for 24 hours, as the
card may come later, up to 100 files and 100,000,000 bytes of them; and drops one whose card was
withdrawn or that was removed from that card. A device whose space for photos is full (a setting of
that device) keeps none, and takes the card and its `att` records as usual. The sender is told with a photo receipt.
A device without CasualtyKit unpacks the files, shows nothing and sends no receipt.

### Photo receipt (plugin v0.8)

ATAK acknowledges that a device fetched the package, which does not say that its photos were kept. The
plugin that took it in says so itself, in an event sent to `casualtykitSender` only:

```xml
<event version="2.0" uid="CASKIT-PHOTOS-0f8fad5b-…-ANDROID-0000000000000002" type="t-x-caskit-photos" how="m-g"
       time="…" start="…" stale="… 60 s later …">
  <point lat="0" lon="0" hae="9999999" ce="9999999" le="9999999"/>
  <detail><__casualtykit_photos v="1" package="0f8fad5b-…" from="ANDROID-0000000000000002"
      kept="2" waiting="0" full="1" nospace="0" toomany="0" unusable="0"/></detail>
</event>
```

- `uid` is `CASKIT-PHOTOS-`, the package's `uid`, `-` and the device uid of the receiver, characters other
  than `A-Za-z0-9._-` replaced by `_`. `package` and `from` are those two as they are.
- The counts are of photos: `kept` are on a card or draft there; `waiting` are kept until their card
  comes, for 24 hours. The others were not kept: `full`, the limit on photos is reached; `nospace`, too
  little free space; `toomany`, too many photos wait for a card; `unusable`, the card was withdrawn, the
  photo was removed from it, or the file is no photo or too large. Together at most 50.
- It is sent once per package, only to a single contact the receiver has, and never without being asked: a
  package without `casualtykitSender` gets none. It changes no card, is not kept and has no marker.
- The sender takes the first receipt from each contact the package went to, for ten minutes, and nothing
  that is not exactly as above or counts more photos than were sent. Without one within 60 seconds after the
  delivery it says that it is not known whether the photos were kept, and without a word from ATAK within
  180 seconds after sending, that it is not known whether they arrived. What comes later is still shown.
- It is not signed. The id is random and known only to those who got the package or can read the traffic,
  so one of them could send a false receipt. That changes a message on the sender's screen, nothing else.

## Card digest (catching up)

Devices with the plugin exchange a digest of their merged cards so that one that missed events
can catch up (`docs/adr/0002-catch-up-on-missed-cards.md`). Earlier versions and devices without
the plugin ignore it; it is never kept on the map.

```xml
<event version="2.0" uid="CASKIT-DIGEST-ANDROID-0000000000000001" type="t-x-caskit-digest" how="m-g"
       time="…" start="…" stale="… 60 s later …">
  <point lat="0" lon="0" hae="9999999" ce="9999999" le="9999999"/>
  <detail><__casualtykit_digest v="1" n="16" h="0000966000…"/></detail>
</event>
```

- `uid` is `CASKIT-DIGEST-` and the sender's device uid, characters other than `A-Za-z0-9._-`
  replaced by `_`.
- `n`: the number of buckets, a power of two from 16 to 1024, about 8 cards per bucket.
- `h`: `n` hashes of 16 bits, 4 hex digits each, so `4·n` digits.
- `H(s)` is the first 4 bytes of SHA-256 over the UTF-8 of `s`, big-endian. A card's state is
  `H(uid + "\n" + canonical card)`. A card goes to bucket `H(uid) mod n`. A bucket's value is the
  32-bit wrapping sum of `H(uid + "#" + state)` (state as a signed decimal) over its cards,
  folded to 16 bits as `(sum ^ (sum >>> 16)) & 0xffff`.
- Only merged cards (`__casualtykit_crdt`) take part, withdrawn ones included.
- A device that receives a digest compares it bucket by bucket with its own over the same `n`,
  and sends again the cards in the buckets that differ, at most 4 a second after up to 3 s; a
  copy that arrives meanwhile and holds everything it holds cancels that card's answer.

## 9-line request

- Event type `b-r-f-h-c` with the stock `_medevac_` detail, attribute names identical to the ATAK
  CASEVAC tool (checked against ATAK-CIV 4.6.0.5 `MedicalDetailHandler`). Stock ATAK and WinTAK open
  it in their own 9-line form.
- `<contact callsign>` is the Line 2 callsign, as the stock tool writes it: stock ATAK reads Line 2
  from it and labels the marker with the `_medevac_` title. When no callsign is set it is the title.
  Plugin 0.7.3 and earlier always wrote the title here, so stock ATAK showed the title on Line 2.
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
