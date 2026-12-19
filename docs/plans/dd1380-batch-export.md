# DD Form 1380 batch export (phase B): requirements and plan

Status: accepted (2026-12-19); B0 to B2 done, B3 onward to do. The
user's answers to the open questions are under "Decisions" at the end. Phase A (one card) is
`docs/plans/dd1380-export.md`; this plan expands its R7 and step B1.

## Goal

Export many casualty cards at once as DD Form 1380: one PDF with an index,
or one ZIP of images with an index table. Use cases: handing a whole
incident to an MTF or a higher echelon, keeping a paper record of a
mass-casualty event, and sending all cards to a unit without the plugin.

The single-card export stays as it is. A batch reuses its mapping
(`Dd1380`), layout (`Dd1380Sheet`), words (`Dd1380Text`), Android painter
and file actions (`Dd1380Export`).

## What the code gives us today

- `Dd1380.of(Casualty, Options)` builds a `Form` from a `Casualty`; it needs
  no full `Card`. The card screen exports `copy(c)` from the store.
- ADR 0001 phase 2b: `CasualtyStore` holds every `Casualty` in full, read
  from the summaries (about 19 MB at 10,000 cards). `CardCache` (256 full
  `Card`s) is not on the export path. So a batch never decodes a card event:
  the memory risk is the drawing (Form, Sheet, bitmaps, PDF pages), not the
  cards.
- A changed card is a new `Casualty` object in the store, so holding the
  references taken at the start of a batch keeps a consistent snapshot at no
  copy cost.
- `Dd1380Sheet(Form, Painter metrics)` lays out a form with a metrics-only
  painter; `pageCount()` is then known without drawing (2 + continuation
  pages).
- `Dd1380Export.write` draws all pages of one card into one `PdfDocument` and
  writes it; images are drawn one page at a time into a 200 dpi bitmap
  (about 1067 × 1628 px, 6.9 MB ARGB) that is recycled after `compress`.
- The form backgrounds are cached decoded (about 15 MB a side, one language
  at a time) in a static map; the asset PNGs are 120–170 KB each.
- The list (`Ui.fillList`) shows a card when `ListFilter.Snapshot.shows(...)`
  lets it through, the search words match, and the board pick (A–E) allows it.
  Rows have only a click handler (`ListAdapter.isEnabled` is false, no long
  press): a select mode is new UI.
- `baseName` uses the last 4 characters of the uid; in a batch these collide
  (`…LD00001` and `…LD10001`). `freeName` only checks `.pdf`, `-front.` and
  `-back.`.
- ATAK refuses to send a Mission Package over the device preference
  `filesharingSizeThresholdNoGo` (MB, default "20" in the 5.5.1 `atak-civ`
  tree; to confirm in the 5.8 SDK).

## Requirements

### R1 Choosing the cards

- R1.1 Three ways, all from the list screen:
  1. **Shown now**: exactly the cards the list shows (current incident or all
     incidents, the filter, the search and the board pick), in list order.
  2. **Picked**: a select mode on the list. A new EXPORT button on the list
     enters it; each row gets a check box; "all shown" and "none" buttons; a
     count; and an "Export N" button. Search and filter still narrow the rows
     while selecting; picks hidden by a narrower search stay picked and are
     counted ("12 picked, 3 not shown").
  3. **One incident**: from the overview's incident card, every card of that
     incident, ignoring the list filter and search (the hidden dead and
     handed-over cards are included).
- R1.2 The selection is a snapshot taken when the user confirms: the list of
  `Casualty` references in order. Cards that arrive or change during the
  export are not in it; the index page says when the snapshot was taken.
  A card removed during the export is still exported as it was.
- R1.3 The confirm dialog states the count and what is left out: "312 cards.
  Not included: 14 deceased hidden by the filter, 3 handed over." with a tap
  to include them (same as the list footer's quick buttons).
- R1.4 Withdrawn cards are never in a batch (they are not on the list).
  Cards of a newer plugin version are included and marked (R5.3 of phase A).
- R1.5 Order: list order (open first, by precedence, then time of injury; the
  dead last), as `CasualtyStore.sorted()`. For "one incident", the same order.

### R2 Output

- R2.1 **PDF**: one file. Pages: the index (R3), then for each card its
  front, back and continuation pages, Letter or A4 as in phase A. Every card
  page footer is the phase A footer; the index pages carry the batch footer
  (R3.4).
- R2.2 **PNG / JPEG**: one ZIP. Entries:
  `index.csv`, `index.pdf` (the index pages only, same as in the PDF), and
  per card `NNNN-DD1380-CAS-<last 4 of uid>-front.png`, `-back.png`,
  `-cont1.png`… where `NNNN` is the card's number in the index (zero padded
  to the width of the count). The number keeps the order and makes names
  unique.
- R2.3 `index.csv`: UTF-8 with BOM, CRLF, one row per card: number, label,
  name, unit, incident, EVAC (form value), status, time of injury (as on the
  form), Battle Roster #, uid, pages (PDF) or file names (ZIP), newer-version
  flag. Column headings in the form language. (Name and roster are health
  record data: the CSV is inside the same file as the forms, so this adds no
  new exposure.)
- R2.4 File names (never the casualty's name or Battle Roster #):
  `DD1380-BATCH-<count>-<yyyyMMdd-HHmmss>Z.pdf` or `.zip`; with parts,
  `…Z-part1of3.pdf`. `-2`, `-3` are added when the name is taken (all batch
  names checked, not only `.pdf`).
- R2.5 A file is written under a temporary name (`….partial`) and renamed
  when complete, so a stopped or failed export never leaves a file that looks
  finished.

### R3 Index pages

- R3.1 First pages of the PDF (and `index.pdf` in a ZIP), on the same page
  size as the cards. Heading: "DD Form 1380 batch", the selection ("Incident
  X", "Shown in list: filter …, search '…'", or "Picked by hand"), card count,
  snapshot time (Z), device callsign, plugin version.
- R3.2 One row per card: number, label, EVAC, status, time of injury, first
  page number in the PDF (ZIP: the file prefix). 43 rows per page (B2
  layout); 500 cards make 12 index pages.
- R3.3 Page numbers need two passes: pass 1 builds each card's `Form` and a
  metrics-only `Dd1380Sheet` to get `pageCount()`, keeps only the count
  (an `int` per card), and drops the form; the index page count follows
  from the card count. Pass 2 draws the index, then each card again from its
  `Casualty`. Pass 1 at 10,000 cards is about 10,000 mappings and layouts
  (to measure; expected a few seconds on the phone).
- R3.4 Index footer: `Generated by CasualtyKit <version>, <count> cards, part
  <i> of <n>, at <UTC time>`; in zh-TW for the Chinese form.
- R3.5 Words in English and zh-TW in `Dd1380Text` (headings, column names,
  status and EVAC names), as the form language.

### R4 Size limits and parts

- R4.1 At most 500 cards per file (phase A R7.4). More cards are split into
  parts of equal size (1,200 cards → 3 parts of 400), each with its own index
  of its own cards and "part i of n". All parts of one batch share the
  snapshot time in their names.
- R4.2 Byte sizes, measured in B0 (2026-12-19, see "B0 results"): a PDF
  embeds each form background once per file (about 528 KB), then about
  1.6 KB per page in English; 500 cards make about 2.5 MB. Images at 200 dpi
  are about 350 KB per PNG and 290 KB per JPEG, about 845 KB and 690 KB per
  card: a 500-card ZIP is about 420 MB (PNG) or 345 MB (JPEG), too large to
  share or send, so for image ZIPs bytes, not the 500-card cap, set the
  part size wherever a byte limit applies (R4.3, R4.4).
- R4.3 **Send as Mission Package**: each part must stay under the device's
  `filesharingSizeThresholdNoGo` (read at run time, MB). For Send, parts are
  sized by the smaller of 500 cards and the byte budget (90 % of the limit
  divided by the measured bytes per card of that format, with continuation
  pages counted from pass 1). Each part is its own Mission Package, offered
  one after the other through `prepareSend` (contacts once, then the same
  destination for every part if ATAK allows; otherwise once per part). When
  even one part would exceed the limit, the dialog says so before anything is
  written.
- R4.4 **Share**: one share sheet with all parts (`ACTION_SEND_MULTIPLE`).
  Above 50 MB in total the dialog warns that mail and messaging apps may
  refuse the files.
- R4.5 **Free space**: before starting, the estimate (B0 bytes per page ×
  pages from pass 1) is checked against free space in `atak/export/`; below
  estimate + 50 MB, the export does not start and says why.

### R5 Memory and threading (500–10,000 cards)

- R5.1 One batch job at a time per device, on one background thread
  (`casualtykit-dd1380-batch`). A second request while one runs shows the
  running job's progress instead.
- R5.2 Per card: build the `Form`, lay out the `Sheet`, draw its pages,
  drop both. Never hold more than one card's form, sheet or bitmap. The
  snapshot holds only `Casualty` references (already in memory) and the page
  counts from pass 1.
- R5.3 Images: one page bitmap, reused for every page of the batch (same
  size), compressed straight into the open ZIP entry (`ZipOutputStream`,
  stored without recompression for PNG/JPEG); no temporary image files.
- R5.4 PDF: `PdfDocument` is drawn page by page and keeps finished pages in
  native memory until `close` (B0: about 15 KB per page, 18 MB for 1,200
  pages of 500 cards; a zh-TW form adds 22–25 MB once for the font). That is
  far below the 150 MB bound, so 500 cards per PDF part stands. The Java
  heap limit on the phone is 256 MB; drawing 500 cards peaked at 101 MB and
  fell back after GC.
- R5.4a Since 2d15867 the single-card export
  passes the single-card PDF through `PdfText.plain(byte[])` after
  `writeTo` into a `ByteArrayOutputStream`, so the whole file is held in
  memory two or three times over. For a batch PDF of tens of MB that is too
  much on a 192 MB heap. B0 measured it: the byte-array path adds about
  10 MB heap for a 1.6 MB zh-TW file and took 0.05–1.6 s (1.6 s for the
  2.5 MB 500-card English PDF, which needed no change, more than half the
  job). Settled: the batch writer streams `writeTo` to the `.partial` file,
  then runs `PdfText.plain(File, File)` from it to a second file that
  replaces it when the text layer changed. That pass reads the file once
  and copies byte ranges, so it needs no size threshold (P2, see "P2
  results"; the 4 MB threshold set before it is dropped). The single-card
  export keeps `PdfText.plain(byte[])`, which runs the same scan.
- R5.5 Form backgrounds stay decoded once per language for the whole job;
  the language cannot change within a batch.
- R5.6 The list, map and card screens stay usable: the job runs at
  background priority, takes no lock that the UI or the CoT path waits on
  (reads `Casualty` references, not the store), and posts progress at most
  every 250 ms. Done-when for this: list open, search per key and receive
  latency during a 500-card export stay within the large-data bounds (LD6
  figures: under 0.3 s per key, no ANR, no skipped-frames burst).
- R5.7 The job keeps running when the pane is closed or the device screen
  turns off (ATAK keeps the process); it does not survive ATAK being killed
  (the `.partial` file is removed at the next start).

### R6 Progress and cancel

- R6.1 While a batch runs, the list screen shows a progress strip at the top:
  "DD1380 export: 212 of 500 (part 1 of 2)", a bar, and Cancel. The
  overview and card screens show a one-line strip with the same tap target.
- R6.2 An Android notification with the same progress is not planned
  (open question Q5).
- R6.3 Cancel stops between cards (a card's pages are finished first, under
  1 s); the `.partial` file of the current part is deleted. Parts already
  finished are kept and listed (open question Q4).
- R6.4 On finish: a dialog lists the files and their sizes, with Open, Share
  and Send as in phase A (R3.4). On failure (out of space, write error):
  the error, and finished parts are kept.

### R7 Where files go

- R7.1 `atak/export/dd1380/` as in phase A; batches are files directly in it
  (no sub-folder), named per R2.4.
- R7.2 Nothing is written elsewhere; no temporary files outside the export
  folder.

### R8 Form language and page size

- R8.1 One language per batch (English official form or zh-TW), from the
  dialog, defaulting to `casualtykit.dd1380_lang`; the index uses the same
  language.
- R8.2 Page size Letter or A4 from the dialog, defaulting to
  `casualtykit.dd1380_page`; the ZIP images ignore it (phase A R1.3), but
  `index.pdf` uses it.

### R9 LAST 4 with many cards

- R9.1 No per-batch LAST 4 entry: one typed number cannot belong to many
  casualties. Each card's Last 4 comes from its Battle Roster # when that
  follows the form's rule (phase A R2.12), otherwise blank, to be written by
  hand.
- R9.2 First responder Last 4: phase A always writes the device's "My last
  4". In a batch most cards may have other first responders (cards received
  from other devices). Proposed: fill it only on cards whose First Responder
  name equals this device's callsign; otherwise blank (Q3).
- R9.3 The index shows no Last 4.

### R10 Privacy

- R10.1 The phase A notice (once per device) also covers batches. The batch
  confirm dialog adds one line: "This file holds the health records of N
  people." Not stored state.
- R10.2 No new ID data; file names hold no names or roster numbers (R2.4).

### R11 Quality

- R11.1 Core unit tests (R12).
- R11.2 Phone measurements and the done-when of the step table.
- R11.3 Debug op `dd1380batch` (count, format, part size) so device tests run
  without the UI, logging pass 1 time, time per card, heap and native heap
  every 50 cards, and file sizes.

## Design

- `core/…/Dd1380Batch.java` (plain Java):
  - `Plan plan(List<Casualty> cards, Options o, Limits l)`: pass 1. Returns
    per-card page counts, the parts (card ranges), index pages per part and
    each card's first page number. `Limits` holds max cards per part and an
    optional byte budget with bytes per page.
  - `Index index(Plan p, int part, Dd1380Text w)`: the rows and heading of
    one part's index, laid out in pages.
  - `String csv(Plan p, int part, …)`: `index.csv` text.
  - Entry names and batch file names (R2.2, R2.4).
- `core/…/Dd1380IndexSheet.java`: draws index pages through the same
  `Painter` as `Dd1380Sheet`, so the Java2D test painter and the Android
  painter both draw it.
- `app/…/atak/Dd1380Batch` job (in `Dd1380Export` or a new class
  `Dd1380BatchJob`): one static running job; `start(snapshot, options,
  action)`, `cancel()`, `progress()` with a listener the `Ui` registers while
  a screen is shown. Writers: `PdfDocument` (pages streamed in, then
  `writeTo` the `.partial` file) and `ZipOutputStream` (entries streamed).
- `Ui`: EXPORT button on the list header (next to the filter), select mode
  (check boxes on rows, a select bar replacing the A–E board while on),
  incident export on the overview card, batch dialog (format, page size,
  language, action, the count and what is left out), progress strip, finish
  dialog.
- `Dd1380Export.send` per part; `share` with all parts.

## Tests

Core (`core/src/test`, run in CI):

- Plan: page counts with and without continuation; parts of 500 for 499,
  500, 501, 1,200 and 10,000 cards (sizes equal, nothing lost or repeated,
  order kept); byte-budget parts; first page numbers including index pages.
- Index: rows per page; heading per selection type; zh-TW and English words;
  a 3-card and a 120-card index drawn with the Java2D painter, reference
  images under `docs/img/dd1380/` (`batch-index-*.png`), checked by eye once.
- CSV: BOM, CRLF, quoting of commas, quotes and new lines in names and units,
  Chinese text round trip.
- Names: entry names unique for 10,000 cards whose uids share the last 4;
  batch names never hold name or roster; `-2` when taken.
- Scale: pass 1 for 10,000 generated cards (the large-data generator's
  cards) finishes on a desktop JVM in a measured time, and retained heap
  after it returns is the page-count array only (checked roughly with
  `Runtime` before and after a GC).
- LAST 4: batch forms have the roster-derived Last 4 or blank, never a
  typed one; responder Last 4 per R9.2.

Phone (R5CX12QZWLR, ATAK 5.8.0.12, test cards `CASKIT-E2E-LD…` only, user
cards untouched and hash-checked as in the large-data plan):

| Check | Pass when |
|---|---|
| B0 measure: PDF 50 / 200 / 500 cards; PNG, JPEG 50 cards | bytes per page, time per card, peak heap and native heap recorded |
| 500 cards, PDF, Letter, English | one file, index pages correct, opens in a PDF viewer; no OOM, no ANR |
| 500 cards, PDF, A4, zh-TW | same; Chinese index and forms |
| List during export | search per key under 0.3 s, list open under 1 s, cards still received (debug lines) |
| 1,200 cards | 3 parts of 400, each with its own index |
| 10,000 cards, PDF | 20 parts; or stopped by the free-space check with a clear message |
| Cancel at 50 % | `.partial` removed, finished parts kept, list unchanged |
| Pane closed and reopened mid-export | progress strip back, file complete |
| Send, PDF over the Mission Package limit | split into parts under the limit; each part received on a second device or TAK Server |
| Share 2 parts | share sheet with both files |
| Picked mode | 7 picked across a search change; exactly those 7, in list order |
| One incident | all its cards, including hidden dead |
| ATAK killed mid-export | `.partial` removed at next start; no other file changed |

## Plan

| Step | Work | Done when |
|---|---|---|
| B0 | Measure `PdfDocument` and image sizes on the phone (debug op on the single-card writer, looped) | numbers for R4.2 and R5.4 recorded in this file; part limits set. *Done 2026-12-19: see "B0 results".* |
| B1 | Core: `Dd1380Batch` plan, parts, names, CSV + tests | core tests pass for 10,000 cards. *Done 2026-12-19: see "B1 notes".* |
| B2 | Core: index pages (`Dd1380IndexSheet`), words en + zh-TW, reference images | index images checked by eye. *Done 2026-12-19: see "B2 notes".* |
| B3 | App: batch job, PDF writer, `.partial` and rename, debug op `dd1380batch` | 500 cards in one PDF on the phone via the debug op; heap stays flat |
| B4 | App: ZIP writer (images, `index.csv`, `index.pdf`) | 50-card PNG and JPEG ZIPs open on a PC |
| B5 | UI: list EXPORT, select mode, incident export, batch dialog, progress strip, cancel, finish dialog; strings en + zh-TW | used end to end on the phone; list usable meanwhile |
| B6 | Share and Send per part with the Mission Package byte budget | parts received; over-limit message shown |
| B7 | User manual page (atak_docs) and phase A plan's B1 row pointing here | built with the other pages |

Each step is its own commit, after the user's review. B0 changes no shipped
behaviour (debug op only) and may be dropped from the commit if the user
prefers to keep only the numbers.

## Open questions

The recommended answer is first.

- **Q1 Output for images:** (a) one ZIP with images, `index.csv` and
  `index.pdf`; (b) loose files in a sub-folder; (c) offer PDF only for
  batches and drop PNG/JPEG there.
- **Q2 Part size:** (a) at most 500 cards per part for save and share, and
  for Send the smaller of 500 and the Mission Package byte limit; (b) 500
  cards always, and Send refuses parts over the limit; (c) a part size the
  user sets.
- **Q3 First responder Last 4 in a batch:** (a) only on cards whose First
  Responder equals this device's callsign; (b) on every card, as the single
  export does now; (c) never in a batch.
- **Q4 Cancel:** (a) keep finished parts, delete the part in progress;
  (b) delete everything of the batch.
- **Q5 Progress outside the pane:** (a) a strip on the plugin's screens
  only; (b) also an Android notification with Cancel.
- **Q6 What "shown now" means:** (a) exactly what the list shows, board pick
  included, with the left-out counts in the dialog; (b) ignore the board pick
  and the search, use only incident and filter.
- **Q7 Index in a ZIP:** (a) both `index.csv` and `index.pdf`; (b) CSV only.
- **Q8 Select mode entry:** (a) an EXPORT button on the list header that
  opens a choice "shown now / pick cards"; (b) long press on a row starts
  select mode.

## B0 results (phone R5CX12QZWLR, 2026-12-19)

Debug op `dd1380measure` (`Dd1380Measure`), 500 test cards: a fifth heavy
(30 vitals, 12 treatments, 8 wounds, 900-character NOTES), a fifth with
700-character NOTES, the rest light. Evidence in `build/e2e/b0/`.

| Run | Cards | Pages | Time | Heap start→peak (MB, limit 256) | Native start→peak→after close | Bytes | Per page | `PdfText.plain` |
|---|---|---|---|---|---|---|---|---|
| PDF Letter en | 50 | 120 | 0.4 s | 59→68 | 237→238→235 | 724,027 | 6,033 | unchanged, 48 ms |
| PDF Letter en | 200 | 480 | 1.0 s | 59→88 | 238→246→239 | 1,312,933 | 2,735 | unchanged, 260 ms |
| PDF Letter zh-TW | 200 | 480 | 1.3 s | 59→93 | 245→278→270 | 1,612,301 | 3,358 | rewritten, 473 ms |
| PDF Letter en | 500 | 1,200 | 3.0 s | 59→101 | 237→261→239 | 2,492,298 | 2,076 | unchanged, 1,582 ms |
| PNG ZIP en | 50 | 120 | 9.6 s | 59→62 | 277→297 | 42,242,608 | 352,021 | – |
| JPEG ZIP en | 50 | 120 | 2.2 s | 59→63 | 250–296→443–451 | 34,557,440 | 287,978 | – |

Every file opened without repair; the ZIPs' 120 images decoded. Findings:

- PDF parts of 500 cards are safe in memory and small (R4.2, R5.4).
- Image ZIPs are limited by bytes: about 59 PNG or 72 JPEG cards per 50 MB.
- JPEG encoding raised native memory by 150–200 MB once (not per image)
  until the next GC. The measuring op made a new bitmap per page; B3/B4
  reuse one bitmap (R5.3) and B4 measures native memory again.
- No skipped frames or ANR were logged during the runs, but the runs were
  short (2–10 s) and the list was not open; R5.6 is still to be checked in
  B5. The Mission Package limit was not read on this device; B6 reads it.

### B0 at scale: 20 to 10,000 cards

Same phone and op, now with `part` (equal parts of at most N cards) and
`keep=false` (each file deleted after measuring). 10,000 test cards
`CASKIT-E2E-BS-*` were loaded first (15 min 06 s; 0 lost). With 10,000
cards stored, the heap after GC was 171 of 256 MB (59 MB with 500).
Evidence in `build/e2e/b0-scale/`.

PDF Letter, parts of 500 cards (heap and native in MB, peak over the run):

| Cards | Parts | Bytes | Time | ms/card | Peak heap | Peak native | `PdfText.plain` per part |
|---|---|---|---|---|---|---|---|
| 20 | 1 | 606,783 | 0.54 s | 26.8 | 176 | 343 | unchanged, 38 ms |
| 100 | 1 | 921,748 | 0.75 s | 7.5 | 185 | 347 | unchanged, 0.1 s |
| 200 | 1 | 1,317,294 | 1.17 s | 5.9 | 198 | 352 | unchanged, 0.3 s |
| 500 | 1 | 2,504,608 | 3.39 s | 6.8 | 218 | 368 | unchanged, 1.8 s |
| 1,000 / 2,000 / 3,000 | 2 / 4 / 6 | 5.0 / 10.0 / 15.0 MB | 6.7 / 13.5 / 20.4 s | 6.7–6.8 | 218–219 | 369–371 | unchanged, 1.8–1.9 s |
| 5,000 | 10 | 25,042,690 | 35.4 s | 7.1 | 221 | 371 | unchanged, 2.0 s |
| 10,000 | 20 | 50,098,364 | 64.5 s | 6.45 | 219 | 371 | unchanged, 1.7 s |
| 2,000 zh-TW | 4 | 12,036,197 | 15.9 s | 7.95 | 219 | 404 | rewritten, ~3.0 MB per part, 2.3 s |

PDF Letter, one file (no parts):

| Cards | Bytes | Time | ms/card | Peak heap | Peak native | `PdfText.plain` |
|---|---|---|---|---|---|---|
| 1,000 | 4,479,336 | 8.9 s | 8.9 | 218 | 386 | 6.0 s |
| 2,000 | 8,443,684 | 31.7 s | 15.8 | 218 | 421 | 26.8 s |
| 3,000 | 12,414,873 | 81.6 s | 27.2 | 229 | 459 | 72.8 s |
| 5,000 | 20,360,833 | 494 s | 98.8 | 251 | 528 | 479 s |
| 10,000 | 40,200,646 | 23.2 s before `plain` | – | 219 | 704 | OutOfMemoryError (asked for 80.4 MB, 45 MB free) |

The 10,000-card file was drawn (15.2 s) and written (7.1 s); only the
byte-array `plain` pass failed. The error was caught and ATAK kept running.

Image ZIPs (JPEG parts of 60 cards, PNG parts of 50):

| Format, cards | Parts | Bytes | Time | ms/card | Peak heap | Peak native |
|---|---|---|---|---|---|---|
| JPEG 20 / 100 / 500 | 1 / 2 / 9 | 13.8 / 69.3 / 346.5 MB | 1.1 / 4.9 / 24.7 s | 49–57 | 171–178 | 433–639 |
| JPEG 2,000 | 34 | 1,386,588,200 | 105 s | 52.5 | 181 | 625 |
| JPEG 10,000 | 167 | 6,934,001,515 | 579 s | 57.9 | 178 | 619 |
| PNG 20 / 100 / 500 | 1 / 2 / 10 | 16.8 / 84.5 / 422.4 MB | 4.7 / 20.3 / 103 s | 203–235 | 176–177 | 439–519 |
| PNG 1,000 | 20 | 845,390,990 | 216 s | 216 | 178 | 526 |

A kept 500-card PDF (1,200 pages) opened without repair; a kept 60-card JPEG
ZIP held 144 images that all decoded (1067×1628). Findings:

- **Parts of 500 cards keep memory flat up to 10,000 cards**: every part
  starts at heap 171 MB and peaks at 219–221 MB, native at 371 MB. Time
  grows linearly (6.5–7.1 ms per card); 10,000 cards take about a minute.
  The heap margin is about 35 MB with 10,000 cards stored, so R5.2 (one
  card's form at a time) matters.
- **One file without parts does not scale**: `PdfText.plain` on a byte
  array grows faster than the file (4.5 MB 6 s, 8.4 MB 27 s, 12.4 MB 73 s,
  20.4 MB 8 min near the heap limit) and fails at 40 MB. This confirms the
  500-card cap (R4.1). The 8 MB threshold in R5.4a was too high (an 8 MB
  file takes about 27 s in `plain`); the user lowered it to 4 MB (about
  6 s). English parts of 500 cards are 2.5 MB and zh-TW 3.0 MB, so real
  parts stay below it.
- **Image ZIPs**: JPEG 48–58 ms and PNG 203–235 ms per card. Native memory
  stays on a plateau across parts, not growing: JPEG 10,000 (167 parts)
  started parts at 461 MB native on average in the first 50 and 454 MB in
  the last 50. Release is late (592 MB at the start of the second part of
  100 cards), so B4 still reuses one bitmap (R5.3). A full 10,000-card JPEG
  export is 6.9 GB and nearly 10 minutes; R4.5 (free space) must stop it
  before it starts on most devices.
- **UI**: the runs had only the map open. No ANR or `AndroidRuntime` error;
  the GC pauses logged were at most 6.3 ms. A zero count of Choreographer
  lines does not show smooth frames (a 1 s main-thread stall during cleanup
  logged none either), so R5.6 is still to be checked in B5 with the list
  open.

### `PdfText.plain` made linear (P1)

The slow `plain` pass was quadratic: it found each object with
`Matcher.find(from)`, and on Android every such call resets the matcher,
which copies the whole file to the regex engine again. It now walks the file
with one `find()` pass and skips matches inside objects already read, and
looks for a `stream` keyword only inside the object. Measured on the same
phone with 3,000 cards stored (post-GC heap 89 MB, so heap and total time
are not comparable with the 10,000-card store above; `plain` time depends on
the file, so it is). Evidence in `build/e2e/b0-p1/`.

| Run | `plain` before → after | Total before → after | ms/card after |
|---|---|---|---|
| en, part 500, 500 cards | 1,838 → 104 ms | 3.39 → 1.62 s | 3.24 |
| en, part 500, 3,000 cards | 1,909 → 104 ms per part | 20.4 → 9.0 s | 3.02 |
| en, one file, 1,000 cards | 5,960 → 171 ms | 8.9 → 2.6 s | 2.63 |
| en, one file, 2,000 cards | 26,791 → 312 ms | 31.7 → 5.1 s | 2.56 |
| en, one file, 3,000 cards | 72,831 → 422 ms | 81.6 → 7.4 s | 2.47 |
| zh-TW, part 500, 2,000 cards | 2,354 → 135 ms per part | 15.9 → 6.8 s | 3.41 |

The pass is now about 0.14 ms per card and the batch export is about twice
as fast. A zh-TW 500-card file (1,200 pages) run through the fixed `plain`
on the host had 0 characters in U+2F00–2FDF or U+F900–FAFF (4,722 before)
and opened without repair. The 4 MB threshold in R5.4a no longer guards
time; it still guards heap, since the byte-array pass holds the file about
five times over. P2 below removes it.

### `PdfText.plain` from file to file (P2)

`PdfText.plain(File, File)` reads the PDF once, object by object, through a
64 KB window, skips stream data by its length, and writes the copy by byte
ranges; only the ToUnicode objects are held. `plain(byte[])` runs the same
scan over the array. It leaves alone a file it cannot rewrite safely,
including one with an indirect stream length. On the desktop JVM a 40 MB
file took 0.14 s with the heap up 11 MB. The debug op now uses it, and its
kept file is the rewritten one. Phone, 10,000 cards stored (post-GC heap
171 MB, as in "B0 at scale"), evidence in `build/e2e/b0-p2/`:

| Run | `plain` | Total | ms/card | Peak heap | Before (B0 at scale) |
|---|---|---|---|---|---|
| en, part 500, 500 cards | 88 ms, unchanged | 1.74 s | 3.48 | 220 MB | `plain` 1,838 ms, total 3.39 s |
| en, one file, 5,000 cards | 328 ms, unchanged | 12.4 s | 2.47 | 219 MB | `plain` 479 s at heap 251 MB, total 494 s |
| en, one file, 10,000 cards | 561 ms, unchanged | 24.1 s | 2.41 | 219 MB | OutOfMemoryError in `plain` |
| zh-TW, part 500, 2,000 cards | 115–122 ms per part, rewritten | 7.4 s | 3.70 | 219 MB | `plain` up to 2,354 ms per part, total 15.9 s |

During the 10,000-card pass the heap went from 186 to 217 MB; no array of
the file's size was made. A kept zh-TW 1,000-card file (2,400 pages, the
rewritten one) opened without repair and had 0 characters in U+2F00–2FDF
or U+F900–FAFF; a kept English 10,000-card file (40 MB, 24,000 pages)
opened without repair. Parts of 500 cards stay the rule for sharing (R4.1),
but the text-layer pass no longer limits the file size.

## B1 notes (2026-12-19)

`core/.../Dd1380Batch.java`, tested by `Dd1380BatchTest`:

- `plan(cards, pages, newer, limits, snapshot)` copies the list (the
  snapshot), asks each card's page count once (pass 1) and keeps an `int`
  and a `boolean` per card. Without a byte limit the parts are the fewest of
  at most 500 cards, of equal size; with one (Send) they are equal when equal
  parts fit, otherwise filled in order. A card larger than the budget gets a
  part of its own and `fits()` is false, so B6 can say so before writing.
- Pass 1 for 10,000 cards (a fifth with continuation pages) took 1.4 s on
  the desktop JVM with the real layout and kept about 0.6 MB.
- Index pages: `INDEX_ROWS` comes from the index layout (43 rows, B2).
- Card numbers count over the whole batch, so a card keeps its number and
  entry name in whichever part it lands.
- `index.csv`: a cell a spreadsheet would read as a formula (`=`, `+`, `-`,
  `@` first) gets a leading apostrophe, since names and units are typed.
  The zh-TW headings use the plugin's existing words (事故, 受傷時間,
  後送順序) and the form's EVAC values (緊急、優先、一般).
- `options(base, card, callsign, myLast4, newer)` gives each card's form
  options: never a typed Last 4 (R9.1) and the responder Last 4 only on the
  device's own cards (R9.2, Q3).

## B2 notes (2026-12-19)

`core/.../Dd1380IndexSheet.java`, tested by `Dd1380IndexSheetTest`:

- Index pages are drawn in the card area and framed like a continuation
  page, so the app places them on Letter or A4 as it places a card.
- Heading: title with "INDEX i of n", the selection line
  (`Dd1380Text.byIncident`, `byList`, `byHand`), "N cards, part i of n",
  and the snapshot time, device callsign and plugin version. Columns: No.,
  Label, EVAC, Status, Time of injury, Page. A thin rule every 5 rows; a
  card from a newer plugin version is marked "newer" after its label.
- In a ZIP's `index.pdf` the numbers are zero padded, as the entry name
  prefix, and the last column counts the card's image files instead of a
  page number.
- zh-TW: words as the zh-TW form and the plugin use them, times in Taiwan
  time, and the "unofficial translation" line at the foot.
- Reference images: `docs/img/dd1380/batch-index-3-1.png` (English, list
  selection), `batch-index-120-1..3.png` (three index pages) and
  `batch-index-3-zh-1.png` (zh-TW, ZIP mode).

## Decisions (2026-12-19)

The user took the recommended answer to every question:

- Q1 (a): images go in one ZIP with `index.csv` and `index.pdf`.
- Q2 (a): at most 500 cards per part; for Send, the smaller of 500 and the
  Mission Package byte limit.
- Q3 (a): the first responder's Last 4 only on cards whose First Responder
  is this device's callsign.
- Q4 (a): Cancel keeps finished parts and deletes the part in progress.
- Q5 (a): progress shows on the plugin's screens only.
- Q6 (a): "shown now" is exactly what the list shows, board pick and search
  included, with the left-out counts in the dialog.
- Q7 (a): a ZIP holds both `index.csv` and `index.pdf`.
- Q8 (a): an EXPORT button on the list header opens "shown now / pick
  cards".

## Follow-ups seen while planning (not part of this plan)

- The single-card export always writes "My last 4" as the first
  responder's Last 4, also on cards another person made (same question as
  Q3).
