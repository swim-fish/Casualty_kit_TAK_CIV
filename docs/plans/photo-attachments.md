# Photo attachments on casualty cards: requirements and plan

Status: planned (2026-12-20; rebased and checked against 0.7.3 on
2026-12-21; step 0 run on 2026-12-22, see Step 0 results). Only debug probes
are built. Target: 0.8, on branch `feature/attachments`
from `main` (0.7.3, `1382fff`, build 1017). The 0.7.x releases are not
changed.

Research behind this plan (zh-TW, with source references):
`atak_docs/docs/casualtykit-attachments/README.zh-TW.md` (commit `34efc0f`).
This plan implements its option B.

## Goal

A medic can take or pick photos for a casualty card. The card carries a small
reference to each photo (hash, size, type, author, time), never the image.
Every device with the plugin learns which photos a card has and who holds
them. The photo itself goes only where a user sends it.

## Scope

In 0.8:

- Take a photo with the camera app, or pick an image from the gallery or the
  file picker.
- Shrink, re-encode and strip metadata on the device that adds the photo.
- `att` records in `__casualtykit_crdt`, merged and caught up like any record.
- Remove one photo (`void`); withdraw and full removal delete the files.
- Send the photos of a card by hand as a Mission Package, and take them in on
  the receiving device.

Not in 0.8 (each gets its own plan when wanted):

- Video and audio.
- Fetch on request (`t-x-caskit-fetch`): a device asks the holders for a
  photo it lacks.
- TAK Server Enterprise Sync upload and download by hash.
- Data Sync missions.
- A photo page in the DD1380 export.
- Export of a photo to the stock ATAK marker attachments.

## Decisions (user, 2026-12-21: accepted as proposed)

- D1 Photos only; video later.
- D2 Long edge 1600 px, JPEG quality 80; at most 10 live photos per card.
- D3 Nothing is sent automatically. Photos travel only when a user presses
  Send photos and picks contacts or a TAK Server.
- D4 Withdrawing a card deletes its photo files on every device with the
  plugin. No automatic deletion after evacuation or handover yet.
- D5 Before the first photo on a device, a one-time reminder to avoid faces,
  name tapes and tattoos unless needed; it can be turned off in Settings.
- D6 Each photo may have a caption of at most 80 characters.

## What the code and ATAK do today

Facts from the research note; paths in ATAK are in ATAK-CIV 5.5.1.10
(`source/tak/atak-civ`), `A/` = `atak/ATAK/app/src/main/java/com/atakmap/`.

- The plugin declares no permissions (`app/src/main/AndroidManifest.xml`). It
  runs in ATAK's process (`com/atak/plugins/impl/AtakPluginRegistry.java:1145`),
  and ATAK holds `CAMERA` and the media read permissions.
- ATAK turns `onActivityResult` calls it does not handle into the broadcast
  `com.atakmap.android.ACTIVITY_FINISHED` with `requestCode`, `resultCode` and
  `data` (`A/app/ATAKActivity.java:2213`-`2219`). ATAK's own `ImageActivity`
  relies on it.
- `CardCodec.decode` keeps any unknown child element as a record
  (`core/.../crdt/CardCodec.java:119`-`125`), and the XSD comment of
  `__casualtykit_crdt` requires readers to keep and pass on unknown record
  kinds. Only attributes survive; element text is dropped (`attrs()`).
  `Card.canonical()` covers every record, so digests cover them too.
- Every save, resend and digest answer sends the whole card (ADR 0003). commo
  refuses any event over 65,536 bytes on every path, TCP included
  (`commoncommo/core/impl/netsocket.h:19`, `commo.cpp:1000`-`1115`).
- A voided record stays in the card for good (COT-SPEC "Merged card").
- `MissionPackageApi.Send` / `SendUIDs` with recipients show no picker;
  `prepareSend` always shows the contact list
  (`A/android/missionpackage/api/MissionPackageApi.java:152`-`190`, `241`,
  `297`).
- `CreateTempManifest(name, bImport, bDelete, onReceiveAction)`: `bImport`
  runs extracted files through Import Manager, `bDelete` deletes the zip after
  extraction, `onReceiveAction` is broadcast on the receiver after extraction
  with the sender callsign and the manifest as extras
  (`MissionPackageApi.java:422`-`430`,
  `A/android/missionpackage/http/MissionPackageDownloader.java:505`-`529`).
  DD1380 export and settings sharing use `(name, true, false, null)` today.
- Local (mesh) file transfer needs a TCP connection from the receiver to the
  sender's web server; via a TAK Server the sender uploads and the receiver
  downloads (`commoncommo/core/missionpackage-rules.txt`).
- ATAK deletes `atak/attachments/<uid>/` on every `ITEM_REMOVED` of that uid
  (`A/android/attachment/AttachmentBroadcastReceiver.java:57`-`109`), which is
  why photos are not kept there.
- ATAK's own camera flow writes GPS into EXIF
  (`A/android/image/ExifHelper.java:762`-`939`) and keeps EXIF when it resizes
  for sending.
- Since 0.7.2 the plugin's storage work runs on one background thread,
  `ioExecutor` (`casualtykit-io`, `atak/Repo.java:179`, `236`): removing many
  cards and full removal are queued there, and a card saved again before its
  delete runs is kept. Full removal writes a `wipe_pending` marker first
  (`Repo.java:184`-`185`, `1259`-`1292`) so `finishPendingWipe` completes an
  interrupted wipe on the next start; the files go in `wipeStorageFiles`
  (`Repo.java:1315`). Markers are restored on a second queue,
  `casualtykit-markers` (`Repo.java:235`).
- Checked against 0.7.3: the 0.7.2 changes to `Card`, `Entry` and
  `FieldValue` only cache ids and compare fields directly; unknown record
  kinds are still kept, and 0.7.2's input bounds (`.pref` files up to 256 KB,
  PDF inflation up to 16 MB, no external entities in CoT) put no limit on the
  number or size of records.

## Design

### Record `att`

```xml
<att d="a1b2c3d4e5:15" t="1765333500000" sha="<64 hex>" size="284113"
     mime="image/jpeg" kind="photo" w="1600" h="1200" cap="Left thigh, after TQ"/>
```

| Attribute | Meaning |
|---|---|
| `d`, `t` | dot and time, as for every record; the author's callsign is in `vv` |
| `sha` | SHA-256 of the file bytes, lower-case hex; file name and dedup key |
| `size` | bytes |
| `mime` | `image/jpeg` in 0.8 |
| `kind` | `photo` in 0.8; `video`, `audio`, `file` reserved |
| `w`, `h` | pixels after shrinking |
| `cap` | optional caption, trimmed, at most 80 characters; never a file name |

- Never changed once written (like `vitals` and `tx`). A caption edit is a new
  `att` with the same `sha` that names the old one in `over`, the old one is
  then not shown. (Or no caption edits in 0.8; see Q2.)
- Removing a photo: `void target="<att id>" reason="removed"`.
- A card shows the live `att` records (not voided, not replaced), oldest
  first. Two live records with the same `sha` show once.
- The schema version stays `v="2"`. 0.7.1 to 0.7.3 keep and forward `att`
  (confirmed on 0.7.3 by step 0, AT1). Bumping `v` would make the 0.7.x releases
  drop the whole card from merging and forwarding.
- About 250 bytes per record: ten photos add about 2.5 KB to every send.

### Files on the device

- `atak/tools/casualtykit/attachments/<sha>.jpg`, written through
  `IOProviderFactory` so an encrypting IO provider applies where ATAK has one.
  Content-addressed: one file per `sha`, however many cards name it.
- Received files wait in `attachments/incoming/` until a card names their
  `sha`; unclaimed ones are deleted after 24 hours.
- A file is deleted when no live `att` on a stored, not withdrawn card names
  it: on `void`, on withdraw (local or received), on local delete, and on a
  sweep at start.
- Deletions are queued on `ioExecutor` with the card deletes, and the check
  "does any live `att` still name this `sha`" runs on that thread when the
  task runs, not when it is queued. So a card saved again before its delete
  runs keeps its photos, as it keeps the card.
- Full removal deletes the whole folder inside `wipeStorageFiles`, so an
  interrupted wipe also finishes deleting photos on the next start.
- Nothing goes to the Android gallery, shared storage or `atak/attachments`.
  `attachments/` holds an empty `.nomedia`: ATAK has none above it, so a later
  media scan could otherwise list the photos in the gallery.

### Taking a photo

1. Camera: `MediaStore.ACTION_IMAGE_CAPTURE` started from ATAK's activity with
   `EXTRA_OUTPUT` set to a temporary file under `attachments/tmp/`, shared via
   ATAK's FileProvider. The result arrives as `ACTIVITY_FINISHED`, matched by a
   request code of our own.
2. Pick: `ACTION_GET_CONTENT` (or the Android 13 photo picker) for `image/*`;
   the stream is read through the returned `Uri`. No storage permission.
3. Shrink: read the EXIF orientation, decode with `inSampleSize` to the
   nearest power of two above 1600 px, scale to 1600 px on the long edge,
   rotate the pixels, `Bitmap.compress(JPEG, 80)`. The output has no EXIF.
   On a thread of its own (`casualtykit-photo`), one photo at a time, not on
   `ioExecutor`: shrinking took 0.14-0.18 s on the test phone and may take
   longer on older ones; it must not hold up card saves.
4. Hash, move to `<sha>.jpg`, delete the temporary file, write the `att`
   record and save the card (the usual commit and send of the card).
5. Find out by starting the camera and catching `SecurityException` (ATAK has
   no camera permission) and `ActivityNotFoundException` (no camera app).
   `resolveActivity` is no guide: it returned null once while the camera
   started. After either exception `ACTIVITY_FINISHED` still arrives with
   `RESULT_CANCELED`, so a result with no capture pending is ignored.
6. Errors: camera permission denied for ATAK, no camera app, cancelled,
   unreadable image, not enough space (keep 50 MB free): a message, nothing
   written.

### Card screen

- A Photos section on the card: a row of thumbnails (made on the fly from the
  file, cached in memory, not stored), Take photo, Pick photo, and the count.
- A photo the device does not hold shows as a grey tile "not on this device"
  with the author's callsign.
- Tap opens a full-screen view inside the pane with the caption, author, time
  and Remove (with a confirmation).
- Works in the 0.5 pane, full screen and split view.
- Strings in English and zh-TW.

### Sending and receiving

- Send photos on the card: `prepareSend` with a manifest made by
  `new MissionPackageManifest(name, <datapackage>/transfer/<random>)` and
  `setImportInstructions(false, true, ACTION_RECEIVED)`, one entry per
  photo file the device holds, plus manifest parameters `casualtykit=1` and
  `card=<uid>`. ATAK shows its contact and server choice. The card itself is
  not in the package; it travels as usual.
- Not `CreateTempManifest`: it writes the zip to `datapackage/incoming/`, which
  ATAK watches, so the sender's own ATAK unpacked it and kept a second copy of
  the photo in `datapackage/files/` and the zip in `incoming/` (step 0). D4
  could not delete those. `fileUpdateCallback` ignores `transfer/`
  (`A/android/missionpackage/MissionPackageReceiver.java:1255`); step 4 must
  show that nothing is left on the sender, `transfer/` copy included.
- `ACTION_RECEIVED` = `io.github.vipersq.casualtykit.ATTACHMENTS_RECEIVED`.
  On it, the plugin reads the manifest, hashes each file, and moves files
  whose hash is a 64-hex name it expects into `attachments/` (or `incoming/`
  when no card names it yet). Anything else is deleted. Then the extracted
  folder, `datapackage/files/<uuid>/`, is deleted: ATAK leaves it. ATAK also
  shows its own "Data Package Download Complete" notification.
- Over mesh this needs a TCP path from the receiver to the sender; over a TAK
  Server ATAK uploads the package to Enterprise Sync (`tool=private`) and it
  stays there until deleted on the server. The send dialog says so.

## Steps

One commit per step, after the user's review.

| Step | Content | Done when |
|---|---|---|
| 0 Check | Debug ops only, no shipped behaviour: AT1, AT2, AT13 and the size measurement (see Tests) | results recorded in this file |
| 1 Core | `Entry.ATT`, `Card` add and live-attachments lookup, caption replace rule, `CardBridge` projection; COT-SPEC, XSD and example `.cot` | core tests pass, including the round trip of a card with `att` through the 0.7.x codec rules |
| 2 Store | `AttachmentStore`: shrink, strip, hash, file layout, deletion rules on `ioExecutor`, photos in the full-removal wipe, and start sweep | debug op `att` adds a test photo to a card on the emulator; files appear and go as the rules say |
| 3 UI | Photos section, capture and pick, full-screen view, remove, reminder (D5), strings en + zh-TW | used end to end on the phone R5CX12QZWLR, in pane, full screen and split view |
| 4 Send | Send photos, `ACTION_RECEIVED` handler, incoming folder | AT5 and AT6 pass on two emulators, mesh and TAK Server |
| 5 Large data | 2,000 cards with photos on some; list and card stay responsive; digest unaffected | numbers recorded here |
| 6 Docs | User manual page "Photos" in English and zh-TW with screenshots, CHANGELOG, the CasualtyKit guide in atak_docs | manuals build; guide built with the other pages |

## Tests

Numbers follow the research note.

| # | Setup | Check |
|---|---|---|
| AT1 | core test, then a 0.7.3 emulator between two 0.8 emulators | `att` survives decode, merge, encode and forwarding by 0.7.3; digests agree |
| AT2 | emulator | camera via ATAK's activity and `ACTIVITY_FINISHED`; ATAK camera permission denied in system settings; no camera app |
| AT3 | emulator | output JPEG has no EXIF (checked with exiftool); orientation right for all eight EXIF orientations |
| AT5 | two emulators, same LAN | package received without Import Manager touching the JPEGs; zip deleted; where ATAK extracted the files; whether it stays in the data package list or notifications |
| AT6 | two emulators and a TAK Server | as AT5 through the server; who can download the package hash from Enterprise Sync |
| AT10 | phone R5CX12QZWLR | real camera app: does it also save to the gallery; size and time to shrink a 12 MP photo |
| AT13 | emulator | `CreateTempManifest(name, false, true, action)` behaviour on the receiver (part of step 0) |
| AT14 | three emulators | remove a photo on A: B and C delete the file; withdraw on B: A and C delete all files of the card |
| AT15 | emulator | full removal deletes the attachments folder; force-stop ATAK during a full removal: the next start finishes it, photos included; start sweep removes unreferenced files; a card saved again before its queued delete runs keeps its photos |

After every TAK Server test, delete the test rows and files it left on the
server.

## Step 0 results (2026-12-22)

The test phone and emulator `supply-tablet` (needs
`-gpu swiftshader_indirect`), ATAK 5.8.0.12, plugin 0.7.3 with the debug ops of
`AttachmentProbe` (`app/build-types/debug`, not in release builds). Evidence: `build/e2e/att0/` (not in git), `run3/` for the
two-device run.

The two-device route was **mesh through a PC relay, not plain mesh**: the phone
was on the PC's hotspot, and the emulator's NAT does not pass multicast. The
relay (`run3/mesh_relay.py`) carried the SA multicast and the directed CoT over
TCP; the photo package itself went straight from the phone's web server to the
emulator. QUIC and the multicast output were turned off on the emulator. No
TAK Server was in the path.

| # | Result | Seen |
|---|---|---|
| AT1 core | pass | `AttachmentCompatTest`, 7 of 7 |
| AT1 devices | pass | phone to tablet and back after an edit on each; `att=1`, equal digest state after every send. Both ends ran 0.7.3; a real 0.8 sender does not exist yet |
| AT2 | pass | photo taken, cancelled, picked, ATAK permission revoked, camera app disabled: each gave the expected exception or `ACTIVITY_FINISHED`. Without the permission ATAK itself blocks at start until the user overrides it |
| AT10 | pass | generated 4080x3060, 6.9 MB: 138-154 ms, about 490 KB. Real photo 4000x3000, 3.2 MB: 182 ms, 244 KB. The Samsung camera saved no copy in DCIM or Pictures. It did write GPS into the EXIF; the output had none. Orientation 1 and 6 right (the other six: AT3) |
| AT13 | pass | with `SendUIDs`: same SHA-256 on the tablet, zip deleted, our action broadcast with the sender callsign and local path, no Import Manager. Left behind: the extracted file on the receiver, and a copy on the sender (see Sending and receiving) |

Not run: plain multicast mesh between two devices on one network, a transfer
from the emulator to the phone, and anything through a TAK Server (AT6).

## Open questions

- Q1 D1-D6: decided 2026-12-21, see Decisions.
- Q2 Caption edits in 0.8, or caption only when the photo is added?
- Q3 Should a device that receives a withdrawn card's photos later (a late
  package) drop them at once? (Proposed: yes.)
- Q4 Max photos per card: refuse the 11th, or allow more with a warning?
- Q5 WinTAK plugin: planned only (README). When it comes, it must keep and
  pass on `att` even before it shows photos.
