#!/usr/bin/env python3
"""Stage a public GitHub Release directory from a raw TPP result bundle.

The TAK Third Party Pipeline (tak.gov/user_builds) emails back a bundle named
``<email>-<YYYYMMDD>-<HHMMSS>.zip`` containing 11 files. Only 4 of them are
shippable to end users; the rest are build/scan diagnostics that nobody
sideloading a plugin needs (full Gradle log, raw Fortify logs/txt, the
Fortify-proprietary .fpr, and the Play-Store .aab). See docs/release/tpp-runbook.md.

This script extracts ONLY the essential files, renames them to the public
naming convention, drops everything else, and prints the ready-to-run
``gh release create`` command. It is the automated form of docs/release/tpp-runbook.md stage 4.

    # Stage from a TPP bundle (version + ATAK target auto-detected from the
    # APK filename inside the bundle):
    python scripts/stage-tpp-release.py build/tpp/operator-release-20260530-174239.zip

    # Override anything auto-detection gets wrong:
    python scripts/stage-tpp-release.py <bundle.zip> --version 1.2.0 \
        --atak-display 5.5+ --public-name CasualtyKit

What it produces in dist/release-v<VERSION>/:

    ATAK-Plugin-<PUBLIC_NAME>-v<VERSION>-ATAK-<ATAK_DISPLAY>.apk   (from *-unsigned.apk)
    usermanual-v<VERSION>.pdf, usermanual-zh-v<VERSION>.pdf        (assets/usermanual*.pdf inside that APK)
    mapping-v<VERSION>.txt                                          (from civRelease-app-mapping.txt)
    security-scan-v<VERSION>.pdf                                    (from fortify_scan_results.pdf)
    sbom-v<VERSION>.cdx.json                                       (from bom.json, CycloneDX SBOM)
    dependency-check-v<VERSION>.html                               (optional; older TPP bundles only)
    source-archive-v<VERSION>.zip                                  (from build/tpp/<repo>-source-tpp-v<VERSION>.zip, if present)
    provenance-v<VERSION>.json                                     (source/APK/signer SHA provenance)

Exit codes: 0 = staged OK, 1 = a required bundle file was missing, 2 = script error.
"""

from __future__ import annotations

import argparse
import hashlib
import io
import json
import re
import shutil
import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path
from typing import Optional

# ---------- Public naming convention (docs/release/tpp-runbook.md stage 4) ----------

DEFAULT_PUBLIC_NAME = "CasualtyKit"   # short, user-facing name; rootProject.name is casualtykit

# The signer cert TPP re-signs every release with. docs/release/tpp-runbook.md stage 3: if this
# ever changes, end users must uninstall before updating — so we warn loudly.
EXPECTED_SIGNER_SHA256 = "f24a38057275fcecf67be975ab803d12f75dc23581bef69cba9eb03a15bb8c17"

# ---------- Bundle entry classification ----------
# Each essential file is matched by a predicate against the bundle entry's
# basename, then renamed via a template that gets {ver} / {name} / {atak}.

ESSENTIAL = [
    # (label, match predicate, rename template)
    ("apk",
     lambda b: b.endswith("-release-unsigned.apk") or b.endswith("-civ-release.apk"),
     "ATAK-Plugin-{name}-v{ver}-ATAK-{atak}.apk"),
    ("mapping",
     lambda b: b == "civRelease-app-mapping.txt",
     "mapping-v{ver}.txt"),
    ("fortify-pdf",
     lambda b: b == "fortify_scan_results.pdf",
     "security-scan-v{ver}.pdf"),
    ("sbom",
     lambda b: b == "bom.json",
     "sbom-v{ver}.cdx.json"),
]

# Kept when present. TPP stopped shipping the OWASP Dependency-Check report in
# late 2026 and ships a CycloneDX SBOM (bom.json / bom.xml) instead.
OPTIONAL = [
    ("dep-check",
     lambda b: b == "dependency-check-report.html",
     "dependency-check-v{ver}.html"),
]

# Everything else in a TPP bundle is diagnostic-only and deliberately dropped.
# Listed for the human-readable summary, not used for matching.
KNOWN_NONESSENTIAL = (
    "build.log",
    "fortify_analyze.log",
    "fortify_analyze_FortifySupport.log",
    "fortify_scan.txt",
    "fortify_scan_FortifySupport.txt",
    "scan_results.fpr",
    "bom.xml",
    "*.aab",
)


def repo_root() -> Path:
    p = Path(__file__).resolve().parent
    while p != p.parent:
        if (p / ".git").exists():
            return p
        p = p.parent
    sys.exit("ERROR: could not find repo root (no .git found)")


def read_plugin_version(root: Path) -> Optional[str]:
    bg = root / "app" / "build.gradle"
    if not bg.is_file():
        return None
    m = re.search(r"""PLUGIN_VERSION\s*=\s*["']([^"']+)["']""",
                  bg.read_text(encoding="utf-8"))
    return m.group(1) if m else None


def repo_name(root: Path) -> str:
    sg = root / "settings.gradle"
    if sg.is_file():
        m = re.search(r"""rootProject\.name\s*=\s*["']([^"']+)["']""",
                      sg.read_text(encoding="utf-8"))
        if m:
            return m.group(1)
    return root.name


def detect_from_apk_name(bundle_basenames: list[str]) -> tuple[Optional[str], Optional[str]]:
    """TPP names the APK
    ATAK-Plugin-<rootProjectName>-<VERSION>-<GIT_HASH>-<ATAK_VERSION>-civ-release-unsigned.apk
    The git hash is empty in TPP (the source zip has no .git), hence "--".
    Pull (version, atak_version) out of it so the caller needn't pass them."""
    for b in bundle_basenames:
        m = re.search(
            r"^ATAK-Plugin-.+?-(\d+\.\d+(?:\.\d+)?)-[0-9a-f]*-(\d+\.\d+(?:\.\d+)?)-civ-release(?:-unsigned)?\.apk$",
            b)
        if m:
            return m.group(1), m.group(2)
    return None, None


def atak_display_from_version(atak_version: str) -> str:
    """5.5.0 -> 5.5+ (the user-facing 'works on ATAK X.Y and up' convention)."""
    parts = atak_version.split(".")
    return ".".join(parts[:2]) + "+"


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as fh:
        for chunk in iter(lambda: fh.read(1024 * 1024), b""):
            h.update(chunk)
    return h.hexdigest()


def portable_path(path: Path, root: Path) -> str:
    try:
        return str(path.resolve().relative_to(root.resolve()))
    except ValueError:
        return f"<EXTERNAL_PATH>/{path.name}"


def read_source_provenance(source_zip: Path) -> dict[str, object]:
    with zipfile.ZipFile(source_zip, "r") as archive:
        matches = [name for name in archive.namelist()
                   if name.endswith("/TPP_SOURCE_PROVENANCE.json")]
        if len(matches) != 1:
            raise ValueError("source archive must contain exactly one "
                             "TPP_SOURCE_PROVENANCE.json")
        return json.loads(archive.read(matches[0]).decode("utf-8"))


# The user manuals TPP builds into the APK (gradle/typst.gradle); both must be there.
REQUIRED_MANUALS = ("assets/usermanual.pdf", "assets/usermanual-zh.pdf")


def read_manuals(apk: Path) -> dict[str, bytes]:
    """Every assets/usermanual*.pdf in the APK, keyed by its staged name
    (usermanual.pdf -> usermanual-v<VERSION>.pdf is done by the caller)."""
    with zipfile.ZipFile(apk, "r") as archive:
        return {name: archive.read(name) for name in archive.namelist()
                if re.fullmatch(r"assets/usermanual[^/]*\.pdf", name)}


def verify_signer(apk: Path) -> Optional[str]:
    """Best-effort signer-cert SHA-256 (lowercase hex, no colons). Tries
    apksigner first (Android build-tools — also validates the signature), then
    falls back to keytool, which ships with the JDK and is therefore present on
    any box that can build this plugin. Returns None only if neither tool is
    available or the APK carries no signer cert."""
    # apksigner (Android build-tools): "SHA-256 digest: <64 hex>"
    exe = shutil.which("apksigner") or shutil.which("apksigner.bat")
    if exe:
        try:
            res = subprocess.run([exe, "verify", "--print-certs", str(apk)],
                                 capture_output=True, text=True, check=False)
            if res.returncode == 0:
                m = re.search(r"SHA-256 digest:\s*([0-9a-fA-F]{64})", res.stdout)
                if m:
                    return m.group(1).lower()
        except OSError:
            pass
    # keytool (JDK) fallback: "SHA256: F2:4A:38:..." (colon-separated, uppercase)
    kt = shutil.which("keytool") or shutil.which("keytool.exe")
    if kt:
        try:
            res = subprocess.run([kt, "-printcert", "-jarfile", str(apk)],
                                 capture_output=True, text=True, check=False)
            if res.returncode == 0:
                m = re.search(r"SHA256:\s*([0-9A-Fa-f:]+)", res.stdout)
                if m:
                    h = m.group(1).replace(":", "").lower()
                    if len(h) == 64:
                        return h
        except OSError:
            pass
    return None


def fortify_findings(bundle: Path) -> Optional[list[str]]:
    """The issues of the Fortify scan in the bundle (reports/scan_results.fpr, a zip holding
    audit.fvdl), one "<type> at <file>:<line>" each; None if the bundle has no readable .fpr.
    The FVDL is read as text: it comes from TPP, and only its Vulnerability records are needed."""
    with zipfile.ZipFile(bundle, "r") as archive:
        fpr = next((n for n in archive.namelist() if n.lower().endswith(".fpr")), None)
        if fpr is None:
            return None
        try:
            with zipfile.ZipFile(io.BytesIO(archive.read(fpr)), "r") as inner:
                fvdl = inner.read("audit.fvdl").decode("utf-8", errors="replace")
        except (KeyError, zipfile.BadZipFile):
            return None
    found = []
    for v in re.findall(r"<Vulnerability>(.*?)</Vulnerability>", fvdl, re.S):
        kind = re.search(r"<Type>([^<]*)</Type>", v)
        file = re.search(r'<Def key="PrimaryLocation.file" value="([^"]*)"', v)
        line = re.search(r'<Def key="PrimaryLocation.line" value="([^"]*)"', v)
        found.append(f"{kind.group(1) if kind else '?'} at "
                     f"{file.group(1) if file else '?'}:{line.group(1) if line else '?'}")
    return found


def main() -> int:
    root = repo_root()
    ap = argparse.ArgumentParser(
        description=__doc__,
        formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("bundle", type=Path,
                    help="The TPP result bundle zip (<email>-<date>-<time>.zip).")
    ap.add_argument("--version", default=None,
                    help="Plugin version X.Y.Z (default: auto-detect from the "
                         "bundle APK name, then app/build.gradle PLUGIN_VERSION).")
    ap.add_argument("--atak-display", default=None,
                    help="User-facing ATAK target string, e.g. '5.5+' (default: "
                         "derived from the bundle APK's ATAK version).")
    ap.add_argument("--public-name", default=DEFAULT_PUBLIC_NAME,
                    help=f"Public short name in the APK filename (default: {DEFAULT_PUBLIC_NAME}).")
    ap.add_argument("--source-zip", type=Path, default=None,
                    help="Path to the Stage-2 source archive to include as "
                         "source-archive-v<VERSION>.zip (default: "
                         "build/tpp/<repo>-source-tpp-v<VERSION>.zip if it exists).")
    ap.add_argument("--out", type=Path, default=None,
                    help="Staging directory (default: dist/release-v<VERSION>/).")
    ap.add_argument("--accept-findings", action="store_true",
                    help="Stage even though the Fortify scan reports issues (or cannot be "
                         "read). Each one must then be explained in the release notes.")
    args = ap.parse_args()

    if not args.bundle.is_file():
        sys.exit(f"ERROR: bundle not found: {args.bundle}")

    with zipfile.ZipFile(args.bundle, "r") as z:
        entries = [n for n in z.namelist() if not n.endswith("/")]
    basenames = [Path(n).name for n in entries]

    # --- resolve version + ATAK display ---
    det_ver, det_atak = detect_from_apk_name(basenames)
    version = args.version or det_ver or read_plugin_version(root)
    if not version:
        sys.exit("ERROR: could not determine version — pass --version X.Y.Z")
    if args.atak_display:
        atak_display = args.atak_display
    elif det_atak:
        atak_display = atak_display_from_version(det_atak)
    else:
        sys.exit("ERROR: could not determine ATAK target — pass --atak-display 5.5+")

    configured_version = read_plugin_version(root)
    if det_ver and version != det_ver:
        sys.exit(f"ERROR: requested version {version} does not match TPP APK {det_ver}")
    if configured_version and version != configured_version:
        sys.exit("ERROR: staged version does not match app/build.gradle "
                 f"({version} != {configured_version})")

    name = repo_name(root)
    out_dir = args.out or (root / "dist" / f"release-v{version}")

    atak_suffix = f"-atak{det_atak}" if det_atak else ""
    src_zip = args.source_zip or (root / "build" / "tpp" / f"{name}-source-tpp-v{version}{atak_suffix}.zip")
    if not src_zip.is_file():
        sys.exit("ERROR: required source archive not found; run "
                 "scripts/build-tpp-source-zip.py or pass --source-zip")
    if out_dir.exists():
        if not out_dir.is_dir() or any(out_dir.iterdir()):
            sys.exit(f"ERROR: staging destination must be an empty directory: "
                     f"{portable_path(out_dir, root)}")

    try:
        source_provenance = read_source_provenance(src_zip)
    except (OSError, ValueError, json.JSONDecodeError, zipfile.BadZipFile) as error:
        sys.exit(f"ERROR: invalid source archive provenance: {error}")
    source_commit = str(source_provenance.get("source_commit", ""))
    if source_provenance.get("plugin_version") != version:
        sys.exit("ERROR: source archive provenance version does not match bundle")
    # The archive must come from the commit being released: HEAD before tagging,
    # or the commit the v<VERSION> tag names once it exists (HEAD may have moved on).
    def rev(ref: str) -> Optional[str]:
        res = subprocess.run(["git", "rev-parse", "--verify", "--quiet", ref], cwd=root,
                             capture_output=True, text=True, check=False)
        return res.stdout.strip() if res.returncode == 0 else None
    if source_commit not in (rev("HEAD"), rev(f"refs/tags/v{version}^{{commit}}")):
        sys.exit("ERROR: source archive provenance commit matches neither HEAD "
                 f"nor tag v{version}")

    print("=== Stage TPP release bundle (docs/release/tpp-runbook.md stage 4) ===")
    print(f"Bundle:       <TPP_BUNDLE> ({args.bundle.stat().st_size:,} bytes)")
    print(f"Repo:         {name}")
    print(f"Version:      {version}{'  (auto)' if not args.version else '  (--version)'}")
    print(f"ATAK display: {atak_display}{'  (auto)' if not args.atak_display else '  (--atak-display)'}")
    print(f"Public name:  {args.public_name}")
    print(f"Staging dir:  {portable_path(out_dir, root)}")
    print()

    fmt = {"ver": version, "name": args.public_name, "atak": atak_display}

    # --- match each essential file to a bundle entry ---
    plan: list[tuple[str, str, str]] = []   # (label, src_entry, dst_basename)
    missing: list[str] = []
    for label, pred, template in ESSENTIAL:
        hit = next((n for n in entries if pred(Path(n).name)), None)
        if hit is None:
            missing.append(label)
            continue
        plan.append((label, hit, template.format(**fmt)))
    for label, pred, template in OPTIONAL:
        hit = next((n for n in entries if pred(Path(n).name)), None)
        if hit is not None:
            plan.append((label, hit, template.format(**fmt)))

    if missing:
        print(f"ERROR: bundle is missing required file(s): {', '.join(missing)}")
        print("Bundle contained:")
        for b in sorted(basenames):
            print(f"  - {b}")
        return 1

    # Verify the APK before creating the durable staging directory. A signer
    # failure must not leave a partial directory that looks release-ready.
    apk_src = next(src for label, src, _ in plan if label == "apk")
    apk_name = next(dst for label, _, dst in plan if label == "apk")
    with tempfile.TemporaryDirectory() as temp:
        apk_preflight = Path(temp) / apk_name
        with zipfile.ZipFile(args.bundle, "r") as archive:
            apk_preflight.write_bytes(archive.read(apk_src))
        apk_sha = sha256_file(apk_preflight)
        signer = verify_signer(apk_preflight)
        manuals = read_manuals(apk_preflight)

    print("--- APK integrity preflight ---")
    print(f"  file:    {apk_name}")
    print(f"  SHA-256: {apk_sha}")
    if signer is None:
        print("  signer:  ✗ could not verify signer with apksigner or keytool")
        print(f"           verify the TPP APK signer before staging {apk_name}")
        return 1
    if signer != EXPECTED_SIGNER_SHA256:
        print(f"  signer:  ✗ UNEXPECTED cert {signer}")
        print(f"           expected {EXPECTED_SIGNER_SHA256}")
        print("           A changed signer forces every end user to uninstall before updating.")
        return 1
    print(f"  signer:  ✓ TAK Untrusted Plugin Release cert ({signer[:16]}…)")
    absent = [m for m in REQUIRED_MANUALS if m not in manuals]
    if absent:
        print(f"  manuals: ✗ missing from the APK: {', '.join(absent)}")
        return 1
    print(f"  manuals: ✓ {', '.join(sorted(Path(m).name for m in manuals))}")
    # A release ships its Fortify report: a new finding is fixed and uploaded again (with a
    # higher takStaticVersion), not published, unless --accept-findings says otherwise.
    findings = fortify_findings(args.bundle)
    if findings is None:
        print("  fortify: ✗ no readable .fpr in the bundle")
        if not args.accept_findings:
            print("           pass --accept-findings to stage without checking the scan")
            return 1
    elif findings:
        print(f"  fortify: ✗ {len(findings)} issue(s):")
        for f in findings:
            print(f"           - {f}")
        if not args.accept_findings:
            print("           fix them and upload again with a higher takStaticVersion, or pass")
            print("           --accept-findings and explain each one in the release notes")
            return 1
    else:
        print("  fortify: ✓ 0 issues")
    print()

    # --- extract + rename the essentials, drop the rest ---
    out_dir.mkdir(parents=True, exist_ok=True)
    print("--- Essential files (extracted + renamed) ---")
    with zipfile.ZipFile(args.bundle, "r") as z:
        for label, src, dst in plan:
            data = z.read(src)
            (out_dir / dst).write_bytes(data)
            print(f"  [keep] {Path(src).name:<48} -> {dst}  ({len(data):,} B)")

    # The manuals as built into the released APK, so the download matches what ATAK holds.
    manual_names = []
    for src in sorted(manuals):
        dst = f"{Path(src).stem}-v{version}.pdf"
        (out_dir / dst).write_bytes(manuals[src])
        manual_names.append(dst)
        print(f"  [keep] {'<APK>/' + src:<48} -> {dst}  ({len(manuals[src]):,} B)")

    kept_srcs = {src for _, src, _ in plan}
    dropped = [Path(n).name for n in entries if n not in kept_srcs]
    print()
    print("--- Non-essential files (dropped — diagnostics only) ---")
    for b in sorted(dropped):
        print(f"  [drop] {b}")

    # --- include Stage-2 source archive if available ---
    src_dst = out_dir / f"source-archive-v{version}.zip"
    print()
    print("--- Source archive (Stage 2) ---")
    shutil.copy2(src_zip, src_dst)
    print(f"  [keep] <SOURCE_ARCHIVE>{'':<32} -> {src_dst.name}")

    provenance_name = f"provenance-v{version}.json"
    provenance_path = out_dir / provenance_name
    public_provenance = {
        "schema_version": 1,
        "plugin_version": version,
        "atak_display": atak_display,
        "source_commit": source_commit,
        "source_archive_sha256": sha256_file(src_dst),
        "apk_sha256": apk_sha,
        "apk_signer_sha256": signer,
    }
    provenance_path.write_text(
        json.dumps(public_provenance, indent=2, sort_keys=True) + "\n",
        encoding="utf-8")
    print(f"  provenance: {provenance_name}")

    # --- ready-to-run gh release create ---
    assets = [dst for _, _, dst in plan] + manual_names + [src_dst.name, provenance_name]
    print()
    print("--- Next: GitHub Release (docs/release/tpp-runbook.md stage 6) ---")
    print(f"  Staged {len(assets)} assets in {out_dir}")
    print("  Add RELEASE_NOTES_v{0}.md, then:".format(version))
    print()
    print(f"  cd {out_dir}")
    print(f"  gh release create v{version} \\")
    print("    --repo <owner>/<repo> \\")
    print(f"    --title \"v{version} — <one-line summary>\" \\")
    print(f"    --notes-file RELEASE_NOTES_v{version}.md \\")
    print("    --verify-tag \\")
    for a in assets:
        print(f"    {a} \\")
    print(f"    # ^ put SHA-256 {apk_sha[:16]}… in the release-notes table")
    return 0


if __name__ == "__main__":
    try:
        sys.exit(main())
    except KeyboardInterrupt:
        print("\nAborted.")
        sys.exit(130)
