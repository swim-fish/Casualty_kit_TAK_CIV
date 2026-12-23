# Photo attachments on casualty cards: requirements and plan

Status: planned (2026-12-20; step 0 run on 0.7.3 on 2026-12-22, see Step 0
results; rebased and checked against 0.7.6 on 2026-12-23; step 1 built on
2026-12-23, see Step 1 results; step 2 built on 2026-12-23, see Step 2
results; step 3 built on 2026-12-23, see Step 3 results). Photos do not leave
the device yet (step 4). Target: 0.8, on branch `feature/attachments`
from `main` (0.7.6, `fffce8e`, build 1020). The 0.7.x releases are not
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

## Decisions (user: accepted as proposed, D1-D6 on 2026-12-21, D7-D9 on 2026-12-23)

- D1 Photos only; video later.
- D2 Long edge 1600 px, JPEG quality 80; at most 10 live photos per card.
- D3 Nothing is sent automatically. Photos travel only when a user presses
  Send photos and picks contacts or a TAK Server.
- D4 Withdrawing a card deletes its photo files on every device with the
  plugin. No automatic deletion after evacuation or handover yet.
- D5 Before the first photo on a device, a one-time reminder to avoid faces,
  name tapes and tattoos unless needed; it can be turned off in Settings.
- D6 Each photo may have a caption of at most 80 characters.
- D7 A photo taken or picked is an edit of the card, like a vital sign: it
  stays in the draft, and becomes an `att` record only when the card is saved.
  A new card can so get a photo before its first save. (The plan for 0.7.3
  saved and sent the card at once, which would now send a card its user has
  not saved.)
- D8 Giving up a draft deletes the photos only that draft has. A draft whose
  card someone else withdrew keeps its own photos until it is discarded, as it
  keeps its text; the photos already on the card go at once (D4).
- D9 The caption of a saved photo can be changed. Like any edit it waits in the
  draft and reaches others when the card is saved.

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
  `ioExecutor` (`casualtykit-io`, `atak/Repo.java:180`, `237`): removing many
  cards, full removal and, since 0.7.6, draft writes (`draftIo`, `566`) are
  queued there, and a card saved again before its delete runs is kept. Full
  removal (`removeEverything`, `1340`) writes a `wipe_pending` marker first
  (`186`) so `finishPendingWipe` (`1386`) completes an interrupted wipe on the
  next start, before any card is loaded. The files go in `wipeStorageFiles`
  (`1402`), which skips folders and spares what was saved after the wipe
  began. Markers are restored on a second queue, `casualtykit-markers` (`236`).
- `CardCodec` is the same in 0.7.6 as in 0.7.3, and unknown record kinds are
  still kept. The input bounds of 0.7.2 (`.pref` files up to 256 KB, PDF
  inflation up to 16 MB, no external entities in CoT) put no limit on the
  number or size of records.

New in 0.7.4 to 0.7.6, and what it means for photos
(`docs/plans/card-drafts.md`):

- Edits are kept as a `Draft` in the table `drafts` of `cards.sqlite`
  (database version 3) and are never sent. A draft holds the form as the
  `__casualtykit` text of `CotCodec` (`Draft.textOf`) and the card it started
  from as a card event (`base`).
- **Every form goes through that text.** `Ui.copy` (`atak/Ui.java:2499`) makes
  the form of a card with `CotCodec.toCot` and `casualtyFromCot`, draft or not.
  `CardBridge.applyEdit` then takes a record that is on the card and not on
  the form as removed by the user. So if `project` gives a casualty its photos
  and `CotCodec` does not write them, opening a card and saving it would void
  all its photos on every device.
- An edit is noticed by `CardBridge.held`, built from `fieldsOf` and
  `recordsOf`. A record missing from `recordsOf` makes no draft.
- `Rebase` moves a draft onto the card as it is now. It names what others
  changed from a fixed list of kinds (`VITALS`, `TX`, `WOUND`, `BURN`).
- Drafts go in `Repo.dropDraft` (`538`), `dropDrafts` (`545`) and
  `removeEverything`: on save, discard, local withdraw, removal of a card or an
  incident, and *Remove all drafts*. A received withdrawal keeps the draft.
- Without the database, drafts are in memory only. A draft or a card that
  cannot be read is left where it is and logged.
- The list starts from summaries (`Summary`), and the form of an opened card is
  a copy of the casualty in its summary. So a summary without the photos would
  void them on a save, as above. With them, "which cards name this photo" is
  answered from the summaries in memory, without decoding a card.
- The DD1380 images are recycled when their dialog closes, and
  `scripts/smoke_test.py` measures bitmap memory. App unit tests, instrumented
  tests that run inside ATAK and the smoke test are described in
  `docs/testing/android-test-plan.md`.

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
  `att` with the same `sha` that names the old one in `over`; the old one is
  voided with `reason="caption"`, much as a corrected time is voided with
  `retime` (D9). The new record keeps the
  time of the photo, so the order of the photos does not change. The file is
  the same one and is not sent again.
- When two devices add the same photo, one with a caption and one without, the
  caption shows.
- Two devices that change the same caption without sight of each other leave
  two live records. The caption written last shows, the same on every device;
  the card is not marked *TO CONFIRM*. "Written last" goes by the time of the
  `void` that came with the change, as for two corrections of one time
  (`Card.writtenAt`).
- Removing a photo: `void target="<att id>" reason="removed"` for every live
  `att` with that `sha`, or the photo would show again from the other record.
- Removing wins over a caption change made meanwhile on another device: an
  `att` is gone when it, or any record it replaced through `over`, was voided
  as `removed`. By the rules for vitals and treatments it would stay, as a
  time corrected on one side outlives a removal on the other. Adding the same
  photo again later is a new `att` without `over`, and shows.
- A card shows the live `att` records (not voided), oldest first. Live records
  with the same `sha` show once.
- The schema version stays `v="2"`. 0.7.1 to 0.7.6 keep and forward `att`
  (between devices on 0.7.3 in step 0, AT1; `AttachmentCompatTest` also passes
  on 0.7.6). Bumping `v` would make the 0.7.x releases drop the whole card from
  merging and forwarding.
- About 250 bytes per record: ten photos add about 2.5 KB to every send.

### Photos in the form and in a draft

- `Casualty` has a list of photos. `CardBridge.project`, `held` and
  `applyEdit`, `CotCodec` and `Summary` in both directions and the list of
  kinds in `Rebase` all know it, in one commit (step 1).
- `Summary.VERSION` goes to 4, so the first start of 0.8 makes every summary
  again from its event, once.
- `CotCodec` writes them as `<att>` children of `__casualtykit`, with the
  attributes of the record. That text has not been sent since 0.7, so this
  changes nothing on the network. The time is kept, as it is part of what
  tells one record from another (`Card.recordKey`).
- `applyEdit` compares photos by `sha`, not by the whole record: a new `sha` is
  added, a missing one removed, and another caption on the same `sha` is a
  caption edit.
- Merging a draft needs no question to the user: photos added on both sides
  stay, and one removed on either side is removed. *Also updated meanwhile*
  names photos.
- The text of a photo is about 250 bytes, so ten do not slow down the
  comparison after each tap. The image itself is never in the draft.
- *Discard edits* and *Remove all drafts* say how many photos go.
- The draft is kept before the camera or picker opens (`Ui.keepEdits`). A new
  card with nothing else on it has no draft at that point, and is in the open
  form only.

### Files on the device

- `atak/tools/casualtykit/attachments/<sha>.jpg`, written through
  `IOProviderFactory` so an encrypting IO provider applies where ATAK has one.
  Content-addressed: one file per `sha`, however many cards name it.
- Received files wait in `attachments/incoming/` until a card names their
  `sha`; unclaimed ones are deleted after 24 hours.
- A file is kept while something holds it:
  - a live `att` on a stored card that is not withdrawn;
  - a draft, for the photos on its form that are not on its `base`. Those on
    its `base` belong to the card: when the card loses one, the draft does not
    keep it;
  - the open form, from the moment the file is in place until the form is saved
    or discarded. This one is in memory only.
- Otherwise it is deleted: on `void`, on withdraw (local or received), on local
  delete, when a draft goes, and by a sweep at start.
- Which cards name a photo is looked up in the summaries, which are in memory
  for every stored card, also when there is no database. No new table is
  needed, and photos a 0.7.x device received records of are found after its
  update, as the summaries are made again.
- Deletions are queued on `ioExecutor` with the card deletes, and the check
  runs on that thread when the task runs, not when it is queued. So a card
  saved again before its delete runs keeps its photos, as it keeps the card,
  and a save, which stores the card and then drops the draft, never leaves a
  photo without a holder.
- The start sweep runs after the cards and drafts are loaded (`openAndLoad`,
  `loadDrafts`). For a card or draft that could not be read, and for a card in
  a newer format, it looks for the `sha` in the stored text, so their photos
  are not taken for unused. It does not run when the database did not open;
  no photo is deleted in such a run, as cards and drafts not seen may need it,
  and the next start that reads the database deletes what is not needed. The
  same goes for a card that could not be written.
- Full removal deletes the photos inside `wipeStorageFiles`, by its rules:
  photos of cards saved after the wipe began stay, and on the next start only
  files older than the wipe go. A file that is already there and is added
  again gets a new modification time for this reason. `tmp/` and `incoming/`
  are emptied.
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
3. Shrink: from Android 9 `ImageDecoder` decodes at the wanted size, at most
   1600 px on the long edge, and upright, whatever the format (HEIC too).
   Before, `BitmapFactory` with `inSampleSize`, turned as EXIF says. The result
   is drawn anew on white and written with `Bitmap.compress(JPEG, 80)`, so it
   has no EXIF or XMP, and no second image as in Ultra HDR.
   On a thread of its own (`casualtykit-photo`), one photo at a time, not on
   `ioExecutor`: shrinking took 0.14-0.18 s on the test phone and may take
   longer on older ones; it must not hold up card saves.
4. Hash, move to `<sha>.jpg`, delete the temporary file and add the photo to
   the form (D7). *Save + Send* and *Save only* wait while a photo is being
   made. If its card is no longer the open one, the photo goes to the draft of
   that card, which is made when there is none; if the card is gone, the file
   is deleted.
5. Find out by starting the camera and catching `SecurityException` (ATAK has
   no camera permission) and `ActivityNotFoundException` (no camera app).
   `resolveActivity` is no guide: it returned null once while the camera
   started. After either exception `ACTIVITY_FINISHED` still arrives with
   `RESULT_CANCELED`, so a result with no capture pending is ignored.
   Each request has a request code of its own, so a late result is not taken for
   that of the next one.
6. Errors: camera permission denied for ATAK, no camera app, cancelled,
   unreadable image, not enough space (keep 50 MB free): a message, nothing
   written.
7. Android may stop ATAK while the camera is open. The draft is then still
   there, the photo is not: the result goes to an ATAK that has not loaded the
   plugin yet. `tmp/` is emptied at start.

### Card screen

- A Photos section on the card: a row of thumbnails, Take photo, Pick photo,
  and the count. Thumbnails are made from the file at thumbnail size, off the
  UI thread, and not stored. They and the full-screen image are given back
  when the card or the pane closes, as the DD1380 images are.
- A photo not saved yet has a mark in the draft colour.
- A read-only card, and a draft whose card was withdrawn, show photos without
  Take, Pick, Edit caption and Remove.
- A photo the device does not hold shows as a grey tile "not on this device"
  with the author's callsign.
- Tap opens a full-screen view inside the pane with the caption, author, time,
  Edit caption, and Remove (with a confirmation). Both are edits too: they
  reach others when the card is saved, and *Discard edits* undoes them.
- Works in the 0.5 pane, full screen and split view.
- With ten photos Take and Pick are off, and the section says why. Photos that
  come from other devices can still take a card over ten (Q4).
- Until step 4 the section says that sending the card does not send the images
  (string `photo_stay`); step 4 replaces it.
- Strings in English and zh-TW.

### Sending and receiving

- Send photos on the card: `prepareSend` with a manifest made by
  `new MissionPackageManifest(name, <datapackage>/transfer/<random>)` and
  `setImportInstructions(false, true, ACTION_RECEIVED)`, one entry per
  saved photo the device holds, plus manifest parameters `casualtykit=1` and
  `card=<uid>`. ATAK shows its contact and server choice. The card itself is
  not in the package; it travels as usual. Photos still in a draft are left
  out and the dialog says so: a draft is never sent, and the receiver would
  have no `att` for them.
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
| 1 Core | `Entry.ATT`, `Card` add and live-attachments lookup, caption replace rule and removal over it; photos in `Casualty`, `CardBridge`, `CotCodec` and `Rebase` (see Photos in the form and in a draft); COT-SPEC, XSD (`__casualtykit_crdt`, `__casualtykit`) and example `.cot` | core tests pass, including the round trip of a card with `att` through the 0.7.x codec rules, and AT16 |
| 2 Store | `AttachmentStore`: shrink, strip, hash, file layout; holders and deletion rules on `ioExecutor`, drafts included; photos in the full-removal wipe; start sweep | debug op `att` adds a test photo to a card on the emulator; files appear and go as the rules say; instrumented tests for summaries made again after an update, and for AT17 |
| 3 UI | Photos section, capture and pick, draft photos, full-screen view, remove, reminder (D5), strings en + zh-TW | used end to end on the test phone, in pane, full screen and split view; AT18; `scripts/smoke_test.py` passes with bitmap memory back to where it was after closing a card with ten photos |
| 4 Send | Send photos, `ACTION_RECEIVED` handler, incoming folder | AT5 and AT6 pass on two emulators, mesh and TAK Server |
| 5 Large data | 2,000 cards with photos on some; list and card stay responsive; digest unaffected | numbers recorded here |
| 6 Docs | User manual page "Photos" in English and zh-TW with screenshots, CHANGELOG, the CasualtyKit guide in atak_docs | manuals build; guide built with the other pages |

## Tests

Numbers follow the research note.

| # | Setup | Check |
|---|---|---|
| AT1 | core test, then a 0.7.6 emulator between two 0.8 emulators | `att` survives decode, merge, encode and forwarding by 0.7.6, also when 0.7.6 edits the card in a draft and saves it; digests agree |
| AT2 | emulator | camera via ATAK's activity and `ACTIVITY_FINISHED`; ATAK camera permission denied in system settings; no camera app |
| AT3 | emulator | output JPEG has no EXIF (checked with exiftool); orientation right for all eight EXIF orientations |
| AT5 | two emulators, same LAN | package received without Import Manager touching the JPEGs; zip deleted; where ATAK extracted the files; whether it stays in the data package list or notifications |
| AT6 | two emulators and a TAK Server | as AT5 through the server; who can download the package hash from Enterprise Sync |
| AT10 | test phone | real camera app: does it also save to the gallery; size and time to shrink a 12 MP photo |
| AT13 | emulator | `CreateTempManifest(name, false, true, action)` behaviour on the receiver (part of step 0) |
| AT14 | three emulators | remove a photo on A: B and C delete the file; withdraw on B: A and C delete all files of the card |
| AT15 | emulator | full removal deletes the photos, `tmp/` and `incoming/`; force-stop ATAK during a full removal: the next start finishes it, photos included; start sweep removes unreferenced files; a card saved again before its queued delete runs keeps its photos; a photo added after the wipe began stays |
| AT16 | core test | a card with photos, opened and saved with no change, writes nothing; the same after a draft round trip (`Draft.textOf`, `casualty()`); a draft with a new photo, `Rebase` onto a card that got or lost one meanwhile; removing a photo two records name; a caption changed, also on two devices at once and in both merge orders: one photo, one caption, the same on both; a caption changed on one side and the photo removed on the other: the photo is gone on both |
| AT17 | emulator | a photo in a draft: force-stop ATAK, the photo is there; discard, *Remove all drafts* and removal of the incident delete the file, unless another card names it; save keeps it; a draft row that cannot be read keeps its photos through the start sweep |
| AT18 | emulator | take a photo on a new card before its first save; leave the card or select another while the photo is made; the card changes, or is withdrawn, while the camera is open; nothing is sent before Save |

Before each step is reviewed, run the checks of
`docs/testing/android-test-plan.md` that apply: core and app unit tests, lint,
the instrumented tests and the smoke test. The instrumented tests run on
emulators only (`ANDROID_SERIAL=emulator-...`), one at a time.

After every TAK Server test, delete the test rows and files it left on the
server.

## Step 0 results (2026-12-22)

Run on 0.7.3. On 0.7.6 only the core part was run again (2026-12-23,
`AttachmentCompatTest` 7 of 7); the device checks were not repeated.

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

## Step 1 results (2026-12-23)

Core only, plus one label (*Photos*) for the line that names what others
changed. New: `core/Photo.java`, `AttachmentTest` (AT16) and a check in
`SummaryTest` that the text of a form holds every field of a casualty, so that
the next field added cannot be lost the way photos would have been.

- Core tests 286 of 286, app unit tests, lint and both builds pass.
- 14 faults put in on purpose, one at a time, were each caught by a photo
  test: photos left out of the text, the summary, the comparison or the list
  of changes; a caption outliving a removal; any text taken for a hash; and so
  on.
- Ten photos with captions of 80 Chinese characters add less than 6,000 bytes
  to a card, of the 65,536 an event may have.
- Not run: anything on a device or emulator. An update from 0.7.6 with stored
  cards is checked in step 2.

## Step 2 results (2026-12-23)

New: `atak/AttachmentStore.java` (make small, write, delete); `Repo` says what
cards, drafts and open forms need (`photosHeld`). Step 3 calls `addPhoto` off the UI
thread, puts the photo on the form, and calls `releasePhotos` when the form is
saved, kept or given up. The debug ops `att`, `attremove`, `atts` and `wipe`
are in debug builds only. `wipe` refuses when any card or draft is not of the
test.

On emulator `supply-tablet`, ATAK 5.8.0.12:

| # | Result | Seen |
|---|---|---|
| Update | pass | four cards stored by 0.7.6, one of them with an `att` it received: all summaries made again (131 ms), stored events the same by SHA-256, the photo record known |
| AT3 | pass | all eight orientations upright, by `ImageDecoder` and by the way used before Android 9; place, make and time gone. Checked by reading the JPEG segments, not with exiftool |
| AT15 | pass | full removal leaves no photo or folder; one stopped half way (made up: marker and older files put there with ATAK stopped) is finished at the next start, and a card saved after it began keeps its photo |
| AT17 | pass | a draft's photo is there after a force-stop; discard and removal of the incident delete it unless a card names it; a draft that cannot be read keeps its photo. *Remove all drafts* was not run, as it takes every draft on the device |
| AT14 | partly | one device, the other's edits given to ATAK as received events: removal and withdrawal delete the files. Three devices: with step 4 |

All 92 instrumented tests pass, 19 of them new (`AttachmentStoreTest`,
`AttachmentFlowTest`); so do the core tests (289), app unit tests, lint, both
builds and the smoke test. Three faults put in on purpose were each caught by
`AttachmentFlowTest`.

Not run: the test phone, a real HEIC picture, an IO provider that encrypts,
and a full disk.

## Step 3 results (2026-12-23)

New: `atak/PhotoTaker.java` (camera, picker, photo thread),
`atak/PhotoImages.java` (images read off the UI thread and given back),
`atak/PhotoReminder.java` (D5); the Photos section and the full-screen view are
`Ui.Photos`. The reminder is shown once, before the first photo on the device.
Settings, and ATAK's settings page, turn it off; turned on again it is shown
once more.

On emulator `supply-tablet`, ATAK 5.8.0.12:

| # | Result | Seen |
|---|---|---|
| Camera | pass | the camera app of the emulator, through ATAK's activity: photo upright in the draft, `tmp/` empty, nothing in DCIM or Pictures |
| Pick | pass | a generated 3000x2000 JPEG through Android's photo picker |
| Errors | pass | no camera app (the app disabled): a message, nothing written. Permission refused, no picker, a file that is no picture and a cancelled camera: by test |
| AT18 | pass | `PhotoFlowTest`: a new card before its first save, also left with nothing else entered; another card opened; the card changed or withdrawn meanwhile; nothing on the card before Save |
| AT17 | pass again | a draft with a photo from the camera is there after a force-stop |
| Screens | pass | 0.5 pane, full screen with split view, English and zh-TW |
| Memory | pass | `scripts/smoke_test.py`: bitmaps 11.2 MB without photos, 12.2 MB with ten on the card, 19.5 MB with one open, 11.2 MB with the card closed |

A photo that was made after the pane was closed goes in the draft of its card.
If that card was withdrawn and had no draft, the photo is dropped and a message
says so.

On the test phone (Samsung, Android camera app, ATAK 5.8.0.12), with one test
card that was saved and never sent:

| # | Result | Seen |
|---|---|---|
| Camera | pass | 1600x1200, no EXIF, `tmp/` empty, no new file in the camera folder, on the form about 2 s after OK. Held sideways: upright. Held upright: not taken again, it passed in step 0 (AT10) and `AttachmentStoreTest` turns all eight ways |
| HEIC | pass | a generated 3000x2000 HEIC through the photo picker: a 1600x1067 JPEG, upright, no EXIF |
| AT17 | pass | draft and photo there after a force-stop |
| Start | pass | a photo file that nothing needed any more was deleted at the next start |
| Pane | changed | an open photo was small in the low pane of a phone held sideways. In a pane under 420 dp its caption and buttons are now beside it, which shows it about three times as large |

A phone has no full screen or split view (`fullScreenButton` needs 600 dp), so
those are checked on the tablet only.

On the last build, core and app unit tests, lint, both builds, all 103
instrumented tests on `supply-tablet` in one run and the smoke test pass. The
release build has none of the debug operations. The phone was tested just before
the change to the drafts described below.

Two test runs failed on the way, and neither fault was in the photos:

- `vitalsOutsideTheLimitsAreCalledOut`: its message was still behind those of the
  test before when its 25 s were over. `Live.said` now counts from the last
  message heard.
- Four tests of `BurnFlowTest`, right after a cold start: a fault of the drafts,
  there since 0.7.6. What a dialog saves was put in the draft only when ATAK's
  window got the focus back, and Android's System UI had just stopped responding
  (its record is from the start of that run). With the notification shade held
  down the same four failed in the same way. The edits are now also looked at
  every second while another window has the focus (`Ui.Watched`). With the shade
  down the class passes; `aDialogIsKeptThoughTheFocusDoesNotComeBack` checks it
  and fails without the change.

## Open questions

- Q1 D1-D8: decided, see Decisions.
- Q2 Caption edits: decided, see D9.
- Q3 Should a device that receives a withdrawn card's photos later (a late
  package) drop them at once? (Proposed: yes.)
- Q4 Max photos per card: refuse the 11th, or allow more with a warning? Two
  devices that each add photos can go over ten when their cards merge; all are
  then shown, and only adding more is refused.
- Q5 WinTAK plugin: planned only (README). When it comes, it must keep and
  pass on `att` even before it shows photos.
