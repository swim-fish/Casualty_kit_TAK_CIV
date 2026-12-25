# CasualtyKit XML schemas

XML Schema (XSD 1.0) definitions of the files CasualtyKit writes, for other TAK projects that read
or produce them: a WinTAK plugin, server-side processing, converters. The layout follows the
`takcot` folder of the ATAK SDK (`docs/takcot.zip`): one top-level schema per file under `xsd/`, one
schema per detail element under `xsd/details/`, and examples under `examples/`.

| Format | Top-level schema | Examples |
|---|---|---|
| Casualty card, CoT event `b-m-p-s-m` | `xsd/CasualtyKit - Casualty Card.xsd` | `casualty-card-v1.cot`, `casualty-card-v2.cot`, `casualty-card-v2-withdrawn.cot` |
| 9-line MEDEVAC request, CoT event `b-r-f-h-c` | `xsd/CasualtyKit - 9-Line Request.xsd` | `nine-line.cot` |
| Card digest, CoT event `t-x-caskit-digest` (ADR 0002) | `xsd/CasualtyKit - Card Digest.xsd` | `card-digest.cot` |
| Photo receipt, CoT event `t-x-caskit-photos` (0.8) | `xsd/CasualtyKit - Photo Receipt.xsd` | `photo-receipt.cot` |
| Settings file (`.pref`) | `xsd/CasualtyKit - Settings Preferences.xsd` | `casualtykit-settings.pref` |
| `MANIFEST/manifest.xml` of a settings data package | `xsd/CasualtyKit - Settings Data Package Manifest.xsd` | `casualtykit-settings-manifest.xml` |

Building an integration for TAK Server, WinTAK or TAKX: start with [`INTEGRATION.md`](INTEGRATION.md).
`vectors/` holds inputs with known results, `samples/CaskitCard.cs` a C# implementation.

[`../COT-SPEC.md`](../COT-SPEC.md) states the meaning of the CoT formats and the merge rules; these
schemas state their shape. Every attribute is documented in the schema's `xs:documentation`.

The schemas describe what CasualtyKit **writes**. Readers are more lenient, for example an unknown
status reads as `ACTIVE`; section 4 lists where.

## 1. Kept in step with the code

`core/src/test/java/io/github/vipersq/casualtykit/core/CotSchemaTest.java` builds each example with
the codecs (`CotCodec`, `CardCot`, `SettingsFile`), validates it against these schemas and compares
it with the file in `examples/`. A format change that is not reflected here fails the core tests.
After an intended change, regenerate the examples and review the diff:

```powershell
$env:CASUALTYKIT_WRITE_EXAMPLES = '1'; .\gradlew.bat -p core test; Remove-Item Env:CASUALTYKIT_WRITE_EXAMPLES
```

The manifest is written by the app module (`PrefShare`), so its example is written by hand and only
validated. The examples are fictitious: no uid, callsign or device id belongs to a real casualty or
device.

## 2. Validating a file

`tools/Validate.java` needs only a JDK 11 or later. Run it from this folder:

```powershell
java tools/Validate.java examples/casualty-card-v2.cot examples/nine-line.cot examples/casualtykit-settings.pref
```

It picks the schema by the root element and the event type, validates, then checks the rules of
section 3. It prints `PASS` or `FAIL` with the reasons for each file and exits with 0 when all pass.
Any XSD 1.0 validator (`xmllint --schema`, for example) checks the schemas alone.

Checked on 2026-12-24: `photo-receipt.cot` passes `tools/Validate.java`.

Checked on 2026-12-19: the seven examples, including `card-digest.cot`, pass `tools/Validate.java`.

Checked on 2026-12-14:

- the six examples;
- 198 `.cot` files from emulator runs, including 0.6 cards (only `__casualtykit`) and events relayed
  by TAK Server (with `_flow-tags_`);
- a `.pref` exported by the plugin, and the manifests of a package the plugin exported and of one
  ATAK built for "Send".

All passed. 25 deliberately broken files (misspelt attributes, wrong enumeration values, missing
uid, mismatched uid, wrong rev, unknown setting key and so on) all failed.

## 3. Rules XSD 1.0 cannot express

These are stated in the schema annotations and checked by `tools/Validate.java`:

| Rule | Format |
|---|---|
| `detail` has `__casualtykit` or `__casualtykit_crdt`; a `__casualtykit` has exactly one `patient` and one `injury` | casualty card |
| at most one `__casualtykit_crdt`; its `uid` equals the event `uid`; exactly one `vv` | casualty card v2 |
| when an event holds both elements (events stored by 0.7 builds before 2026-12-20): `__casualtykit/@rev` = `rev0` + the sum of `vv/d/@n` | casualty card v2 |
| the format of `f/@v` depends on `f/@n` (`pos`, `nat`, `ptype`, `toi`, `moi`) | casualty card v2 |
| `detail` has `_medevac_` | 9-line |
| `h` holds 4 hex digits for each of the `n` buckets | card digest |
| the counts are at most 50 together; the event `uid` is made from `package` and `from` | photo receipt |
| no key twice; `time`, `language` and `nationality` values as in `xsd/CasualtyKit - Settings Preferences.xsd` | settings file |
| `uid` and `name` present; one content with a `.pref` entry and `contentType` `ATAK Preferences` | manifest |

`detail` accepts any element (`xs:any processContents="lax"`), because ATAK and TAK Server add
details of their own. As a consequence the schema alone does not notice a misspelt detail name such
as `__casualtykt`; the first rule above does.

## 4. Reader leniency

| Case | A reader should |
|---|---|
| elements or attributes in another order | not depend on the order: ATAK reorders attributes when it relays an event |
| `__casualtykit_crdt/@v` higher than it knows | neither merge the card nor send it on |
| a dot in `__casualtykit_crdt/@held` without its `f` | not take the value for replaced: it got lost on the way |
| a record kind in `__casualtykit_crdt` it does not know | keep it and pass it on when merging (the schema lists only the kinds 0.8 writes) |
| unknown `status`, `precedence`, `nationality`, treatment `group` | read `ACTIVE`, `ROUTINE`, `US_MILITARY`, `OTHER` |
| `hae`, `ce` or `le` of `9999999.0` | read it as unknown |
| `incident` | trim it |
| wound `x`/`y` outside 0..1, or `view` other than `FRONT`/`BACK` | ignore the position: the wound is not drawn on the diagram |
| burn `pct` | clamp it to 0..100 and to the region's adult Lund and Browder share |
| country code | upper-case it; three letters are accepted |
| 9-line without `__casualtykit9` | read it: it was made with the stock CASEVAC tool; the callsign is `contact/@callsign` |
| 9-line from plugin 0.4 or earlier | take the exact A to E split from `__casualtykit9/@precedence` when `_medevac_` has no `urgent_surgical` or `convenience` and its counts equal A+B, C, D+E |
| settings file | take the six `casualtykit.*` keys from any preference block and ignore every other key |

## 5. History

| Plugin | Change |
|---|---|
| 0.2 | `wound` gains `view`, `x`, `y` |
| 0.4 | status `KIA` |
| 0.6 | `__casualtykit/@incident`; burns (`pct`, `depth`, `injury/@tbsa`); 9-line writes one count per A to E category (0.4 and earlier folded B into A and E into D) |
| 0.7 | `__casualtykit_crdt` (schema v2) with handover, void and corrected times, written without `__casualtykit` (v1 is read only from cards stored by an earlier version); settings file and settings data package |
| 0.8 | record `att` in `__casualtykit_crdt`, a reference to a photo, and `void` reason `caption`; schema v2 as before, 0.7 keeps and passes on both; photo receipt, sent only to a 0.8 device that sent photos |
| 0.8.1 | `held` and `saw` on `__casualtykit_crdt`, which name values another program may drop; a field no longer disappears when such a copy is merged. Schema v2 as before; earlier versions ignore both |
