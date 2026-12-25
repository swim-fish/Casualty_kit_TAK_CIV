# Integrating with CasualtyKit: TAK Server, WinTAK, TAKX

For developers who want another TAK product to show, store or edit CasualtyKit casualty cards and
9-line requests. It describes CasualtyKit 0.8.1; section 11 is what 0.8 added.

| Document | Read it for |
|---|---|
| This guide | What to build, exact identity and hash rules, platform notes, test vectors |
| [`README.md`](README.md) | The schema files, the validator, what readers should tolerate |
| [`../COT-SPEC.md`](../COT-SPEC.md) | What every element and field means, merge and display rules |
| `xsd/`, `examples/` | The shape of each format and one sample of each |
| `vectors/`, `samples/CaskitCard.cs` | Inputs with known results, and a C# implementation that gives them |

**What is tested.** The formats are in use between ATAK devices, over mesh and TAK Server. The
WinTAK and TAKX samples here were compiled against WinTAK 5.8.0.150 and TAKX 5.8.0, and the TAK
Server sample was type-checked against the 5.9-release-23 plugin library. The CoT event classes of
WinTAK and TAKX were also run on their own with the test vectors (section 10). Nothing has been run
inside the products yet. Statements are marked *(not tested)* where they come from source code or
documentation only.

**Licence.** CasualtyKit has no licence yet. Ask the author before you copy code or schemas from it.

**Privacy.** Cards hold health data and may hold names. The full card is in every event, so anyone
who receives the event, and every server that stores it, has all of it. Limit the groups that get
it, do not log event bodies, and decide how long to keep them.

## 1. The formats

| What | CoT type | Event uid | Detail to read | Stale |
|---|---|---|---|---|
| Casualty card | `b-m-p-s-m` | `CASKIT-<uuid>` | `__casualtykit_crdt` (`v="2"`) | 24 h |
| 9-line request | `b-r-f-h-c` | `CASKIT-9L-<uuid>`, or any uid when made with the stock tool | `_medevac_`, `__casualtykit9` | |
| Card digest | `t-x-caskit-digest` | `CASKIT-DIGEST-<device uid>` | `__casualtykit_digest` (`v="1"`) | 60 s |

Recognise a card by its type, a uid that starts with `CASKIT-` but not `CASKIT-9L-`, and the
`__casualtykit_crdt` detail. `b-m-p-s-m` alone is every spot marker.

`__casualtykit` (`v="1"`) is the format up to 0.6.1. 0.7 does not send it. New integrations can
leave it out.

## 2. Choose a level

| Level | You do | You need |
|---|---|---|
| 0 Display | Nothing. The event is a stock spot marker with a callsign, a colour for the precedence, and the MIST report in `remarks` | Nothing |
| 1 Read | Decode the card and show or store it | Sections 3 and 6, the display rules in COT-SPEC |
| 2 Merge and relay | Keep the merged state and send it to others | Also sections 4, 5 and 7 |
| 3 Edit | Create cards and change them | Also section 8 |

Most server dashboards need level 1. Do not start at level 3: a wrong writer damages cards on every
device, and a merged card cannot be un-merged.

Three rules hold at every level:

1. **Never drop what you do not know.** Unknown record kinds, and unknown attributes of records,
   belong to the card.
2. **Never send part of a card as `v="2"`.** Receivers take a missing field value that you claim to
   have seen as deleted.
3. **Never replace a stored card with one that arrives.** Merge them. The last event to arrive may
   be the older one.

## 3. Reading a card

1. Parse with DTDs and external entities off.
2. Find `event/detail/__casualtykit_crdt`. Its `uid` must equal the event `uid`; otherwise ignore it.
3. If `v` is above 2 or is not a number, stop: do not merge the card and do not send it on.
4. Read the children in any order:

| Child | Read as |
|---|---|
| `vv/d` | Device `id` has made `n` edits that this card has seen. `cs` is its callsign |
| `f` | A field value: field `n`, dot `d`, time `t`, value `v`, optional `over` |
| anything else | A record: kind = element name, dot `d` (optional), time `t`, all other attributes as they are |

Skip an `f` without a valid dot, and a record whose `d` is present but not valid. Afterwards raise
`vv` so that it covers every dot in the card.

CasualtyKit never writes XML namespaces inside the card. If a record's element or attribute name
holds a colon, or the record has an `xmlns` attribute, treat the card like one with a higher `v`: a
namespace-aware XML library cannot write it back unchanged. The ATAK plugin itself does not refuse
such a card.

Do not trust the numbers either. A counter can be any positive 64-bit integer, so a sum of counters
can overflow; the plugin lets it wrap. An event can come from anyone on the network.

Times `t` are milliseconds since 1970 in UTC, from the clock of the device that wrote them. Do not
use them to decide which copy of a card is newer.

## 4. Identity

- **Device id.** The first 10 hex digits of the SHA-256 of the device's TAK uid. Readers must accept
  any text without `:` or white space.
- **Dot.** `device:counter`, one edit on one card. The counter is per device and per card, starts
  at 1, and is never used twice.
- **Record id.** The dot. A record without a dot has the id `x` plus the first 16 hex digits of the
  SHA-256 of its canonical text (section 5).
- **Two different contents under one id** (for example after a device was restored from a backup):
  keep the one whose canonical text has the smaller SHA-256, compared as lower-case hex.

## 5. Canonical text and hashes

Two devices hold the same card exactly when the canonical texts are equal. Never compare event
XML: ATAK reorders attributes and TAK Server adds `_flow-tags_`.

The card's text is these lines, each ended by `\n`:

```text
<uid>
rev <rev0, 0 when absent>
vv <device> <n>                 one per device
cs <device> <callsign>          one per device that has one
f <field> <value text>          one per field value
lost <field> <dot>              one per dot in held that has no f (section 6)
e <record id> <record text>     one per record
```

```text
value text   <dot>|<t>|<length of v>:<v>|<over, may be empty>
record text  <dot, or - when none>|<kind>|<t>  then for each attribute except d and t:
             |<length of name>:<name>=<length of value>:<value>
```

Details that go wrong easily:

| Rule | Consequence |
|---|---|
| Lengths count UTF-16 code units: `String.length()` in Java, `string.Length` in C# | An emoji counts 2. Python's `len` and UTF-8 byte counts are wrong |
| Text is sorted by UTF-16 code unit: `compareTo` in Java, `StringComparer.Ordinal` in C# | A culture-aware sort gives another order |
| Field values sort by device, then by the counter **as a number** | `a:9` before `a:10` |
| Records sort by id **as text** | `a:10` before `a:9` |
| Hashes are over UTF-8 without a byte order mark | |
| A line break inside an attribute must be written as `&#10;` | A raw line break is read back as a space, and the content is then different |

Digest hashes, with `H(s)` = the first 4 bytes of SHA-256(s) as a big-endian 32-bit number:

```text
state(card)   H(uid + "\n" + canonical text), as a signed 32-bit integer
bucket(card)  H(uid) mod n
sum(bucket)   sum over its cards of H(uid + "#" + state in decimal), wrapping at 32 bits
h             for each bucket (sum ^ (sum >>> 16)) & 0xffff, as 4 lower-case hex digits
```

The uid is in the state twice, because the canonical text starts with it. That is intended.

## 6. Merging

`merge(a, b)` for two copies with the same uid:

| Part | Result |
|---|---|
| `vv` | per device the greater `n` |
| `rev0` | the greater |
| `cs` | per device the greater text |
| records | all records of both, by id |
| field values | a value stays if both have it, or if the side without it has not seen its dot (`vv` of that side is below the counter). When none would stay, all of both stay |
| `held`, `saw` | see below |

The order does not matter and merging twice changes nothing, so you can merge every event you get,
late and repeated ones included.

**Lost is not replaced.** WinTAK drops elements with an emoji or a rare Han character when it sends a
marker on (section 10). From 0.8.1 the root names them: `held` lists such field values as `field=dot`,
`saw` such `vv` entries as `device:n`. When you read a card, raise `vv` by both, and hold a dot in
`held` that has no `f` as a value you do not know. It counts as held when you merge, and you write it
in `held` again. When you write a card, list every `f` and `d` that has such a character. COT-SPEC has
the details.

The merged card can hold two values for one field, or two assessments in force. That is a conflict
for a person to settle. Show it; do not pick one and write it back. What to show meanwhile is in
COT-SPEC under "What every device shows".

`void` withdraws a record, or the whole card when `target="card"`. Keep withdrawn cards: they stop
an old copy from bringing the casualty back.

## 7. Sending a merged card

- Send the event only when it holds something the others lack. ATAK devices that find a sender
  behind wait 0.8 to 2.3 s and cancel when someone else sends a copy that covers theirs. Do the same,
  or copies echo between you.
- Build the outer event from the merged card: `point` = the position shown, `contact`, `color` and
  `remarks` by the same rules as the plugin. A `point` more than 0.000001 degrees away from the
  card's position is read as "someone moved the marker" and is recorded on the card.
- An event may be at most 65,536 bytes; ATAK's network library refuses larger ones. A heavy test
  card was 38.7 KB.
- Keep below 5 cards per second. In tests 5 per second arrived intact and 15 per second lost some.
- A relay makes no dots of its own and does not raise `vv`.
- Answering digests is optional. If you do, send at most 4 cards per second.

## 8. Editing

Test all of section 6 first. Then:

- Use your own device id, from your own TAK uid. Two programs under one id break the card.
- The next dot is your `n` in the card's `vv` plus 1. Do not let it overflow: see COT-SPEC for the
  id to go on with. Save the card before you send it, so that a crash cannot reuse the dot.
- **Set a field:** remove the values your screen showed, add one `f` with the new dot, and list in
  `over` the ids of the `fobs` records for that field that the screen had, plus the ids in the
  `over` of the values you removed. A value that arrived while the screen was open stays, as a
  conflict.
- **Change status, precedence or burned area:** add an `assess` that names in `over` the assessments
  the screen had in force.
- **Correct or remove a record:** never change it. Add a `void`, and a new record if needed.
- Raise your `n` in `vv` with every dot.
- Validate what you write with the schema.

## 9. Test vectors

`vectors/` was made with CasualtyKit's own code. `vectors.json` gives for each file the revision,
the canonical text, its SHA-256, the state and some of what a device shows.

| Files | They check |
|---|---|
| `merge-a` + `merge-b` = `merge-result` | Concurrent edits: a conflict (`blood`), a replaced value (`name`), a withdrawn record, a record without a dot, Chinese text, an emoji, a line break, counters 9 to 11 |
| `clash-a` + `clash-b` = `clash-result` | Two records under one dot |
| `lost-a` + `lost-b` = `lost-result` | `lost-b` is `lost-a` as WinTAK sends it on, plus an edit made on a device that only had that copy. The name and the unit must stay |
| `unknown-record` | A record kind you do not know stays in the card. The schema rejects this file on purpose: it lists only the kinds CasualtyKit writes |
| `digest` in `vectors.json` | `h` over the three results |

Merge in both orders. `samples/CaskitCard.cs` passes all of them on .NET Framework 4.8 and .NET 10.
`examples/card-digest.cot` is the digest of `examples/casualty-card-v2.cot` alone.

```powershell
java tools/Validate.java examples/casualty-card-v2.cot vectors/merge-result.cot
```

## 10. Platform notes

### TAK Server

Plugins for 5.9 are built with Java 25, and their classes must be in a subpackage of
`tak.server.plugins`. CasualtyKit's `core/` is plain Java 8 without dependencies, so a server plugin
can use the same merge code as the ATAK plugin.

Messages arrive as protobuf. The card is inside the string `xmlDetail`, which is the content of
`<detail>` without that element:

```java
@TakServerPlugin(name = "CasualtyKit receiver", description = "Keeps the merged state of casualty cards")
public class CaskitReceiver extends MessageReceiverBase {
    private final Map<String, Card> cards = new ConcurrentHashMap<>();

    @Override public void start() {}
    @Override public void stop() {}

    @Override public void onMessage(Message m) {
        if (!m.getPayload().hasCotEvent()) return;
        CotEvent ev = m.getPayload().getCotEvent();
        if (!"b-m-p-s-m".equals(ev.getType()) || !ev.getUid().startsWith("CASKIT-")) return;
        Card in = CardCodec.decode("<detail>" + ev.getDetail().getXmlDetail() + "</detail>");
        if (in == null || !in.uid.equals(ev.getUid())) return;
        cards.merge(in.uid, in, Card::merge);
    }
}
```

- The server does not merge. The newest event it stores for a uid is the last to arrive, which can
  be an older state. `GET /Marti/api/cot/xml/{uid}` returns that one, and
  `/Marti/api/cot/xml/{uid}/all` returns the history (paths from the public 5.7 source). Merging the
  history gives the full card.
- `contact` moves to its own protobuf field. `color`, `remarks` and the card stay in `xmlDetail`.
- In our tests an offline client did not get missed cards when it reconnected. The digest is what repairs this
  between ATAK devices.
- To send, build the event with `CardCot.toCot` and convert it with
  `getConverter().cotStringToDataMessage(...)`. Set the groups of the original message; without
  groups it goes to `__ANON__`, which can widen who sees the data. Add your class name to
  `provenance` and skip messages that carry it, or the plugin answers itself.
- Prefer a receiver to an interceptor. An interceptor sits in the path of every message on the
  server, so its fault stops more than cards.
- Plugins have no database of their own. Decide where the merged cards are kept.
- A REST or web page of the plugin must check the caller's groups itself.

### WinTAK

**WinTAK's event class loses field values.** `CotEvent.ToXml()` and `ToString()` in 5.8.0.150 leave
out an element when one of its attributes holds a character outside the Basic Multilingual Plane: an
emoji, or a rare Han character such as U+20BB7 that can occur in a name. There is no error. In
`vectors/merge-result.cot` the `notes` field disappears while `vv` still says it was seen, so every
device that merges that output deletes its notes. A tab is also written raw and read back as a space.

The values are correct in memory. So read the card from the item tree, never from `ToXml()` or from
`CoTMessageArgument.Message`, and never send a card that went through `ToXml()`. WinTAK's own "Send"
and "Broadcast" of a marker do use it: with WinTAK 5.8.0.150 and a phone over mesh, sending an untouched
marker back deleted name and unit on the phone that had made the card. Devices with 0.8.1 keep them
(`held`, section 6).

`ICotMessageReceiver.MessageReceived` gives every event. `samples/CaskitCard.cs` does the rest:

```csharp
[Export]
[PartCreationPolicy(CreationPolicy.Shared)]
public class CaskitReceiver
{
    readonly Dictionary<string, Card> cards = new Dictionary<string, Card>();

    [ImportingConstructor]
    public CaskitReceiver(ICotMessageReceiver receiver) { receiver.MessageReceived += OnMessage; }

    void OnMessage(object sender, CoTMessageArgument e)
    {
        if (e.Type != "b-m-p-s-m" || e.Uid == null || !e.Uid.StartsWith("CASKIT-", StringComparison.Ordinal)) return;
        CotItem item = e.CotEvent.Detail == null ? null : e.CotEvent.Detail.GetFirstChildByName(Card.Detail);
        Card arrived = item == null ? null : Card.Read(ToElement(item, new XmlDocument()));
        if (arrived == null || arrived.Uid != e.Uid) return;
        lock (cards)
        {
            Card held;
            cards[arrived.Uid] = cards.TryGetValue(arrived.Uid, out held) ? Card.Merge(held, arrived) : arrived;
        }
        // Leave e.Handled alone: WinTAK still has to draw the marker.
    }

    // Not CotEvent.ToXml(): it loses attributes with an emoji or a rare Han character.
    static XmlElement ToElement(CotItem item, XmlDocument doc)
    {
        XmlElement x = doc.CreateElement(item.ElementName);
        foreach (var a in item.Attributes) x.SetAttribute(a.Key, a.Value);
        foreach (CotItem child in item) x.AppendChild(ToElement(child, doc));
        return x;
    }
}
```

- Something in your plugin has to import this class, or MEF never creates it.
- The receiver reports events from the network and from inside WinTAK, so you also see your own.
- `ICommunicationService.BroadcastCot(XmlDocument)` sends to the network. `ICotMessageSender.Send` and
  `Process` only handle the event inside WinTAK: over mesh `Send` put nothing on the network.
- Use `StringComparer.Ordinal` and `CultureInfo.InvariantCulture` throughout. The defaults follow the
  Windows language.
- WinTAK keeps `__casualtykit_crdt` when a user moves, renames or re-sends the marker, but without the
  values above. Do not take the card from such an event for a newer one; keep your own store.
- 9-line requests use the stock `_medevac_` detail. WinTAK's own form shows all nine lines.

### TAKX

Plugins are Java 17 and can use CasualtyKit's `core/`. Get `ICommonCommoManager` by injection and
listen to all events:

```java
public class CaskitListener implements ICotEventListener {
    private final Map<String, Card> cards = new ConcurrentHashMap<>();

    void start(ICommonCommoManager commo) { commo.addCotEventListener(this); }
    void stop(ICommonCommoManager commo) { commo.removeCotEventListener(this); }

    @Override public CompletableFuture<ImportResult> cotEventReceived(CotEvent event) {
        String uid = event.getUID();
        if ("b-m-p-s-m".equals(event.getType()) && uid != null && uid.startsWith("CASKIT-")) {
            Card in = CardCot.fromCot(event.toString());
            if (in != null) cards.merge(in.uid, in, Card::merge);
        }
        // TAKX still draws the marker: its own importer receives the same event.
        return CompletableFuture.completedFuture(ImportResult.IGNORE);
    }
}
```

`CotEvent.parse` followed by `toString()` kept every card tested, with emoji and line breaks (the
classes of TAKX 5.8.0, run outside TAKX).

From the public 5.8.1 source *(not tested)*:

- A card is drawn by the default marker importer, with its title, colour and remarks.
- **TAKX drops the card when it sends a marker again.** It builds the event from the marker's
  attributes through registered detail handlers, and nothing handles `__casualtykit_crdt`. ATAK
  devices still hold their copy, but a client that joins later gets a marker without a card.
  Register a `CotDetailHandler` for `__casualtykit_crdt` that keeps the element and writes it back,
  or send with `ICotEventSender` yourself.
- TAKX gives a marker it sends a stale time of one year by default. CasualtyKit uses 24 hours.
- The digest type starts with `t`, so TAKX ignores it. Listeners still receive it.
- From a 9-line TAKX reads the title only.

## 11. Photos (from 0.8)

Photos on cards. `v` stays 2, so a reader that follows section 2 needs no change.

- A new record kind `att`: `sha` (SHA-256 of the file), `size`, `mime` (`image/jpeg`), `kind`
  (`photo`), `w`, `h`, optional `cap` (up to 80 characters) and `over`.
- `void` gains the reason `caption`.
- The photo files are not in the event. They travel in a separate data package.
- A device that took in such a package tells its sender what became of the photos: an event
  `t-x-caskit-photos`, uid `CASKIT-PHOTOS-<package uid>-<device uid>`, detail `__casualtykit_photos`
  (`v="1"`), stale after 60 s. It goes to the sender only, so other clients do not get it, except a server
  or a listener that sees directed events: ignore it. To take in photos and answer, see "Photo receipt" in
  COT-SPEC. A client that does not answer is shown as "not known whether they were kept", which is true.

## 12. Checklist

- [ ] All vectors pass, merged in both orders
- [ ] A card with an unknown record kind, or unknown attributes on a record, comes out unchanged
- [ ] A card with `v="3"`, or with a namespace in a record, is neither merged nor sent
- [ ] A card with `n="9223372036854775807"` does not stop your program
- [ ] Reordered attributes and added details such as `_flow-tags_` change nothing
- [ ] An old copy that arrives late does not undo an edit
- [ ] A withdrawn card stays withdrawn when an old copy arrives
- [ ] Notes with a line break, Chinese text and an emoji survive reading and writing
- [ ] Nothing echoes: two instances and one ATAK device settle after one edit
- [ ] What you write passes `tools/Validate.java`
- [ ] Only the intended groups receive cards, and logs hold no card content
