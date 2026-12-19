# ADR 0002: Catch up on cards a device missed

- Status: accepted (2026-12-19); tested on the phone, see "LD4 and LD5 on
  the physical phone" in the test plan
- Scope: plugin 0.7, `feature/crdt-sync`. Closes LD5 of
  `docs/testing/large-data-test-plan.md`.

## Context

A device learns about a card only when an event for it arrives. Two things
already repair gaps, and both need that event:

- `Repo.resend()`: when a received copy holds less than ours, we send ours
  again after 0.8–2.3 s. A copy that already holds everything cancels it.
- `SendLog`: after a server link comes back, this device sends again the
  cards it edited itself while the link was down.

Nothing tells a device about cards others created or edited while it was
away. The large-data runs found three cases:

1. **Outage (LD5).** Edits sent while A was offline did not reach A in the
   60 s after link-up. That TAK Server does not replay them is an inference;
   it is checked first (see Tests).
2. **Fast feed.** 6 of 10,000 cards at 15/s and 126 at up to 20/s never
   reached the phone, with the link up. ATAK raised nothing for them.
3. **Silent drop.** One adb blip dropped the link without a
   `server link down` line, so link events alone do not catch every gap.

Limits from the same runs: 5 cards/s arrives intact, 15/s loses cards; up
to 10,000 cards on a device.

## Decision

Devices compare a fixed-size digest of what they hold and send each other
the cards in the parts that differ.

**Digest event.** A new CoT event, type `t-x-caskit-digest`, sent to all
(external dispatcher only, never put on the map). Its detail holds:

- `n`: the number of buckets, a power of two from 16 to 1,024, chosen as
  about one bucket per 8 cards held.
- `h`: one 16-bit hash per bucket, 4 hex digits each (at most 4 KB).

A card falls in bucket `sha256(uid) mod n`. A bucket's hash covers the uid
and the version vector of every merged (CRDT) card in it, voided ones
included, in uid order. Version vectors are equal exactly when two devices
hold the same entries, so clocks play no part. Cards of the older format
(no CRDT) are left out.

**Answer.** A device that receives a digest computes its own buckets with
the sender's `n`. For every bucket that differs it queues each of its cards
in that bucket. Queued cards go out through the existing resend path, so
a copy from another device that already holds everything cancels ours, and
at most 4 cards per second, so several answers do not flood the link.

Both directions are repaired by one digest. A card the sender lacks or holds
less of arrives from the answer. A card the sender holds more of comes back
to it in the answer, it finds the answer behind, and it resends its own copy
through `resend()`.

**When a digest is sent.**

- When a server link comes up, after the `SendLog` flush (3 s) plus a
  random 0–5 s.
- At start, once the stored cards are loaded and a link is up.
- From a Settings button, 「向線上裝置補齊傷患卡」.
- On a timer while a link is up, every 15 minutes by default (see Periodic
  digests).

**Older versions.** 0.6.1 and devices without the plugin ignore the event:
the plugin's own intake reads only `a-…` casualty events, and ATAK draws no
marker for a `t-x-…` type without a point handler. The test checks this.

## Periodic digests

Chosen by the user (2026-12-19): a timer while a link is up, every 15
minutes by default. This also covers the fast-feed and silent-drop cases, at
the cost of one small event per device per interval. The other choice was a
digest only on link-up, at start and from the button.

The interval is a setting, `casualtykit.catch_up` (Settings, 「補齊頻率」):

| Value | Shown as | Interval |
|---|---|---|
| `5` | 快速 / Fast | 5 min |
| `15` (default) | 預設 / Default | 15 min |
| `60` | 延遲 / Slow | 60 min |
| `off` | 關閉 / Off | no timer; link-up, start and the button still send |

Each wait is the interval give or take an eighth of it, so devices that came
up together drift apart. The setting travels in settings files (`.pref` and
data packages) like the other team settings, so a team can share one value.
A change takes effect at once: the next timed digest is planned from the
change, unless a link-up or start digest is still waiting.

## Consequences

- Cards removed from one device only (Settings 「移除資料」, debug `forget`)
  come back at that device's next digest from any online device that still
  holds them. Before, they came back only when another device edited or
  resent them; the screen's warning (「其他裝置仍有副本，再次送出時會回來」)
  still holds. Removing a card for everyone is withdrawing it.
- One more event type in the CoT schema (`docs/cot-schema`), with
  `CotSchemaTest`.
- A bucket that differs sends all its cards, about 8 at 10,000 cards. Twenty
  missed edits cost about 160 resends, 40 s at 4/s.
- An answer that crosses an edit in flight causes a few extra resends; they
  stop once both hold the same entries.

## Tests

1. Before the change, on the phone with the TAK Server test setup: drop the
   link, create one card and edit another on a sim, restore the link and
   check for `received` lines in 60 s. This confirms the gap.
2. Core: digest equal for equal card sets regardless of order; one entry
   more changes one bucket only; bucket count bounds.
3. Phone: test plan measure 8 (20 edits while offline), plus a card created
   while offline, plus the fast-feed run at 15/s; all cards present within
   the paced time. A no-plugin device and 0.6.1 show no extra marker.
