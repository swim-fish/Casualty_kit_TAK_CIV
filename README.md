# CasualtyKit for TAK

An ATAK plugin for casualty reporting: a digital TCCC card (DD Form 1380), MARCH treatments,
a vital-signs log with alerts, MIST reports, and 9-line MEDEVAC requests built from the cards.
Everything is shared with the team as standard Cursor-on-Target (CoT).

<p align="center"><img src="docs/icons/icon_C.png" width="96" alt="CasualtyKit icon"></p>

> **Status: early test build (v0.8.0).** The plugin targets ATAK 5.5.0 and loads in
> ATAK 5.5 and later. Releases are built and signed by the tak.gov pipeline; 0.7.3 was tested on
> a tablet with the release build of ATAK 5.8.0. The core logic is unit-tested. Device testing
> so far is brief and informal. This software is unvalidated and is **not a medical device**.

## What it does

- **Incidents**: cards carry the incident they were created in; the list shows the current incident
  or all of them, and the incident is picked from those already received or typed. A label only,
  not access control.
- **Overview**: per incident, cards, open casualties per precedence A to E and counts per status.
- **Casualty list**, most urgent first, colour-coded by evacuation precedence; search as you type,
  list one precedence from the A to E counts, and hide casualties with evacuation requested,
  evacuated or handed over. Fast with 10,000 cards (SQLite store, see
  [ADR 0001](docs/adr/0001-scale-card-store-and-list.md)).
- **TCCC card**: identity and sex, precedence, mechanism and time of injury, injuries, vital signs,
  treatments grouped by MARCH, notes. Each record shows who wrote it; record times can be
  corrected; a timeline shows the casualty's course.
- **Drafts**: edits to a card are kept on the device until it is saved, also when ATAK stops, and are
  never sent before that.
- **Photos**: up to ten on a card, taken or picked, made smaller and stored without position data. The
  card tells others which photos it has; the images go only to the contacts you choose, and you see
  whether each device kept them. A setting limits the space they take.
- **Handover** to another team and place, chosen from lists, recent values or online contacts;
  the card keeps the chain of handovers.
- **DD Form 1380**: export a card as a filled TCCC Card (PDF on Letter or A4, PNG or JPEG), on the
  official English form or an unofficial zh-TW translation; save, share or send as a Mission
  Package.
- **Body diagram**: tap the front or back figure to record where the casualty is injured.
- **Burns**: a Burns view of the body diagram shades burned regions by depth; each has an area
  (whole, half or a percent) and optional depth. A depth brush marks a region, or a whole arm or
  leg, with one tap; a setting can make a tap open a menu instead. A region takes the most severe depth marked; the card shows
  the burned area as % TBSA from adult Lund and Browder values, or a total entered directly.
- **Tourniquet clock**: time-on for every tourniquet, shown on the list and the card.
- **Map markers**: each card is a marker with the MIST report in its remarks. With the plugin the
  marker is a status icon (below); any other TAK client sees a coloured dot. The map can show all
  cards, the cards the list shows, or only the open card. The marker's radial menu has a button
  that opens its card.
- **Statuses**: active, evacuation requested, evacuated, returned to duty, KIA (military) and
  deceased (civilian). The dead are left out of 9-line requests.
- **Team sync**: cards merge across devices (CRDT): records added on different devices are all
  kept, and a field changed on two devices at once is kept with both values, marked TO CONFIRM,
  until someone picks one. Cards arriving through a TAK Server or mesh are read from their map
  markers. Cards sent while the server link was down are sent again when it comes back, and
  devices catch up on cards they missed by exchanging a small digest
  ([ADR 0002](docs/adr/0002-catch-up-on-missed-cards.md)). Withdrawing a card removes it for
  everyone.
- **Alerts** when a received or entered set of vitals crosses the configured limits.
- **9-line MEDEVAC**: lines 3, 5 and 8 are filled in from the selected cards. The request is sent in
  the stock ATAK CASEVAC format, so clients without the plugin open it in their built-in tool.
  Line 3 uses all five precedence categories; at most nine ZMIST entries are written, because stock
  ATAK corrupts ten or more.
- **Requests**: every 9-line on the map is listed, including those made with the stock tool. A
  request opens from the list or from its marker's radial menu, line by line as sent or spelled out
  in full. It can be opened in ATAK's own form, or edited and re-sent under the same UID with its cards
  kept in step. Editing warns when someone else changed the request in the meantime.
- **Languages**: English and Traditional Chinese (Taiwan), or follow ATAK, set in the plugin or
  under ATAK Settings > Tool Preferences > CasualtyKit. Data sent over CoT stays in English.
- **Share settings** as an ATAK `.pref` file or a data package, and import them with a preview of
  each change.
- **Tablets**: in full screen the list and the open card sit side by side, and the card's sections
  sit as boxes in two columns.
- **Toolbar icon** shows a dot in the colour of the most urgent open casualty.

## Screens and symbols

Body diagram used on the card. Regions are tapped by their outline; numbered markers match the injury list.

<p align="center"><img src="docs/img/body-diagram.png" width="520" alt="Front and back body diagram with numbered injury markers"></p>

Map marker icons. Colour is the evacuation precedence, the symbol is the status.

<p align="center"><img src="docs/img/map-markers.png" width="560" alt="Map marker icons by status"></p>

These two pictures are design previews drawn from the plugin's geometry and colours, not device screenshots.

## Platforms

| Platform | State |
|---|---|
| ATAK (Android) | v0.8.0, this repository |
| WinTAK (Windows) | Planned. Will share the CoT format in [`docs/COT-SPEC.md`](docs/COT-SPEC.md) |
| iTAK (iOS) | No plugin planned; iTAK users see the markers and MIST text |

## Repository layout

| Path | Contents |
|---|---|
| `app/` | The ATAK plugin: UI, storage, map and network glue |
| `core/` | Platform-neutral logic and CoT codec, plain Java with unit tests |
| `docs/COT-SPEC.md` | The wire format shared by all platforms |
| `docs/user_manual/` | User manual source (Typst), built by the TAK pipeline |
| `docs/TAKGOV_README.md` | README in the layout the tak.gov pipeline expects |
| `scripts/build-tpp-source-zip.py` | Checks the tree and builds the source zip for the tak.gov pipeline |
| `scripts/stage-tpp-release.py` | Stages the signed APK and scan reports the pipeline returns |
| `docs/release/tpp-runbook.md` | Release steps through the tak.gov pipeline |

## Building

The ATAK SDK is not included and cannot be redistributed. Download it from [tak.gov](https://tak.gov).

1. Clone this repository into `<ATAK SDK>/samples/casualtykit`.
2. Create `local.properties` containing `sdk.dir=<path to your Android SDK>`.
3. Point `takdev.plugin` and `sdk.path` in `local.properties` at your ATAK SDK. Leave
   `ext.ATAK_VERSION` in `app/build.gradle` at 5.5.0 unless you need a newer API (see the
   [runbook](docs/release/tpp-runbook.md)).
4. Run `./gradlew assembleCivDebug`.

A debug build loads only in the developer build of ATAK that ships with the SDK (`atak.apk`).

Core tests need no SDK:

    ./gradlew -p core test

## Running on ATAK from Google Play

Release ATAK only loads plugins signed by the TAK Product Center. Build the submission zip and
upload it at <https://tak.gov/user_builds>:

    python scripts/build-tpp-source-zip.py

The plugin is built for ATAK 5.5.0 and loads in ATAK 5.5 and every later 5.x release.

Raise `takStaticVersion` in `gradle.properties` for every submission. The full steps, from the
zip to a published release, are in [docs/release/tpp-runbook.md](docs/release/tpp-runbook.md).

## Known limits

- 0.7 does not work with 0.6.1 on the network: every device of a team needs 0.7. A casualty a
  0.6.1 device sends is shown read-only. Cards an earlier version stored on a device still load.
- Vital-sign alert limits in `VitalsAlerts` are placeholders and must be set by a medical lead.
- Burned area uses adult proportions only, and no fluid volumes are calculated.
- Cards are stored in `atak/tools/casualtykit/cards.sqlite` through ATAK's IO provider. Unless
  ATAK is configured with an encrypting provider, they are plain text on the device.
- Deleting a marker on the map does not delete the card.
- The interface is in English and Traditional Chinese (Taiwan) only.
- A card removed from this device only comes back when a device that still holds it sends it or
  answers a catch-up; to remove a card for everyone, withdraw it.
- An edit made to the remarks on a device without the plugin is not kept.
- No reading of vitals from wearables yet.

## Licence

No licence has been chosen yet. Build files under `app/`, `gradle/` and `docs/user_manual/` derive
from the ATAK plugin template and remain under its terms.
