#!/usr/bin/env python3
"""Validate the component manifest, build pins and generated APK assets."""
from __future__ import annotations

import argparse
import hashlib
import json
import re
import sys
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
MANIFEST = ROOT / "app" / "bundled-components.json"
ENV_FILE = ROOT / "scripts" / "components.env"

SPECS = (
    ("FEX_VERSION", "fexcore-{value}.wcp", "scripts/build-fex-windows.sh"),
    ("DXVK_VERSION", "dxvk-{value}.wcp", "scripts/build-dxvk.sh"),
    ("VKD3D_VERSION", "vkd3d-{value}.wcp", "scripts/build-dxvk.sh"),
    ("BOX64_VERSION", "box64-{value}.wcp", "scripts/build-box64-wow64.sh"),
    ("PULSE_VERSION", "PulseAudio-{value}.wcp", "scripts/build-audio.sh"),
    ("ALSA_VERSION", "ALSA-{value}.wcp", "scripts/build-audio.sh"),
    ("MESAZ_VERSION", "Mesa-Zink-{value}.wcp", "scripts/build-mesa-zink.sh"),
    ("MANGOHUD_VERSION", "MangoHud-{value}.wcp", "scripts/build-mangohud.sh"),
)
GENERATED_PINS = ("BOX64_VERSION", "MESAZ_VERSION", "MANGOHUD_VERSION")


def load_env() -> dict[str, str]:
    values: dict[str, str] = {}
    for line in ENV_FILE.read_text(encoding="utf-8").splitlines():
        match = re.match(r"^\s*([A-Z][A-Z0-9_]*)=(.*)$", line)
        if match:
            values[match.group(1)] = match.group(2).strip().strip("\"'")
    return values


def load_manifest() -> dict:
    data = json.loads(MANIFEST.read_text(encoding="utf-8"))
    if not isinstance(data.get("components"), list):
        raise ValueError("manifest must contain a components array")
    return data


def digest(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            h.update(block)
    return h.hexdigest()


def validate() -> None:
    env = load_env()
    components = load_manifest()["components"]
    by_name: dict[str, dict] = {}

    for component in components:
        name = component.get("file")
        if not isinstance(name, str) or not name:
            raise ValueError(f"invalid component filename: {component!r}")
        if name in by_name:
            raise ValueError(f"duplicate component in manifest: {name}")
        by_name[name] = component

        sha = component.get("sha256", "")
        if not re.fullmatch(r"[0-9a-f]{64}", sha):
            raise ValueError(f"{name}: sha256 must be 64 lowercase hex characters")

        has_url = bool(component.get("url"))
        has_build = bool(component.get("build"))
        if has_url == has_build:
            raise ValueError(f"{name}: define exactly one of url or build")
        if has_url and not component["url"].startswith("https://"):
            raise ValueError(f"{name}: component URL must use HTTPS")
        if has_build and not (ROOT / component["build"]).is_file():
            raise ValueError(f"{name}: build script does not exist: {component['build']}")

    expected_names: set[str] = set()
    for key, pattern, build_script in SPECS:
        value = env.get(key)
        if not value:
            raise ValueError(f"scripts/components.env is missing {key}")
        name = pattern.format(value=value)
        expected_names.add(name)
        component = by_name.get(name)
        if component is None:
            raise ValueError(f"manifest is missing {name} (from {key})")
        if component.get("build") != build_script:
            raise ValueError(
                f"{name}: expected build={build_script!r}, got {component.get('build')!r}"
            )

    actual_built = {name for name, item in by_name.items() if item.get("build")}
    if actual_built != expected_names:
        extra = sorted(actual_built - expected_names)
        missing = sorted(expected_names - actual_built)
        raise ValueError(f"build manifest mismatch; extra={extra}, missing={missing}")

    catalog_source = ROOT / "app" / "src" / "main" / "java" / "dev" / "zenithblue" / "panvklauncher" / "Contents.kt"
    catalog_text = catalog_source.read_text(encoding="utf-8")
    catalog_assets = set(re.findall(r'\basset\s*=\s*"components/([^"]+)"', catalog_text))
    manifest_assets = set(by_name)
    if catalog_assets != manifest_assets:
        missing = sorted(manifest_assets - catalog_assets)
        stale = sorted(catalog_assets - manifest_assets)
        raise ValueError(f"ContentManager.CATALOG vs bundled-components.json mismatch; missing={missing}, stale={stale}")

    url_components = [item for item in components if item.get("url")]
    if not url_components:
        raise ValueError("manifest has no downloadable components")

    driver_manifest_path = ROOT / "app" / "src" / "main" / "assets" / "bundled-driver.json"
    driver = json.loads(driver_manifest_path.read_text(encoding="utf-8"))
    release = driver.get("release", {})
    for key in ("repo", "tag", "asset", "url", "sha256", "size"):
        if not release.get(key):
            raise ValueError(f"bundled-driver.json release.{key} is missing")
    if release.get("published") is not True:
        raise ValueError("bundled-driver.json release must be published for CI builds")
    if not re.fullmatch(r"[0-9a-f]{64}", release["sha256"]):
        raise ValueError("bundled-driver.json release.sha256 must be 64 lowercase hex characters")
    if not isinstance(release["size"], int) or release["size"] <= 0:
        raise ValueError("bundled-driver.json release.size must be a positive integer")
    expected_driver_url = (
        f"https://github.com/{release['repo']}/releases/download/{release['tag']}/{release['asset']}"
    )
    if release["url"] != expected_driver_url:
        raise ValueError("bundled-driver.json release.url must match its repo/tag/asset fields")
    print(f"OK manifest: {len(components)} unique components ({len(url_components)} downloaded, {len(actual_built)} built)")
    print("OK component filenames match scripts/components.env")


def components_for_script(script: str) -> list[dict]:
    components = [c for c in load_manifest()["components"] if c.get("build") == script]
    if not components:
        raise ValueError(f"manifest has no components produced by {script}")
    return components


def check_build(script: str, output_dir: Path) -> bool:
    components = components_for_script(script)
    failures = []
    for component in components:
        path = output_dir / component["file"]
        if not path.is_file():
            failures.append(f"{component['file']}: missing")
            continue
        actual = digest(path)
        if actual != component["sha256"]:
            failures.append(f"{component['file']}: sha256 {actual} != {component['sha256']}")
    if failures:
        for failure in failures:
            print(failure, file=sys.stderr)
        return False
    print(f"OK cached outputs for {script}")
    return True


def pin_generated(output_dir: Path) -> None:
    env = load_env()
    manifest = load_manifest()
    by_name = {c["file"]: c for c in manifest["components"]}
    prefixes = {"BOX64_VERSION": "box64", "MESAZ_VERSION": "Mesa-Zink", "MANGOHUD_VERSION": "MangoHud"}
    for key in GENERATED_PINS:
        value = env.get(key)
        if not value:
            raise ValueError(f"scripts/components.env is missing {key}")
        name = f"{prefixes[key]}-{value}.wcp"
        component = by_name.get(name)
        if component is None:
            raise ValueError(f"manifest is missing generated component {name}")
        path = output_dir / name
        if not path.is_file():
            raise FileNotFoundError(f"generated component is missing: {path}")
        component["sha256"] = digest(path)
        print(f"Pinned generated {name}: {component['sha256']}")
    MANIFEST.write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")


def verify(output_dir: Path, wow64_dll: Path) -> None:
    failures = []
    for component in load_manifest()["components"]:
        path = output_dir / component["file"]
        actual = digest(path) if path.is_file() else "missing"
        if actual != component["sha256"]:
            failures.append(f"{component['file']}: {actual} != {component['sha256']}")
        else:
            print(f"OK {component['file']}")
    if not wow64_dll.is_file():
        failures.append(f"missing Box64 DLL: {wow64_dll}")
    else:
        print(f"OK {wow64_dll}")
    if failures:
        raise ValueError("component verification failed:\n  " + "\n  ".join(failures))


def verify_apk(apk_path: Path) -> None:
    expected = [f"assets/components/{c['file']}" for c in load_manifest()["components"]]
    expected.extend((
        "assets/deps/wow64/wowbox64.dll",
        "assets/builtin/SquidRoom.bin",
        "assets/bundled-driver.json",
        "lib/arm64-v8a/libvulkan_panfrost.so",
    ))
    with zipfile.ZipFile(apk_path) as apk:
        if bad := apk.testzip():
            raise ValueError(f"APK contains a corrupt ZIP member: {bad}")
        names = set(apk.namelist())
    missing = [name for name in expected if name not in names]
    if missing:
        raise ValueError("APK is missing required assets:\n  " + "\n  ".join(missing))
    print(f"OK APK contains all {len(expected)} required bundled assets")


def main() -> int:
    parser = argparse.ArgumentParser()
    sub = parser.add_subparsers(dest="command", required=True)
    sub.add_parser("validate")
    check = sub.add_parser("check-build")
    check.add_argument("script")
    check.add_argument("output_dir", type=Path)
    pin = sub.add_parser("pin-generated")
    pin.add_argument("output_dir", type=Path)
    verify_parser = sub.add_parser("verify")
    verify_parser.add_argument("output_dir", type=Path)
    verify_parser.add_argument("--wow64-dll", type=Path, required=True)
    apk = sub.add_parser("verify-apk")
    apk.add_argument("apk", type=Path)
    args = parser.parse_args()

    try:
        if args.command == "validate":
            validate()
        elif args.command == "check-build":
            return 0 if check_build(args.script, args.output_dir) else 1
        elif args.command == "pin-generated":
            pin_generated(args.output_dir)
        elif args.command == "verify":
            verify(args.output_dir, args.wow64_dll)
        elif args.command == "verify-apk":
            verify_apk(args.apk)
        return 0
    except (OSError, ValueError, KeyError, json.JSONDecodeError) as exc:
        print(f"ERROR: {exc}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
