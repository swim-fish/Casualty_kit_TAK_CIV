# Communication test plan (plugin 0.7)

Status: planned 2026-12-14, not yet run. To be run when the user is back at the workstation.

Goal: when two or more ATAK devices exchange casualty cards over the network, every device ends up
with the same card and nothing is lost. "The same" means the `__casualtykit_crdt` element of the
card is byte-identical on every device after sync (the encoder writes it sorted).

## Devices and setup

| Item | Plan |
|---|---|
| Device A | `emulator-5554`, current plugin build. It holds the user's 20 old-format cards and R01: never open, edit, convert or hand them over; test only with `CASKIT-E2E-*` cards; hash check against `build/e2e/run6-sha256.txt` at the end |
| Device B | A **new, clean** emulator (decided by the user), ATAK CIV 5.8.0.12 plus the plugin. Deleted as a whole after the tests. Do not use `supply-tablet` or `typesafe-atak-api36` |
| Server | Local TAK Server in Docker, bound to localhost only. Each emulator connects with `adb -s <serial> reverse tcp:8089 tcp:8089` |
| Credentials | Try both emulators on the one existing package `tak-server-docker/runtime/packages/atak/atak-local-test.dpk` first. If the server rejects the second connection, stop and ask: a second client certificate needs a password the user types |
| Old plugin | 0.6.1 built from tag `v0.6.1`, for part B |
| Host | Two emulators at once, about 8 GB of RAM |
| Phone and mesh | Part E only, with the real devices, when the user is back. Until then the phone `R5CX12QZWLR`, the hotspot and the LAN stay untouched |

Before installing on any emulator: `adb -s <serial> shell am force-stop com.atakmap.app.civ`, then
`adb install -r`, then start ATAK.

## Checking convergence

After each scenario, pull the card files of the test uids from both devices and compare:

1. the `__casualtykit_crdt` element, byte for byte;
2. the shown values (`__casualtykit`) and the conflict markers on screen;
3. `tools/Validate.java` in `docs/cot-schema` on every pulled file.

Record per step: what was done on which device, connection state, screenshots of both list and card
screens, the pulled files, and the logcat of the plugin.

## A. Two devices through TAK Server

| # | Scenario | Expected |
|---|---|---|
| A1 | A creates a card with fields, vitals and a treatment | B shows the same card |
| A2 | Both offline; each changes the same field (blood type); reconnect | Both show the field as a conflict to confirm; after either resolves it both agree |
| A3 | Both offline; each adds different vitals or treatments; reconnect | Both hold every record |
| A4 | A removes a record while B edits the same card | The removal holds and B's edit is kept |
| A5 | Both hand the casualty over at the same time; one picks the team from contacts (`touid`) | Both handovers are shown; the next handover replaces both |
| A6 | Correct the time of a vitals record (retime) | Both show only the corrected record |
| A7 | B offline for a while and edits several cards; reconnect | Find out whether edits made offline reach A. TAK Server does not queue messages for an offline client, so this is the key question |
| A8 | The same event delivered twice, or two events in reverse order | No duplicates; same result |
| A9 | A sends a 9-line; B opens it in the stock CASEVAC tool and edits it | Counts and MIST agree on both |
| A10 | A sends settings with 「傳送給隊員」 to B; then the same again | B applies them without asking; record what the second send does (see `ATAK_Pref_DataPackage_Import_Behavior.md` in atak_docs) |
| A11 | A withdraws a whole card | B removes it from the list |

## B. Mixed versions

B runs 0.6.1. From 2026-12-20, 0.7 does not work with 0.6.1
(`docs/plans/drop-0.6.1-compat.md`); run 1 tested the earlier behaviour.

| # | Scenario | Expected |
|---|---|---|
| B1 | A (0.7) sends a card | 0.6.1 does not list it (the event has no `__casualtykit`); it shows ATAK's plain marker |
| B2 | 0.6.1 sends a new casualty | A lists it as FROM 0.6.1: read only; it cannot be saved, sent, handed over or withdrawn |
| B3 | 0.6.1 sends a casualty A holds a card for | A ignores it; the card does not change |

## C. Receiver without the plugin

B with the plugin disabled.

| # | Scenario | Expected |
|---|---|---|
| C1 | A sends a card | B shows a plain marker with the MIST remarks |
| C2 | B moves the marker | A records the new position as `fobs` without asking anyone to confirm |
| C3 | A sends a 9-line | B opens it in the stock CASEVAC tool |

## D. Network faults

| # | Scenario | Expected |
|---|---|---|
| D1 | Delay and loss set from the emulator console (`network delay`, `network speed`) | Cards still converge |
| D2 | TAK Server restarted during sync | Cards converge after reconnect |
| D3 | `adb reverse --remove` on B mid-edit, then restore | As A7 |

## E. Real devices and mesh (later, on site)

Run with the physical devices when the user is back; the user decides the network.

| # | Scenario | Expected |
|---|---|---|
| E1 | Phone and emulator on one Wi-Fi, no server: mesh (multicast SA) | Cards exchanged and converged as in A |
| E2 | Real radio conditions: walking out of range and back | As A7 |
| E3 | Settings sent to the phone | As A10 |

## Clean up (every run)

- Delete the `CASKIT-E2E-*` cards by uid on every device.
- Restore the plugin settings and list filters on A to what was recorded before the run.
- TAK Server: count this run's rows in `cot_router` first (`docker exec -u postgres tak-local-tak-db-1 psql -d cot ...`), delete only those, confirm 0 remain and report the count. Ask about any row whose origin is unclear.
- Hash check on A: 20 match, R01 known to differ.
- Delete emulator B, and any data packages and files created.
