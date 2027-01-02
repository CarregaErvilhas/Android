#!/usr/bin/env python3
"""Build voltaria-bundle-v1.json.gz for the Android apps from a Voltaria checkout.

Standard library only. Deterministic: same Voltaria commit, same bytes.

Usage:
  python3 scripts/build-voltaria-bundle.py            # write both seeds into the app assets
  python3 scripts/build-voltaria-bundle.py --check    # fail if a committed seed is stale
  python3 scripts/build-voltaria-bundle.py --voltaria ../voltaria --only carro
"""
from __future__ import annotations

import argparse
import ast
import gzip
import hashlib
import io
import json
import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SCHEMA = 1
FILENAME = "voltaria-bundle-v1.json.gz"
MAX_GZIP_BYTES = 2 * 1024 * 1024
MAX_RAW_BYTES = 16 * 1024 * 1024

# Where each app's seed lives, relative to the repo root.
OUTPUTS = {
    "carro": ROOT / "apps" / "carro" / "src" / "main" / "assets" / FILENAME,
    "renovaveis": ROOT / "apps" / "renovaveis" / "src" / "main" / "assets" / FILENAME,
}

# The driver app: the 12 guides of OCarroEletrico/scripts/oce.py GROUPS, plus the EV
# catalogue, plus the four "Sol e Tarifa em Casa" bridge guides from Renováveis.
CARRO_GROUPS = [
    ("casa", ["carregar-em-casa", "instalacao-eletrica", "sub-cpe"]),
    ("rua", ["carregamento-publico"]),
    ("carro", ["baterias", "autonomia"]),
    ("dinheiro", ["incentivos", "empresas-e-frotas"]),
    ("pro", ["afir", "afir-nap", "tarifas-de-acesso", "tecnologia-de-carregamento"]),
]
CARRO_EXTRA_GROUPS = [
    ("carro", ["catalogo-ev"]),
    ("ponte", ["paineis-solares", "instalar-paineis", "bateria-em-casa", "tarifas-de-eletricidade"]),
]

# The home-energy app: every guide of Renovaveis/scripts/core.py GROUPS.
RENOVAVEIS_GROUPS = [
    ("casa", ["paineis-solares", "instalar-paineis", "licenciamento-de-paineis", "bateria-em-casa", "eolica-em-casa"]),
    ("calor", ["aquecer-a-casa", "bombas-de-calor", "piso-radiante"]),
    ("tarifas", ["incentivos", "tarifas-de-eletricidade", "tarifas-de-gas"]),
    ("partilha", ["autoconsumo-coletivo", "garantias-de-origem"]),
    ("agua", ["mini-hidrica", "geotermia", "bombagem-hidroeletrica"]),
    ("baterias", ["seguranca-de-baterias", "licenciamento-de-baterias", "bateria-na-empresa", "bateria-em-postos", "bateria-na-rede"]),
    ("centrais", ["centrais-solares", "parques-eolicos", "licenciamento-de-renovaveis", "metas-de-renovaveis"]),
]


def merge_groups(*lists):
    """Merge group lists by id, keeping first-seen order and dropping duplicates."""
    order, out = [], {}
    for groups in lists:
        for gid, slugs in groups:
            if gid not in out:
                order.append(gid)
                out[gid] = []
            for slug in slugs:
                if slug not in out[gid]:
                    out[gid].append(slug)
    return [(gid, out[gid]) for gid in order]


def app_groups(app):
    if app == "carro":
        return merge_groups(CARRO_GROUPS, CARRO_EXTRA_GROUPS)
    return merge_groups(RENOVAVEIS_GROUPS)


def parse_groups_from_source(path: Path, name: str):
    """Read GROUPS = [(id, [slug, ...]), ...] from a site script without importing it."""
    try:
        tree = ast.parse(path.read_text(encoding="utf-8"))
    except (OSError, SyntaxError) as exc:
        raise SystemExit(f"cannot read {path}: {exc}")
    for node in tree.body:
        if isinstance(node, ast.Assign) and any(isinstance(t, ast.Name) and t.id == name for t in node.targets):
            value = ast.literal_eval(node.value)
            return [(gid, list(slugs)) for gid, slugs in value]
    raise SystemExit(f"GROUPS not found in {path}")


def verify_selections(voltaria: Path):
    """If the sibling site checkouts are next to Voltaria, check our lists still match theirs."""
    siblings = {
        "carro": voltaria.parent / "OCarroEletrico" / "scripts" / "oce.py",
        "renovaveis": voltaria.parent / "Renovaveis" / "scripts" / "core.py",
    }
    for app, path in siblings.items():
        if not path.exists():
            continue
        source = merge_groups(parse_groups_from_source(path, "GROUPS"))
        ours = merge_groups(CARRO_GROUPS if app == "carro" else RENOVAVEIS_GROUPS)
        if source != ours:
            raise SystemExit(f"{app}: GROUPS in {path} differ from the selection in this script")


def frontmatter(text: str):
    if not text.startswith("---\n"):
        raise ValueError("frontmatter must start on line 1")
    end = text.find("\n---\n", 4)
    if end < 0:
        raise ValueError("frontmatter has no closing ---")
    fields = {}
    for line in text[4:end].split("\n"):
        if not line.strip():
            continue
        key, sep, value = line.partition(":")
        if not sep:
            raise ValueError(f"bad frontmatter line: {line!r}")
        value = value.strip()
        if value.startswith('"') and value.endswith('"') and len(value) >= 2:
            value = value[1:-1].replace('\\"', '"')
        fields[key.strip()] = value
    body = text[end + 5:]
    return fields, body


def check_within(path: Path, root: Path):
    """Refuse symlinks pointing outside the Voltaria checkout."""
    resolved_root = root.resolve()
    resolved = path.resolve()
    try:
        resolved.relative_to(resolved_root)
    except ValueError as exc:
        raise SystemExit(f"path escapes Voltaria tree: {path} -> {resolved}") from exc
    return resolved


def skill_files(name: str, skill_dir: Path, voltaria: Path):
    """Extra markdown beside SKILL.md (catalogo-ev has index.md and marcas/*.md)."""
    extras = []
    for path in sorted(skill_dir.rglob("*.md")):
        if path.name == "SKILL.md":
            continue
        check_within(path, voltaria)
        rel = path.relative_to(skill_dir).as_posix()
        extras.append({"path": rel, "text": path.read_text(encoding="utf-8")})
    return extras


def read_skills(voltaria: Path, groups):
    paths = {}
    for p in sorted((voltaria / "skills").glob("**/SKILL.md")):
        check_within(p, voltaria)
        name = p.parent.name
        if name in paths:
            raise SystemExit(f"two skills named {name!r} in Voltaria")
        paths[name] = p
    skills = []
    for gid, slugs in groups:
        for slug in slugs:
            path = paths.get(slug)
            if path is None:
                raise SystemExit(f"skill {slug!r} is not in {voltaria / 'skills'}")
            raw = path.read_text(encoding="utf-8")
            fields, body = frontmatter(raw)
            title = next((line[2:].strip() for line in body.split("\n") if line.startswith("# ")), slug)
            area = path.parent.parent.name if path.parent.parent.name != "skills" else ""
            entry = {
                "name": fields.get("name", slug),
                "slug": slug,
                "group": gid,
                "area": area,
                "title": title,
                "description": fields.get("description", ""),
                "body": body.strip() + "\n",
                "sha256": hashlib.sha256(raw.encode("utf-8")).hexdigest(),
            }
            extras = skill_files(slug, path.parent, voltaria)
            if extras:
                entry["files"] = extras
            skills.append(entry)
    return skills


def read_incentives(voltaria: Path):
    inc_path = check_within(voltaria / "knowledge" / "incentives.json", voltaria)
    data = json.loads(inc_path.read_text(encoding="utf-8"))
    if "entries" not in data or not isinstance(data["entries"], list) or not data["entries"]:
        raise SystemExit("incentives.json has no entries")
    return {"schema": data.get("schema", 1), "entries": data["entries"]}


def read_vehicles(voltaria: Path):
    root = check_within(voltaria / "knowledge" / "vehicles", voltaria)
    fields = json.loads(check_within(root / "fields.json", voltaria).read_text(encoding="utf-8"))
    models = []
    for path in sorted(root.glob("*/*.json")):
        check_within(path, voltaria)
        data = json.loads(path.read_text(encoding="utf-8"))
        if "brand" not in data or "model" not in data or "versions" not in data:
            raise SystemExit(f"unexpected vehicle file {path}")
        models.append(data)
    return {"fields": fields, "models": models}


def git_info(voltaria: Path, allow_dirty: bool = False):
    def run(*args):
        try:
            return subprocess.run(["git", "-C", str(voltaria), *args], check=True, capture_output=True, text=True).stdout.strip()
        except (OSError, subprocess.CalledProcessError):
            return ""
    toplevel = run("rev-parse", "--show-toplevel")
    if toplevel and Path(toplevel).resolve() != voltaria.resolve():
        raise SystemExit(f"{voltaria} is not a git repository root (git resolved parent {toplevel})")
    if toplevel and not allow_dirty:
        status = run("status", "--porcelain")
        if status:
            raise SystemExit(f"Voltaria checkout at {voltaria} has uncommitted changes (pass --allow-dirty to override)")
    return {"commit": run("rev-parse", "HEAD"), "date": run("log", "-1", "--format=%cs")}


def build_bundle(voltaria: Path, app: str, allow_dirty: bool = False):
    groups = app_groups(app)
    source = git_info(voltaria, allow_dirty=allow_dirty)
    bundle = {
        "schema": SCHEMA,
        "app": app,
        "source": source,
        "groups": [{"id": gid, "skills": slugs} for gid, slugs in groups],
        "skills": read_skills(voltaria, groups),
        "incentives": read_incentives(voltaria),
    }
    if app == "carro":
        bundle["vehicles"] = read_vehicles(voltaria)
    return bundle


def encode(bundle):
    raw = json.dumps(bundle, ensure_ascii=False, sort_keys=True, separators=(",", ":"), allow_nan=False).encode("utf-8")
    if len(raw) > MAX_RAW_BYTES:
        raise SystemExit(f"bundle raw size {len(raw)} exceeds {MAX_RAW_BYTES} bytes")
    buf = io.BytesIO()
    with gzip.GzipFile(filename="", mode="wb", compresslevel=9, fileobj=buf, mtime=0) as gz:
        gz.write(raw)
    gz_bytes = buf.getvalue()
    if len(gz_bytes) > MAX_GZIP_BYTES:
        raise SystemExit(f"bundle gzip size {len(gz_bytes)} exceeds {MAX_GZIP_BYTES} bytes")
    return gz_bytes, len(raw)


def find_voltaria(explicit):
    if explicit:
        return Path(explicit).resolve()
    # Prefer the pinned voltaria/ submodule in this repository over any sibling checkout.
    candidates = [
        ROOT / "voltaria",
        ROOT.parent / "voltaria",
        ROOT.parent.parent / "voltaria",
        ROOT.parent.parent.parent / "_OCE" / "voltaria",
    ]
    for c in candidates:
        if (c / "skills").is_dir():
            return c.resolve()
    raise SystemExit("Voltaria not found: pass --voltaria PATH")


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--voltaria", help="path to a Voltaria checkout")
    ap.add_argument("--only", choices=sorted(OUTPUTS), help="build one app's seed")
    ap.add_argument("--check", action="store_true", help="fail if a committed seed differs")
    ap.add_argument("--allow-dirty", action="store_true", help="allow building from a Voltaria checkout with uncommitted edits")
    args = ap.parse_args(argv)

    voltaria = find_voltaria(args.voltaria)
    if not args.voltaria and (voltaria.parent / "OCarroEletrico").is_dir():
        verify_selections(voltaria)
    apps = [args.only] if args.only else ["carro", "renovaveis"]
    stale = False
    for app in apps:
        bundle = build_bundle(voltaria, app, allow_dirty=args.allow_dirty)
        data, raw_len = encode(bundle)
        out = OUTPUTS[app]
        if args.check:
            if not out.exists():
                print(f"missing: {out.relative_to(ROOT)}", file=sys.stderr)
                stale = True
                continue
            committed = gzip.decompress(out.read_bytes())
            fresh = gzip.decompress(data)
            if committed != fresh:
                print(f"stale: {out.relative_to(ROOT)} (run scripts/build-voltaria-bundle.py)", file=sys.stderr)
                stale = True
            else:
                print(f"ok: {out.relative_to(ROOT)} ({len(bundle['skills'])} guides, {len(data) // 1024} KiB gz)")
        else:
            out.parent.mkdir(parents=True, exist_ok=True)
            out.write_bytes(data)
            print(f"wrote {out.relative_to(ROOT)}: {len(bundle['skills'])} guides, {raw_len // 1024} KiB raw, {len(data) // 1024} KiB gz")
    if stale:
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
