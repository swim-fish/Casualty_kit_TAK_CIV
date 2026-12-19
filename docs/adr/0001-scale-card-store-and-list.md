# ADR 0001: Scale the card list and the card store

- Status: accepted (2026-12-16); phases 1, 2a and 2b implemented and tested on
  the phone with 10,000 cards (see the large-data test plan). Phase 3 (delta
  sync) is ADR 0003 (`0003-delta-sync.md`).
- Scope: plugin 0.7, `feature/crdt-sync`. Phases 1 and 2 here; delta sync
  (phase 3) is ADR 0003.

## Context

The large-data test (`docs/testing/large-data-test-plan.md`) ran 205 test
cards plus the 21 user cards on an emulator with a 192 MB Java heap. After the
LD1 fix (c34574f) nothing crashes at that size, but the design keeps work that
grows with the number of cards on the UI thread.

What the code does today:

- **List screen**: one `ScrollView` holding a `LinearLayout`. `fillList` builds
  a full row (about 15 views) for every card that passes the filter. Every
  redraw, search keystroke and filter tap rebuilds all of them. At 226 cards a
  redraw takes 0.2–0.7 s (run 3, `redrew for cards in N ms`).
- **Start**: `Repo.start()` reads every `tools/casualtykit/*.cot` file, parses
  the event, decodes the card and projects it, then calls `refreshIcon` (two
  `deepFindUID` lookups) for every card. It probably runs on the UI thread, in
  the plugin's `onStart`; this has not been checked yet.
- **Memory**: every card is held twice, as a `Card` in `Repo.cards` and as a
  projected `Casualty` in `CasualtyStore`. About 24 call sites read
  `store.sorted()` or `store.get()`.
- **Storage**: one file per card, holding the card's CoT event, written in full
  on every change. The card itself is XML inside the event (`CardCodec`).

Measured on a desktop JVM with the core library (scratch benchmark, cards with
6 vitals, 3 treatments and 2 wounds, 3.3 KB of XML each):

| Cards | Parse + project all | Heap held | Sort | Search scan |
|---|---|---|---|---|
| 1,000 | 1.1 s | 11 MB | 5 ms | 18 ms (cold) |
| 2,000 | 1.6 s | 23 MB | 1 ms | 2 ms |
| 10,000 | 8.4 s | 118 MB | 4 ms | 9 ms |

ART on a phone or emulator is several times slower than this. Filtering and
sorting are cheap even at 10,000 cards, while building views and loading
everything at start are not. Holding 10,000 full cards would take most of the
192 MB heap, which ATAK itself already uses about 55 MB of.

Target sizes: 1,000 and 2,000 cards must work; 10,000 is measured but not
required in this ADR.

## Decision

### Phase 1: no change to storage or protocol

1. **Recycled list.** The list screen becomes a `ListView` with a
   `BaseAdapter`. The title, A–E board, buttons and search field are header
   views; the status lines, overview/settings buttons and disclaimer are footer
   views. Only visible rows exist, and rows are rebound, not rebuilt.
   `ListView` is used instead of `RecyclerView`, which would add a dependency
   that is not known to load in the plugin's classloader.
   - Changes to the cards or the filter recompute the filtered row list (an
     O(n) scan, about 10 ms at 10,000 cards) and call `notifyDataSetChanged()`.
     The list keeps its scroll position, and the search field keeps focus and
     the keyboard because the headers are not rebuilt.
   - The search haystack of a card is built once per refresh, not three times
     per card per keystroke.
   - Elapsed-time clocks belong to the bound row views, so only visible rows
     tick and recycled rows never update a stale card.
   - The redraw throttle from LD1 stays. Scroll restore in `redrawForCards`
     and `redrawForSettings` handles the list screen, which is no longer a
     `ScrollView`.
2. **Load off the UI thread.** `Repo.start()` reads and decodes the files on a
   background thread. It registers the CoT listener and the map listeners only
   after loading finishes, on the UI thread, and then sweeps the casualty
   markers already on the map once. So no event is merged against a store that
   is still loading. An event merged before its card was loaded would look like
   a new card, and `arrived()` would overwrite the stored file and lose state
   that was never sent.
   - Until loading ends, `Repo.loaded()` is false. The list shows a loading
     line. Saving, importing, `setMissingNationality`, `updateIcon` and
     `oldFormat` wait for the load or run again after it.
3. **Marker lookup.** First measure `deepFindUID` on the emulator at 1,000
   items. If it is not effectively constant time, keep a uid → marker map from
   the `ITEM_ADDED` and `ITEM_REMOVED` events and the start sweep. Replace the
   per-card `refreshIcon` loop at start with the one sweep.
4. **Timing lines.** Debug builds log the time of the start load, list open,
   each search refresh, and redraws (already logged). Emulator timings come
   from these lines, not from screencaps, which the Gboard OOM loop on the
   emulator disturbs.

### Phase 2a: SQLite store, same memory model

- A `CardStorage` interface in `core`: `loadAll()`, `put(uid, kind, event)`,
  `remove(uid)`, plus the send log. `Repo` uses it in place of direct file
  access.
- `SqliteCardStorage` stores one row
  per card: `uid` (primary key), `kind` (`crdt`, `legacy` or `newer`), `event`
  (the CoT text exactly as it is written or received today, which the legacy
  and newer-version paths rely on), and `updated`. Writes run in one
  transaction.
- The database is opened with `IOProviderFactory.createDatabase(File)`
  (`com.atakmap.database.DatabaseIface`, in the 5.8 SDK), so an encrypted IO
  provider still applies, and lives at `tools/casualtykit/cards.sqlite`.
- **Migration** copies the `.cot` files and the send log into the database
  once, reads every event back and compares it with its file, and only then
  records that it is done. The files are then moved to `migrated/` (decision
  below); they are never rewritten.
- **When the database cannot be used** (it does not open, or the copy does not
  verify), that run keeps the cards in files as before and writes nothing to
  the database. The next start copies the files again into an emptied
  database, so a half-finished copy never overrides the files.
- **Card files found after the copy** (an older version run since) are stored
  when the database does not hold their card; otherwise the database wins.
  Either way they are moved to `migrated/`.
- Migration is one-way: an older plugin installed afterwards finds no card
  files. Back up `tools/casualtykit` on a device before installing a build with
  the database there for the first time.
- **Full removal in Settings** (requested 2026-12-16): under 「移除資料」 a new
  option removes the database and every card it holds on this device. A
  first dialog says what will be removed. A second dialog then asks for
  confirmation, and only after it is accepted is the data removed. Nothing is
  sent to other devices. The `.cot` files kept in `migrated/` are removed
  with it (decided 2026-12-16). Markers leave the map as for removing a card.
  The rest of that run keeps files; the next start makes a new database.
  Tests never press this option on a device holding the user's cards.
- Gain: no directory of thousands of files, atomic writes, and the same model
  everywhere else. Start time does not improve, because the stored form is the
  same XML. Phase 1's background load covers that.

### Phase 2b: summary-driven list (needed beyond about 2,000 cards)

- **As built (2026-12-16):** a desktop measurement at 10,000 cards found the
  full `Card` objects take 103 MB and the projected `Casualty` objects 19 MB,
  and decoding the XML events takes about as long as projecting them. So:
  - Each row gets one `summary` column (schema version 2): the projected
    casualty in full, plus the card's latest handover (team and device),
    whether it has conflicts, and its handovers for the team and place
    suggestions. It is a length-prefixed text encoding (`core/store/Summary`),
    read without XML: 10,000 decode in about 0.1 s on a desktop.
  - `CasualtyStore` keeps holding full `Casualty` objects, now read from the
    summaries. The screens are unchanged, and nothing can save a partial
    casualty over a card.
  - Full `Card` objects are no longer all held: `CardCache` knows every uid and
    holds the 256 used last; others are decoded from their event when opened,
    merged, edited, sent or converted.
  - The list asks the filter settings once per redraw instead of several
    times per card, which was most of a redraw at 10,000 cards.
- **Target (decided 2026-12-16):** phase 2b is the goal. Phase 1 at 2,000
  cards took 34–47 s to load on the emulator, about 17 ms per card, because
  every card is parsed in full at start. On a phone (SM-S9260) the same 2,000
  cards loaded in 3.0 s, about 1.5 ms per card: about 15 s and the heap of
  10,000 full cards remain the reason for 2b.
- **Keeping the summaries right (updates and drift):**
  - A summary is always computed from the full card by the same
    `CardBridge.project`, and is written in the same transaction as the card's
    event. There is no code path that writes one without the other.
  - Every summary starts with its format version (`Summary.VERSION`). A
    plugin update that changes the projection or the summary raises it; at
    start, rows whose summary is missing, of another version or unreadable are
    made again from their event during the load and stored in one write (the
    first start after an update is slower, once: 12.2 s for 10,000 cards on the
    phone, against 8.0 s for a full load in 2a; later starts read them in 0.5–0.7 s).
  - A test checks every field of `Casualty`, `Injury`, `Vitals` and
    `Treatment` round-trips, so a field added later cannot be left out of the
    summary unnoticed.
  - Settings that change what a summary shows without changing the card are
    not baked in: the summary records that the card gives no nationality, and
    the device's default is applied when it is read (and again when the
    default changes). The language only affects display.
  - A full card opened, merged, edited or sent is always decoded from its
    event, never rebuilt from the summary. A summary is only for listing,
    counting and searching.
  - A debug `verify` command recomputes every summary from its event and
    reports any difference. Device tests run it after every stage, and a
    difference fails the test.
  - If a row's event cannot be decoded, the row is kept as it is, logged and
    left out of the counts with a visible note. It is never dropped silently.
- SQLite keeps the space of deleted rows for new rows, so the file never
  shrinks by itself: 10,000 test cards removed left 31.7 MB for one card. After
  every batch removal and once after start, a background thread runs `VACUUM`
  when more than half of the file and more than 5 MB are unused. Deleting and
  recreating the file is not used: `VACUUM` leaves the old file whole if it
  fails, and full removal already deletes the file.
- This is a larger refactor of the `store.sorted()` and `store.get()` callers.
  It is a separate commit after 2a. Holding 10,000 full cards is not an
  option. Its gain is measured against a 10,000-card baseline taken on the 2a
  build on a phone.

## Consequences

- The list, start-up and storage scale to 1,000–2,000 cards without changing
  the CoT format, the XSD or compatibility with 0.6.1.
- Emulator tests can no longer count rows from a UI dump: only visible rows
  exist. Counts come from the board, the search result line and the debug
  `list` command.
- After phase 2a the user's cards live in the database. The test method that
  proves them untouched changes from file hashes to the hash of each stored
  event (a debug `dump` command), compared with the `.cot` file it came from.
- `core` tests cover `CardStorage` with an in-memory fake. `SqliteCardStorage`
  is checked on the emulator: migration, restart, forget, and a round trip of
  every user card's event byte for byte.

## Decision on the migrated files (2026-12-16)

Option 3 was chosen: once the database is verified, the `.cot` files move
to `tools/casualtykit/migrated/` as a backup that is never loaded again, and
the full removal in Settings removes them too. The options considered were:

1. **kept frozen**: left as they were and no longer read or written. A
   downgrade to an older plugin brings back their state as of migration,
   including cards forgotten since.
2. **dual-written**: still written on every change. A downgrade works, but
   every change costs two writes and the file count stays.
3. **moved away**: moved to `tools/casualtykit/migrated/` once the database
   is verified. They stay as a backup and are never loaded again.

## Plan and acceptance

| Step | Done when |
|---|---|
| 1 Recycled list | 2,000 test cards: list open < 1 s, search key < 0.3 s, redraw < 0.3 s (debug lines); no FATAL/ANR |
| 2 Background load | 2,000 cards: ATAK UI responsive during load; no card lost or overwritten when its marker or a network copy arrives during load (forced by restarting ATAK while sims send) |
| 3 Marker lookup | measured; index only if needed; markers keep their icons after restart |
| 4 Phase 2a | migration copy-only; user cards' events byte-identical in the DB; forget/restart/import/export work; core tests pass |
| 5 Phase 2b | same acceptance as step 1 at 10,000 cards on a phone, measured against the 2a baseline |

Every step is its own commit, with core tests, a build, and an emulator check
using `CASKIT-E2E-…` test cards only.
