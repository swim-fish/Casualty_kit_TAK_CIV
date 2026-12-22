# TAK Third Party Pipeline release runbook

How to build a release of CasualtyKit through the TAK Third Party Pipeline
(TPP). TPP builds the source archive with `assembleCivRelease`, scans it
(Fortify, plus a CycloneDX SBOM), and signs the APK with the
`TAK Product Center ATAK Untrusted Plugin Release` certificate.

Uploading to TPP, pushing tags and publishing a release are outward actions:
the maintainer does them, or gives explicit approval for each one.

## 1. Freeze the candidate

1. Set the version in `ext.PLUGIN_VERSION` (`app/build.gradle`), raise
   `takStaticVersion` in `gradle.properties` (every upload needs a higher
   value) and add the release to `CHANGELOG.md`.
2. Commit. The source archive is `git archive HEAD`, so uncommitted edits do
   not ship.
3. Check and build:

   ```powershell
   python scripts/check-tpp-exclusions.py
   ./gradlew -p core test
   ./gradlew :app:clean :app:assembleCivRelease
   python scripts/build-tpp-source-zip.py
   ```

   `build-tpp-source-zip.py` must report `0 FAIL`. Among its checks, `XML parsers
   locked down` fails on an XML factory (`DocumentBuilderFactory`,
   `TransformerFactory`, `SAXParserFactory` and the like) outside the files in
   `XML_PARSER_SITES`, or in one of them without the settings that lock it down:
   TPP's Fortify scan reports such a factory as XML External Entity Injection
   (High). Parse and write XML through `CotCodec.parseXml`, `newDocument` and
   `writeXml`, or edit the text without a parser as `RadialMenuXml` does. It writes
   `build/tpp/casualtykit-source-tpp-v<VERSION>-atak<ATAK>.zip` with a single
   root folder `casualtykit`. In the archive, `docs/TAKGOV_README.md` becomes
   `README.md` and `--atak-version` is written into `ext.ATAK_VERSION`; the
   repository keeps its own values. The
   `gradle version vs TPP FAQ` warning is expected: TPP runs a newer Gradle than
   its FAQ states.

   With artifacts.tak.gov credentials in `local.properties` (`takrepo.url`,
   `takrepo.user`, `takrepo.password`), add `--verify-build` to run the same
   build TPP runs. Without them, the first real check against the ATAK
   `ATAK_VERSION` SDK is the TPP build itself.

The release build compiles against the ATAK SDK that `ATAK_VERSION` names
(5.5.0). Local builds may use a newer SDK through `local.properties` (here
5.7.0.15); `ATAK_VERSION` still decides what the plugin declares. ATAK 4.10 and later also load a plugin
built for an older ATAK (`AtakPluginRegistry.isTakCompatible`), but not one
built for a newer ATAK, so a 5.5.0 build loads in ATAK 5.5 and every later 5.x
release, and stages as `ATAK-5.5+`. A debug build for 5.5.0 has been run in ATAK
5.8.0.12. Use `--atak-version` only for a build that needs an API newer than
5.5; that build no longer loads in older ATAK.

TPP sets `ATAK_CI=1`, which makes `gradle/typst.gradle` build the user
manuals into the app assets: every `usermanual*.typ` in `docs/user_manual/`
becomes a PDF of the same name (`usermanual.pdf` in English,
`usermanual-zh.pdf` in zh-TW). `formatting.typ` is their shared template. The
zh-TW manual uses the Noto Sans TC subset in `docs/user_manual/fonts/`; after
changing its text, run `python scripts/subset-manual-font.py` so every
character is in the subset. The screenshots and their numbered callouts are in
`docs/user_manual/img/<en|zh>/` (JPEG plus `marks.json`); after a new capture
run (`build/manual-shots`, see its `index.md`), run
`python scripts/manual-figures.py` to refresh them.

`docs/user_manual/img/FIGURES.md` lists the plugin version, commit, date and device of every
figure (data: `figures.json`). Before a release, run

```powershell
python scripts/manual-figure-versions.py
```

It lists the figures that show a text worded differently now, or an older version number: retake
those. `manual-figures.py` records the new ones by itself. The check compares texts only, so also
look at the figures of every screen whose layout, icons or colors changed. *Settings*
(`18_settings_1`) shows the version number, so it is on the list after every version change.

## 2. Submit to TPP

Open https://tak.gov/user_builds and upload the zip from step 1. TPP emails
when the result bundle is ready; download it into `build/tpp/`. Keep every TPP
upload and result in `build/tpp/` (gitignored with the rest of `build/`). The
bundle name contains the account email: do not commit it or copy it into notes.

If the build fails, read `build.log` in the bundle.

## 3. Stage the returned artifacts

```powershell
python scripts/stage-tpp-release.py build/tpp/<TPP_BUNDLE>.zip `
  --source-zip build/tpp/casualtykit-source-tpp-v<VERSION>-atak<ATAK>.zip
```

The script writes `dist/release-v<VERSION>/`:

| TPP output | Staged as |
| --- | --- |
| `...-civ-release-unsigned.apk` (signed by TPP despite the name) | `ATAK-Plugin-CasualtyKit-v<VERSION>-ATAK-<X.Y>+.apk` |
| `assets/usermanual.pdf`, `assets/usermanual-zh.pdf` in that APK | `usermanual-v<VERSION>.pdf`, `usermanual-zh-v<VERSION>.pdf` |
| `civRelease-app-mapping.txt` | `mapping-v<VERSION>.txt` |
| `fortify_scan_results.pdf` | `security-scan-v<VERSION>.pdf` |
| `bom.json` (CycloneDX SBOM) | `sbom-v<VERSION>.cdx.json` |
| `dependency-check-report.html` (older bundles only) | `dependency-check-v<VERSION>.html` |
| source zip from step 1 | `source-archive-v<VERSION>.zip` |

It also writes `provenance-v<VERSION>.json` (source commit, archive and APK
SHA-256, signer fingerprint). It reads the Fortify results (`scan_results.fpr`)
and refuses a bundle with any issue: fix it, raise `takStaticVersion` and upload
again (0.7.2 build 1015 was replaced by build 1016 this way). Only with
`--accept-findings` does it stage such a bundle, and the release notes must then
explain each issue. It refuses an unexpected signer: a new signer
forces every user to uninstall before updating. It also refuses an APK without
both manuals, and a source archive from a commit that is neither `HEAD` nor the
one tag `v<VERSION>` names.

## 4. Release gate

Before publishing, install the staged APK on a device running a release build
of ATAK and check. A TPP APK does not load in a developer ATAK build, such as
the emulator image: it refers to ATAK's obfuscated release class names, and
ATAK reports `ClassNotFoundException: gov.tak.api.plugin.a`.

- The plugin loads and its toolbar icon opens the casualty list.
- A new card saves, shows on the map, and reaches a second device.
- A 9-line request built from cards opens in ATAK's own 9-line form.
- `assets/usermanual.pdf` and `assets/usermanual-zh.pdf` are in the APK. ATAK does not open plugin manuals
  itself, and CasualtyKit has no link to it yet.

Record the device, ATAK version and result in the release notes. The plugin is
unvalidated and not a medical device; the release notes say so.

## 5. Tag and publish

```powershell
git tag -a v<VERSION> -m "Release v<VERSION>"
git push origin main v<VERSION>
gh release create v<VERSION> --verify-tag --notes-file <RELEASE_NOTES> <ASSETS>
```

The staging script prints the asset list. Put the APK SHA-256 in the release
notes. A published tag is not moved; a correction gets a new version.

## 6. Verify the publication

Download the published APK and compare its SHA-256 with the staged value.
