# ADR 0003: Send what changed on a card (delta sync)

- Status: accepted for phase 0 (2026-12-19); steps 1-4 wait on its numbers.
  The user's answers are under "Decisions" at the end.
- Update 2026-12-20: 0.7 no longer writes `__casualtykit` (v1) and does not
  work with 0.6.1 (`docs/plans/drop-0.6.1-compat.md`). Decision 1 below is
  replaced: there is no compatibility mode. The v1 sizes and the rows about
  v1 and `absorb` are history; a delta now competes with an event of about
  the CRDT part alone.
- Scope: plugin 0.7 or later, `feature/crdt-sync`. Phase 3 of ADR 0001, which
  left delta sync to a later ADR. Builds on ADR 0002 (digests).

## Context

Every event the plugin sends for a card carries the whole card, twice:

- `__casualtykit` (schema v1): the card as versions up to 0.6.1 read it,
  with every vitals set, treatment and wound.
- `__casualtykit_crdt` (schema v2): the whole merged card, with every record,
  every field value and the version vector `vv`.

Next to them are the stock parts that devices without the plugin use: the
point, `contact`, `color` and `remarks` (the MIST report).

All of these send paths send the whole event:

| Path in `Repo` | When |
|---|---|
| `commit` | a local edit, a 9-line status change |
| `resend` → `sendAgain` | a received copy holds less than ours (0.8–2.3 s later, cancelled by a copy that holds everything) |
| digest answers → `sendAgain` | the cards in buckets that differ (ADR 0002), 4 per second |
| `flush` → `sendAgain` | after a server link comes back, this device's own recent edits (`SendLog`) |
| `restoreMarkers` | at start, internal dispatch only, nothing sent on the network |

### Measured sizes

The real heavy test card `CASKIT-E2E-LD-HEAVY` (100 vitals, 40 treatments,
30 wounds, 50 field edits from three devices; the event the sims sent in the
large-data runs, 38,692 bytes; an edited copy of it was a 38,528-byte TAK
Server row). All its 180 records carry dots:

| Part | Bytes | Share |
|---|---|---|
| `__casualtykit_crdt` | 20,039 | 52 % |
| `__casualtykit` (v1) | 16,737 | 43 % |
| `remarks` (MIST) | 1,568 | 4 % |
| event, point, contact, color | about 350 | 1 % |

A scratch prototype outside the repository, using the core classes as they
are, built a delta of the CRDT part (the rules are under Decision). The cards
are synthetic, made like the heavy test card:

| Card | Full CRDT part | Delta for one new vitals set | Delta for one field |
|---|---|---|---|
| heavy (synthetic, 34.0 KB event) | 18,329 B | 751 B | 635 B |
| small (2 vitals, 1 treatment, 2 fields; 1,516 B event) | 514 B | 336 B (for its second vitals set) | – |

In the real heavy event, the v1 element holds 11,330 bytes of vitals (100
sets), 2,830 of treatments and 2,109 of wounds. Keeping only the latest
vitals set leaves 5,520 bytes. Estimated from these numbers, one new vitals
set on the real heavy card costs:

| Event content | Size |
|---|---|
| today | 38.7 KB |
| CRDT part as a delta, v1 kept whole | about 19.5 KB (−50 %) |
| v1 cut to the latest vitals set, CRDT part whole (option B alone) | about 27.5 KB (−29 %) |
| CRDT part as a delta and v1 cut to the latest vitals set | about 8.2 KB (−79 %) |
| small card, delta | about 1.3 KB (−12 %) |

So a delta pays off only for big cards. Without a change to the v1 element,
it saves at most half of each event.

### What size costs today, and what it does not

- The cards lost in the fast feeds were lost by rate: 5 cards per second
  arrived intact, 15 per second lost 6 of 10,000 (ADR 0002). A delta changes
  the bytes of an event, not the number of events.
- Nothing in the test runs failed because an event was large. The 38.7 KB
  heavy card arrived intact every time over TAK Server.
- What grows with card size is the cost of every edit on a big card: the
  heavy card costs 38.7 KB per save, per answer and per digest answer. On a
  slow link (a radio or a busy mesh) that is the difference between one
  edit and dozens.
- Not measured: whether ATAK sends a large event over mesh (UDP multicast)
  at all. A UDP datagram tops out at 64 KB. A card about 1.7 times the heavy
  card would pass that, and a long evacuation can collect that many vitals
  sets.

### Why a delta cannot reuse the v2 element

A 0.7 build reads `__casualtykit_crdt v="2"` as a whole card. The code
(`Repo.receive`, `Card.merge`, `CardCodec.decode`, `CardBridge.absorb`)
shows what each way of sending a delta would do on a 0.7 device:

| Delta sent as | A 0.7 device that holds the card | A 0.7 device that does not hold it |
|---|---|---|
| `__casualtykit_crdt v="2"` holding part of the card | merges it as whole. If it missed an earlier change, its `vv` now claims records it does not hold. It also always finds the sender "behind" (`!merged.equals(in)`), so every such device answers every delta with the full card | stores the part as the whole card. The heavy card shows one vitals set until a digest repairs it |
| a new element (for example `__casualtykit_delta`) | sees only `__casualtykit` and takes the legacy path. When the rev is higher, `absorb` adds the v1 content as records without a dot. These are copies of records that arrive later with dots, and they are never removed | takes it as an older version's casualty |
| `__casualtykit_crdt v="3"` | "written by a newer version": `receive` returns early because the card is held. Nothing changes, and the card stays behind until the next full copy (digest, resend, edit) | stored as a newer version's casualty, shown from v1. When a v2 card arrives later, `receive` merges it onto `fromLegacy(v1)`: probably the same copies as in the row above (to check) |

The prototype also checked the merge rule itself. In 19,082 random
three-device histories, the receiver had not seen everything in the delta's
base. Merging the delta anyway gave a different card from the full merge in
17,954 of them, and every one of those left a `vv` that claims records the
card does not hold. ADR 0002's digest hashes the whole canonical card, so
catch-up would still find the gap, but only at the next digest.

## Options

**A. No change (defer).** Keep sending whole cards. This costs nothing and
breaks nothing. It does not help a big card on a slow link.

**B. Trim the v1 element only.** Write only the latest vitals set into
`__casualtykit`, not the whole history; treatments and wounds stay. 0.6.1
replaces whole cards, so a 0.6.1 device then holds and shows only that
vitals set. When it edits and sends the card, `absorb` removes nothing, so
nothing is lost on newer devices. This saves 29 % on the heavy card, needs
no protocol change, and works with 0.7 as it is.

**C. Delta with a base version vector, full card as fallback.** The CRDT
part carries only what the receiver lacks, given a base `vv` the receiver is
expected to hold. A receiver that holds the base merges it. Any other
receiver keeps it aside and asks for the card. Details under Decision.

**D. Targeted deltas only.** Use C only where the sender knows the
receiver's state exactly: the answer to a copy that is behind (`resend`),
and the answer to a request. Local edits stay whole. This is safer and saves
less: an edit on the heavy card still costs 38.7 KB once, but the answers
that follow it are small.

**E. Chunking.** Split a big card into several events. A chunk of records
without a `vv` merges safely in a version that knows chunks, but 0.7 raises
`vv` from the content of `__casualtykit_crdt` (`CardCodec.decode`), so a
chunk would hit the same problems as the v2 row in the table above. Chunking
only matters when a card cannot be sent at all. Nothing shows that yet
(see the mesh question).

## Decision

Recommended: **C, rolled out through D**, after a measurement phase. B
stays a separate choice for the user (open question 1). E is not done unless
phase 0 finds a size limit that real cards reach.

### Delta element

A delta is `__casualtykit_crdt` with `v="3"` and a `base` child. A whole
card stays `v="2"`, so every 0.7 device still merges it.

```xml
<__casualtykit_crdt v="3" uid="CASKIT-..." rev0="5">
  <base><d id="a1b2c3d4e5" n="13"/><d id="0f9e8d7c6b" n="6"/></base>
  <vv><d id="a1b2c3d4e5" n="14" cs="MEDIC-1"/><d id="0f9e8d7c6b" n="6"/></vv>
  <f n="blood" d="0f9e8d7c6b:2" t="1765332990000" v="A+"/>
  <vitals d="a1b2c3d4e5:14" t="1765333620000" pulse="118" sys="92" dia="60"/>
  <fobs t="1765333400000" n="pos" v="25.0341200,121.5650100"/>
</__casualtykit_crdt>
```

The sender holds card S. For a base `vv` B, the delta holds:

- `vv`, the callsigns and `rev0` of S, all of them;
- every field value of S (all `f`): a field holds few values, and field
  removal depends on the full set;
- every record of S whose dot B has not seen;
- every record of S without a dot (`fobs` and records taken over from v1),
  because `vv` cannot say which of these the receiver holds.

The rest of the event stays as it is today: the stock parts and
`__casualtykit` describe the whole card S, so devices without the plugin and
0.6.1 see the same marker and MIST as with a whole card.

A sender writes a delta only when it is less than half the size of the whole
`__casualtykit_crdt` element. Small cards, and cards with many records
without a dot (taken over from 0.6.1), therefore always go whole.

### Receiving a delta

A receiver holding card R, with every count in B at or below R's `vv`
("R covers B"), merges the delta as if it were a card: `Card.merge(R, D)`.
The prototype checked that this gives exactly `Card.merge(R, S)` in all
11,782 random histories where R covered B. Merging the same delta twice
changes nothing (918 of 918 checked).

A receiver that does not cover B, or does not hold the card at all:

1. does not merge the delta and does not raise its `vv`;
2. keeps the latest such delta for that card for 30 s and tries it again
   after every merge of that card (a delta that overtook an earlier one);
3. sends a need event for the card (below), at most once per card every
   30 s;
4. never takes the event through the legacy path: no `accept(c)` for a card
   it does not hold, no `absorb` of the v1 element beside the delta. That v1
   element is the sender's view of a card the receiver has not caught up
   with, not an older version's edit, and taking it over would add dotless
   copies of records that arrive later with dots.

Meanwhile ATAK has already updated the marker from the stock parts. The
marker is ahead of the list and the card screen until the need is answered
(about 1–3 s). For a card not held, the marker appears with no row in the
list until then. Tapping such a marker offers the card only once it has
arrived.

Rules in `receive` that assume a whole card change as follows:

| Today | With a delta |
|---|---|
| `behind = !merged.equals(in)` | the sender is behind when the merged card has a dot its `vv` has not seen, or a field value or dotless record the delta does not list |
| `other = !in.equals(mine)` | the delta brings something new: the merged card differs from R |
| move: the event holds exactly our card and the point is elsewhere | the delta's `vv` equals ours, merging changes nothing, and the point is elsewhere |
| `beside`: a v1 element that says more than the card is an older version's edit | unchanged, checked only after a delta was merged. A delta not merged is not compared |
| answer to a sender that is behind | a delta with base = the delta's `vv`, which the sender is known to hold |

### Need event

New CoT type `t-x-caskit-need`, sent to everyone, never put on the map (like
the digest):

```xml
<__casualtykit_need v="1" uid="CASKIT-...">
  <vv><d id="a1b2c3d4e5" n="12"/><d id="0f9e8d7c6b" n="6"/></vv>
</__casualtykit_need>
```

A device that holds the card with something the `vv` has not seen answers
through the `resend` path: with a delta on that `vv` as base when the gating
below allows deltas, else with the whole card. The answer
waits 0.8–2.3 s and is cancelled when another device's answer to the same
need arrives first (a delta on the same base whose `vv` covers ours). Need
events and 0.6.1 or 0.7: they ignore the type, as they ignore digests.

### What stays whole

- the first send of a card, and any card with no known base;
- internal dispatch to this device's own map, the stored event, and
  `restoreMarkers` (the database always holds the whole event);
- `flush` after a link comes back: what others hold after an outage is not
  known;
- digest answers (ADR 0002): a digest gives buckets, not each card's `vv`.

### Base for a local edit

The base of a local edit is the `vv` of the last event of that card this
device sent or received over the network: what the others most likely hold.
It is kept in memory only. After a restart, the first send of a card is
whole.

### Who may send deltas (gating)

Every event is sent to everyone, so even a targeted delta reaches a 0.7
device. On 0.7 a delta for a card it does not hold takes the newer path, and
a 0.7 sender that is behind ignores the delta that answers it. A 0.6.1 or
no-plugin device whose marker kept a `v="3"` element can also send it on
beside its own edit; a 0.7 device then drops the whole event, v1 edit
included, because it holds the card. So **every delta, answers included, is
sent only when no 0.7 device is around**:

- This version writes `caps="delta"` on the root of every whole card it
  sends (`v="2"`) and on its digests. 0.7 ignores the attribute in both:
  `CardCodec.decode` reads only `v`, `uid` and `rev0`, and `Digest.fromCot`
  only `v`, `n` and `h`.
- A whole card or a digest without `caps` is heard: a 0.7 device is around.
  This device then sends only whole cards for 2 hours after that event. The
  window covers the slowest digest interval (60 min, plus an eighth).
- A device also needs positive evidence: it sends deltas only after it has
  heard at least one event with `caps="delta"` from another device in those
  2 hours. A device that has heard nothing sends whole cards.
- This also works in a team that uses mesh only and has no server link, and
  so sends no digests: the whole cards carry `caps` too. Mesh, where large
  events matter most, therefore gets deltas once both sides have sent a
  whole card.
- A 0.7 device that sends nothing (catch-up off, no edits) is invisible to
  the gate. It misses deltas for cards it holds until it receives a whole
  copy: at its own link-up digest, or with the next whole card.
- 0.6.1 devices and devices without the plugin need no gating: they read
  the stock parts and v1, which a delta event keeps whole.

### Compatibility

| Receiver | Whole card (`v="2"`, `caps`) | Delta (`v="3"`) | Need event | Digest with `caps` |
|---|---|---|---|---|
| no plugin | marker and MIST as today | marker and MIST of the whole card (stock parts are whole) | ignored, no marker (`t-x-…`) | ignored, no marker |
| 0.6.1 | reads v1 as today | reads v1, which is whole | ignored | ignored |
| 0.7 | merges as today; ignores `caps` | held card: ignored. Card not held: stored as a newer version's casualty (risk). Never sent while a 0.7 device is heard | ignored | parsed as today; ignores `caps` |
| this version | merges as today | merged when it covers the base; otherwise kept aside and a need sent | answered with a delta when gated in, else with a whole card | compares buckets as today |

### Interaction with digests (ADR 0002)

- A digest hashes each card's canonical text, so a delta that was merged
  leaves exactly the state a whole card would have left. Digests stay equal
  between devices that hold the same cards.
- A receiver that does not cover the base never raises its `vv`, so it
  keeps differing in the digest until it gets the card.
- The digest is the last resort for a need that nobody answered, and for a
  0.7 device that ignored a delta.

### ATAK markers

- On every device, ATAK updates the marker from the stock parts of the
  event. These describe the whole card, so the marker, its color and the
  MIST in `remarks` are right on devices without the plugin and on 0.6.1.
- The marker's `__casualtykit_crdt` element is then a delta, not the card.
  The plugin never reads a marker as the source of the card: the database
  holds the whole card, and `restoreMarkers` puts back whole events at start.
- A marker read back (move, refresh) that holds a delta goes through the
  delta rules above. A delta already merged changes nothing, so the move rule
  still works.
- Stock ATAK may keep a detail element that a later event leaves out (the
  `beside` comment in `receive`). Whether an element with the same name is
  replaced or kept is checked in phase 0.
- A device without the plugin that sends the marker on (stock Send, or a
  dragged marker) sends the delta it holds. On a device with this version,
  that delta merges as a no-op, and the move is still recorded. Because of
  the gating, no 0.7 device is around to drop it.

## Schema changes

- `docs/COT-SPEC.md`: a "Delta" section for `v="3"` with `base`, the
  receiver rules, the need event, and `caps` on the digest.
- `docs/cot-schema/`: the casualty card XSD accepts a `v="3"` element with
  `base`; a new XSD and example for `t-x-caskit-need`; `caps` on the digest
  XSD; examples of a delta event. `CotSchemaTest` covers them.
- No change to `__casualtykit` (unless option B is chosen) or the stock
  parts. The database keeps storing whole events (summary format unchanged).

## Risks

- **A 0.7 device the gate does not see.** A 0.7 device that sends nothing
  ignores deltas for cards it holds. It stays behind until it receives a
  whole copy (its link-up digest, the next whole card). If it does not hold
  the card, it takes the newer path, and a later v2 card is merged onto
  `fromLegacy`, which probably duplicates records as dotless copies. Check
  both on the emulator before deltas are turned on.
- **Uncovered deltas taken as legacy events.** If the "never the legacy
  path" rule is missed, the v1 element beside an uncovered delta is absorbed
  as an older version's edit, and the card gets dotless copies of records.
  A core test and an emulator test cover it.
- **Dot collisions.** Two different records under one dot (a card removed on
  a device and edited there again, F6 in `comm-test-fixes.md`) make a delta
  merge differ from a whole merge. Whole merges pick by hash and converge; a
  delta does not carry the older record, so devices may differ until the next
  whole copy. The digest finds this.
- **Need storms.** Many devices miss one delta, for example after a short
  outage. Each sends one need, and the first answer cancels the others. It is
  capped at one need per card per 30 s, and a need not answered is left to
  the digest.
- **More code paths in `receive`.** The move, `beside` and cancel rules each
  get a delta variant. Every one needs its own test, or a regression hides
  behind the full-card path that is still used most of the time.
- **Little gain while v1 stays whole.** Without option B, the heavy card
  still costs about 19.5 KB per edit. The user may find this not worth the
  complexity (open question 3).

## Tests

Core (desktop JVM):

1. Delta equals whole merge: random histories of three devices; whenever R
   covers B, `merge(R, delta(S, B))` equals `merge(R, S)` (the prototype's
   check, kept as a test).
2. Not covered: a delta is refused and `vv` is unchanged; a kept delta merges
   after the missing one arrives (out of order).
3. Merging the same delta again changes nothing.
4. Contents: dotless records and all field values are in every delta; the
   size rule picks whole for small cards and for cards with many dotless
   records.
5. Codec: `v="3"` round trip. The current v2 decoder returns null for it (so
   0.7 takes the newer path). Need event round trip. A whole card and a
   digest with `caps` still decode with the 0.7 code, to the same card and
   digest.
6. `receive` rules as pure functions where possible: behind, news, move,
   and an uncovered delta with a v1 element beside it changes nothing.
7. Gating: no event heard, only `caps` events heard, one event without
   `caps` 1 h 59 min and 2 h 1 min ago.
8. `CotSchemaTest` with the new examples.

Emulator (A and B with this version, PyTAK sims, local TAK Server):

1. Phase 0 marker check: an event with an element, then one without it and
   one with a changed element of the same name; read the marker back.
2. Edit the heavy card on A: B merges the delta; the sim (no plugin) receives
   the stock parts and MIST of the whole card; byte sizes from the server
   rows.
3. B offline for one edit, then online for the next: B refuses, sends a
   need, gets a delta and ends equal to A (digest equal). Meanwhile B's
   marker shows A's state and B's list the old one; no dotless records.
4. A new card made on A while B was offline, then edited: B gets a delta
   for a card it does not hold. The marker appears, no row until the need
   is answered, then exactly one row.
5. Gating: a scripted whole card without `caps` makes A send whole cards
   for 2 hours; with nothing heard, A sends whole cards.
6. A 0.7 build on B (if one is kept): A sends B no delta once B has sent
   anything; a delta forced through anyway is ignored for held cards, and
   the newer-path case is checked for duplicate records.

Phone (R5CX12QZWLR, 10,000 cards):

1. Edits on heavy cards with the sims: server row sizes before and after,
   no lost change, digests equal afterwards.
2. The fast feed at 15/s with delta answers on: no new loss compared with
   ADR 0002's run.
3. A 0.6.1 device, if available: it shows the marker, MIST and v1 card as
   before.

## Plan

| Step | Content | Done when |
|---|---|---|
| 0 Measure | marker element check; largest event over TAK Server and over mesh; share of events over 5 KB in a 10,000-card run; whether 15/s losses change with event size | numbers recorded in the test plan; user decides on options B and E and confirms C |
| 1 Core | delta build and merge, cover check, size rule, codec `v="3"`, need codec, digest `caps` | core tests 1–8 pass; nothing sent differently yet |
| 2 Reader | `receive` merges deltas, keeps uncovered ones, sends needs, answers needs with whole cards; whole cards and digests carry `caps` | emulator 3–4 with scripted deltas; a whole-card team works as before |
| 3 Gating and targeted deltas | the gate; answers to a copy that is behind and to needs are deltas when it allows | emulator 3, 5, 6; phone 2 |
| 4 Local edits | deltas for local edits, through the same gate | emulator 2, 4; phone 1 |
| 5 v1 trim | only if open question 1 chooses it | 0.6.1 check (phone 3) |

Every step is its own commit, with core tests, a build, and an emulator check
using `CASKIT-E2E-…` test cards only. COT-SPEC and the XSDs change in the
commit that first sends or reads the new form.

## Open questions

1. **The v1 element (`__casualtykit`) for 0.6.1.** It is 43 % of the heavy
   event, and a delta does not shrink it.
   - (Recommended) Keep it whole for now; decide on trimming after phase 0.
   - Trim it to the latest vitals set (option B): about 8.2 KB per heavy
     edit with deltas, 27.5 KB without. 0.6.1 devices then show only the
     latest vitals set.
   - Leave it out when a team setting says no 0.6.1 is in use. 0.6.1
     devices then stop updating the card.
2. **Installed 0.7 builds.**
   - (Recommended) Support them: no delta at all, answers included, for 2
     hours after a whole card or digest without `caps="delta"` is heard.
   - Do not: 0.7 was a test build, and every device must update first.
3. **When to build.**
   - (Recommended) Run phase 0 first and decide on steps 1–4 with its
     numbers.
   - Build steps 1–4 now.
   - Defer delta sync (option A) and do only option B.
4. **Digest answers.**
   - (Recommended) Whole cards, as now.
   - Two steps: answer with a short list of uid and `vv`, and let the
     device that is behind ask for deltas. This saves bytes after an outage,
     at the cost of one more round trip.
5. **Chunking (option E).**
   - (Recommended) Not now; reconsider only if phase 0 finds a size limit
     that real cards reach (mesh).
   - Plan it now with the delta work.
6. **Size rule.**
   - (Recommended) Send a delta only when it is less than half the whole
     CRDT element.
   - Always send a delta when one is possible.

## Decisions (2026-12-19)

1. **v1 element** (replaced on 2026-12-20, see Status: v1 is gone and there
   is no such setting): a new setting, backward-compatible mode, off by default.
   When it is off, events carry no `__casualtykit` (v1) at all; when it is
   on, v1 is sent whole as today, for teams that still use 0.6.1. With it
   off, 0.6.1 devices stop updating the card; devices without the plugin
   are not affected (they read the stock parts and the remarks).
   *Note:* the receiving code needs v1 today: `Repo` drops a casualty event
   without `__casualtykit` (lines near 1291 and 1553), and `CotCodec.decode`
   reads the card from it. Reading a card from `__casualtykit_crdt` alone is
   therefore part of this work, and phase 0 also measures what leaving v1
   out saves.
2. **Installed 0.7 builds:** not supported. 0.7 was a test build, and every
   device updates first. The `caps="delta"` gate and its 2-hour window are
   dropped; deltas may be sent whenever a base is known.
3. **When:** phase 0 measurements first; steps 1-4 are decided with its
   numbers.
4. **Digest answers:** whole cards, as now.
5. **Chunking:** not now; only if phase 0 finds a size limit real cards
   reach.
6. **Size rule:** a delta only when it is less than half the whole CRDT
   element.
