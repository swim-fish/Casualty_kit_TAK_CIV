# 0.7 without compatibility with 0.6.1: requirements and plan

Status: done, released in 0.7.1 (2026-12-20). The text below is the plan as
written before the work: 0.7 was not uploaded to tak.gov yet, so it changed 0.7
itself: a new build, CHANGELOG, manuals, decks and TPP zip.

## Goal

0.7 stops working together with 0.6.1 devices on the network. Teams do not
mix 0.6.1 and 0.7 (user, 2026-12-20). Cards already stored on a device by an
earlier version still load and still update to the new format, so no data on
a device is lost.

## Decisions (user, 2026-12-20)

- U1 Change 0.7, not 0.8: 0.7 has not been uploaded.
- U2 No mixed teams. A casualty event from 0.6.1 (only `__casualtykit`, no
  `__casualtykit_crdt`) is shown read-only: not merged, not taken over, not
  sent on, not offered for the format update.
- U3 The on-device upgrade path stays: `Migration` (one file per card into
  the database), `CardStorage.Kind.LEGACY`, `adoptLeftovers`, the settings
  "update N cards to the new format", and the update when such a card is
  edited. This is about data already on a device, not about 0.6.1 devices.
- U4 The card event no longer carries `__casualtykit` (v1). It carries the
  plain CoT a device without the plugin needs (point, `contact`, `color`,
  `remarks` with MIST, icon) and `__casualtykit_crdt`.
- This supersedes the ADR 0003 answer "a setting for a compatibility mode,
  off by default, that sends v1": there is no such mode.

## What 0.7 does for 0.6.1 today, and what changes

| Today | After |
|---|---|
| Every card event carries `__casualtykit` (v1) beside the card, about 43 % of the event (ADR 0003). | Gone. |
| An event with only v1 for a card held here: if newer, `CardBridge.absorb` takes it over (records without a dot, `FIELD_SEEN` values). | Ignored, with a log line. The card stays as it is. |
| An event with only v1 for a card not held here: stored as `LEGACY`, shown, and updated to a card when edited or by the settings button. | Stored as a received 0.6.1 casualty, shown read-only (U2), never edited, merged or sent; the settings button does not count it. |
| An event with a card and a v1 element beside it that says more (`isSupersededBy`): v1 taken over ("an older version's edit beside the card"). | Removed: only the card counts. |
| A copy from 0.6.1 of a card withdrawn here: its marker is removed again. | Stays (the marker would come back the same way). |
| `CotCodec.isLegacyFold` reads the 0.6.x folding of precedence. | Kept only if a stored `LEGACY` card needs it to load (U3); checked in C2. |
| A card from a newer version is shown from its v1 element. | No v1 from 0.7 on, so a newer card has nothing 0.7 can show: it is not read, stored or listed; ATAK still shows its marker (E1). A newer card already stored stays, read-only. |
| Summaries (`Summary.of`), the load path (`Repo` line ~389), `Ui` and `DebugCommands` read a card's casualty from v1. | They project the card (`CardBridge.project`). Events stored before this change still carry v1, which is no longer read for cards. |

Kept as they are, as they hold data, not compatibility:

- `Entry.FIELD_SEEN` (`fobs`) and records without a dot: cards already
  updated from the old format hold them, so the reader keeps them. Nothing
  new writes them.
- `CardStorage.Kind.NEWER` stays as a storage kind (see the table).
- The status order note in `Tccc.Status` stays (append-only order).

## Plan

Each step is one commit, tests updated in the same step. A test is removed
only when it tests a behaviour this plan removes, and the commit names it.

| Step | What |
|---|---|
| C1 | Card events without v1 (U4): `CardCot.toCot` writes the plain CoT and the card only. Readers of a card's casualty project the card (summaries, load, UI, debug). XSD (`__casualtykit_crdt` only for a card event), `docs/cot-schema/examples`, `COT-SPEC.md`, `CotSchemaTest`, `SummaryTest`, `CoreTest`. |
| C2 | Receiving (U2): drop `absorb` of v1 beside a card and of a v1-only event for a held card; a v1-only event for a new uid becomes a read-only 0.6.1 casualty (a storage kind or flag) that is not counted by the format update. `edit-from-0.6.1.cot` and the tests that take over 0.6.1 edits go; tests for the on-device upgrade (U3) stay. |
| C3 | Docs: CHANGELOG 0.7 (Sync section rewritten without the 0.6.1 bullets; a "Not compatible with 0.6.1" line), both user manuals, `docs/adr/0003-delta-sync.md` (note that the compatibility mode is dropped and v1 is gone, so its size table is history), `TAKGOV_README`, atak_docs decks `casualtykit-crdt` and `casualtykit-guide` where they describe 0.6.1 working together. |
| C4 | Check: core tests, debug build, emulator sync test with two devices (card, edit, withdraw, handover, digest catch-up, marker move from a device without the plugin), and loading a database with old-format cards (U3). No build goes on the phone R5CX12QZWLR without the user's OK. |
| C5 | Release: new build number (`takStaticVersion`), CHANGELOG date, TPP zip rebuilt. Upload stays the user's. |

## Decided (user, 2026-12-20)

- E1 A newer version's card is not read: ATAK shows its marker, the plugin
  list does not list it.
- E2 A 0.6.1 casualty is listed with "FROM 0.6.1: read only" (zh-TW
  「來自 0.6.1：唯讀」); its card screen says why and has no save, handover
  or withdraw. Stored as `CardStorage.Kind.RECEIVED_OLD`. A 0.7 card that
  arrives later under the same uid replaces it.
