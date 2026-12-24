# Large-data test plan (plugin 0.7)

Goal: find where the plugin slows down, sends too much, or breaks when one
incident or the whole device holds many cards. Sizes set by the user: one
incident with more than 20 and more than 40 cards; all incidents together
with more than 100 and more than 200 cards.

## Devices and setup

- Emulator A (`emulator-5554`, AVD `typesafe-atak-api36`), cold boot with
  `-no-snapshot -gpu host` and `/sdcard/atak/opengl.broken`
  (see atak_docs `docs/ATAK_Android_Emulator_OpenGL_Troubleshooting.md`).
- Local TAK Server (localhost only), `adb reverse tcp:8089 tcp:8089`.
- PyTAK sims SIM-ALPHA, SIM-BRAVO and SIM-CHARLIE send the cards; they also
  record what A sends.
- A already holds the user's 20 old-format cards and R01. They stay
  untouched; the counts below are test cards on top of them.
- No `adb root` (A froze right after it once). Card files are readable under
  `/sdcard/atak/tools/casualtykit/`; prefs through `run-as`.

## Test data

- Only `CASKIT-E2E-LD…` uids, names `E2E-LD…`, incidents `E2E-LD1` to
  `E2E-LD5`. Cards spread over a small area so the map shows them together.
- Mixed content: precedence A–E, statuses, some with vitals, treatments and
  wounds; about one card in ten in the old format (v1).
- One heavy card, `CASKIT-E2E-LD-HEAVY`: 100 vitals, 40 treatments, 30
  wounds and 50 field edits from three devices.

## Stages

| Stage | Cards added | Incident E2E-LD1 | All test cards |
|---|---|---|---|
| S1 | 25 | 25 | 25 |
| S2 | 20 | 45 | 45 |
| S3 | 60 over LD2–LD5 | 45 | 105 |
| S4 | 100 over LD2–LD5 | 45 | 205 |

Cards arrive from the sims at a steady rate (about 5 per second), then in
one burst of 50 at S4.

## Measures at every stage

1. Receiving: time from the sim's send to the card in A's file; cards lost
   or duplicated; what A sends back (rows per card in the DB, F5 jitter).
2. List: time to open the list; scrolling to the bottom; search (`E2E-LD`
   and one exact name); an A–E filter; the handover switches.
3. Overview / incident screens and the 9-line for E2E-LD1 (line counts must
   match the cards).
4. Card screen: open time of an ordinary card and of the heavy card;
   timeline view of the heavy card; an edit and save on the heavy card.
5. Start: ATAK restart, time until the plugin logs the server link and the
   list shows all cards.
6. Map: all markers present; pan and zoom stay responsive.
7. Resources: ATAK memory (`dumpsys meminfo`), size of the card folder,
   ANR or frame-drop warnings in logcat.
8. Reconnect: at S4, drop A's link (`adb reconnect` or reverse removal),
   let the sims edit 20 cards, restore it, and check A catches up without a
   resend storm.

Times are read from logcat and from UI dumps or screenshots; a stopwatch
reading by screenshots is enough (seconds, not milliseconds).

## Pass bounds (proposed)

- No lost or duplicated cards; hashes of the user's cards unchanged.
- List, search and card screens open in under 2 s at S4; the heavy card in
  under 3 s.
- A sends at most one reply per received card that it knew more of.
- No ANR, no crash, no freeze.

A miss is recorded as a finding, not fixed during the run.

## Clean up (every run)

- Debug `forget` of every `CASKIT-E2E-LD…` uid, ATAK restart, no E2E card
  left in the list or on the map.
- Hash check of the user's 20 cards and R01 against the baseline.
- Delete only this run's rows on TAK Server (count first, report counts).
- Delete extracted credentials; stop the sims and loops by PID.

## Run 1 results (2026-12-16, APK 0.7-c9088e0b)

Emulator A only (`typesafe-atak-api36`, Java heap limit 192 MB, 60 Hz),
three PyTAK sims, local TAK Server. Evidence: `build/e2e/ld/` (notes.md has
a corrections section that overrides earlier S4 lines). Timings are
"not settled .. settled" bounds from screencaps.

| Measure | S1 (25) | S2 (45) | S3 (105) | S4 (205) |
|---|---|---|---|---|
| Lost / duplicated / replies | 0 / 0 / 0 | 0 / 0 / 0 | 0 / 0 / 0 | 0 / 0 / 0 |
| Receive latency, median (max) | 0.75 s (1.13) | 0.09 s (0.29) | 0.17 s (0.56) | 5.56 s (9.58) at 5/s |
| Main-thread stall, worst | 331 frames | – | 611 frames | 693 frames (11.5 s) |
| List open | 1.92 s | – | ≤1.69 s | 2.13–3.13 s (1 sample, after crash) |
| Search, broad match | – | – | 3.25 s whole word | ~1.8 s per key |
| Overview / 9-line counts | match | match | match | match |
| Normal card open | – | – | ≤0.82 s | ≤0.96 s |
| Heavy card open | 2.29–3.04 s | 1.95–2.66 s | 2.45–3.24 s | 2.93–3.03 s (clean) |
| Restart to server link | 39.6 s | 36.2 s | 41.5 s | 39.1 s |
| PSS | 400 MB | 493 MB | 404 MB | 444 MB (after crash) |
| Card folder | 424 KB | 584 KB | 1064 KB | 1868 KB |

Reconnect (measure 8): after link-up A resent only its own unsent card
(no storm). Stale copies of 20 cards got exactly one reply each
(0.85–2.42 s). A resend of all 184 known cards changed nothing and drew no
reply.

### Against the pass bounds

- No lost or duplicated cards, user hashes unchanged: **pass**.
- At most one reply per card: **pass**.
- Screens under 2 s at S4: card screens pass; list open and broad search
  **miss**.
- Heavy card under 3 s: **at the bound** (2.93–3.03 s), no margin.
- No ANR, crash or freeze: **fail** (one OOM crash; 5–11 s stalls at S3
  and S4; 0 `ANR in` lines).

### Findings

- **LD1 OOM crash at S4.** ATAK died at 205 cards with
  `OutOfMemoryError` (AttachmentWatcher, TAKFileObserver, then a JNI abort
  in `Feature.getTraits`). Java heap was 185/192 MB before the last two
  cards arrived. Cause not isolated; heap growth per received card or map
  item is the first guess.
  *Closed (2026-12-16): the list rebuilt itself for every received card; redraws
  are now throttled (84e36d2), and ADR 0001 removed the per-card cost. See
  "LD1 fix and retest".*
- **LD2 Markers vanish after ATAK restart** for cards received over the
  network; only cards A saves or resends come back. At S3 the S1/S2
  markers were already gone before the restart. The plugin's CoT carries
  no `<archive/>` and `Repo.start()` does not seem to re-place markers for
  stored cards (from reading the code, not verified).
  *Cause confirmed on the phone (2026-12-16): ATAK keeps no marker received
  over the network across a restart, stale or not, and staleness alone does
  not remove one; only cards resent from the send log came back. Fixed: 3 s
  after start the plugin puts back, on this device only, the marker of every
  stored card that is not withdrawn, from its stored event dated now.
  Measured with 10,011 cards: all back in 74–81 s, no reads of the put-back
  markers, no rows sent.*
- **LD3 Receiving slows with card count.** The same 5/s feed gave a median
  of 0.17 s at S3 and 5.56 s at S4, with main-thread stalls up to 11.5 s.
  *Closed (2026-12-16) by ADR 0001 phase 2b: on the phone, 10,000 cards
  at 15/s kept a median of 0.29 s or less; see "LD3 and LD6 on the
  physical phone".*
- **LD4 Heavy card open sits at 3 s** with 132–177 skipped frames on
  every open.
  *Closed (2026-12-19): the card screen looked up each row's record by
  reading the whole card again; it now builds one index per section
  (`CardBridge.records`). On the phone 499–526 ms → 129–151 ms; see "LD4
  and LD5 on the physical phone".*
- **LD5 No catch-up after reconnect.** Edits sent while A was offline were
  not received in the 60 s after link-up (TAK Server does not replay them;
  inference).
  *Closed (2026-12-19) by ADR 0002 (card digests). The phone confirmed the
  server does not replay: 0 of 4 missed changes in 3 min after reconnect;
  the first digest exchange then fetched all 4. See "LD4 and LD5 on the
  physical phone".*
- **LD6 List open over 2 s and ~1.8 s per key on broad search at S4.**
  *Closed (2026-12-16) by ADR 0001 phase 2b: on the phone, 30–39 ms to
  open the list and 9–35 ms per key with 10,000 cards; see "LD3 and LD6 on
  the physical phone".*
- **LD7 Oddities:** each received crdt card logs `received` twice
  (news=true, then news=false 30–50 ms later); an adb blip dropped
  `adb reverse` without a `server link down` line; Gboard crashed on its
  own heap limit twice (emulator only).
  *Double `received` fixed (2026-12-18): ATAK raises an add and then a
  refresh for one received event, and the plugin read the marker on both;
  a card saved here was also read back from its own marker. The plugin now
  skips a marker that holds the same card at the same place as when it was
  last read or dispatched here. Phone run phone10-ld7: `news=false` lines
  433 (phone9) → 2, both deliberate stale copies; moves, forget and resend,
  withdraw and restart checks pass.*

Not run: A–E filter at S4, handover switches (they write prefs). S4
measures 2–7 ran on the process restarted after the crash.

### Cleanup

205 `CASKIT-E2E-LD…` uids forgotten; 22 card files remain, all
byte-identical to the setup snapshot; the 12 plugin prefs are unchanged;
the list shows the 21 cards of S0. TAK Server: 1778 rows deleted (ids
> 8240, this run's uids and sims); kept A's own SA rows (52) and 12
t-x-d-d rows, 3 of them from this run's sims (random row uid).

## LD1 fix and retest (runs 2 and 3, 2026-12-16)

Cause of LD1: with the list pane open, every received card that changed
something rebuilt the whole list at once (`onRemoteChange` → `showList()`),
and each rebuild had ATAK write out every 9-line item to count the requests.
In run 1, 90 such cards gave 88 rebuilds of 0.7–1 s each. The UI thread fell
behind, and the Java heap rose with the backlog (159 MB, back to 81 MB
between phases, then 190/192 MB in the burst) until OutOfMemoryError.

Fix: redraws for changed cards (received or local) are throttled. At most
one is pending; each starts at least 300 ms after the last and at least
twice as long after it as that redraw took. The requests-button count is
cached and recounted only when a 9-line item on the map changes. A debug
line `redrew for cards in N ms` records each redraw.

Run 2 was stopped early for a machine shutdown. Run 3 repeated run 1's
sequence (preload to 105 with the list open, ATAK restart, S4 with the list
open) without a screencap loop during the streams. Evidence:
`build/e2e/ld/r2/`, `build/e2e/ld/r3/`.

| S4, list pane open | Run 1 | Run 2 | Run 3 |
|---|---|---|---|
| ATAK crash / ANR | OOM crash | 0 | 0 |
| Java heap, highest | 185/192 MB | 56 MB | 56 MB |
| Skipped frames, worst | 693 | 98 | 74 |
| Receive latency, steady median (max) | 5.56 s (9.58) | 7.46 s (10.66) | 0.0 s (0.20) |
| Receive latency, burst median (max) | 3.86 s (7.02) | 5.38 s (9.68) | 2.36 s (4.36) |
| List redraws for cards | ~1 per card | not logged | 7 for 45 cards, 3 for 45 |
| Lost / duplicated / replies | 0 / 0 / 0 | 0 / 0 / 0 | 0 / 0 / 0 |
| Broad search per key | ~1.8 s | 1.55 s | 1.33 s |
| Heavy card open | 3.03 s | 4.10 s | 2.35–2.89 s |
| End state (226 cards, board) | match | match | match |

The crash and the heap growth are gone in both runs with the fix. The
latency difference between runs 2 and 3 is not explained by the fix (both
have it): run 2 had a screencap loop during the streams, no ATAK restart
before S4, a slow server write and Gboard in an out-of-memory loop. Gboard
crashed on its own 192 MB heap limit throughout run 3 too (15 times, from
boot, with 21 cards); it is an emulator keyboard issue, not ATAK. The list
open times of run 3 (1.62–4.48 s) were each disturbed by a Gboard restart
and are not counted. LD3, LD4 and LD6 stay open for a run without Gboard
interference.

## LD3 and LD6 on the physical phone (2026-12-16)

Runs 1–3 were on emulator A, where Gboard ran out of memory and disturbed
the timings. Phases 2a and 2b of ADR 0001 were then tested on the phone
R5CX12QZWLR (ATAK 5.8.0.12) with the same 10,000 generated cards
(`CASKIT-E2E-LD00001`–`LD10000`, 100 heavy, 1,000 v1), fed with the list
pane open. Evidence: `build/e2e/ld/phone2/` (phase 2a build) and
`build/e2e/ld/phone3/` (phase 2b build). Same phone, same cards, same
steps; only the plugin build differs.

| At 10,000 cards | Phase 2a (phone2) | Phase 2b (phone3) |
|---|---|---|
| Server to phone, median / p90 / max, last 2,000 cards | 20.7 / 22.8 / 24.1 s (15/s) | 0.29 / 4.69 / 6.2 s (15/s) |
| Server to phone, median, 4,000–6,000 cards | 10.5 s (5/s) | -0.01 s (15/s) |
| List refresh per received card, median (max), 8,000+ | 337 ms (626) | 13 ms (76) |
| List open (`list built`) | 182–201 ms | 30–39 ms |
| Back from a card to the list | 172–199 ms | 28–39 ms |
| Search per key, `E2E-LD0999` | 164–283 ms | 9–35 ms |
| Filter A on / off | not measured | 9–11 ms |
| Load at start | 8.0 s | 0.7 s |
| Skipped frames during the feed | not logged | none |
| ATAK crash / ANR | 0 / 0 | 0 / 0 |

Negative medians mean the phone's log time came before the server's row
time (clock offset, about 0.1 s).

**LD3 closed.** With phase 2b the phone kept up with the feed at three
times run 1's rate: the median stays under 0.3 s at every count, against
5.56 s at 205 cards in run 1. The cost per received card no longer grows
with the card count (13 ms median at 8,000+), so the UI thread does not
fall behind. The tail still rises a little with the count (p90 1.2 s
at 2,000 cards, 4.7 s at 10,000; max 6.2 s), far below phase 2a's
20 s median.

**LD6 closed.** List open, back to the list, search and filter all stay
under 40 ms at 10,000 cards, against the 2 s bound.

Not closed by these runs:

- **Cards lost in a fast feed.** 6 of 10,000 cards (phone3, 15/s) and 126
  (phone2, up to 20/s) never reached the phone. ATAK raised no
  `item_added` for them, so they were lost before the plugin: the server's
  queue to the phone, the `adb reverse` link or ATAK's CoT intake. Resent
  at 5/s, all arrived. This is the same gap as LD5: nothing fetched what was
  missed. *Since ADR 0002 the next digest exchange fetches them; the
  2026-12-19 phone run lost none at 15/s, so the repair is not yet seen on a
  real loss.*
- **LD4** on the phone: the heavy card opens in 465–515 ms in both builds
  (under the 3 s bound) and skips about 55 frames on most opens. The cost
  is the card screen, not storage. *Closed 2026-12-19 (459d211).*
- The emulator was not rerun; its numbers above stay as recorded.

## LD4 and LD5 on the physical phone (2026-12-19)

Phone R5CX12QZWLR, ATAK 5.8.0.12, local TAK Server (localhost only) through
`adb reverse`, sims SIM-ALPHA/BRAVO/CHARLIE. Evidence:
`build/e2e/ld/phone11-ld5/`. The sims have no plugin, so the other side of
a digest exchange was scripted with the core `Digest` class (the same code
the plugin runs).

**LD4**, heavy card (100 vitals, 40 treatments, 30 wounds), four opens per
build and one timeline open:

| | Before (0.7 de210ad1+) | After (record index) |
|---|---|---|
| `card … built in` | 499–526 ms | 129–151 ms |
| Choreographer skipped frames | 59–62 per open | no line (under its threshold) |
| Screen settled | +0.57..0.82 s | +0.22..0.48 s |
| Timeline (142 rows) settled | +0.39..0.57 s | +0.11..0.30 s |

**LD5**, card digests (ADR 0002):

| Check | Result |
|---|---|
| Gap, before the change | 3 edits and 1 new card sent while the phone was offline: 0 received in 3 min after reconnect |
| Start digest | `11 cards in 16 buckets` (the user's v1 card does not take part); all summaries remade once for version 3 |
| Catch-up | 4 of 16 buckets differed; 6 cards came back, the 4 missed ones `news=true` 1.4–2.7 s after the digest; the next exchange found no difference |
| Phone answering | a digest missing 4 cards: `4 of 16 buckets differ, 5 card(s) to send`; first send 1.41 s later, then 200–303 ms apart; only test cards sent |
| Answer not needed | 3 queued answers dropped when equal copies arrived first (9 of 12 sent) |
| Card made offline | sent by the existing link-back resend; the next digest found no difference |
| Fast feed, 60 at 15/s | all 60 arrived this time, so nothing to repair; a digest found no difference |
| Removed here, then digest | 3 cards removed on the phone came back at the next exchange (expected, see ADR 0002) |
| Digest events on the map | no map item for `CASKIT-DIGEST-*` uids; marker counts equal card counts |
| Setting 「補齊頻率」 | Fast: `catch-up every 5, next in 286 s`; Default: `every 15, next in 790 s` |

Not covered: a second device with the plugin answering (scripted instead),
0.6.1 receiving a digest, and a fast feed that actually lost cards.

## Photos up to each limit with 10,000 cards (2026-12-24)

Phone (Android 17, ATAK 5.8.0.12), offline, debug build 0.7.6
(1020) of `feature/attachments`. 10,000 generated cards
(`CASKIT-E2E-LP00000`–`LP09999`) next to 1 other card. Photos of noise, about
470 KB each, ten on a card, added until the limit refused one. "Start" is
from `am start` to `loaded … stored cards`, two cold starts per limit;
"plugin reload" is stopping and starting only the plugin, three times.

| | No photos | 400 MB | 800 MB | 1.6 GB | 3.2 GB |
|---|---|---|---|---|---|
| Photos here | 2 | 863 | 1,715 | 3,420 | 6,829 |
| Bytes used | 938,530 | 399,958,558 | 799,777,014 | 1,599,892,973 | 3,199,618,934 |
| Own photo over the limit | – | refused | refused | refused | refused |
| Received photo over the limit | – | not kept | not kept | not kept | not kept |
| That card still saves | – | yes | yes | yes | yes |
| Start of ATAK until the cards are there | 8.9–9.5 s | 11.1–12.5 s | 12.8 s | 10.8–13.7 s | 12.7–14.7 s |
| of it, reading the cards | 1.0 s | 1.3–1.4 s | 1.6–1.7 s | 1.4–1.6 s | 1.4–1.7 s |
| Photo files checked, after the cards | <0.1 s | 0.2 s | 0.5 s | 0.8–0.9 s | 1.5–1.6 s |
| Plugin reload | – | 0.5–0.6 s | 0.6–0.7 s | 0.8–0.9 s | 0.7 s |
| List open (`list built`) | 24–59 ms | 20–55 ms | 36–44 ms | 23–52 ms | 30–60 ms |
| List scrolled, late frames | 0.34% | 0.17% | 0.17% | 0.35% | 0.35% |
| Card with ten photos open (`built in`) | 36–45 ms (no photos on most) | 50–77 ms | 50–71 ms | 45–62 ms | 49–71 ms |
| ATAK memory after a start (PSS) | 610–664 MB | 516–625 MB | 582–591 MB | 608–640 MB | 612–620 MB |
| with a photo open | – | 669 MB | 667 MB | 668 MB | 668 MB |
| 20 s after browsing | – | 686 MB | 685 MB | 692 MB | 685 MB |
| Bitmaps, photo open / after | – | 33.7 / 22.1 MB | 33.4 / 21.8 MB | 33.0 / 21.5 MB | 32.8 / 21.3 MB |
| Battery after filling | – | 40.1 °C | 41.5 °C | 41.7 °C | 42.1 °C |

With 1 card and no photos ATAK started in 9.4 s and took 575 MB. No crash
and no ANR. Memory does not grow with the photos stored. The phone was 37–40 °C
warm in the runs with photos, which may be part of their longer starts.

- A picture of 8000 × 6000 (4.6 MB) was made 1600 × 1200 (414 KB) in 0.16 s; the
  same file received from another device was not kept.
- The limit of ten photos on a card is in the form only: a card saved with
  eleven by a debug op kept all eleven.
- Removing the 10,000 cards took the 6,829 photo files with them, in about 55 s
  on the storage thread. 0 test cards and 0 photos were left, also after a restart.
  The other card had the same SHA-256 before, at every limit and after.
- **Fixed (2026-12-24): ATAK froze while many photos were deleted.** Closing a card waited for the lock
  on the photo store (`AttachmentStore.release` on the UI thread) until all of them were gone. On
  supply-tablet the list came back 0.2 s after *Back*, but 7.4 s after it while 852 photos were deleted. With
  6,829 photos on the phone the deletion took about 55 s, so there it could be as long.
  The cause, the change and the times after it are in `docs/plans/photo-attachments.md`, *Deleting many
  photos*. Times on the phone are in the next section.

Evidence: `build/e2e/phone-limit/phone/results.json`. Not covered: real
photos in such numbers, and sending while the store is full with a second device.

## Removing many photos on the phone (2026-12-24)

The same phone, offline, with the debug build before the fix and the one with it. Test cards with ten
photos of about 470 KB each were removed by their prefix (`forgetprefix`), next to 1 other card. Each step began
0.3 s after the removal, with 850 photos in a removal of its own, with 6,800 all in one. The times are
from just before the tap or debug command to the plugin's log line, so they include starting that command.
Photos were added by a debug command, not with the camera.

| While they are deleted | Alone | 850 before | 850 now | 6,800 now |
|---|---|---|---|---|
| Back to the list | 0.1 s | 5.3 s | 0.1 s | 0.5 s |
| Open a card with photos | 0.1 s | 0.1 s | 0.1 s | 0.1 s |
| Add a photo and save the card | 0.2 s | 5.6 s | 0.2 s | 0.2 s |
| Save a new card | 0.1 s | 0.1 s | 0.1 s | 0.1 s |
| Open Settings | 0.1 s | 0.1 s, see below | 0.1 s, see below | 0.1 s |
| UI thread held up at most | 0.1 s | not measured | 0.16 s | 0.32 s |
| All photos gone | | 5.0–5.9 s | 4.7–5.8 s | 38 s |
| Lock held for one file at most | | the whole deletion | 37 ms | 36 ms |
| Markers taken off the map | | 85 in 0.09–0.13 s | 85 in 0.10–0.15 s | 680 in 1.0 s |

- With 850 photos Settings was opened when 0.3 to 0.4 s of the deletion were left, so that step says little
  there. With 6,800 it was opened about half way.
- The build before the fix had no `uiwatch`; its times say that the UI thread stood still for about 5 s.
- Taking the markers off is part of the 0.5 s and 0.32 s with 6,800. It was 7.0 s for 681 cards on supply-tablet.
- 0 test cards and 0 photos were left, also after a restart. The other card had the same SHA-256 throughout.
  There were no photos before the test. No crash.

Evidence: `build/e2e/phone-limit/phone/removal.json`. Not covered on the phone: a full removal
and *Remove photos* in Settings, as both reach cards that are not test cards; real photos; 6,800 before the fix.
