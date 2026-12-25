#import "@preview/polylux:0.4.0": *
#import "formatting.typ": *

#show: userguide.with(
   plugin-name: "CasualtyKit",
   plugin-version: "0.8.1",
   platform: "ATAK",
   platform-version: "5.8.0",
)

// Screenshots of the English screens with their callouts (scripts/manual-figures.py).
#let figs = json("img/en/marks.json")
#let ui = ui-page.with("img/en", figs)
#let flow = flow-page.with("img/en", figs)

#tak-slide[
  = Overview
#toolbox.side-by-side(columns: (.75fr, 9fr))[
#image("plugin_icon.png", width: 70%)
][
CasualtyKit records casualties on a digital TCCC card (DD Form 1380), shares each card with the team as a map marker, and builds a 9-line MEDEVAC request from the selected cards. Cards edited on several devices are merged, a casualty can be handed over to another team, and a card can be exported as a filled DD Form 1380.

This software is unvalidated and is not a medical device. Vital-sign alert limits are placeholders and must be reviewed by a medical lead before use.
]

]

#tak-slide[
  = Casualty list

Select the CasualtyKit toolbar button to open the list. Casualties are sorted by evacuation precedence, then by time of injury. The coloured bar shows precedence: red urgent, amber priority, green routine. A card that has values to confirm is marked *TO CONFIRM*, and a casualty handed over shows the receiving team.

- *At my position* creates a card at the device location.
- *At map centre* creates a card at the centre of the map view.
- Select a casualty to open the card. Each row shows the latest vitals, time since injury (or *Time of injury unknown*) and how long a tourniquet has been on.

The search field above the list narrows it as you type, on roster no., name, unit, incident, handed-over team and uid; every word must match. The boxes at the top count open casualties per precedence, A to E, and follow the search and the filter. Tap a letter to list only that precedence; tap it again to list all.
]

#ui([Casualty list: top], "01_list_1", (
  [*Casualties*, with the number of cards on the device (the deceased in brackets).],
  [*Current incident*: select it to change the incident (see Settings).],
  [*Map*: which casualty markers the map shows.],
  [*Filter*: the precedence colours and statuses to show.],
  [*A to E*: open casualties per precedence. Tap a letter to list only that precedence.],
  [*+ At my position*: a new card at the device location.],
  [*+ At map centre*: a new card at the centre of the map view.],
  [*9-line MEDEVAC request* for the casualties you tick.],
  [*Requests*: every 9-line on the map.],
  [*Search*: narrows the list as you type, here to the incident EXERCISE 1.],
))

#ui([Casualty list: rows], "01_list_4", (
  [Precedence letter and colour. Select the row to open the card.],
  [Battle roster no. and name.],
  [Precedence, type and status.],
  [The latest vitals.],
  [Time since injury.],
  [Number of injuries. A tourniquet adds *TQ on* and how long it has been on.],
  [*TO CONFIRM*: a field was changed on two devices at once (see Sync and conflicts).],
  [The team the casualty was handed over to.],
))

#tak-slide[
  = Filter and map

*Filter*, at the right of the title, opens a choice of *All*, *Red A/B*, *Amber C* or *Green D/E* to show only casualties of that colour, and *Hide evac requested*, *Hide evacuated*, *Hide deceased (black)*, *Hide all handed over* and *Hide only those I handed over* to hide casualties with that status, each on its own. Deceased casualties are listed last under their own heading and counted in the title; hidden deceased and handed-over casualties are counted on a line under the list that shows them again when tapped. *Show all* clears the filter; the button reads *Filter on* while one is set. When a filter is on, the list ends with how many of the total are shown. Filters are kept on the device.

*Map* on the list chooses which markers the map shows: *All cards*, *Cards the list shows* (filter, search and the A to E letter) or *Only the card open on screen* (otherwise as the list). Hidden cards stay on the device and still take in edits from the team; only their markers are hidden.

Markers of stored cards are put back on the map a few seconds after ATAK restarts, as ATAK itself keeps none that came over the network. Withdrawn cards are not put back.
]

#ui([Casualty markers on the map], "03_map", (
  [Red: precedence A or B. The cross: the casualty is on scene.],
  [Amber: precedence C. The arrow: evacuation requested.],
  [Green: precedence D or E.],
  [Grey: evacuated.],
  [The label is the battle roster no. Select the marker for its radial menu.],
), note: [Deceased casualties have a black badge and those returned to duty a tick.])

#ui([Radial menu of a casualty marker], "03b_marker_menu", (
  [Select a casualty marker on the map: ATAK opens its radial menu round it.],
  [The CasualtyKit button (a white cross) opens the casualty's card in CasualtyKit, and opens the pane first if it is closed. When the card open on screen has edits not saved, they are kept as a draft.],
), note: [The other buttons are ATAK's own, as on any marker: details, label, delete, move and the rest.])

#tak-slide[
  = TCCC card

The card holds identity and sex (M, F or not known, beside the roster number), evacuation precedence, mechanism and time of injury, injuries, vital signs, treatments grouped by MARCH, handover and notes. A muted line under the header shows who last edited the card and when. A card without a nationality shows the default nationality from the settings.

- *Injuries*: tap the front or back body figure where the casualty is injured, then choose the type. Each injury gets a numbered marker.
- *Burns*: switch the injury card from *All injuries* to *Burns*. Burned regions are shaded by depth and labelled with their share of the body. The *Marking tools* above the figures set what a tap does: a *Depth* (*2nd PT* is selected when the pane opens, then *3rd FT*, *1st SF* or *No depth*) and an *Area* (*Region* or *Whole limb*), or *Menu*. With a depth, a tap marks the whole region at that depth; tapping it again with the same depth makes it 1/2, then removes it. A burn on part of a region shades a band across the region of that share of it, at the spot tapped. With *Whole limb*, a tap on an arm or a leg marks the upper arm, forearm and hand (or thigh, lower leg and foot) of that side in that view, so a whole arm is one tap on the front and one on the back. A deeper depth raises a burned region and keeps its area; a shallower one leaves it as it is, so a region burned to more than one depth takes the most severe, whatever the order of marking. With *Menu*, a tap opens the burn menu of the region: the area (whole, 1/2 or a percent of the whole body), the depth, or *Remove*. With a depth selected, hold a region, or tap a burn in the list, for the same menu. *Marking burns* in the settings chooses whether the view starts with a depth or with *Menu*. The card shows the burned area as % TBSA using adult values; superficial burns are not counted, burns without a depth are. *Burned area (TBSA)* takes a total estimated directly, for example by the palm method, and *Use sum* goes back to the marked burns.
- *Vitals*: each field shows its abbreviation and unit: HR and RR per minute, SBP and DBP in mmHg, SpO2 in %. A value out of range is marked with what the field takes; correct it to add the set.
- *Treatments*: the quick-add buttons record a common treatment at the time shown above them. A tourniquet shows how long it has been on.

Each wound, burn, set of vitals and treatment ends with the callsign of whoever wrote it. A record removed from the card stays on it struck through, with who removed it and when; it is in no report.
]

#ui([Card: header], "04_card_top_1", (
  [*Back* goes back to the list. Once something is edited, two buttons take its place (see Drafts).],
  [The battle roster no. of the casualty.],
  [Position (MGRS) of the casualty.],
  [Who last edited the card and when.],
  [*Card*: the card itself.],
  [*Timeline*: the casualty's course in time order (see Times and timeline).],
))

#tak-slide[
  = Drafts

An edit is kept as a draft as soon as an option or a text changes, so a card can be left half done and finished later. The draft stays when another card is opened, when the pane is closed and when ATAK is stopped. It is on this device only: the map and the team see nothing of it until the card is saved. A report or DD1380 made from the open card does use what the screen shows.

- *Discard edits* asks first, then puts the card back to how it was last saved. This includes edits kept from earlier visits. A new card that was never saved is gone.
- *Keep draft, go back* returns to the list. Selecting another card, a list button or a marker on the map keeps the draft too, without asking.
- *Save + Send* and *Save only* store the card and end the draft. So does putting every field back by hand.

On the list, a card with a draft has a purple frame and reads *EDITING*; its row still shows the saved values. A new card that was never saved reads *NEW, NOT SAVED*: it has no marker and is not counted. The purple line above the rows counts the cards being edited; tap it to see only those, and again to see all.

When someone else changed the card meanwhile, opening the draft shows the new data with your edits on it, and lists what both of you changed (see Sync and conflicts). When the card was withdrawn meanwhile, it reads *WITHDRAWN, DRAFT LEFT*, and the draft can be read or discarded but not saved.

Drafts do not expire. *Remove all drafts* in the settings removes every one of them; saved cards stay as they are.
]

#ui([Card: being edited], "04c_card_editing", (
  [*Discard edits*: back to how the card was last saved. Asks first.],
  [*Keep draft, go back*: leave the card and finish it later.],
  [When the draft was last changed. Shown when a card is opened from its draft.],
))

#ui([Casualty list: cards being edited], "01c_list_drafts", (
  [How many cards have a draft. Tap for only these, tap again for all.],
  [A saved card with edits that are not saved.],
  [A new card that was never saved.],
))

#ui([Card: casualty and evacuation], "04_card_top_2", (
  [Battle roster no., such as WD1128.],
  [*Sex*: M, F or not known.],
  [Name.],
  [Unit.],
  [Allergies.],
  [Blood type. Type it, or tap ▼ to pick one.],
  [The incident of the card.],
  [*Precedence*: A urgent to E convenience; it sets the colour on the list and the map.],
  [*Type*: ambulatory or litter.],
))

#ui([Card: blood type], "04b_blood_menu", (
  [A tap sets the type and closes the menu. The one on the card is highlighted.],
  [Anything else, such as low titer O, is typed in the field.],
  [*Clear* empties the field.],
))

#ui([Card: injuries], "05_card_injuries_1", (
  [*All injuries*: wounds, marked with numbers on the figures.],
  [*Burns*: burned regions and their depth.],
  [Tap the body figure where the casualty is injured.],
  [Front of the body.],
  [Back of the body.],
), note: [Below the figures each injury is listed with who recorded it; *X* removes it, and *+ Injury without diagram* adds one without a place on the body.])

#ui([Card: burn marking tools], "06_card_burns_1", (
  [*Burns* shows the burned regions instead of the wounds.],
  [*Depth*: what a tap marks. *2nd PT* is selected when the pane opens.],
  [*Menu*: a tap opens the burn menu instead of marking.],
  [*Area*: *Region* marks the region tapped; *Whole limb* marks the arm or leg of that side and view.],
  [What a tap does, and after a tap what it did. Hold a region for the burn menu.],
))

#ui([Card: burns], "06_card_burns_2", (
  [A partial thickness burn: the chest and the abdomen, one tap each.],
  [A full thickness burn: the left arm, marked with one tap of *Whole limb*.],
  [Half of the upper back: two taps. Only a band of half the region is shaded, at the spot tapped.],
  [2% of the whole body on the lower back, typed in the burn menu.],
), note: [Each burn shows its share of the whole body. Under the figures the card shows the burned area in % TBSA (adult), with the colours of the depths, and lists each burn.])

#ui([Card: burn menu], "06b_burn_menu", (
  [The region, and the most it can count for.],
  [*Whole* or *1/2* of the region.],
  [Or a percent of the whole body. Left empty, the whole region is saved.],
  [The depth, if known.],
  [*Remove* takes the burn off the region.],
))

#ui([Card: signs and symptoms], "07_vitals_treatments_1", (
  [The time the vitals were taken. Tap it to correct the time.],
  [The values, then who recorded them.],
  [An alert when a value is out of its limits.],
  [*X* removes the record; it stays on the card struck through.],
  [Help line: a time can be tapped to change it.],
  [*+ Vitals* adds a set of vitals.],
))

#ui([Card: treatments], "07_vitals_treatments_2", (
  [The time new treatments are recorded at: now, unless set with *Time...*.],
  [*Time...* sets an earlier time.],
  [Quick-add buttons for common treatments, here *Tourniquet*.],
  [A treatment: time, MARCH letter, treatment and who recorded it.],
  [How long the tourniquet has been on.],
), note: [*+ Other treatment / medication* records any other treatment or a drug.])

#tak-slide[
  = Photos

The *Photos* section of a card holds up to ten photos, such as a wound, a tag or an injury mechanism.

- *Take photo* opens the camera app and *Choose photo* uses a picture already on the device. The photo is put on the card as an edit: it is in the draft at once, reads *NOT SAVED*, and is on the card with *Save + Send* or *Save only*.
- Tap a photo to see it large, to write a caption or to remove it. A removed photo is off the card for everyone after the save.
- The photo is made smaller, and what the camera wrote into the file, such as the position, is left out. It is kept in `atak/tools/casualtykit/attachments/`, not in the gallery. A picture that was picked also stays where it was.

*Sending the card does not send the images.* The others see that the card has a photo, who took it and that it is not on their device. *Send photos* sends the saved photos to the contacts you choose, and a message says whether each contact kept them: if not, it says why, for example that the space for photos is full there. When CasualtyKit there does not answer within a minute, it says that the photos were delivered but that it is not known whether they were kept. When a contact cannot be reached, it says that they were not delivered, or after three minutes that it is not known whether they arrived. The contacts need CasualtyKit 0.8 and the card; photos that arrive first are kept for a day until the card is there. ATAK shows its own notification of a received data package.

A TAK Server the photos go through keeps a copy until it is deleted there. Photos are not encrypted unless ATAK is set up with an encrypting provider. Take only what the treatment needs, and follow the rules of your unit for pictures of patients.

Withdrawing a card, or removing it from the device, deletes its photos too. To free space and keep the cards, use *Settings > Photos > Remove photos*.
]

#ui([Card: photos], "07c_card_photos", (
  [A photo on the card, with its caption or the time it was taken.],
  [A photo that is not saved yet.],
  [A photo another device has. It shows here once someone sends it.],
  [*Take photo*: the camera app.],
  [*Choose photo*: a picture already on the device.],
  [*Send photos*: send the saved ones to contacts you choose.],
))

#tak-slide[
  = Card buttons and map icons

- *Save + Send* stores the card, updates the marker and sends it to the team.
- *Save only* stores the card on this device.
- *MIST report* shows the MIST text for voice or chat.
- *Show on map* pans to the marker.
- *Export DD1380...* makes a filled DD Form 1380 from the card (see DD Form 1380 export).
- *Withdraw card* removes the card for everyone: every device with this version takes it off the list and the map, and an old copy sent later does not bring it back. This cannot be undone. Devices without the plugin do not see the withdrawal.

Dragging a casualty marker on the map is taken as the casualty's new position and sent at once, without a save.

On the map each casualty has a round icon. Its colour is the evacuation precedence and its symbol is the status: a cross while on scene, an arrow once evacuation is requested or completed, a tick for returned to duty, and a black badge for KIA (military) or deceased (civilian).
]

#ui([Card buttons], "08_card_buttons", (
  [*Save + Send*: store, update the marker and send to the team.],
  [*Save only*: store on this device.],
  [*MIST report*: the MIST text for voice or chat.],
  [*Show on map*: pan to the marker.],
  [*Export DD1380...*: a filled DD Form 1380.],
  [*Withdraw card*: remove the card for everyone. It cannot be undone.],
))

#tak-slide[
  = Times and timeline

The *Time display* setting decides whether times on the card are shown in *Local time* (the default) or *Zulu time*; this covers vitals, treatments and the time of injury. MIST, 9-line and the data sent to other devices always carry Zulu time.

- *Entering at an earlier time*: the vitals dialog, the treatments card (also for quick add) and the time of injury can be set to an earlier time with *Time...*. The picker shows how long ago the time is. Times later than now are refused.
- *Correcting a time*: on the card, tap the time of a vitals or treatment row to change it. The record keeps its author and shows the original time and who corrected it (*Time corrected from ... by ...*). If two devices correct the same record at the same time, the correction written last is kept.
- If the time of injury is not known, select *UNK* beside it. The card and the list then say the time is unknown instead of showing an age, MIST writes UNK and the DD1380 leaves the date and time of injury blank. *NOW* or *Time...* sets a time again.

*Timeline*: the two buttons under the card title, *Card* and *Timeline*, switch between the card and the casualty's course: injury, vitals with alerts, treatments, injuries recorded, assessments and handovers, oldest first, each with the time since injury and who recorded it. Corrected times are marked. The timeline includes changes not saved yet; switch back to the card to edit or save.
]

#ui([Changing a time], "09_time_picker", (
  [The time chosen and how long ago it is.],
  [*Now* goes back to the current time.],
  [The day: today or the days before.],
  [The hour.],
  [The minute.],
  [*OK* sets the time. A time later than now is refused.],
))

#ui([Timeline], "10_timeline_3", (
  [The time, and the time since injury.],
  [What happened: here vitals with an alert.],
  [Who recorded it.],
  [The colour of the bar is the kind of event, such as red for the injury.],
))

#tak-slide[
  = Handover

The *Handover* section of a card hands the casualty over to another team. Select *Hand over to another team*, enter the receiving team or callsign and, optionally, a place.

- *Choose* beside the team and the place opens a list with a search field: the teams or places from the settings, those used recently and, for the team, the devices online (ATAK contacts).
- The dialog lists the handovers in force; the new handover replaces them all, including one that arrived while the card was open.

A handover is sent at once to every device with this version. The list shows the team, and the card keeps the chain of handovers with who made each. If two teams take the casualty over at the same time, both stay on the card, marked to confirm, until it is handed over again. Devices without the plugin do not see handovers, and handovers are in no report.
]

#ui([Card: handover], "11_handover_1", (
  [The handover in force: the receiving team and place.],
  [Who handed the casualty over and when.],
  [*Hand over to another team* opens the handover dialog.],
))

#tak-slide[
  = Sync and conflicts

Cards are merged, not replaced. Vitals, treatments and injuries added on different devices are all kept, and a save changes only what the screen changed: an update that arrived while the card was open stays. What is newer is decided by which device had seen what, not by the device clocks.

When a field, the status or the precedence is changed on two devices at once, both values are kept. The list marks the card *TO CONFIRM*, and the card lists the fields changed at the same time. Each value has a button with who wrote it and when, and the field further down has an amber frame. Tap the value to keep, or change the field; the button turns blue, *Not chosen* turns to *Chosen*, and saving settles it. A field you neither pick nor change stays to confirm, and an unrelated edit does not choose a side. Until then every device shows the same value: the later one, and for precedence the more urgent.

When the open card is changed on another device, an amber bar reads *This card was updated*. *Reload* shows the new data and keeps your unsaved changes and picks. What both of you changed is listed with a button for each value: tap the one to keep, or *Keep both texts* for notes. You can also save without a choice: both values are kept and the card is marked *TO CONFIRM*.

*Update every device of the team to 0.8.1.* When WinTAK sends or broadcasts the marker of a card, it leaves out a name, unit or note with an emoji or a rare Han character. This version keeps such a value; 0.8.0 and earlier take it for deleted. A device that only got the incomplete card shows the field empty until the whole card arrives.

This version does not work with 0.6.1: every device of the team needs 0.7 or later. A casualty a 0.6.1 device sends is listed as *FROM 0.6.1: read only*; its card cannot be saved, sent, handed over or withdrawn here. Cards an earlier version stored on this device are updated to the new format when they are edited, or from *Settings* (see Settings).
]

#ui([Values to confirm], "12_conflict_1", (
  [The box lists the fields changed on two devices at the same time.],
  [The field, and whether a value is chosen.],
  [Tap this value to keep it ...],
  [... or this one. Saving settles it.],
))

#ui([Card updated while open], "13_card_updated_bar", (
  [The amber bar: the card was changed on another device while it was open.],
  [*Reload* shows the new data and keeps your unsaved changes.],
))

#tak-slide[
  = Missed cards

A card saved and sent while the TAK Server link is down is sent again when the link comes back, also after an ATAK restart. Every card this device sent from 10 minutes before the drop is sent again; edits stored with *Save only* are not part of this resend.

TAK Server does not replay what a device missed while it was away, so devices exchange a small summary of their cards. A device that holds something another lacks sends those cards again, a few a second. This happens when a server link comes up, at start, on a timer set in the settings (*Catch up*), and when *Catch up with online devices* is selected in the settings. Devices without the plugin ignore it; nothing is drawn on the map.

A card removed from this device only (*Remove data* in the settings) comes back at the next catch-up from any online device that still holds it. To remove a card for everyone, withdraw it.
]

#tak-slide[
  = DD Form 1380 export
#toolbox.side-by-side(columns: (6fr, 2.2fr))[
*Export DD1380...* on the card exports the card as a filled DD Form 1380 (TCCC Card, JUN 2014). It uses what the screen shows, unsaved changes included, and does not change or send the card.

- *Format*: PDF on Letter or A4 (front, back and continuation pages), or PNG or JPEG of the card area, one file per side. What does not fit on the form is marked "see continuation" and listed in full on a continuation page.
- *DD1380 form language*: *English (official form)* or *Chinese (unofficial translation)*, laid out like the retail zh-TW card, with dates as yyyy-MM-dd and times in Taiwan time. What was typed, codes and drug names are not translated.
- *Casualty LAST 4 (optional)*: taken from a Battle Roster \# such as JD1234, or typed here for this file only; never saved or sent. *My LAST 4* from the settings fills FIRST RESPONDER.
- *Then*: *Save* writes to `atak/export/dd1380/` and offers to open the file; *Share* uses Android sharing; *Send (Mission Package)* sends it to the contacts chosen.

Service is derived from nationality and country, for example TW CIV or TW MIL. Blood type, status and a withdrawn card are written in NOTES. Files are not encrypted: share them only with people who treat or evacuate the casualty, and delete them when no longer needed.
][
#image("dd1380-typical-front.png", height: 10cm)
]
]

#tak-slide[
  = 9-line MEDEVAC request

Select *9-line MEDEVAC request*, tick the casualties to evacuate, and complete lines 1, 2, 4, 6, 7 and 9. Lines 3, 5 and 8 are filled in from the cards.

*Review and send* shows the full request before it is sent. The request uses the standard CASEVAC format, so devices without the plugin open it in the built-in tool. Selected casualties are marked as evacuation requested, unless a card is already further along or a person set its status at the same time. Vitals or treatments added while the 9-line screen was open are kept.

The default title is `MED.<day>.<time>`, as in the built-in tool. At most nine ZMIST entries are sent; the rest are named in the remarks.
]

#tak-slide[
  = Requests

Select *Requests* to list every 9-line on the map, newest first, including those made with the built-in CASEVAC tool. A request marked CASEVAC was flagged so by the sender.

- Select a request to see its 9-line and the casualty cards it lists.
- *Edit and resend* opens the request with its values filled in. Cards added become evacuation requested; cards taken out go back to active unless another request lists them. If the request changed while you were editing, choose *Reload* or *Send anyway*.
- *Open in ATAK* opens the request in the built-in 9-line form. Line 2 of that form and of its *Brief* shows the callsign, or the title of the request if no callsign was entered.
- On the map, the CasualtyKit button in a 9-line marker's radial menu opens that request.
- Saving a card that has left the scene reminds you of requests that still list it.
]

#ui([Requests list], "16_requests_1", (
  [The title of the request.],
  [*CASEVAC*: the sender flagged it so.],
  [*CasualtyKit*: made with the plugin; *ATAK* if made with the built-in tool.],
  [Line 3, the number of casualties and the pickup site.],
  [When the request was last updated.],
))

#ui([Radial menu of a 9-line marker], "16b_request_menu", (
  [Select a 9-line marker on the map: ATAK opens its radial menu round it.],
  [The CasualtyKit button (a white cross) opens the request in CasualtyKit, whoever made it, and opens the pane first if it is closed. A request made with the built-in tool shows *ATAK*.],
), note: [*Details* still opens the built-in 9-line form; the other buttons are ATAK's own.])

#ui([A request, 9-line view], "16c_request_1", (
  [Who made the request: *CasualtyKit*, or *ATAK* for the built-in CASEVAC tool.],
  [*9-Line*: each line as it is sent and read out, one row per line.],
  [*Details*: each line with its name and its values spelled out, each value after the letter said for it on the radio.],
  [*Copy* puts the lines on show on the clipboard, to paste into a message.],
  [Line 1, the pickup site, as the MGRS grid of the marker.],
))

#ui([A request, details view], "16c_request_2", (
  [The name of the line.],
  [Each value, after the letter said for it on the radio: *A* for an urgent patient.],
), note: [The view chosen stays until ATAK closes.])

#tak-slide[
  = Overview

Select *Overview* at the bottom of the list. Each incident has a box with its number of cards, the casualties still on scene per precedence A to E, and the count per status: on scene, evacuation requested, evacuated, returned to duty, deceased and KIA. *Show this incident in the list* makes it the current incident and opens the list.
]

#ui([Overview], "17_overview_1", (
  [The number of incidents and casualties.],
  [*All incidents*; a box for each incident follows.],
  [Casualties still on scene per precedence, A to E.],
  [The number of casualties per status.],
))

#tak-slide[
  = Tablets: list and card side by side

On a tablet, *Full screen* at the top of the list shows CasualtyKit over the whole map, with the list on the left and the open screen on the right. The list keeps its precedence boxes, buttons and search at the top while the rows scroll below. *Exit full screen* goes back to the half pane. The choice is kept on the device, and *Show on map* leaves full screen first.

- Select a row to open the card on the right. The row of the open card is framed in blue. The requests, overview, settings and 9-line screens open on the right too.
- *Close* takes the card off the right-hand side. While the card has edits not saved, *Discard edits* and *Keep draft, go back* take its place. Selecting another row or a list button keeps the draft.
- Where there is room, the card's sections sit as boxes in two columns: the casualty, evacuation, injuries and notes on the left; mechanism of injury, signs and symptoms, treatments and handover on the right, with the card's buttons under them. The notes box grows down to where the right-hand column ends, and no button is wider than a box.

The list and the screen sit side by side when the pane is at least 840 dp wide: a tablet in full screen, or a half pane on a tablet held upright. Narrower, they take turns as on a phone.
]

#ui([Tablets: half pane], "tab1_half_pane", (
  [*Full screen*: CasualtyKit over the whole map, with the list and the card side by side.],
), note: [The button is shown on tablets only.])

#ui([Tablets: full screen], "tab2_full_list", (
  [*Exit full screen*: back to the half pane.],
  [Select a casualty in the list to open the card here.],
))

#ui([Tablets: card beside the list], "tab3_full_card", (
  [The row of the open card, framed in blue.],
  [*Close* takes the card off the right-hand side.],
  [Left column: the casualty, evacuation, injuries and notes.],
  [Right column: mechanism of injury, signs and symptoms, treatments and handover.],
))

#ui([Tablets: foot of the card], "tab5_full_card_bottom", (
  [*Notes* grows down to where the right-hand column ends.],
  [The card's buttons, under the handover: *Save + Send*, *Save only*, *MIST report*, *Show on map*, *Export DD1380...* and *Withdraw card*.],
))

#ui([Tablets: a draft kept], "tab4_draft_kept", (
  [The card selected now is open on the right.],
  [The card left half edited is marked. Select it to go on.],
  [How many cards have a draft. Tap for only these.],
), note: [Nothing is asked when another row is selected: the edits are kept as a draft.])

#tak-slide[
  = Settings

The *Current incident* (a disaster, an exercise or a mission) is shown beside *Filter* at the top of the list, and under *Settings*. Select it to type a name or pick one of the incidents on cards already received. New cards take it, and a card keeps its incident afterwards. The list shows the current incident; under *Filter* choose *All incidents* to see every card. Cards from another incident are tagged with its name, and cards without an incident are always shown. Every device still receives every card: the incident is a label, not access control.

The settings are in groups, side by side when the pane is wide enough.

*General*
- *Language*: follow ATAK, English or Chinese (Taiwan). The text on cards and in the data sent to other devices stays in English.
- *Time display*: *Local time* or *Zulu time*.

*Casualty cards*
- *Default nationality*: new cards start with it.
- *Current incident*: described above.
- *Marking burns*: *Tap marks the region* or *Tap opens a menu*, for how the Burns view starts each time the pane opens. It stays on this device.

*Photos*
- *Photo reminder*: before the first photo on the device, a reminder to leave out faces, name tapes and tattoos unless they are needed for care. *Off* turns it off; turned on again, it is shown once more.
- *Photo storage limit*: how much space photos may take on this device, 400 MB, 800 MB (the default), 1.6 GB or 3.2 GB, and how much is in use. When it is full, photos taken here or received are not kept and a message says so; cards still are. No photo is deleted to make room, even if you choose less than is in use: a message then says how much is over, and *Remove photos…* in it leads to the choices below. It stays on this device and is never in a settings file.
- *Remove photos*: photos no card or draft uses, photos older than 30, 90 or 180 days, or all photos. See Data on the device.

#pagebreak()

*Handover*
- *Handover teams* and *Handover places*: the lists offered by *Choose* when handing over. *Edit list* adds, removes and reorders them.

*DD Form 1380*
- *DD1380 page size* (Letter or A4) and *DD1380 form language*: the defaults for the export. *My LAST 4 (first responder)* fills FIRST RESPONDER; it stays on this device and is never in a settings file.

*Sync and sharing*
- *Missed cards*: *Catch up* sets how often the device catches up with the online devices: *Fast (every 5 min)*, *Default (every 15 min)*, *Slow (every 60 min)* or *Off (only when the link comes back)*. *Catch up with online devices* does it now.
- *Share settings*: see Sharing settings.

*Data*: removing drafts and cards. See Data on the device.

ATAK Settings > Tool Preferences > CasualtyKit has the same groups, without what removes or sends something.
]

#ui([Settings], "18_settings_1", (
  [Plugin version and build number.],
  [*Language* of the plugin screens.],
  [What the setting changes.],
  [*Time display*: local time or Zulu time.],
), note: [Scroll down for the groups Casualty cards, Photos, Handover, DD Form 1380, Sync and sharing, and Data.])

#tak-slide[
  = Sharing settings

*Share settings* passes the team settings between devices: the current incident, the handover lists, default nationality, time display, DD1380 page size and form language, the catch-up interval and, if ticked, the language.

- *Export...* saves them as a `.pref` file in `atak/config/prefs` (also listed by ATAK Settings > Load preferences) or as a `.dpk` data package in `atak/export` (for ATAK Import Manager).
- *Send to team members...* sends them as a data package to the receivers chosen. A receiving ATAK applies the settings on its own, without asking.
- *Import...* reads a `.pref`, `.dpk` or `.zip` file from `atak/config/prefs`, `atak/export` or Download, shows each change, and applies only the ticked ones. A list in a file replaces the whole list. Other ATAK settings in the file are ignored.

Screens that are open redraw when a setting changes from outside, for example by an import or from a team member.
]

#tak-slide[
  = Data on the device

Cards are kept in a database, `atak/tools/casualtykit/cards.sqlite`. On the first start of this version, the card files of the earlier version are copied in, checked, and moved to `migrated/` as a backup. Cards load in the background; the list shows *Loading stored casualties...* meanwhile. Unless ATAK is set up with an encrypting provider, the data is not encrypted.

*Old-format cards* counts the cards an earlier version stored on this device. *Update* turns them into cards that merge. Only this device changes and nothing is sent. Casualties received from 0.6.1 are not counted: they stay read-only.

*Remove data* first offers *Remove all drafts*: the edits not saved go, and saved cards stay as they are. Its other buttons remove the cards of the current incident, or all cards, with their drafts, from this device only. 9-line requests and other devices keep theirs, and a removed card comes back when another device sends it again or answers a catch-up.

*Remove photos*, in the group *Photos*, frees space and keeps the cards:

- *Remove unneeded photos*: those no card, draft or open form uses, also received photos whose card is not here.
- *Remove old photos*: those taken more than 30, 90 or 180 days ago. Photos on cards with a draft are left out.
- *Remove all photos*: every photo on this device, those in drafts too.

Each shows first how many photos it removes and their size, then asks. Only files on this device go: no card changes, nothing is sent, and the card then shows *Not on this device*. A photo no other device has is lost for good; one that another device has can be sent again from there.

*Remove all card data* removes every card on this device, the withdrawn cards that keep old copies from coming back, the photos, the send log, the card database and the `migrated/` backup. It asks twice. Nothing is sent, and other devices keep their copies.
]

#ui([Settings: data on the device], "21_settings_data_1", (
  [*Remove all drafts*: the edits that are not saved.],
  [*Remove all cards* from this device. With a current incident, a button above it removes only the cards of that incident.],
  [*Remove all card data*: the cards, the photos and everything else the plugin keeps about them.],
), note: [Each removal asks first. Nothing is sent, and other devices keep their cards. With old-format cards on the device, *Update* is at the top of this group.])

#flow([Workflow: record a new casualty], section: [Workflows], intro: [Each step shows the screen, with a frame round what to tap.], (
  ("flow1-1_list", [On the list, select *+ At my position* (or *+ At map centre*).]),
  ("flow1-2_new_card_empty", [A new card opens. Type the battle roster no., then the name.]),
  ("flow1-4_roster_name_filled", [Select *Precedence*.]),
  ("flow1-5_precedence_picker", [Choose the precedence, here *A URGENT*.]),
  ("flow1-7_injury_type_chooser", [Tap the body figure where the casualty is injured and choose the type.]),
  ("flow1-8_injury_marked", [The injury gets a numbered marker.]),
  ("flow1-10_vitals_dialog_filled", [Select *+ Vitals*, enter the values and select *Add*.]),
  ("flow1-11_vitals_added", [The vitals are added with the time and any alert.]),
))

#flow([Workflow: record a new casualty (continued)], start: 9, (
  ("flow1-12_treatments_quick_add", [Under *Treatments*, tap a quick-add button, here *Tourniquet*.]),
  ("flow1-13_tourniquet_site", [Choose where the tourniquet is.]),
  ("flow1-14_tourniquet_added", [The treatment is added and the tourniquet time starts.]),
  ("flow1-15_save_send_button", [Select *Save + Send*.]),
  ("flow1-17_list_new_row", [The casualty is on the list and on the map, and the team has the card.]),
))

#flow([Workflow: send a 9-line MEDEVAC request], intro: [Lines 3, 5 and 8 come from the cards ticked.], (
  ("flow2-1_list", [On the list, select *9-line MEDEVAC request*.]),
  ("flow2-3_casualties_ticked_1", [Tick the casualties to evacuate.]),
  ("flow2-4_lines_filled_1", [Lines 1 and 2: pickup site, frequency and callsign.]),
  ("flow2-4_lines_filled_2", [Line 4 equipment, lines 6 and 7 security and marking.]),
  ("flow2-4_lines_filled_4", [Line 9 terrain, then *Review and send*.]),
  ("flow2-5_review_preview", [Check the request and select *Send*, or *Edit* to change it.]),
))

#flow([Workflow: hand a casualty over], (
  ("flow3-1_card_handover_section", [On the card, select *Hand over to another team*.]),
  ("flow3-2_handover_dialog", [Type the receiving team, or select *Choose*.]),
  ("flow3-3_choose_team", [Pick a team from the settings, a recent one or an online device.]),
  ("flow3-4_choose_place", [Choose the place the same way, if needed.]),
  ("flow3-5_team_and_place_filled", [Select *Add*. The handover is sent at once.]),
))

#flow([Workflow: export a DD Form 1380], intro: [The first export on a device shows a notice first; select *OK*.], (
  ("flow4-1_card_buttons", [On the card, select *Export DD1380...*.]),
  ("flow4-3_export_dialog", [Choose the format, the page size and the form language.]),
  ("flow4-4_options_set", [Choose what to do with the file, here *Save*, and select *Export*.]),
  ("flow4-5_saved", [The file is in `atak/export/dd1380/`. *Open* shows it.]),
))

#flow([Workflow: correct a time], (
  ("flow5-1_vitals_rows", [Tap the time of the vitals or treatment.]),
  ("flow5-2_time_picker", [Turn the day, hour and minute to the right time.]),
  ("flow5-3_time_changed", [Select *OK*.]),
  ("flow5-4_corrected_row", [The record moves to the new time. Save the card.]),
  ("flow5-6_corrected_row_after_save", [The record shows the original time and who corrected it.]),
))

#flow([Workflow: share settings with the team], intro: [*Import...* and *Send to team members...* work the same way.], (
  ("flow6-1_settings_share", [In *Settings*, under *Share settings*, select *Export...*.]),
  ("flow6-2_export_dialog", [Tick the settings to pass on, then *Save .pref* or *Save .dpk*.]),
))

#flow([Workflow: settle values to confirm], (
  ("flow7-1_conflict_buttons", [Open the card marked *TO CONFIRM*. Tap the value to keep.]),
  ("flow7-2_value_tapped", [The value turns blue and the field reads *Chosen*.]),
  ("flow7-4_list_resolved", [Save the card. The list no longer shows *TO CONFIRM*.]),
))
