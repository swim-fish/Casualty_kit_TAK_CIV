# Changelog

## 0.6 (unreleased)

- Burns: the injury card switches between All injuries and Burns. In the Burns view a tap on a region
  asks for the area (whole region, 1/2, 1/4 or a percent) and an optional depth; burned regions are
  shaded by depth and labelled with their share of the body. All injuries keeps the numbered markers.
  The card shows the burned area as
  % TBSA from adult Lund and Browder values; superficial burns are not counted, burns without a
  depth are. A total can also be entered directly (palm method) and replaces the sum. MIST reports
  it on the I line.
- The casualty list can be filtered (Filter button at the top right) by colour (all, red A/B, amber C, green D/E) and can hide
  casualties with evacuation requested, evacuated or deceased, each on its own switch. Deceased are
  listed last under their own heading, counted in the title, and a hidden count shows when they are
  hidden. Only the screen is
  filtered; the choice is kept on the device.
- Incident: a current incident is set in Settings (or under ATAK Settings); new cards take it and
  keep it. The list shows the current incident by default and all incidents on request; cards of
  another incident are tagged in the list, and cards without one are always shown. It is a label,
  not access control: every device still receives every card. The current incident is shown beside
  the Filter button; tap it to type a name or pick one of the incidents on cards already received.
- Overview page: per incident, the number of cards, open casualties per precedence A to E and the
  count per status (on scene, evacuation requested, evacuated, returned to duty, deceased, KIA).
- Settings can remove the cards of the current incident, or all cards, from this device. 9-line
  requests and other devices are not affected.
- Stopping the plugin closes its pane and drops pending screen refreshes; a stored list colour
  filter out of range falls back to all; Settings refreshes when cards arrive.
- The precedence choice shows the 9-line letter first (A Urgent ... E Convenience).
- The card shows the time of injury in local time (e.g. Dec 11, 14:32); MIST, 9-line and CoT keep
  the UTC DTG.
- CasualtyKit has a page under ATAK Settings > Tool Preferences with the language choice.
- 9-line: Line 3 now writes `urgent_surgical` and `convenience` as ATAK 5 does, instead of folding B
  into `urgent` and E into `routine`, so the stock 9-line form shows all five categories. Reading a
  stock 9-line keeps them too.
- 9-line: at most nine ZMIST entries are written, most urgent first. Stock ATAK corrupts ten or more
  when it opens the 9-line; the others are named in the remarks and stay linked by casualty UID.
- New REQUESTS screen lists every 9-line on the map, including those made with the stock ATAK
  CASEVAC tool. A request shows its 9-line, links to its casualty cards and opens in ATAK's own
  9-line form. Cards show the requests that list them.
- A request can be edited and re-sent under the same UID. Cards added to it become EVAC_REQUESTED,
  cards taken out go back to ACTIVE unless another request lists them, and fields the stock tool
  set but the plugin does not model are kept. If the request changed on the map while it was being
  edited, the user is asked before it is overwritten.
- Requests are labelled CASEVAC only when `casevac="true"`; stock ATAK always writes `false`, so
  the MEDEVAC label is gone. The default title now matches the stock tool, `MED.<day>.<HHmmss>`.
- Saving a card that left the scene reminds the user of requests that still list it.
- A Line 3 changed in the stock 9-line form after sending is now read correctly.
- Fix cards from other devices never being merged. ATAK imports card events as spot markers and
  then skips plugin CoT listeners, so received cards are now read from the marker instead.
- Settings screen with a language choice (follow ATAK, English, Chinese (Taiwan)) and a Traditional
  Chinese (Taiwan) translation. Data on the card and in CoT stays in English.
- Toolbar icon shows a dot in the colour of the most urgent open precedence.
- `scripts/ui_screenshots.py` captures every screen in each language for manuals and reviews.

## 0.5 (unreleased)

- Fix toolbar icon showing as a white square in ATAK: the icon is now a white glyph on a transparent
  background (a medical cross with an ECG line), which is what ATAK's tinted toolbar expects.

## 0.4 (unreleased)

- Map markers: a larger status icon replaces the plain dot. Colour follows evacuation precedence;
  the symbol follows status (cross on scene, arrow for evacuation requested or done, tick for
  returned to duty, black badge for the dead). Devices without the plugin still see a coloured dot.
- New status KIA (military) next to DECEASED (civilian). Both are excluded from 9-line requests,
  shown in black and sorted to the bottom of the list.

## 0.3 (unreleased)

- Body diagram redrawn as a smooth anatomical figure; regions are tapped by their real outline, and a
  near miss snaps to the closest part.
- New toolbar icon (map pin with medical cross). Alternatives are kept in `docs/icons/`.

## 0.2 (unreleased)

- Body diagram (front and back): tap a body region to record an injury; numbered markers match the list.
- New look: dark card layout, triage board with counts per precedence, larger touch targets, new icon.
- Tourniquet time-on and time-since-injury shown on the list and the card, refreshed automatically.
- Quick-add buttons for common treatments (tourniquet with site, pressure dressing, chest seal, NPA, TXA, hypothermia kit).
- One dialog for a full set of vitals, with AVPU.
- Delete a card from this device.
- CoT: optional `view`, `x`, `y` on `wound` (backward compatible with 0.1).

## 0.1 (unreleased)

- Casualty list, TCCC card editor, MIST report.
- 9-line MEDEVAC request generated from cards, stock CASEVAC CoT format.
- Card sync over CoT with last-writer-wins merge and vitals alerts.
- Core library with unit tests; CoT format specification.
