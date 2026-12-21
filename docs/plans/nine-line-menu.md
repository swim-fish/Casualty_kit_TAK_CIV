# Open a 9-line request from its marker's radial menu

Status: built and tested on a phone (2026-12-21) on branch `feat/nine-line-menu`, for 0.7.3.
The version is not raised yet. Test results are under "Phone test results".

## Goal

Every 9-line marker on the map (`b-r-f-h-c`) gets a CasualtyKit button in its radial menu. The
button opens that request in CasualtyKit, as the casualty marker's button opens the card (0.7.2).
A request made with ATAK's built-in CASEVAC tool opens on the same screen, which already says so;
there is no separate "not made by this app" dead end, since CasualtyKit can read, edit and re-send
such a request.

## What the code gives us today

- `CasualtyMenu` (0.7.2 build 1016) builds the casualty marker's menu: it reads ATAK's menu for
  `b-m-p-s-m` through `MapMenuReceiver.lookupMenu`, falls back to `menus/b-m-p-s-m.xml`, and adds a
  button with `RadialMenuXml.withButton`, without an XML parser. The button's icon
  (`icons/casualtykit_menu.png`) and action (`actions/open_card.xml`) come from the plugin's assets
  through `PluginMenuParser.getItem`. The action broadcasts `HIDE_MENU`, `UNFOCUS` and
  `io.github.vipersq.casualtykit.OPEN_CARD` with `uid=${uid}` inside ATAK (AtakBroadcast).
- `Repo.applyIcon` sets the marker meta `menu` on every map event for a casualty marker, so the
  menu survives ATAK rebuilding the marker from an update. `CasualtyKitPlugin.onStop` removes the
  meta from markers that still carry our menu, so they fall back to ATAK's own.
- ATAK 5.8.0.12 maps `b-r-f-h-c` to `menus/damaged_friendly.xml` (`filters/menu_filters.xml`): five
  buttons at `buttonSpan='72'`: delete, details (`actions/showmedline.xml`, ATAK's own 9-line form,
  with the send submenu), pairing line, move and bloodhound. With six buttons `RadialMenuXml` makes
  the span 60.
- `Repo.iconListener` already reacts to `b-r-f-h-c` map events, to refresh the request count and
  list (`requestsChanged`, debounced 300 ms). It does not touch the marker.
- `Repo.request(uid)` reads any `b-r-f-h-c` marker back as CoT into a `NineLine`; `fromKit` is true
  when the event has `<__casualtykit9>`.
- `Ui.showRequest(uid)` shows one request: title, a *CasualtyKit* or *ATAK* tag (and *CASEVAC* when
  flagged), the readout, the linked cards (with `stock_request_note`, "made with ATAK's CASEVAC
  tool, no linked cards", for a stock request, and `cards_not_here` for linked cards not on this
  device), *Edit and re-send*, *Open in ATAK* (`Repo.openNative`, `MED_LINE`) and *Show on map*.
  Back leads to `showRequests`.
- `CasualtyKitPlugin.showPane(uid)` opens the pane, starts on the list when it was closed, and
  calls `Ui.openCard(uid)`, which goes through `leaveDetail` so a card with changes not saved asks
  first.

## Design

### Menu

- `CasualtyMenu` becomes per type: one built menu for `CotCodec.TYPE_CASUALTY` (as now) and one
  for `CotCodec.TYPE_NINE_LINE`, each read through `lookupMenu(type)` with its own stock fallback
  (`menus/b-m-p-s-m.xml`, `menus/damaged_friendly.xml`). `xml(type)` gives the menu or null; a
  menu that cannot be built leaves those markers on ATAK's menu, as today, and logs once.
- The 9-line button uses the same icon as the card button (the white cross): it reads as "open in
  CasualtyKit", and a 9-line marker has only this one plugin button.
- New action `actions/open_request.xml`: `HIDE_MENU`, `UNFOCUS`, then
  `io.github.vipersq.casualtykit.OPEN_REQUEST` with `uid=${uid}`.

### Applying it to markers

- In `Repo.iconListener`, for a `b-r-f-h-c` item that is a `Marker` and still in a group, set the
  meta `menu` to the 9-line menu when it differs, on every event (added, refreshed, persisted), as
  for casualty markers. This covers stock requests, requests from other devices and ours.
- On start, the markers already on the map get it too: the same pass that puts casualty markers
  back walks `deepFindItems("type", TYPE_NINE_LINE)`.
- `onStop` removes the meta from 9-line markers that still carry our 9-line menu, as it does for
  casualty markers.
- The meta `menu` is local to the marker: it must not appear in the CoT ATAK sends when the stock
  tool re-sends the request or the user shares the marker. Check on the phone (see Tests); if it
  does appear, stop and rethink before going on.

### Opening

- `CasualtyKitPlugin` registers a receiver for `OPEN_REQUEST` beside `openFromMenu`. It posts to
  the map thread and calls `showPane` with a request target instead of a card.
- `showPane` gains a request path: open the pane as now (starting on the list when it was closed,
  so Back leads somewhere sensible), then `ui.openRequest(uid)`.
- `Ui.openRequest(uid)` goes through `leaveDetail`, like `openCard`, so a card with changes not
  saved asks first, then calls `showRequest(uid)`. A request that is gone by then shows the
  existing `request_gone` toast and the request list, as `showRequest` already does.
- No new screen and no new wording are needed for a stock request: the *ATAK* tag and
  `stock_request_note` say where it came from, and *Open in ATAK* is there for the stock form.

## Requirements

- Every `b-r-f-h-c` marker has the button, whoever made it; ATAK's own buttons, including
  *details* (the stock 9-line form), stay and work.
- The button opens the pane if it is closed and shows that request; Back goes to the request list.
- A card open with changes not saved asks before it is left.
- The menu is built without an XML parser (`RadialMenuXml`), so the TPP preflight check
  `XML parsers locked down` still passes and Fortify reports nothing new.
- When the plugin stops, 9-line markers go back to ATAK's menu.
- The menu meta is never sent over the network.
- Nothing changes in the CoT the plugin writes, so 0.7.2 devices are not affected.

## Tests

- Core: `RadialMenuXmlTest` gains a case shaped like `damaged_friendly.xml` (five buttons at 72,
  becoming six at 60.0).
- Phone (R5CX12QZWLR, ATAK 5.8.0.12), with test cards and requests that have a test prefix only:
  1. A 9-line made in CasualtyKit from a `CASKIT-TEST-` card: its radial menu shows six buttons,
     the CasualtyKit one opens the request screen with the *CasualtyKit* tag and the linked card.
  2. The same with the pane closed, and with a test card open with changes not saved (asks first).
  3. A request made with ATAK's CASEVAC tool (titled with a test prefix): the button opens it with
     the *ATAK* tag and the note; *details* still opens ATAK's form.
  4. Edit and re-send the stock request from ATAK's form; the button is still there afterwards.
  5. The meta does not travel: capture the CoT ATAK sends for the request (debug `dump` of the
     marker's CoT, or logcat of the outgoing event) and check it has no `menu`.
  6. Disable and enable the plugin: the 9-line markers show ATAK's five-button menu while it is
     off and six again once it is back.
  7. Clean up: delete every test request and card, count before and after, 0 left; the user's
     card and its stored hash unchanged; crash buffer empty.

## Phone test results (2026-12-21)

SM-S9260, developer ATAK-CIV 5.8.0.12, debug build. The test requests were put on this phone's
map only with the debug op `request` (not sent), one with the CasualtyKit detail and one without
it, as from ATAK's CASEVAC tool.

- Both 9-line markers show six buttons, ATAK's five and the white cross.
- With the pane closed, the button on the stock-style request opened the pane on that request,
  tagged *ATAK*. On the plugin-made request it showed the *CasualtyKit* tag and the linked test card.
- With the test card open and its name changed, the button asked to discard first; after
  *Discard* the request opened.
- After the request was sent to the map again (an update), the marker still had the menu.
- The CoT ATAK makes to share either request, or a casualty marker, has no `menu` and no
  `base64://` (debug op `markercot`).
- Not tested: re-sending from ATAK's own 9-line form (it would send over the network), and
  disabling the plugin in ATAK's plugin manager (outside what the phone test may touch). Both
  stay for the release gate.
- Clean up: 2 test requests and 1 test card removed; the user's card and its stored hash are
  unchanged; no crashes.

## Plan

1. `CasualtyMenu` per type and `actions/open_request.xml`; `RadialMenuXmlTest` case.
2. `Repo`: apply and remove the 9-line menu; the start pass.
3. `CasualtyKitPlugin`: `OPEN_REQUEST` receiver and the request path in `showPane`;
   `Ui.openRequest`.
4. User manual (English and zh-TW): a radial menu item on the *Requests* page, and a
   `16b_request_menu` figure of a 9-line marker's menu taken on the phone; CHANGELOG 0.7.3.
5. Phone test as above.
6. Version 0.7.3 and a new `takStaticVersion` once 0.7.2 is staged.

## Decisions (user, 2026-12-21)

- The button goes on every 9-line marker, not only those made by CasualtyKit.
- A request not made by CasualtyKit opens on the same request screen, which shows that it came
  from ATAK, instead of a message that it is not from this app.
- The 9-line button uses the white cross, the same icon as the card button.

## Request screen changes (user, 2026-12-21)

Asked for while the menu was tested; built and checked on the phone the same day.

- Line 1 shows the MGRS grid of where the marker is now. A request made with ATAK's CASEVAC
  tool carries no grid, and a marker moved with ATAK's *Move* button keeps the grid it was sent
  with, so `Repo.request` works it out from the marker each time.
- One row per line instead of one block of text.
- Two small buttons switch the lines between *9-Line* (as sent and read out, from
  `Readout.nineLine`) and *Details* (each line's name, and each value spelled out after the
  letter said for it on the radio, such as "P Possible enemy" on Line 6). The choice stays until
  ATAK closes.
- A small *Copy* button at the right of the card's title copies the lines of the view on show,
  without the invisible direction marks ATAK puts in MGRS text.
- Debug op `request` takes `--ez full true` to fill every line, for the test and the figures.

## Not part of this plan

- Opening the linked casualty cards straight from the 9-line menu (a submenu per card): the
  request screen already lists them.
- A button on other ATAK markers, such as HLZ markers.
