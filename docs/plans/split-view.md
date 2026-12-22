# Split view for tablets: requirements and plan

Status: the side-by-side list and card, full screen and the two-column card are
released in 0.7.1 (2026-12-20); see the CHANGELOG for what shipped. The text below
is the plan as written before the work, when the target was 0.8.

## Goal

On a tablet, CasualtyKit can be a control screen: the casualty list on the
left and the open card on the right, both on screen at once, while cards keep
arriving from the network. It must stay responsive with 1,000 and 2,000 cards
and must not freeze or crash ATAK at 10,000 (the sizes of ADR 0001).

## Decisions (user, 2026-12-20)

- S1 Full screen covers the map completely (pane width and height ratio 1.0).
- S2 The left column pins the A–E board, the list filter and the search field
  at the top; only the rows below them scroll. The add, 9-line and requests
  buttons move into a compact row in the pinned header (see "Left column").
- S3 Everything other than the list opens in the right column: the card, its
  timeline, MIST, 9-line, requests, overview, settings, DD1380 export.
- S4 Live reordering must hold up with large card counts (see "Large data").

## What the code does today

- `CasualtyKitPlugin.showPane()` builds one `Pane` at 0.5 × 0.5 of the screen
  around a single `FrameLayout root`.
- `Ui` draws one screen at a time into `root`: every screen calls
  `root.removeAllViews()` (`screen()`, `listScreen()`, the `ScrollView`
  screens). So the list and a card cannot be shown together.
- The list is a recycled `ListView` (ADR 0001 phase 1). Title, board, buttons
  and search are header views, so they scroll away with the rows.
- Remote changes: `onRemoteChange` redraws the list, overview or settings
  through `cardsChanged()`, throttled to at most one redraw per
  `CARD_REDRAW_MS` (300 ms) and never sooner than twice the last redraw's
  duration after it. An open card is not redrawn: `cardChanged` shows the
  "updated" line, so edits in progress are not lost.
- `showList()` sets `repo.setOpenCard(null)`; `showCard()` sets it to the card.
  With map mode OPEN the map shows only the open card's marker.

## Design

### Entering and leaving

- A "Full screen" toggle in the list's title row. On: the pane is shown again
  at width and height ratio 1.0. Off: back to 0.5 × 0.5. The choice is kept
  as a preference so the pane opens the same way next time.
  - Check first whether `IHostUIService` honours a changed ratio on an
    existing `Pane`. If not, build a second `Pane` around the same `root`
    and swap them; `Ui` keeps its state either way.
- Two columns only when the pane is at least 840 dp wide (the Material
  "expanded" width). Narrower, the screen stays single-column as today, also
  in full screen. A phone in portrait is unchanged.
- The split is decided again on `onSizeChanged` of `root` (rotation, the
  toggle), keeping the open card and the list position.
- "Show on map" leaves full screen first, otherwise the map stays covered.

### Layout

- `root` holds a horizontal `LinearLayout`: left column 40 % of the width
  (at least 360 dp), a 1 dp divider, right column the rest.
- `Ui` gets two targets instead of one: `listHost` and `detailHost`. In single
  column both are `root`, so today's behaviour is kept by construction. Every
  screen except the list draws into `detailHost`; `screen()` clears only the
  host it draws into.
- Right column with nothing open: a muted line "Select a casualty".

### Left column

- Pinned (outside the `ListView`): title row with the filter and the compact
  buttons (add at my position, add at map centre, 9-line, requests), the A–E
  board, the search field.
- Scrolling: the rows, then the footer as today (status lines, overview and
  settings buttons, disclaimer).
- The row of the card open on the right is highlighted. The adapter compares
  the row's uid with the open uid, so it costs nothing per row.
- Single-column mode keeps the current header-in-list layout, so phones keep
  the full list height.

### Right column

- The card screen as today, with "Back / discard" becoming "Close" in split
  mode: it empties the right column, the list stays.
- Tapping another row while the open card has unsaved edits asks "Discard
  changes?" (Discard / Keep editing). Today there is no such check because
  leaving the card is always an explicit "Back / discard"; split mode needs a
  dirty flag on the card screen, set by its field watchers and the record
  buttons.
- Read-only cards (0.6.1, newer version) keep their lock and their
  read-only chip; check the layout at the wider width.
- The body diagram is sized by the column width, capped so it does not grow
  past its current size times 1.5.

### Open card and the map

- In split mode the open card is the one on the right, and the list does not
  clear it: `showList()` keeps `setOpenCard(uid)` when the right column still
  holds a card. Closing the card clears it.
- Changing the open card quickly (tapping down the list) must not run the map
  rule each time: `mapRuleChanged()` already waits `MAP_RULE_DELAY_MS`
  (300 ms); confirm it coalesces several changes into one working-out.

## Large data

Live reordering while the user reads and taps is where a control screen goes
wrong: rows move under the finger, and both columns redraw on every burst.

1. **One throttle for both columns.** Keep `cardsChanged()` as the only path
   for remote changes. In split mode it redraws the list (rows and board, as
   `refreshList()` does now) and calls `cardChanged` for the open card, which
   only shows the "updated" line. The card screen is never rebuilt by a remote
   change.
2. **Hold the order while the user touches the list.** While a finger is down
   on the list, while it is flinging, and for 1.5 s after, remote changes are
   not applied to the rows. The pinned header shows "N updates" instead; a tap
   on it applies them at once. The board counts may update meanwhile (they do
   not move rows).
3. **Keep the place by card, not by position.** After a redraw the list scrolls
   so that the card that was first visible stays at the same offset, looked up
   by uid in the new row list (O(n), about 10 ms at 10,000 per ADR 0001). A
   card inserted above does not push the rows down under the reader.
4. **Adaptive throttle kept.** The existing rule (next redraw no sooner than
   twice the last one's duration) bounds the share of the UI thread the list
   can use, also at 10,000 cards. Log the redraw time in debug builds as now.
5. **Nothing per row on redraw.** Row views stay recycled; highlight and
   read-only chips are bound in `getView`. `ListFacts` keeps its per-object
   cache, so only changed cards are worked out again.
6. **Open card snapshot only.** The right column holds the full card of one
   casualty; the list keeps the slim projections (ADR 0001 phase 2).

## Steps

1. Split the hosts: `listHost` / `detailHost` in `Ui`, both `root` for now.
   No visible change; the debug `markers` and the core tests stay green.
2. Pinned header for the list in split mode, and the two-column layout at
   840 dp and wider.
3. Full screen toggle and its preference; rotation and the toggle keep the
   open card and the list place.
4. Right column: Close, "Select a casualty", unsaved-edit check, row
   highlight, open card kept with the list.
5. Large data: hold-while-touching with "N updates", anchor by uid.
6. Strings in English and zh-TW, both manuals (a split-view page with an
   annotated screenshot in each language), CHANGELOG.

One commit per step.

## Tests

- Core unit tests for anything moved into `core` (for example the anchor
  lookup and the "N updates" counting).
- Tablet in landscape, both 0.5 pane and full screen; tablet in portrait;
  phone in portrait (must look as today).
- Large data, with the debug load command and simulated senders:
  - 2,000 cards, 20 updates a second for 2 minutes with split view open:
    no ANR, redraws logged under 200 ms, the open card shows "updated" and
    keeps unsaved edits, rows do not move while touched.
  - 10,000 cards, the same burst: ATAK stays responsive (no ANR dialog),
    memory below the ADR 0001 budget, the list catches up after the burst.
  - Frame stats from `dumpsys gfxinfo` before and during the burst.
- Device: a real tablet if one is available. The new emulator froze in the
  ATAK map with `-gpu host` on 2026-12-20; a tablet AVD would need
  `-gpu swiftshader_indirect` or similar.

## Open questions

- Q1 Which tablet is the target (screen size, Android version)?
- Q2 Should the full-screen choice be per device only, or part of the shared
  CasualtyKit settings?
- Q3 In full screen, should the right column also offer a small map preview of
  the open card, since the map is covered?
