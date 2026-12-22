# Card drafts, and conflicts shown on Reload

Status: built and checked on the emulator and on a phone (ATAK 5.8.0.12, with its own Zhuyin keyboard),
2026-12-22; not yet between two real devices, nor on a real tablet. The flow was agreed with the user on 2026-12-22; the answers
are under "Decisions".

## Goal

- Leave a card half edited, look at the list or another card, and come back to it.
- Never lose an edit because the pane was closed or ATAK was stopped.
- See on the list which cards have edits not saved.
- When someone else changed the same thing meanwhile, show both values and let the user pick.

A draft stays on this device. It is not written to the card and is never sent, so the sync format
does not change and 0.7.1 to 0.7.5 devices keep working with 0.7.6.

## What the code did before

- Leaving a card drops its edits. In one column *Back (discard changes)* goes straight to the list
  without asking; only a change of card in two columns, or an opening from the map, asks
  (`Ui.leaveDetail`).
- Closing the pane loses the edits without a word: opening it again calls `Ui.showList`, which
  clears the open card.
- *Save only* is no draft. It writes the card, and a stored card is in the catch-up digest
  (`Repo.states`), so another device can receive it later.
- `Ui.showCard` already has what a draft needs: `seen` (the card the screen opened on), the form
  `c`, `picks`, and `cardDirty`, which compares the form with what it was when opened.

### Bug found: Reload hides a conflict (fixed in steps 1 and 2)

Two people change the same field from the same card. Checked on 2026-12-22 by running the core
classes with the steps `Ui` takes:

| Steps | Stored afterwards |
|---|---|
| Save without Reload | Both values; the card is marked *TO CONFIRM*. Right |
| Reload, then save | Only mine. Theirs is replaced and nobody is told |
| Reload, then save, their clock 10 min ahead | Only theirs. My edit is gone and nobody is told |
| Precedence, mine PRIORITY and theirs URGENT, Reload, then save | Only URGENT. My change is gone and nobody is told |

Cause: `reload` applies the form to the card as it is now, then opens the screen on
`CardBridge.project(draft)`, which shows one value of the conflict (the latest by clock; for
precedence the more urgent). The screen then opens on `fresh`, which has seen their value, so the
save counts as an answer to it. The manual says that Reload keeps unsaved changes, which is not
always so. Records that are added (vitals, treatments, wounds) are not affected: both are kept.

Opening a draft is the same step as Reload, only hours later, so this has to be right first.

## Behaviour

### Buttons at the top of a card

| State | Buttons |
|---|---|
| Nothing changed, no draft | *Back* |
| Changed, or opened from a draft | *Discard edits* and *Keep draft and go back* |

- *Discard edits* asks first, then removes the draft and goes back to the card as last saved. This
  includes edits made on earlier visits. A new card that was never saved is gone; the question says so.
- *Keep draft and go back* returns to the list. The draft is already stored by then (below).
- *Save + Send* and *Save only* store the card and remove its draft. If the save is refused the
  draft stays.
- In two columns the labels are the same; the detail column closes.
- Selecting another card, a list button or a marker no longer asks about unsaved changes: the draft
  is kept and a short message says so. The dialog `discard_title` is then used by *Discard edits* only.
- A card opened from a draft says so under its header: *Draft from 14:20, not saved*.

### Automatic drafts

A draft is stored when something changed, with no button and no timer running while nothing happens.

| Event | When the form is compared with the stored draft |
|---|---|
| Typing in a field | 0.5 s after the last key |
| A tap in the card: a button, a checkbox, the figures | At once |
| A dialog or menu closes: a picker, a time, a burn | At once |
| Leaving the card, closing the pane, ATAK going to the background | At once |

- Each event only compares the form with the draft last stored, as `cardDirty` does, and stores it
  when it differs. A tap that changes nothing, such as scrolling or switching views, stores nothing.
- The events are caught in three places: the helper that makes every text field, the touch events of
  the pane, and the pane getting the focus back when a dialog closes. The form is written to in dozens
  of places; a call in each would be easy to forget in the next one added.
- The comparison when leaving is the safety net: a change that no event caught is still stored.
- Storing a draft only reads the fields. It never sets their text, moves the focus or draws the card
  again: any of these would end what the keyboard is composing.
- Zhuyin symbols still being composed are left out of the draft; see below.
- A change that is undone by hand, so that the form is again as saved, removes the draft.
- If ATAK is killed, at most the last half second of typing is lost.
- The comparison runs on the UI thread and the write goes to the storage thread. The form is compared
  by `CardBridge.held`, a plain text of what the card holds: 0 to 1 ms on the emulator, where comparing
  the whole event took 8 to 90 ms. On the phone 0 to 1 ms, and 5 to 12 ms when a draft is kept, with
  a card of few records.
- A read-only card has no draft.

#### Zhuyin and other composing keyboards

Checked on 2026-12-22 on the emulator, with a trial of the 0.5 s comparison (not kept) and a small
test keyboard that composes as Zhuyin does (U+310B, U+3127, U+02C7, then the character):

- The comparison ran three times in the middle of a character. The composition stayed as it was, the
  keyboard was not restarted, and the right character replaced the symbols. The same when the card
  was updated and the amber bar appeared while composing.
- The field does hold the symbols while they are composed, so a plain comparison would store half a
  character in the draft.

So, where the text of a field is read for a draft, the Zhuyin symbols and tone marks inside the
composing span (`BaseInputConnection.getComposingSpanStart` and `End`) are left out. Waiting until
nothing is composed would be simpler, but English keyboards compose the whole current word, and the
last word typed would then not be stored. *Save* reads the field as now.

### List

- The row of a card with a draft has a tag *EDITING* and a coloured outline that differs from the
  blue one of the card open in two columns.
- A card never saved is a row too, tagged *NEW, NOT SAVED*, at its precedence. It has no marker on
  the map, is not in the counts of the board, and cannot be chosen for a 9-line.
- Above the rows: *2 cards being edited*. Tapping it lists only those; tapping again lists all.
  It is hidden when there are none, and it counts drafts the filter hides, so none is forgotten.
- Row values are the saved ones, so the list agrees with the map and with other devices. For a new
  card they come from the draft.

### Settings

*Settings > Remove data* gets *Remove all drafts (N)*, above the buttons that remove cards. It asks first, says how many are
new cards that will be gone, and leaves saved cards as they are. It is disabled at 0.

*Remove cards of (incident)* also removes the drafts of that incident; *Remove all cards* and
*Remove all card data* remove every draft. Their questions say how many drafts go. Drafts do not
expire.

## Conflicts on Reload and when a draft is opened

Both use one step in core, `Rebase`:

| Field, status or precedence | Result |
|---|---|
| Changed by me only | My value |
| Changed by them only | Their value |
| Changed by both to the same value | That value |
| Changed by both to different values | A clash: my value stays in the form, and both are shown |

Records are merged as now: additions of both sides are kept, and a record removed by either is
removed.

A clash is shown in a box at the top of the card, with one button per value and whose it is:

> **You and someone else changed these at the same time**
> Unit
> [ Mine: 1PLT A CO ]
> [ MEDIC-2, 14:31: 2PLT A CO ]

- Tapping a value settles it: the save then replaces the other one.
- Tapping the value the card already shows leaves nothing to save, and the draft goes. Not so when others
  disagree on the card as well: the choice then answers that, and stays in the draft until it is saved.
- Typing in the field also settles it, as now.
- A clash not settled does not block the save. Both values are stored and the card is marked
  *TO CONFIRM* on every device, as when saving without Reload.
- For notes there is a third button, *Keep both texts*, which joins the two with a line break. Text
  both sides started from is there once.
- What they changed and I did not is listed in one line: *Also updated meanwhile: allergies,
  vitals*, so a changed form does not surprise.
- The burned area estimate has no *TO CONFIRM* mark. Mine is kept, and a line names theirs.
- A draft opened on a card that has not changed since shows none of this.

For a clash not settled the save records that my value was written without sight of theirs:
`Rebase.seen` gives the card as it is now, with the open clashes as they were on the base. `applyEdit`
and the sync format are unchanged.

### Other changes meanwhile

| The card was | Opening the draft |
|---|---|
| Withdrawn by someone | Shows the draft read-only with *Withdrawn by MEDIC-2*. It can only be discarded |
| Handed over | Opens as usual; the handover box shows it |
| Replaced by a newer version's format | Read-only, with the existing note; the draft is kept until this device is updated |
| Removed from this device | The draft goes with it |

## Storage

- A new table `drafts` in `cards.sqlite`: `uid`, `base` (the card the edit started from, written with
  `CardCot`), `draft` (the form, written with `CotCodec`), `picks`, `is_new`, `created`, `updated`. The
  form is not a second card: an edit gets its place in the history of the card only when it is saved.
- Database version 3. The upgrade from 1 to 2 (`ALTER TABLE ... summary`) must then run only for
  version 1; it is in an `else` today. 0.7.5 opens a version 3 file as it is and ignores the table.
- The attachments work may add tables too: whichever lands second takes version 4.
- Without a database (the file fallback) drafts are kept in memory only, and the card says so.
- All drafts are loaded at start; there are only as many as cards left half edited. The draft of a new
  card is dropped if that card is already stored.
- Like the cards, the file is not encrypted.

## Steps

1. Done. Core: `Rebase`, with tests for each row of the table above and both clock orders.
2. Done. Reload uses it: the clash box, *Keep both texts* and the line of their changes. Checked on
   the emulator with a second save of the same card standing in for another device.
3. Done. Storage: the draft text and its round trip, the table, the upgrade, removal with cards. The upgrade
   from version 2 was run on the emulator; from version 1 it was not.
4. Done. The events that store a draft; the two buttons; opening a draft.
5. Done. List tags, the line of cards being edited, new cards as rows.
6. Done. *Remove all drafts*.
7. Done. Strings (en, zh-TW), manuals with new figures, CHANGELOG.

## Tests on devices

- Edit, close the pane, open it; edit, force-stop ATAK, start it: the edit is there.
- New card, never saved: on the list, not on the map, not in the counts, not on a second device,
  also after a catch-up.
- Two devices change the unit of one test card, one of them in a draft: open the draft, see both,
  and check saving with each pick and with none.
- The same with the clock of one device 10 minutes ahead.
- Save, discard, undo by hand, and *Remove all drafts* each leave no draft.
- One column and two; turning the tablet while a draft is open.
- With the Zhuyin keyboard of the phone and of the tablet: stop for some seconds in the middle of a
  character, go on, and pick it; then stop again and force-stop ATAK. The draft has no symbols.
- With an English keyboard: type a word without a space after it and force-stop ATAK. The word is there.
- Test cards only, removed afterwards, with counts before and after.

## Decisions (user, 2026-12-22)

- Drafts are kept automatically, when an option or a text changes rather than on a timer.
- A clash not settled can be saved: both values are kept and the card is marked *TO CONFIRM*.
- The conflicts on Reload are fixed first, before the drafts.
- *Discard edits* goes back to the last save, not to the start of the visit.
- Drafts do not expire; a setting removes all of them.
- Edited cards are marked on the list.
- Follows from the first: selecting another card keeps the draft and does not ask.

## Not part of this plan

- Sharing drafts with the team, or showing that someone else is editing a card.
- Undo of single steps.
- Drafts of 9-line requests. Their *Reload* opens the request as it is now and drops the edits.
- Two burns recorded for one region at once: the later one is shown, as now.
