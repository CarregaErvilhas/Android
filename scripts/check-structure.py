#!/usr/bin/env python3
"""Static checks for the Android monorepo that need no JDK.

Checks module wiring, Kotlin file hygiene (package matches path, balanced delimiters,
core/* stays plain Kotlin with no android.* imports, no AGPL code from ohmigo-mcp),
Voltaria seeds, and the per-app privacy manifest rules.
"""
from __future__ import annotations

import gzip
import json
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
MODULES = [
    ":core:common", ":core:voltaria", ":core:network", ":core:pricing", ":core:oop",
    ":ui-kit", ":apps:carro", ":apps:cabosolto", ":apps:renovaveis",
]
PLAIN_KOTLIN = ["core/common", "core/voltaria", "core/network", "core/pricing", "core/oop"]
APPS = {"carro": "com.ocarroeletrico.app", "cabosolto": "com.ocarroeletrico.cabosolto", "renovaveis": "net.renovaveis.app"}

errors: list[str] = []
notes: list[str] = []


def fail(message: str):
    errors.append(message)


def strip_kotlin(source: str) -> str:
    """Remove comments, strings and char literals, keeping structure for a delimiter check.

    Handles Kotlin templates (nested strings inside ${...}) and backtick identifiers, which may
    contain apostrophes and quotes.
    """
    out: list[str] = []
    i, n = 0, len(source)

    def skip_block_comment(i: int) -> int:
        depth = 1
        i += 2
        while i < n and depth:
            if source.startswith("/*", i):
                depth += 1
                i += 2
            elif source.startswith("*/", i):
                depth -= 1
                i += 2
            else:
                i += 1
        return i

    def skip_char(i: int) -> int:
        i += 1
        while i < n and source[i] != "'":
            i += 2 if source[i] == "\\" else 1
        return i + 1

    def skip_template(i: int) -> int:
        """i is just after `${`; returns the index after its matching `}`."""
        depth = 1
        while i < n and depth:
            c = source[i]
            if c == "/" and i + 1 < n and source[i + 1] == "/":
                j = source.find("\n", i)
                i = n if j < 0 else j
            elif c == "/" and i + 1 < n and source[i + 1] == "*":
                i = skip_block_comment(i)
            elif source.startswith('"""', i) or c == '"':
                i = skip_string(i)
            elif c == "'":
                i = skip_char(i)
            elif c == "`":
                j = source.find("`", i + 1)
                i = n if j < 0 else j + 1
            elif c == "{":
                depth += 1
                i += 1
            elif c == "}":
                depth -= 1
                i += 1
            else:
                i += 1
        return i

    def skip_string(i: int) -> int:
        """i is at the opening quote of a normal or raw string; returns the index after it."""
        if source.startswith('"""', i):
            i += 3
            while i < n:
                if source.startswith("${", i):
                    i = skip_template(i + 2)
                elif source.startswith('"""', i):
                    return i + 3
                else:
                    i += 1
            return n
        i += 1
        while i < n:
            c = source[i]
            if c == "\\":
                i += 2
            elif c == "$" and i + 1 < n and source[i + 1] == "{":
                i = skip_template(i + 2)
            elif c == '"':
                return i + 1
            else:
                i += 1
        return n

    while i < n:
        c = source[i]
        if c == "/" and i + 1 < n and source[i + 1] == "/":
            j = source.find("\n", i)
            i = n if j < 0 else j
        elif c == "/" and i + 1 < n and source[i + 1] == "*":
            i = skip_block_comment(i)
        elif c == "`":
            j = source.find("`", i + 1)
            i = n if j < 0 else j + 1
            out.append(" ")
        elif source.startswith('"""', i) or c == '"':
            i = skip_string(i)
            out.append('""')
        elif c == "'":
            i = skip_char(i)
            out.append("''")
        else:
            out.append(c)
            i += 1
    return "".join(out)


def check_settings():
    settings = (ROOT / "settings.gradle.kts").read_text(encoding="utf-8")
    for module in MODULES:
        if f'"{module}"' not in settings:
            fail(f"settings.gradle.kts does not include {module}")
        path = ROOT.joinpath(*module.strip(":").split(":"))
        if not (path / "build.gradle.kts").is_file():
            fail(f"missing build.gradle.kts for {module}")
    for required in ["gradlew", "gradle/wrapper/gradle-wrapper.jar", "gradle/wrapper/gradle-wrapper.properties",
                     "gradle/libs.versions.toml", "LICENSE", "DCO", "CONTRIBUTING.md", "AGENTS.md", "README.md",
                     ".github/workflows/android.yml", ".github/workflows/dco.yml", "brand/group.json"]:
        if not (ROOT / required).is_file():
            fail(f"missing {required}")


def check_kotlin():
    kotlin_files = sorted(ROOT.rglob("*.kt"))
    if not kotlin_files:
        fail("no Kotlin files found")
    for path in kotlin_files:
        rel = path.relative_to(ROOT)
        source = path.read_text(encoding="utf-8")
        stripped = strip_kotlin(source)
        stack, pairs, ok = [], {")": "(", "]": "[", "}": "{"}, True
        for ch in stripped:
            if ch in "([{":
                stack.append(ch)
            elif ch in ")]}":
                if not stack or stack[-1] != pairs[ch]:
                    ok = False
                    break
                stack.pop()
        if not ok or stack:
            fail(f"{rel}: unbalanced brackets")
        pkg = re.search(r"^package ([\w.]+)", source, re.M)
        if not pkg:
            fail(f"{rel}: missing package declaration")
            continue
        top = rel.parts[0]
        if top == "core":
            expected = f"com.ocarroeletrico.core.{rel.parts[1]}"
            if not pkg.group(1).startswith(expected):
                fail(f"{rel}: package {pkg.group(1)} should start with {expected}")
            if re.search(r"^import android\.", source, re.M):
                fail(f"{rel}: core/* must be plain Kotlin, found an android.* import")
            if re.search(r"SPDX-License-Identifier:\s*AGPL", source):
                fail(f"{rel}: AGPL header in the MIT repository")
        if top == "ui-kit" and pkg.group(1) != "com.ocarroeletrico.uikit":
            fail(f"{rel}: package {pkg.group(1)} should be com.ocarroeletrico.uikit")
        if top == "apps":
            app = rel.parts[1]
            if app in APPS and pkg.group(1) != APPS[app] and not pkg.group(1).startswith(APPS[app] + "."):
                fail(f"{rel}: package {pkg.group(1)} should start with {APPS[app]}")
        if "ohmigo-mcp" in source and re.search(r"AGPL", source):
            fail(f"{rel}: mentions ohmigo-mcp AGPL code")


def check_seeds():
    expected = {"carro": 17, "renovaveis": 25}
    for app, count in expected.items():
        path = ROOT / "apps" / app / "src" / "main" / "assets" / "voltaria-bundle-v1.json.gz"
        if not path.is_file():
            fail(f"missing seed {path.relative_to(ROOT)}")
            continue
        try:
            bundle = json.loads(gzip.decompress(path.read_bytes()))
        except Exception as exc:  # noqa: BLE001
            fail(f"{path.relative_to(ROOT)}: unreadable ({exc})")
            continue
        if bundle.get("schema") != 1:
            fail(f"{path.relative_to(ROOT)}: schema is not 1")
        if len(bundle.get("skills", [])) != count:
            fail(f"{path.relative_to(ROOT)}: {len(bundle.get('skills', []))} guides, expected {count}")
        if app == "renovaveis" and "vehicles" in bundle:
            fail("renovaveis seed must not carry the vehicle catalogue")
        if app == "carro" and "vehicles" not in bundle:
            fail("carro seed must carry the vehicle catalogue")
        notes.append(f"seed {app}: {len(bundle.get('skills', []))} guides")


def manifest_for(app: str) -> str:
    path = ROOT / "apps" / app / "src" / "main" / "AndroidManifest.xml"
    if not path.is_file():
        fail(f"missing AndroidManifest.xml for {app}")
        return ""
    return path.read_text(encoding="utf-8")


def check_apps():
    for app, package in APPS.items():
        manifest = manifest_for(app)
        if not manifest:
            continue
        if 'android:allowBackup="false"' not in manifest:
            fail(f"{app}: manifest must set allowBackup=false")
        if 'android:dataExtractionRules="@xml/data_extraction_rules"' not in manifest:
            fail(f"{app}: manifest must set dataExtractionRules")
        rules = ROOT / "apps" / app / "src" / "main" / "res" / "xml" / "data_extraction_rules.xml"
        if not rules.is_file():
            fail(f"{app}: missing res/xml/data_extraction_rules.xml")
        else:
            try:
                rules_root = ET.parse(rules).getroot()
            except ET.ParseError as exc:
                fail(f"{app}: data_extraction_rules.xml is not valid XML ({exc})")
                rules_root = None
            if rules_root is not None:
                domains = {"root", "file", "database", "sharedpref", "external"}
                for section in ("cloud-backup", "device-transfer"):
                    node = rules_root.find(section)
                    if node is None:
                        fail(f"{app}: data_extraction_rules.xml has no <{section}>")
                        continue
                    excluded = {e.get("domain") for e in node.findall("exclude") if e.get("path") in (".", "./")}
                    missing = sorted(domains - excluded)
                    if missing:
                        fail(f"{app}: <{section}> must exclude every data domain (missing: {', '.join(missing)})")
        gradle = (ROOT / "apps" / app / "build.gradle.kts").read_text(encoding="utf-8")
        if f'namespace = "{package}"' not in gradle:
            fail(f"{app}: namespace should be {package}")
        if "ACCESS_BACKGROUND_LOCATION" in manifest or "FOREGROUND_SERVICE_LOCATION" in manifest:
            fail(f"{app}: must not request background location or a location foreground service")
        if app == "carro" and "ACCESS_FINE_LOCATION" not in manifest:
            fail("carro: foreground location is requested only on demand (coarse and fine)")
        if app == "renovaveis":
            if "ACCESS_COARSE_LOCATION" in manifest or "ACCESS_FINE_LOCATION" in manifest or "ACCESS_LOCATION" in manifest:
                fail("renovaveis: must not request any location permission")
            if "location" in manifest.lower():
                fail("renovaveis: manifest must not mention location")
            gradle = (ROOT / "apps" / app / "build.gradle.kts").read_text(encoding="utf-8")
            for forbidden in ["litert", ":core:oop", ":core:network", ":core:pricing"]:
                if forbidden in gradle:
                    fail(f"renovaveis: must not depend on {forbidden}")
            if ":ui-kit" not in gradle:
                fail("renovaveis: should depend on :ui-kit")
        if app == "carro":
            gradle = (ROOT / "apps" / app / "build.gradle.kts").read_text(encoding="utf-8")
            if "litert" not in gradle:
                fail("carro: LiteRT is needed only for olh'o'posto photo checks")
            if ":core:oop" not in gradle or ":core:network" not in gradle or ":core:pricing" not in gradle:
                fail("carro: must depend on core:oop, core:network and core:pricing")
        # Languages: en-GB default in values/, pt-PT in values-pt/, locales_config.
        res = ROOT / "apps" / app / "src" / "main" / "res"
        for folder in ["values", "values-pt"]:
            if not (res / folder / "strings.xml").is_file():
                fail(f"{app}: missing res/{folder}/strings.xml")
        if not (res / "xml" / "locales_config.xml").is_file():
            fail(f"{app}: missing res/xml/locales_config.xml")
        else:
            locales = (res / "xml" / "locales_config.xml").read_text(encoding="utf-8")
            if "pt-PT" not in locales or "en-GB" not in locales:
                fail(f"{app}: locales_config.xml must list pt-PT and en-GB")
        # No Google Play Services anywhere.
        gradle = (ROOT / "apps" / app / "build.gradle.kts").read_text(encoding="utf-8")
        if "gms" in gradle or "play-services" in gradle:
            fail(f"{app}: must not depend on Google Play Services")


def check_ui_kit():
    kit = ROOT / "ui-kit"
    if not kit.is_dir():
        fail("missing ui-kit module")
        return
    kit_gradle = (kit / "build.gradle.kts").read_text(encoding="utf-8")
    for forbidden in [":core:pricing", ":core:network", ":core:oop"]:
        if forbidden in kit_gradle:
            fail(f"ui-kit: must not depend on {forbidden} (leaks transitively to renovaveis/cabosolto)")
    kit_manifest = (kit / "src" / "main" / "AndroidManifest.xml").read_text(encoding="utf-8")
    if "InstallReceiver" in kit_manifest:
        fail("ui-kit: InstallReceiver must be declared only in apps that use DirectUpdater, not merged into every APK")
    mascots = ROOT / "brand" / "grupo"
    if mascots.is_dir():
        for svg in sorted(mascots.glob("*.svg")):
            target = kit / "src" / "main" / "res" / "drawable" / f"mascot_{svg.stem}.xml"
            if not target.is_file():
                fail(f"ui-kit: missing vector mascot {target.relative_to(ROOT)} for brand/grupo/{svg.name}")
        # The 9 mascots (pano is the Panoramax logo, not one of ours).
        mascot_enum = (kit / "src" / "main" / "kotlin" / "com" / "ocarroeletrico" / "uikit" / "Mascots.kt").read_text(encoding="utf-8")
        for name in ["Carro", "Ohmigo", "Voltaria", "Nap", "Oop", "Renovaveis", "Cabosolto", "Ceme", "Ampere"]:
            if f"    {name}(" not in mascot_enum:
                fail(f"ui-kit: Mascot enum is missing {name}")
        if "Pano(" in mascot_enum:
            fail("ui-kit: Panoramax logo must not be a group mascot")
        if "val Small: Dp = 56.dp" not in mascot_enum or "val Large: Dp = 76.dp" not in mascot_enum:
            fail("ui-kit: mascots must be 56–76 dp")
        if "requiredSize" not in mascot_enum:
            fail("ui-kit: mascots must use requiredSize so they never shrink")


def check_docs():
    readme = (ROOT / "README.md").read_text(encoding="utf-8")
    for app in ["com.ocarroeletrico.app", "com.ocarroeletrico.cabosolto", "net.renovaveis.app"]:
        if app not in readme:
            fail(f"README.md does not mention {app}")


def main() -> int:
    check_settings()
    check_kotlin()
    check_seeds()
    check_apps()
    check_ui_kit()
    check_docs()
    for note in notes:
        print(f"note: {note}")
    if errors:
        print(f"\n{len(errors)} problem(s):", file=sys.stderr)
        for e in errors:
            print(f"  - {e}", file=sys.stderr)
        return 1
    print("structure ok")
    return 0


if __name__ == "__main__":
    sys.exit(main())
