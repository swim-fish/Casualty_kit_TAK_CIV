#import "@preview/polylux:0.4.0": *
#import "formatting.typ": *

#show: userguide.with(
   plugin-name: "CasualtyKit",
   plugin-version: "0.6",
   platform: "ATAK",
   platform-version: "5.8.0",
)

#tak-slide[
  = Overview
#toolbox.side-by-side(columns: (.75fr, 9fr))[
#image("plugin_icon.png", width: 70%)
][
CasualtyKit records casualties on a digital TCCC card (DD Form 1380), shares each card with the team as a map marker, and builds a 9-line MEDEVAC request from the selected cards.

This software is unvalidated and is not a medical device. Vital-sign alert limits are placeholders and must be reviewed by a medical lead before use.
]
]

#tak-slide[
  = Casualty list

Select the CasualtyKit toolbar button to open the list. Casualties are sorted by evacuation precedence, then by time of injury. The coloured bar shows precedence: red urgent, amber priority, green routine.

The boxes at the top count open casualties per precedence, A to E.

*Filter*, at the right of the title, opens a choice of *All*, *Red A/B*, *Amber C* or *Green D/E* to show only casualties of that colour, and *Hide evac requested*, *Hide evacuated* and *Hide deceased (black)* to hide casualties with that status, each on its own. Deceased casualties are listed last under their own heading and counted in the title; while they are hidden, a line under the list says how many and shows them again when tapped. *Show all* clears the filter; the button reads *Filter on* while one is set. When a filter is on, the list ends with how many of the total are shown. Filters only change the screen and are kept on the device.

- *At my position* creates a card at the device location.
- *At map centre* creates a card at the centre of the map view.
- Select a casualty to open the card. Each row shows the latest vitals, time since injury and how long a tourniquet has been on.
]

#tak-slide[
  = TCCC card

The card holds identity, evacuation precedence, mechanism and time of injury, injuries, vital signs, treatments grouped by MARCH, and notes.

- *Injuries*: tap the front or back body figure where the casualty is injured, then choose the type. Each injury gets a numbered marker.
- *Burns*: switch the injury card from *All injuries* to *Burns*. Burned regions are shaded by depth and labelled with their share of the body. Tap a region (or a burn in the list), then set the area (whole, 1/2, 1/4 or a percent of the whole body) and, if known, the depth. Tapping the region again edits the burn. The card shows the burned area as % TBSA using adult values; superficial burns are not counted, burns without a depth are. *Burned area (TBSA)* takes a total estimated directly, for example by the palm method, and *Use sum* goes back to the marked burns.
- *Treatments*: the quick-add buttons record a common treatment at the current time. A tourniquet shows how long it has been on.

- *Save + Send* stores the card, updates the marker and sends it to the team.
- *Save only* stores the card on this device.
- *MIST report* shows the MIST text for voice or chat.
- *Show on map* pans to the marker.
- *Delete card from this device* removes the card and marker locally; other devices keep theirs.

When two devices edit the same card, the most recent edit is kept on every device.

On the map each casualty has a round icon. Its colour is the evacuation precedence and its symbol is the status: a cross while on scene, an arrow once evacuation is requested or completed, a tick for returned to duty, and a black badge for KIA (military) or deceased (civilian).
]

#tak-slide[
  = 9-line MEDEVAC request

Select *9-line MEDEVAC request*, tick the casualties to evacuate, and complete lines 1, 2, 4, 6, 7 and 9. Lines 3, 5 and 8 are filled in from the cards.

*Review and send* shows the full request before it is sent. The request uses the standard CASEVAC format, so devices without the plugin open it in the built-in tool. Selected casualties are marked as evacuation requested.

The default title is `MED.<day>.<time>`, as in the built-in tool. At most nine ZMIST entries are sent; the rest are named in the remarks.
]

#tak-slide[
  = Requests

Select *Requests* to list every 9-line on the map, newest first, including those made with the built-in CASEVAC tool. A request marked CASEVAC was flagged so by the sender.

- Select a request to see its 9-line and the casualty cards it lists.
- *Edit and resend* opens the request with its values filled in. Cards added become evacuation requested; cards taken out go back to active unless another request lists them. If the request changed while you were editing, choose *Reload* or *Send anyway*.
- *Open in ATAK* opens the request in the built-in 9-line form.
- Saving a card that has left the scene reminds you of requests that still list it.
]

#tak-slide[
  = Overview

Select *Overview* at the bottom of the list. Each incident has a box with its number of cards, the casualties still on scene per precedence A to E, and the count per status: on scene, evacuation requested, evacuated, returned to duty, deceased and KIA. *Show this incident in the list* makes it the current incident and opens the list.
]

#tak-slide[
  = Settings

The *Current incident* (a disaster, an exercise or a mission) is shown beside *Filter* at the top of the list, and under *Settings*. Select it to type a name or pick one of the incidents on cards already received. New cards take it, and a card keeps its incident afterwards. The list shows the current incident; under *Filter* choose *All incidents* to see every card. Cards from another incident are tagged with its name, and cards without an incident are always shown. Every device still receives every card: the incident is a label, not access control.

*Remove data* deletes the cards of the current incident, or all cards, from this device only. 9-line requests and other devices keep theirs.

*Settings* sets the language: follow ATAK, English or Chinese (Taiwan). The same choice is under ATAK Settings > Tool Preferences > CasualtyKit. The text on cards and in the data sent to other devices stays in English.
]
