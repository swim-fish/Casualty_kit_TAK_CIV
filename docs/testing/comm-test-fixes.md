# Communication test 1: items to fix

Run: 2026-12-14 23:54 to 2026-12-15 02:06, plugin `e4195d7c`, ATAK 5.8.0.12.
Two emulators (A, B), three PyTAK users (SIM-ALPHA, SIM-BRAVO, SIM-CHARLIE)
through a local TAK Server. Plan: [comm-test-plan.md](comm-test-plan.md).
Evidence: `build/e2e/comm1/` (not in git), step log in `build/e2e/comm1/notes.md`.

Each item says what was seen (fact) and, separately, what may cause it (guess).
A guess has not been checked in the code.

## P1: sync and data correctness

### F1. Edits made while offline are not sent after reconnect (S9)

- Fact: B made edits on C01 and C02 while its server link was down. B reconnected
  and was left alone for 95 s; the PyTAK users received nothing.
- Fact: an edit reaches the others only when the same card is sent again. C01
  went out with B's next edit on C01. C02 went out only after SAVE + SEND with
  no change. An edit to one card does not carry another card.
- Fact: the same happens with A (S3): an edit saved while A's link was down was
  not sent when A reconnected.
- Fix (done; verified on emulator A on 2026-12-15, evidence `build/e2e/f1/`): `core/SendLog` records when this device
  last sent each card. A `CotStreamListener` in `Repo` notes when a server link
  goes down. When a link comes back, every card this device sent from 10 minutes
  before the drop until then is sent again. The 10 minutes cover a link that
  still looks connected after it died (about 9 minutes in S3). The log is kept in
  `tools/casualtykit/sendlog.txt`, so an outage survives an ATAK restart; at
  start the plugin counts as just reconnected. Cards received from others are
  never sent on because of it, and a resend or a reply does not renew a card's
  time, so a card is not resent after every later outage.
- Verified: reconnect (resent 3 s after the link came back), ATAK restart while
  offline (resent after start), and a "save only" card was not resent. None of
  the 21 cards already on A was sent. Not tested: a send into a link that looked
  up but was dead. The build tested still logged resends as sends; the final
  build does not (code change only, not re-run on the device).
- Note: every configured stream feeds one log. A stream that never connects
  reports "down" at each start, which only adds a resend at the next reconnect.
- Open: whether a "save only" edit should also be sent after reconnect. It is
  not, for now.

### F2. A second handover does not replace a handover that arrived while the card was open (S6)

- Fact: B and SIM-BRAVO each added a handover while apart; both stayed live, as
  expected. B then added another handover. Its `over` listed
  `5b0000b2b2:4 ed25f45c3d:4`, not BRAVO's live `5b0000b2b2:5`. Result: 2 live
  handovers instead of 1.
- Fact: B's card had been open since round 1, before `5b:5` arrived.
- Code: by design, a new handover replaces only the handovers the screen showed
  (`Repo.handOver(..., seen)`, `Card.handOver` sets `over` from `seen`), so a
  handover the user never saw is not replaced without them knowing.
- Guess: B's card screen showed BRAVO's later handover, but `seen` was still the
  snapshot from when the screen opened.
- Fix: when a card changes while its screen is open, refresh both what is shown
  and `seen`, so "replace" covers exactly what the user sees. Not "replace
  whatever is stored".

### F3. Any save on a card in conflict resolves the conflict with the form value (S3)

- Fact: C02 had blood `[AB+, B-]` in conflict. A changed only the unit field and
  saved; blood became `AB+` (the value shown in the form) on every device. The
  user never chose a blood value.
- Fact: an incoming merge while the edit form is open does not update the form;
  the form keeps the values from when it was opened.
- Code: by design. `CardBridge.applyEdit` writes every field listed in
  `seen.conflictingFields()` on any save, so saving a card in conflict settles
  it with the values on screen, and the screen says so.
- Decide: should a save that did not touch a conflicting field leave the
  conflict open? This is part of the open "concurrent-correction rule" question.
- Separate fix either way: when a merge arrives while the form is open, refresh
  the fields the user has not touched, or warn.
- Related: the conflict screen text says "你儲存的值會覆蓋其他人的修改"; that is
  true for every field, not only the ones the user changed.

### F4. A position-only update is ignored (S11)

- Fact: SIM-BRAVO sent C02 with only `<point>` moved about 50 m (event
  `time`/`start`/`stale` unchanged). A and B recorded no `fobs` and did not move
  the marker. No merged reply was sent either.
- Guess: the plugin drops an event whose time or crdt equals what it holds.
  A real ATAK without the plugin would also change `time` when the marker moves,
  so this may not happen in the field.
- Next: retest with `time`/`start`/`stale` advanced before deciding on a fix.
- Retest (2026-12-15, run F4b, evidence `build/e2e/f4b/`): reproduced. A
  point-only update with the old time, with a fresh time, and with a remarks
  change all failed: A did not rewrite its card or answer. Card edits sent at
  the same time (controls) reached the plugin within about 1 s. So it is not
  a time rule.
- Cause (inferred): ATAK imports the event and sets the point, but fires no
  ITEM_ADDED/ITEM_REFRESH when only the point changes (in the 5.5.1.10 source,
  refresh follows only a detail CRC or marker field change). The plugin
  listens only to those MapEvents, so `receive()` never runs. Not checked in
  the ATAK 5.8 source.
- Fix candidates (not implemented): a `PointMapItem.OnPointChangedListener`
  on each casualty marker routed to `acceptFromMarker`, or a `CommsLogger`
  (`CommsMapComponent.registerCommsLogger`) whose `logReceive` sees every
  received event. ITEM_PERSIST alone is not enough (needs `archive` meta).
  Tests must cover a card edit that also moves the point (no move recorded)
  and a marker dragged on the device. Add a debug log line in `receive()`.
- Fix (2026-12-15): each casualty marker gets a `PointMapItem`
  point-change listener; 500 ms after the last change the marker is read
  through `acceptFromMarker`. A read pending when another card arrives is
  dropped, since the marker then shows the sender's place, not a move.
  Debug log lines in `watch`, the listener and `receive()`.
- Verified on A (run F4c, `build/e2e/f4c/`): point-only moves with the old
  and a fresh time were recorded and sent once; a stale sender did not move
  A back; a card edit with another point recorded no move; a drag on A alone
  records the move and sends it (no save needed). A's 21 cards unchanged.
- Open: in two of five answers A's copy reached the server about 8 s after
  A stamped it (others 0.1-1.6 s); cause unknown, possibly emulator load.
  After such a card edit, the marker shows the sender's point while the card
  keeps its position until the next move or refresh.

## Decisions (2026-12-15)

- F2: when the handover dialog opens, take the card as stored now, list the
  handovers in force in the dialog, and have the new handover replace those.
- F3: a save settles only the conflicting fields the user changed on the
  screen; untouched conflicts stay open.
- Both: while a card screen is open and the card changes, show a "this card
  was updated" bar with a reload button. Reloading keeps unsaved edits and
  updates only the untouched fields.
- F3 also: each conflicting field shows one button per value; the value
  tapped is kept on save, as is a value typed into the field.

## Verified on emulator A (2026-12-15, run V2)

Evidence in `build/e2e/v2/` (not in git). A's 21 cards unchanged before and
after (hash check), test rows removed from the server.

- F2: the dialog listed the handover that arrived while the card was open;
  after the new handover every device had one handover in force, naming the
  replaced one in `over`.
- F3: a save that changed only the unit kept a blood conflict open on every
  device; picking B+ and saving settled it everywhere. Picking the value
  already in the field also settled it.
- Update bar: appeared about 6 s after a team member's handover; reload kept
  a typed but unsaved unit and showed the handover.
- F5: answers came 1-2 s after a stale copy. A current copy from another
  device cancelled the answer in 7 of 8 trials; in the eighth (copies 6 ms
  apart) A answered anyway. A second answer is harmless (merge is
  idempotent), so this is left as is.
- F7: the open settings page redrew about 1-1.5 s after an outside change.
- F8: list and card show "time of injury unknown"; -5 min counts from now.
- Not re-run after the run: the handover list marks which handover is in
  force, and the settings page keeps its scroll position on redraw (both
  small UI changes made after V2; built, not tested on the device).

## P2: traffic and behaviour

### F5. Every plugin that knows more replies with a merged card (S3, S8, S10)

- Fact: when a device sends an older card, A and B each send back a merged card,
  so the others receive the same card twice.
- Fact: the same reply also sends out a "save only" edit as soon as any message
  on that card arrives (S3: A's save-only blood edit left A one second after
  SIM-BRAVO's edit arrived).
- Good side: the reply repaired stale copies (S8, S10).
- Fix: in `receive()`, cancel a pending reply when a copy equal to ours arrives
  meanwhile, and add a random delay so one device usually answers first. Decide whether "save only" edits may leave the
  device through a reply.

### F6. A withdrawn and forgotten legacy card stays in A's list (cleanup)

- Fact: C03 (v1 card, no crdt) was withdrawn and then removed with the debug
  `forget` command. Its file is gone, but A's list still showed
  "A1234 DOE, J" and counted 22.
- Not checked: whether the ghost survives an ATAK restart (A crashed during
  that restart).
- Note: the removal was made with the debug `forget` command, and `delete()`
  only calls `changed()`. Check first whether removing a card from the UI shows
  the same ghost before treating this as a user-facing bug.
- Checked (2026-12-15, run F6, `build/e2e/f6/`): the withdraw button on the
  card screen leaves no ghost; it redraws the list itself. The ghost after a
  debug withdraw + forget is a list that was not redrawn: store, file and
  marker were gone, and closing the pane or restarting ATAK cleared it.
  `changed()` only updates the toolbar icon; the list redraws on
  `onRemoteChange` or `showList()`, and the search reuses the list read
  when the screen opened.
- Side findings:
  - After a forget, an old copy from any device brings the card back
    (expected: forget drops the tombstone).
  - An old-format (v1) copy of a withdrawn card puts its marker back on the
    map; the legacy branch of `receive()` returns early without
    `removeMarker` and does not answer with the void.
  - After a forget, a new edit of the same card from an old-format copy
    reused a dot (`device:1`) the device had used before. Different values
    under one dot would make devices diverge. Not seen with real edits.
- Fix candidates: redraw the list on any change; on a legacy event for a
  voided card, remove the marker (and maybe answer with the void); keep a
  per-device dot counter that survives a forget.
- Fixed (not committed yet; APK `0.7-23abddaf`, sha256 `7d49d523…`):
  - `Repo.changed()` also posts `onCardsChange`; the UI redraws the list or
    overview 300 ms later and keeps the search text and scroll position.
  - In the legacy branch of `receive()`, a v1 copy of a voided card removes
    the marker it brought back and is not answered.
  - Not done: answering with the void, and the dot counter.
- Verified (2026-12-15, run F6b, `build/e2e/f6b/`; hashes and prefs identical
  throughout; cleanup 926 rows):
  - List redraw: debug withdraw of a legacy (H01) and a crdt (H02) card with
    the list open and search `E2E-H` removed the row and lowered the count at
    once; the search text was kept. Forget left the list unchanged. A network
    edit (H03) still updated its row. Closing and reopening the pane showed
    the same list. PASS.
  - v1 copy of a withdrawn card (H04 twice, H05 once): the card stayed voided,
    the list stayed unchanged, A sent nothing. Each copy logged three removal
    requests and an NPE in ATAK's `MapItemImporter.importData` (also seen in
    run F6 with the old build, after a crdt void).
  - Open: after H04's first copy a plain red dot stayed at its place until
    ATAK restarted, and forget did not remove it. H05 left no dot.
- Cause (from the 5.8.0.12 SDK bytecode): `importData` adds the item, then
  looks it up again with `findItem` and calls `hasMetaValue` on it (line 134).
  The ITEM_ADDED listener had posted the removal, which ran on the UI thread
  between the two steps, so the lookup found nothing and the import aborted.
  The NPE is caused by the plugin's removal, not by ATAK alone.
- Fix (not committed yet; APK `0.7-0c4a9212`): every removal of a withdrawn
  card's marker waits 1 s after the last request for that uid, so the import
  has finished; `forget()` cancels a waiting removal; map events for an item
  in no group are ignored. Map events and removals now log the item's
  identity.
- Verified (2026-12-15, run F6c, `build/e2e/f6c/`; hashes and prefs identical
  throughout; cleanup 297 rows):
  - Six imported v1 copies of five withdrawn legacy cards (J01–J05; resends
    31 s to 3 min after the withdraw, one card twice 6 s apart): no NPE and
    no "already processed" (F6b's log has three of each); each import gave
    two removal requests and one removal 1 s later, of the same item that
    was watched; cards stayed voided, A sent nothing, the list stayed
    unchanged, and no dot was left on the map. PASS.
  - A debug withdraw of a crdt card (J06) removed its marker about 1 s later;
    a network edit (J07) still updated its row. PASS.
  - Not exercised: two separate imports of one card within the same 1 s.
  - Cosmetic: a local redraw shows one frame at scroll 0 before the scroll is
    restored; a network edit (the old `onRemoteChange` path) returns the list
    to the top.

### F7. Settings pane does not refresh after an external change (A10)

- Fact: B received incident, teams and places from A without a prompt. B's
  header kept showing the old incident ("Set incident", later "B-LOCAL") while
  B's prefs held `E2E-SEND`.
- Fix: listen for preference changes and redraw the pane.
- Also seen: receiving or setting an incident sets
  `casualtykit.filter.allIncidents=false`, so the list starts filtering by the
  new incident. Same open question as "why setting an incident resets the list
  filter".

## P3: display

### F8. A card without time of injury shows "受傷已 499240 小時"

- Fact: C02 had no `toi`. The list shows "受傷已 499240 小時 06 分鐘" and the
  card shows "受傷時間 UNK（499240 小時 07 分鐘前）". The age is counted from
  epoch 0.
- Fix: when `toi` is missing, show "受傷時間不明" and no age.

### F9. A card without nationality shows "美軍"

- Fact: C02 had no `nat`; A showed "美軍".
- Check: whether showing the device's default nationality for a missing value is
  intended, or whether it should show "未知".

### F10. The card does not show who last edited it

- Fact: no screen shows the editor of the card. Each record in the timeline shows
  its callsign (for example "· LAMPO"), but card fields do not.
- Decide: whether to show "last edited by" on the card.

### F9 and F10: decided and implemented (2026-12-15, not committed)

- Decisions: a card without nationality shows the device's default
  nationality setting; the card screen shows "last edited by".
- F9: `Nationalities.setMissing` holds the default; `CardBridge.project` and
  `CotCodec` use it when a card gives no nationality. The plugin sets it at
  start and when the nationality or language setting changes, then shows
  crdt cards without `nat` again. Showing the default writes nothing.
- F10: a muted line under the card header, "最後修改：<callsign>・<time>", from
  `Card.lastEditor()`/`lastEditTime()` or the v1 `editor`/`updated`.
- Verified on A (run F9F10 part 1, `build/e2e/f9f10/`): K01 (crdt, no nat)
  and K02 (v1, no nationality) showed 平民 (the default); an unchanged save of
  K01 sent no `nat` record; K03 (nat US_MILITARY) showed 美軍; the last-edited
  line matched the sim callsign and time on K01 and K03, and the v1
  editor/updated on K02.
- Verified on A (part 3, without `adb root`; hashes and prefs identical
  before and after): with the default set to 美國平民, K01 showed 美國平民
  and K03 still 美軍; the setting was restored. After an edit on A, K01
  showed "最後修改：LAMPO・12月15日 23:25" and the sent event had no `nat`
  record. The new-card screen shows no last-edited line. Parts 1 and 2 were
  cut short by A freezing (once 4 s after `adb root`).
- Note: a v1 event without nationality is stored by A with the default in
  force when it arrived, so later setting changes do not re-show it (K02).
- Note: the v1 part A writes for a crdt card without `nat` carries the
  default (before: US_MILITARY), so an older plugin reads it as the card's
  nationality.

## Test method changes for the next run

These are not plugin bugs; they affected this run.

- `adb reverse --remove` does not drop an established connection; the server kept
  A's subscription for about 9 minutes. To take a device offline, force-stop
  ATAK or turn off the emulator's network.
- A and B share the emulator Wi-Fi (10.0.2.16, 10.0.2.17) and reach each other
  directly, outside TAK Server. Only the PyTAK users are valid observers for
  offline tests unless the direct path is blocked.
- TAK Server re-serialises the XML, so crdt byte compare never matches across
  the network. Compare with attributes sorted.
- A card created in the plugin cannot get a chosen uid; find it by name.
- A's adb connection dropped and reconnected about 6 times, which clears
  `adb reverse`; a watchdog re-added it.
- Not done, to retest: resolving the S3 conflict on B, S6 rounds 1 and 2 (not
  truly concurrent), S13 (skipped), the C03 ghost after restart, and the final
  hash and prefs check on A.
