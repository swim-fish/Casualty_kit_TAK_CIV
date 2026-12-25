# Changelog

## 0.8.1 (not released)

Works with 0.7.1 to 0.8.0 on the network.

- A name, unit or note with an emoji or a rare Han character is no longer deleted when WinTAK sends or
  broadcasts the marker of a card. WinTAK leaves such values out, and every device that received the
  marker took them for deleted, also the one that had made the card. Now they are kept, and the whole
  card is sent again. Devices with 0.8.0 or earlier still lose them, so update all devices.

## 0.8.0 (2026-12-24)

Works with 0.7.1 to 0.7.6 on the network. Devices with 0.7 keep the photo records of a card and pass
them on, but do not show them.

### Photos

- A card can have up to ten photos, taken with the camera app or picked from the device. They are part
  of the card's edits: in the draft first, on the card with *Save*.
- Each photo is made smaller (1600 pixels on the long edge, about 500 KB at most in most cases) and the
  data the camera wrote into it, such as the position, is left out. Photos are kept in the plugin's
  folder, not in the gallery.
- *Settings > Photo storage limit* sets how much space photos may take on this device: 400 MB, 800 MB
  (the default), 1.6 GB or 3.2 GB. When it is full, new and received photos are not kept and a message
  says so. Cards are still saved and received, and no photo is deleted to make room. Choosing less than is
  in use says how much is over, with a way to the removals below.
- Photos can have a caption, be opened large and be removed. Removing one takes it off the card for
  everyone.
- Sending a card tells others which photos it has, not the images. *Send photos* sends those to the
  contacts you choose. Photos that arrive before their card are kept for a day.
- The sender is told what became of the photos on each device: kept, waiting for their card, or not kept
  and why, such as no space left for photos. A device that does not answer within a minute, as it has no
  CasualtyKit or an earlier version, is shown as delivered but not known. One that cannot be reached is
  shown as not delivered, or after three minutes as not known.
- Withdrawing a card deletes its photos on every device that hears of it; so do the buttons that remove
  cards, for this device.
- *Settings > Remove photos* removes the photos no card or draft uses, those older than 30, 90 or 180
  days, or all of them, from this device only. Each shows the number and size first and asks. Cards
  stay as they are, and nothing is sent.
- Deleting many photos, with these or with their cards, goes on in the background while you work. If ATAK
  is closed before it is done, the next start deletes the rest of what no card needs. A removal of old
  photos or of all is not taken up again: what is left stays until you remove it.

### Settings

- The settings are in groups: *General*, *Casualty cards*, *Photos*, *Handover*, *DD Form 1380*, *Sync
  and sharing* and *Data*. A wide pane shows them in two columns. The page under ATAK's own settings
  has the same groups. No setting changed its value.
- The screen stays where it was scrolled to after a setting is changed.

### Cards from the network

- A card that arrives with the largest possible edit counter for this device can still be edited. Before,
  every edit of that card failed on this device. Only a faulty or hostile sender writes such a card.

### Drafts

- What is saved in a dialog of a card, such as the burn menu, is in the draft within about a second also
  when a window of the system has the focus: the notification shade, or a notice that an app does not
  respond. Before, it was on the screen but not in the draft until the next touch, and was lost if ATAK
  was stopped before that.

## 0.7.6 (2026-12-23)

Works with 0.7.1 to 0.7.5 on the network; stored cards are unchanged. The card database gets a table
for drafts when this version first opens it.

### Drafts

- Edits to a card are kept as a draft on this device as soon as an option or a text changes. They stay
  when another card is opened, the pane is closed or ATAK is stopped, and are never sent before the
  card is saved.
- *Back (discard changes)* is gone. A card being edited has *Discard edits*, which goes back to the last
  save and asks first, and *Keep draft, go back*. Changing to another card keeps the draft and no longer
  asks.
- Cards being edited have a purple frame and a mark on the list, and a line above the rows counts them
  and shows only those. A new card not saved yet is listed too, but is not on the map or in the counts.
- A draft of a card someone else changed meanwhile opens with the new data and lists what both changed.
  If the card was withdrawn, the draft can be read or discarded.
- *Settings > Remove data > Remove all drafts* removes them; saved cards stay.

### Cards changed by two people

- *Reload* on a card that changed while it was open no longer drops one side without a word. Before,
  when both people had changed the same field, the status or the precedence, a save after *Reload*
  kept only one of the values. The card now lists what both changed, with a button for each value and
  who wrote it; for notes, both texts can be kept. Saving without a choice keeps both values and
  marks the card *TO CONFIRM*, as a save without *Reload* does.
- After *Reload* the card also names what others changed and you did not.
- Both boxes of values to choose from look the same: a button for each value with who wrote it and when,
  blue once tapped, and *Not chosen* or *Chosen* beside the field. In landscape, and on a wide pane
  in portrait, the buttons are side by side; texts too long for that stay one under another. The
  fields themselves have an amber frame in the form.
- Values to confirm show the labels of the screen for sex, transport and mechanism of injury.

### Nationality of new cards

- A new card saved with this device's default nationality now carries it. Before, it carried none, and
  every device showed its own default instead, also on line 8 of a 9-line. Cards already saved without
  one stay as they are until a nationality is chosen on them that differs from the one shown.

### Vital signs

- A value out of range, such as a pulse of 400, is marked with what the field takes, and the set is
  added once it is corrected. Before, that value was left out without a word and the others were added.
- A diastolic pressure without a systolic one can be added, and shows as *BP -/60*. Before, it was
  refused as no value, and was not shown beside other values.
- A received card with a burned area that is no number (*NaN*) is read, with the area as not given.
  Before, the whole card could not be read. CasualtyKit itself never writes such a value. An area above
  100 % is read as 100 %.

### Memory and stability

- The DD1380 form images, about 30 MB, are given back once the export dialog is closed and the file is
  written. Before, they stayed in memory until the plugin stopped. Previews are given back as soon as
  another takes their place.
- A card database made by 0.7.1 or earlier changes to giving space back in small steps the first time
  much of it is unused, so that later clean-ups do not hold up the plugin.
- Each of those small steps gives back 256 pages, as meant since 0.7.2. It gave back one, so freeing 12 MB
  took 53 seconds of writing in the background on an emulator; it now takes well under one.
- Work still running in the background when ATAK closes its map no longer risks an error, and a
  failure to keep a draft no longer stops the rest of the plugin from shutting down.

## 0.7.5 (2026-12-22)

Works with 0.7.1 to 0.7.4 on the network; stored cards are unchanged.

### Burns

- *Marking burns* in the settings (also under ATAK Settings > Tool Preferences > CasualtyKit)
  chooses how the Burns view starts: *Tap marks the region*, as before, or *Tap opens a menu*,
  the older way. It stays on the device and is not in shared settings files.
- *Erase* is now *Menu*: a tap opens the burn menu, where a burn is changed or removed.
- 1/4 is gone from the taps and the menu: a region goes whole, 1/2, removed. A smaller burn is
  entered as a percent of the body. A 1/4 burn on a card from an earlier version is still shown.
- The buttons above the figures are framed as *Marking tools*, with *Depth* and *Area* in front of
  the rows, and are smaller.

### Card

- ▼ beside the blood type opens a menu of A, B, AB and O, + or -. The field can still be typed in.

## 0.7.4 (2026-12-22)

Works with 0.7.1 to 0.7.3 on the network; stored cards are unchanged.

### Requests

- ATAK's own 9-line form and its *Brief* show the Line 2 callsign of a request made with
  CasualtyKit. They showed the request title instead, because the title was sent where ATAK reads
  the callsign. The map label is still the title; a request with no callsign still shows the title
  on Line 2 in ATAK. A request sent by an earlier version shows its callsign once it is sent again.

### Manual

- The Chinese figures that showed old wording, and the *Settings* figure in both languages, are new.

## 0.7.3 (2026-12-21)

### Map

- The radial menu of a 9-line request marker has the CasualtyKit button (the white cross). It opens
  the request in CasualtyKit, whoever made it, opening the pane first if it is closed; a card open
  with changes not saved asks first. A request made with ATAK's CASEVAC tool shows *ATAK*, and
  ATAK's *details* button still opens its own 9-line form.

### Requests

- A request shows one row per line. *9-Line* shows each line as it is sent; *Details* spells each line
  out with its name, after the letter said for it on the radio. A small *Copy* button puts the lines
  on show on the clipboard.
- Line 1 is the MGRS grid of where the marker is, also for requests made with ATAK's CASEVAC tool,
  which carry no grid, and for a marker moved with ATAK's *Move* button.

### Burns

- A burn on 1/2 or 1/4 of a region shades only a band across the region with that share of its
  area, at the spot tapped, instead of the whole region.

## 0.7.2 (2026-12-21)

Faster burn marking, a map button to open a card, and stability and safety fixes for 0.7.1. Works
with 0.7.1 on the network; stored cards are unchanged.

### Burns

- In the *Burns* view a bar above the figures picks a depth (2nd, 3rd, 1st, no depth, erase) and a
  scope (*Region* or *Whole limb*). A tap marks the whole region at that depth without a dialog;
  tapping it again with the same depth makes it 1/2, then 1/4, then removes it. *2nd PT* is
  selected each time the pane opens.
- *Whole limb* marks the upper arm, forearm and hand (or thigh, lower leg and foot) of the tapped
  side and view, so a whole arm takes two taps, front and back.
- A deeper depth raises a burned region and keeps its area; a shallower one leaves it, so a region
  takes the most severe depth whatever the order of marking.
- Holding a region opens the burn dialog for a custom area, a lower depth or removal. The line above
  the figures says what each tap did.
- The burn dialog picks the depth with buttons instead of a list; the selected one is filled with the
  colour of that depth on the figures.
- Burns are stored and sent as before: one per region.

### Map

- The radial menu of a casualty marker has a CasualtyKit button (a white cross) that opens the card,
  opening the pane first if it is closed. A card open with changes not saved asks first. The rest of
  the menu is ATAK's own for that marker type, read from ATAK when the plugin starts. The menu is
  built by adding the button to ATAK's menu text, without an XML parser.

### Settings and language

- The plugin's *Settings* screen shows the version and build number under its title, and ATAK's
  *Tool Preferences > CasualtyKit* has a plugin version row.
- The Chinese screens and manual use the terms of the TAK glossary, for example 外掛套件 (plugin),
  隊伍 (team), 環形選單 (radial menu) and 症狀與徵候. The column 較新版外掛 of the Chinese DD1380
  batch CSV is now 較新版外掛套件.
- In English, the settings export dialog and the time pickers no longer show Chinese full-width
  colons and brackets, and counts of one card, casualty or setting read in the singular.

### Fixes

- Removing many cards, or all card data from *Settings*, no longer holds up the screen: the files and
  the database are cleared in the background. A card received or saved again while its removal is
  still under way is kept, and a full removal cut short by ATAK closing finishes on the next start.
  *Remove all card data* reports the number removed once it is done.
- Freeing database space after removals waits 30 seconds and, in a new database, goes in small steps,
  so opening or saving a card is not held up by it.
- Settings files are read in the background when importing, and a `.pref` file over 256 KB, also
  inside a `.zip` or `.dpk`, is refused.
- The DD1380 export and its preview no longer crash ATAK when the pane closes before they finish,
  and the preview keeps up with fast language changes.
- An open card no longer crashes ATAK when its stored record cannot be read on an update.
- A card stored by a later version in a form this one does not know is skipped instead of stopping
  the card database from opening.
- The toolbar icon's dot, map markers and receiving many cards at once use less work on the main
  thread. Stopping the plugin releases its screens and cached pictures.
- Reading PDF text and CoT is limited against oversized or crafted input.

## 0.7.1 (2026-12-20)

The first release after 0.6.1: it also holds every change listed under 0.7, which was not
released on its own. Like 0.7, it does not work with 0.6.1 on the network.

### Tablets

- Full screen: on a tablet a *Full screen* button at the top of the list shows the plugin over the
  whole map, with the list on the left and the open screen on the right. The list keeps its
  precedence boxes, buttons and search pinned at the top while the rows scroll. *Exit full screen*
  goes back to the half pane; the choice is kept on the device, and *Show on map* leaves full screen
  first. The list and the screen sit side by side whenever the pane is at least 840 dp wide (also a
  half pane on a tablet held upright); narrower, they take turns as before.
- The row of the open card is framed in blue. *Close* takes the card off the right-hand side, and
  selecting another row or a list button while the open card has changes not saved asks first.
- Where there is room, the card's sections sit as boxes in two columns: casualty, evacuation,
  injuries and notes on the left; mechanism, signs and symptoms, treatments and handover on the
  right, with the card's buttons under them. The notes box grows down to where the right-hand
  column ends, and no button is wider than a box.

### Fixes

- The adb debug commands are taken only from adb's shell, not from other apps on the device.
- The sync end-to-end test tool (`tools/sync-e2e`) connects to the TAK Server only over TLS 1.2 or 1.3
  (the TPP security scan of build 1013 flagged its TLS setting). The plugin itself is unchanged.

## 0.7 (unreleased, shipped in 0.7.1)

### Sync

- Not compatible with 0.6.1: every device of a team needs 0.7. A 0.7 card event no longer carries
  the old `__casualtykit` element, so 0.6.1 does not read 0.7 cards, and 0.7 does not take over
  what a 0.6.1 device sends: such a casualty is listed read-only, marked FROM 0.6.1, and cannot be
  saved, sent, handed over or withdrawn. Cards an earlier version stored on a device still load and
  update to the new format (see Old cards below).
- Cards are merged instead of replaced. Until now the card with the higher revision replaced the
  other whole, so of two edits made at the same time one was lost, and a save from a screen that
  had been open for a while wiped out what had arrived meanwhile. Now:
  - Vitals, treatments and injuries added on different devices are all kept.
  - A save changes only what the screen changed. An update that arrived while the card was open
    stays.
  - A field, the status or the precedence changed on two devices at once keeps both values. The
    list marks the card TO CONFIRM, the card lists the values, and saving the card makes what it
    shows the only value. Meanwhile every device shows the same one: the later value, and for
    precedence the more urgent.
  - What is newer is decided by which device had seen what, not by the device clocks.
  - Sending a 9-line marks its cards EVAC_REQUESTED only if they are not further along, and never
    over a status a person set at the same time. Vitals or treatments added while the 9-line
    screen was open are kept.
  - A device that sends an old copy of a card gets the current card back, once.
- Delete on a card is now WITHDRAW CARD and withdraws it for everyone with this version: it leaves the list and the map
  and an old copy sent later does not bring it back. Remove data in the settings still removes
  cards from this device only.
- A marker moved without its card changing, by dragging it here or on a device without the plugin,
  is taken as the casualty's new position and sent on. It does not mark the card TO CONFIRM.
- CoT: the event carries the card as `__casualtykit_crdt` beside the marker, callsign, colour and
  MIST remarks that devices without the plugin show (see `docs/COT-SPEC.md`).
- The card shows who wrote each wound, burn, set of vitals and treatment, after the row. A record
  from a card an earlier version stored on the device names nobody.
- A record removed from a card stays on it struck through, with who removed it and when. It is in
  no report.
- Handover: a card has a HANDOVER section to hand the casualty over to another team, with an
  optional place. It is sent at once, the list shows the team, and the card keeps the chain of
  handovers with who made each. Two teams that take a casualty over at the same time both stay
  on the card, marked TO CONFIRM, until it is handed over again. Devices without the plugin do
  not see handovers; they are in no report.
- Old cards: the settings list how many cards an earlier version stored on the device are still
  in its format and can update them to cards that merge. Only that device changes and nothing is
  sent; two devices that update the same card arrive at the same one. A card is still updated by
  itself when it is edited. A casualty received from 0.6.1 is not counted: it stays read-only.
- A device that ran 0.6.1 holds the cards it received without the record authors. After it is
  updated, a record it holds that a card from this version also holds is shown once, with its
  author, and removing it on either side removes it.
- A card from a version newer than this one is not read; ATAK still shows its marker.
- A card saved while the TAK Server link is down is sent again when the link comes back: every
  card this device sent from 10 minutes before the drop is sent again, also after an ATAK restart.
  Save-only edits are not sent.
- Catching up on missed cards: TAK Server does not replay what a device missed while it was away,
  so devices now exchange a small digest of their cards (a new `t-x-caskit-digest` event, see
  `docs/adr/0002-catch-up-on-missed-cards.md`). A device that holds something the other lacks
  sends those cards again, at most 4 a second. A digest goes out when a server link comes up, at
  start, from the Settings button "Catch up with online devices", and on a timer while a link is
  up. Devices without the plugin ignore it and draw nothing on the map.
- A device that holds more than a sender answers after a short random wait, and only if no other
  copy that holds everything arrived meanwhile, so one old copy no longer draws an answer from
  every device.
- A conflict is settled only for the fields the user changed or picked: the card shows one button
  per value, and an unrelated edit no longer chooses a side.
- When the open card changes on another device, an amber bar offers to reload it; unsaved edits
  and picks stay.
- A marker moved by an event that changes only its point (a device without the plugin) is taken
  as a move. A drag on this device is sent at once.
- A withdrawn card's marker that an old copy brings back is removed again.
- A received card is read once, not once per map event.
- Not done: an edit made to the remarks on a device without the plugin is not kept.

### Casualty card

- Time of injury: an UNK button (zh-TW 不明) marks it as not known. The card, the list, MIST and the
  DD1380 already showed a card without one as unknown, but a new card always took the current time
  and nothing could clear it.
- Sex (M, F or not known), beside the roster number. Synced, and written as an optional `sex`
  attribute in the old format; versions without it keep a recorded sex.
- The time of a vitals or treatment record can be corrected. The record keeps its author and shows
  the original time and who corrected it. When two devices correct the same record at the same
  time, the correction written last is kept. New records, quick add and the time of injury can be
  entered at an earlier time; future times are refused.
- Timeline: two buttons under the card title switch between the card and the casualty's course,
  oldest first, with the time since injury and who recorded each step. Unsaved edits show.
- Vitals fields show their abbreviation and unit (HR /min, SBP mmHg, SpO2 %).
- A muted line under the header shows who last edited the card and when.
- A card without a time of injury says the time is unknown instead of an age from 1970.
- A card without a nationality shows the default nationality setting instead of US military.
- Handover: Choose buttons beside the team and place pick from lists kept in Settings, recently
  used values and, for the team, online ATAK contacts; the choosers have a search field. The
  handover dialog lists the handovers in force, and a new handover replaces them all.
- A card with many records (100 vitals, 40 treatments, 30 wounds) opens in about 0.15 s instead
  of 0.5 s.
- zh-TW: the mechanism-of-injury and first-responder words match the zh-TW DD1380 form (鈍器傷,
  燒傷, 摔落, 土製炸彈, 火箭彈, 首位救護者).

### DD Form 1380

- Export DD1380… on the card exports the card as a filled DD Form 1380 (TCCC Card, JUN 2014):
  PDF on Letter or A4, or PNG or JPEG of the card area, front and back, with continuation pages
  for what does not fit. Save writes to `atak/export/dd1380/`; Share uses Android sharing; Send
  makes a Mission Package for the chosen contacts. The export uses what the screen shows, unsaved
  edits included, and changes or sends no card.
- Form language: English (the official form) or Chinese (an unofficial zh-TW translation laid
  out like the retail zh-TW card, with dates as yyyy-MM-dd and times in Taiwan time). What was
  typed, codes and drug names are not translated. Text copied or searched in a zh-TW PDF reads
  as ordinary characters.
- LAST 4 comes from a Battle Roster # such as JD1234, or is typed at export and not kept. My
  LAST 4 (Settings) fills FIRST RESPONDER and stays on this device.
- Service is derived from nationality and country, for example TW CIV and TW MIL; blood type,
  status and a withdrawn card are written in NOTES.

### List and map

- A search field narrows the list as you type, on roster no., name, unit, incident, handed-over
  team and uid. The A to E counts follow it; tapping a letter lists only that precedence.
- Filter switches hide casualties handed over, or only those handed over from this device.
- Returning from a card keeps the list position.
- MAP on the list chooses which markers the map shows: all cards, the cards the list shows, or
  only the open card. Hidden cards still merge edits.
- Markers of stored cards are put back on the map after an ATAK restart; ATAK keeps none that
  came over the network.
- The list, overview and settings redraw when a setting changes from outside, and the list
  redraws when a card is withdrawn or removed elsewhere.

### Storage and scale

- Cards are kept in a SQLite database, `atak/tools/casualtykit/cards.sqlite`, instead of one file
  each. On the first start the files are copied in, checked, and moved to `migrated/` as a
  backup. Cards load in the background, the list is filled from stored summaries, and only the
  cards used last are held whole. With 10,000 cards on a phone: start-up 0.5–0.7 s, list open
  about 35 ms, search under 40 ms a key.
- Settings > Remove data > Remove all card data removes every card, the send log, the database
  and `migrated/` after two confirmations. Nothing is sent.
- Removing many cards and their markers runs in batches.
- See `docs/adr/0001-scale-card-store-and-list.md` and `docs/testing/large-data-test-plan.md`.

### Settings

- Time display: Local time (the default) or Zulu time. Vitals, treatments and the time of injury on
  the card follow it; until now the time of injury was local and the rest Zulu. MIST, 9-line and
  CoT always carry Zulu time.
- Handover team and place lists: add, remove and reorder.
- Share settings: export the current incident, handover lists, default nationality, time display,
  DD1380 page size and form language, catch-up interval and (optionally) language as a `.pref` in
  `atak/config/prefs` or a `.dpk` in `atak/export`, send them as a data package, and import them
  from `.pref`, `.dpk` or `.zip`. Import shows each change and applies only the ticked ones.
- DD1380: default page size, form language and My LAST 4.
- Missed cards > Catch up: Fast (5 min), Default (15 min), Slow (60 min) or Off (only when the
  link comes back).

### User manual

- A zh-TW user manual (`usermanual-zh.pdf`) next to the English one, with a subset of Noto Sans TC
  (SIL Open Font License) for its text.
- Both manuals show the screens: screenshots with numbered callouts explain each part of the list,
  the card, the settings and the other screens, and a Workflows section walks step by step through
  recording a casualty, a 9-line request, a handover, a DD1380 export, correcting a time, sharing
  settings and settling values to confirm.

### Testing

- Debug builds take edit commands from adb (`DebugCommands`), and `tools/sync-e2e` runs sync
  scenarios between an emulator and a second sender through a TAK Server.
- XML schemas for every CoT event, the settings file and the data package (`docs/cot-schema`),
  kept in step with the code by `CotSchemaTest`.
- Communication and large-data test plans with their results (`docs/testing`).
- `scripts/e2e_dd1380_notes.py` checks DD1380 NOTES wrapping on a device.
- A build with uncommitted changes shows `<commit>+` in its version name.

## 0.6.1 (2026-12-12)

### Casualty card

- Tourniquets are drawn on the body diagram: an amber band labelled TQ across the top of the upper
  arm or thigh for R/L arm and R/L leg, and across the lower abdomen (lower back) for truncal, on
  both the front and back views. The position comes from the site already stored on the treatment,
  so cards from earlier versions show their tourniquets too and CoT is unchanged. Free-text sites
  such as "R leg, high and tight" are read; junctional and unrecognised sites stay in the
  treatment list only. A second tourniquet on the same limb is drawn below the first. Bands are
  hidden in the Burns view.
- Nationality offers ROC (Taiwan) military (國軍) and Taiwan civilian (平民) at the top of the
  list. They are stored as NONUS MILITARY / NONUS CIVILIAN plus `country="TW"` on `patient` (see
  `docs/COT-SPEC.md`), so the 9-line reports C or D as before and earlier versions read the
  category.
- Default nationality setting, in the plugin settings and under ATAK Settings: new cards start
  with the chosen nationality. Until it is changed the default follows the UI language: Taiwan
  civilian in Traditional Chinese, US MILITARY in English as before.

## 0.6 (2026-12-12)

### Casualty card

- Burns: the injury card switches between All injuries and Burns. In the Burns view a tap on a
  region asks for the area (whole region, 1/2, 1/4 or a percent) and an optional depth; burned
  regions are shaded by depth and labelled with their share of the body. All injuries keeps the
  numbered markers. The card shows the burned area as % TBSA from adult Lund and Browder values;
  superficial burns are not counted, burns without a depth are. A total can also be entered
  directly (palm method) and replaces the sum. MIST reports it on the I line. CoT adds `pct` and
  `depth` on `wound` and `tbsa` on `injury` (see `docs/COT-SPEC.md`).
- The precedence choice shows the 9-line letter first (A Urgent ... E Convenience).
- The time of injury is shown in local time (e.g. Dec 11, 14:32); MIST, 9-line and CoT keep the
  UTC DTG.
- Saving a card that left the scene reminds the user of requests that still list it.

### Casualty list and incidents

- Incident: a card carries the incident it was created in (CoT `incident` on `__casualtykit`,
  written only when set). The current incident is shown beside the Filter button; tap it to type a
  name or pick one of the incidents on cards already held. It can also be set under ATAK Settings.
  New cards take it and keep it. The list shows the current incident by default and all incidents
  on request; cards of another incident are tagged, and cards without one are always shown. It is
  a label, not access control: every device still receives every card.
- Filter (top right of the list): colour (all, red A/B, amber C, green D/E) and separate switches
  to hide casualties with evacuation requested, evacuated or deceased. Deceased are listed last
  under their own heading and counted in the title, and a hidden count shows when they are hidden.
  Only the screen is filtered; the choice is kept on the device.
- Overview page: per incident, the number of cards, open casualties per precedence A to E and the
  count per status (on scene, evacuation requested, evacuated, returned to duty, deceased, KIA).
- Toolbar icon shows a dot in the colour of the most urgent open precedence.

### 9-line requests

- New REQUESTS screen lists every 9-line on the map, including those made with the stock ATAK
  CASEVAC tool. A request shows its 9-line, links to its casualty cards and opens in ATAK's own
  9-line form. Cards show the requests that list them.
- A request can be edited and re-sent under the same UID. Cards added to it become EVAC_REQUESTED,
  cards taken out go back to ACTIVE unless another request lists them, and fields the stock tool
  set but the plugin does not model are kept. If the request changed on the map while it was being
  edited, the user is asked before it is overwritten.
- Line 3 now writes `urgent_surgical` and `convenience` as ATAK 5 does, instead of folding B into
  `urgent` and E into `routine`, so the stock 9-line form shows all five categories. Reading a
  stock 9-line keeps them too.
- At most nine ZMIST entries are written, most urgent first. Stock ATAK corrupts ten or more when
  it opens the 9-line; the others are named in the remarks and stay linked by casualty UID.
- Requests are labelled CASEVAC only when `casevac="true"`; stock ATAK always writes `false`, so
  the MEDEVAC label is gone. The default title now matches the stock tool, `MED.<day>.<HHmmss>`.

### Settings and language

- Settings screen with a language choice (follow ATAK, English, Chinese (Taiwan)) and a
  Traditional Chinese (Taiwan) translation. Data on the card and in CoT stays in English.
- CasualtyKit has a page under ATAK Settings > Tool Preferences with the language and the current
  incident.
- Settings can remove the cards of the current incident, or all cards, from this device. 9-line
  requests and other devices are not affected.

### Fixes

- Cards from other devices were never merged. ATAK imports card events as spot markers and then
  skips plugin CoT listeners, so received cards are now read from the marker instead.
- A Line 3 changed in the stock 9-line form after sending is now read correctly.
- The XML serialiser for outgoing CoT is locked down (secure processing, no external DTDs or
  stylesheets), as flagged by the tak.gov Fortify scan.
- Stopping the plugin closes its pane and drops pending screen refreshes; a stored list colour
  filter out of range falls back to all; Settings refreshes when cards arrive.

### Tools

- `scripts/ui_screenshots.py` captures every screen in each language for manuals and reviews.
- TAK Third Party Pipeline release scripts replace `package-submission.sh`:
  `build-tpp-source-zip.py` checks the tree and builds the source zip (README from
  `docs/TAKGOV_README.md`, `--atak-version` for the target ATAK, tests and docs images left out),
  `check-tpp-exclusions.py` guards the exclusions, and `stage-tpp-release.py` stages the signed
  APK, scan reports and provenance. Steps are in `docs/release/tpp-runbook.md`.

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
