#!/usr/bin/env python3
"""Derive CI, release and documentation plans from the canonical target registry."""
from __future__ import annotations

import argparse
from collections import defaultdict
from dataclasses import dataclass
import json
import os
from pathlib import Path
import re
import sys

from source_config import ROOT, TARGETS_PROPERTIES, read_properties

TARGET_RE = re.compile(r"([0-9]+(?:\.[0-9]+)+)-(forge|neoforge|fabric)")
STATUSES = {"primary", "supported", "experimental"}
PRIORITIES = {"Core", "High", "Medium", "Low"}
LOADERS = ("forge", "neoforge", "fabric")
README_START = "<!-- BCCE TARGETS BEGIN -->"
README_END = "<!-- BCCE TARGETS END -->"


@dataclass(frozen=True)
class Target:
    id: str
    minecraft: str
    loader: str
    generation: str
    java: str
    status: str
    priority: str
    profiles: tuple[str, ...]


def parse_targets(props: dict[str, str], generations: set[str] | None = None) -> tuple[Target, ...]:
    ids = [part.strip() for part in props.get("targets", "").split(",")]
    if not ids or not all(TARGET_RE.fullmatch(target) for target in ids) or len(ids) != len(set(ids)):
        raise ValueError("targets= must contain nonempty, unique Minecraft-loader IDs")
    result = []
    for target in ids:
        match = TARGET_RE.fullmatch(target)
        minecraft, loader = match.groups()
        prefix = f"target.{target}."
        def value(key: str) -> str:
            return props.get(prefix + key, "").strip()
        generation, java = value("build.generation"), value("java.version")
        status, priority = value("support.status"), value("support.priority")
        if not generation or (generations is not None and generation not in generations):
            raise ValueError(f"{target}: unknown build generation {generation!r}")
        if not re.fullmatch(r"[1-9][0-9]*", java):
            raise ValueError(f"{target}: invalid Java toolchain {java!r}")
        if value("source.platform") != loader or value("deps.minecraft") != minecraft:
            raise ValueError(f"{target}: loader or Minecraft metadata does not match target ID")
        if status not in STATUSES or priority not in PRIORITIES:
            raise ValueError(f"{target}: missing/invalid support.status or support.priority")
        if (status == "primary") != (priority == "Core"):
            raise ValueError(f"{target}: Core priority and primary status must agree")
        if value("ci.runtime.enabled").lower() not in ("", "true"):
            raise ValueError(f"{target}: configured targets must run CI (including experimental targets)")
        raw_profiles = value("ci.compat.profiles")
        profiles = tuple(p.strip() for p in raw_profiles.split(",")) if raw_profiles else ()
        if len(set(profiles)) != len(profiles):
            raise ValueError(f"{target}: duplicate compatibility profile")
        for profile in profiles:
            if profile not in {"forestry", "ic2"} or generation != "old" or loader != "forge":
                raise ValueError(f"{target}: unsupported compatibility smoke profile {profile!r}")
            if not value(f"deps.{profile}") or value(f"compat.{profile}.enabled").lower() == "false":
                raise ValueError(f"{target}: compatibility smoke lacks enabled {profile} dependency")
        result.append(Target(target, minecraft, loader, generation, java, status, priority, profiles))
    # Detect orphan target properties, including typos that would otherwise be ignored.
    for key in props:
        if key.startswith("target.") and not any(key.startswith(f"target.{target}.") for target in ids):
            raise ValueError(f"Unregistered target property: {key}")
    return tuple(result)


def load_targets() -> tuple[Target, ...]:
    generations = read_properties(ROOT / "build-config/generations.properties")
    names = {x.strip() for x in generations["generations"].split(",")}
    return parse_targets(read_properties(TARGETS_PROPERTIES), names)


def ci_matrix(targets: tuple[Target, ...]) -> dict:
    return {"include": [{"target": t.id, "generation": t.generation, "java": t.java} for t in targets]}


def compatibility_matrix(targets: tuple[Target, ...]) -> dict:
    return {"include": [{"target": t.id, "generation": t.generation, "java": t.java, "profile": p}
                        for t in targets for p in t.profiles]}


def client_viewer_matrix(targets: tuple[Target, ...], props: dict[str, str]) -> dict:
    """Group available viewer launches by target so EMI and REI run in order."""
    rows = []
    for t in targets:
        prefix = f"target.{t.id}."
        viewers = {}
        for viewer in ("emi", "rei"):
            flag = "compat." + viewer + ".runtime.enabled"
            enabled = props.get(prefix + flag, props.get("common." + flag, "true")).strip().lower()
            if enabled not in ("true", "false"):
                raise ValueError(f"{t.id}: invalid {flag}: {enabled!r}")
            viewers[viewer] = enabled == "true" and bool(props.get(prefix + "deps." + viewer, "").strip())
        if any(viewers.values()):
            rows.append({"target": t.id, "generation": t.generation, "java": t.java, **viewers})
    return {"include": rows}


def build_matrix(targets: tuple[Target, ...]) -> dict:
    groups: dict[str, list[Target]] = defaultdict(list)
    for t in targets:
        groups[t.generation].append(t)
    rows = []
    for generation, members in groups.items():
        java = {t.java for t in members}
        if len(java) != 1:
            raise ValueError(f"{generation}: mixed Java toolchains need an explicit release build policy")
        rows.append({"generation": generation, "java": next(iter(java)), "targets": ",".join(t.id for t in members)})
    return {"include": rows}


def publication_matrix(targets: tuple[Target, ...], props: dict[str, str]) -> dict:
    order = tuple(x.strip() for x in props.get("publication.loader_order", "").split(","))
    if len(order) != len(LOADERS) or set(order) != set(LOADERS):
        raise ValueError("publication.loader_order must list forge, neoforge and fabric exactly once")
    ordered = sorted(targets, key=lambda t: (order.index(t.loader), tuple(map(int, t.minecraft.split(".")))))
    return {"include": [{"target": t.id, "minecraft": t.minecraft, "loader": t.loader} for t in ordered]}


def quilt_publication_targets(targets: tuple[Target, ...], props: dict[str, str]) -> set[str]:
    key = "publication.quilt_compatible_targets"
    raw = props.get(key, "").strip()
    entries = tuple(x.strip() for x in raw.split(",")) if raw else ()
    fabric_targets = {t.id for t in targets if t.loader == "fabric"}
    if len(set(entries)) != len(entries) or set(entries) - fabric_targets:
        raise ValueError(f"{key} must list unique configured Fabric targets")
    return set(entries)


def delay(props: dict[str, str], key: str) -> int:
    raw = props.get(key, "")
    if not re.fullmatch(r"[0-9]+", raw) or int(raw) > 3600:
        raise ValueError(f"{key}: expected a delay from 0 to 3600 seconds")
    return int(raw)


def publication_action(targets: tuple[Target, ...], props: dict[str, str]) -> dict:
    """Produce a local composite action, expanded sequentially by the Actions runner.

    Never write credentials or release body to disk. Values are passed as inputs
    by the calling workflow. JSON is a valid YAML 1.2 action metadata document.
    """
    per_target = delay(props, "publication.target_delay_seconds")
    per_wave = delay(props, "publication.wave_delay_seconds")
    quilt_targets = quilt_publication_targets(targets, props)
    inputs = {key: {"description": description, "required": True} for key, description in {
        "tag": "Verified release tag", "changelog": "GitHub release body", "modrinth_id": "Modrinth project ID",
        "modrinth_token": "Modrinth token", "curseforge_id": "CurseForge project ID", "curseforge_token": "CurseForge token",
        "github_token": "GitHub release token", "modrinth_dependencies": "Non-Fabric dependency policy",
        "curseforge_dependencies": "Non-Fabric dependency policy",
    }.items()}
    def ref(key: str) -> str:
        return "${{ inputs." + key + " }}"
    steps = []
    previous = None
    for row in publication_matrix(targets, props)["include"]:
        mc, loader = row["minecraft"], row["loader"]
        if previous is not None:
            seconds = per_target if previous == loader else per_wave
            if seconds:
                steps.append({"name": f"Wait {seconds}s before {row['target']}", "shell": "bash", "run": f"sleep {seconds}"})
        previous = loader
        version = f"{ref('tag')}+{mc}+{loader}"
        steps.append({"name": f"Publish {row['target']}", "uses": "Kira-NT/mc-publish@v3", "with": {
            "files": f"release/BuildCraft-Community-Edition-{version}.jar",
            "name": version, "version": version, "version-type": "release",
            "loaders": "fabric\nquilt" if row["target"] in quilt_targets else loader,
            "game-versions": mc, "game-version-filter": "none", "environment": "client | server",
            "modrinth-id": ref("modrinth_id"), "modrinth-token": ref("modrinth_token"), "modrinth-changelog": ref("changelog"),
            "modrinth-dependencies": "fabric-api(required)" if loader == "fabric" else ref("modrinth_dependencies"),
            "curseforge-id": ref("curseforge_id"), "curseforge-token": ref("curseforge_token"), "curseforge-changelog": ref("changelog"),
            "curseforge-dependencies": "306612(required)" if loader == "fabric" else ref("curseforge_dependencies"),
            "github-token": ref("github_token"), "github-tag": ref("tag"), "github-changelog": "",
        }})
    return {"name": "Publish configured BCCE targets", "description": "Sequential release plan generated from targets.properties", "inputs": inputs,
            "runs": {"using": "composite", "steps": steps}}


def readme_section(targets: tuple[Target, ...]) -> str:
    mapping = {(t.minecraft, t.loader): t for t in targets}
    lines = [README_START, "| Minecraft | Forge | NeoForge | Fabric |", "| --- | --- | --- | --- |"]
    for mc in sorted({t.minecraft for t in targets}, key=lambda v: tuple(map(int, v.split(".")))):
        cells = []
        for loader in LOADERS:
            t = mapping.get((mc, loader))
            cells.append("—" if t is None else f"{t.status.capitalize()} ({t.priority})")
        lines.append("| " + " | ".join([mc, *cells]) + " |")
    lines += ["", f"**{len(targets)} configured build targets.** All configured targets, including experimental ones,",
              "participate in CI and release publication. Status and priority describe support, not a bypass of quality gates.", README_END]
    return "\n".join(lines)


def sync_readme(text: str, targets: tuple[Target, ...]) -> str:
    if text.count(README_START) != 1 or text.count(README_END) != 1 or text.index(README_START) >= text.index(README_END):
        raise ValueError("README.md must contain exactly one ordered generated target section")
    return text[:text.index(README_START)] + readme_section(targets) + text[text.index(README_END) + len(README_END):]


def validate_lock(targets: tuple[Target, ...], lock: dict) -> None:
    entries = lock.get("targets", {})
    if lock.get("schema") != 2 or set(entries) != {t.id for t in targets}:
        raise ValueError("IT16 lock must cover exactly the canonical registry")
    for t in targets:
        if entries[t.id].get("generation") != t.generation:
            raise ValueError(f"IT16 lock has incorrect generation for {t.id}")


def validate_plans(targets: tuple[Target, ...], props: dict[str, str]) -> None:
    expected = {t.id for t in targets}
    ci = [r["target"] for r in ci_matrix(targets)["include"]]
    builds = [t for r in build_matrix(targets)["include"] for t in r["targets"].split(",")]
    publications = [r["target"] for r in publication_matrix(targets, props)["include"]]
    for name, actual in (("CI", ci), ("release builds", builds), ("publication", publications)):
        if set(actual) != expected or len(actual) != len(expected):
            raise ValueError(f"{name} does not cover every target exactly once")
    client_viewer_matrix(targets, props)
    publication_action(targets, props)


def validate_baseline_coverage(targets: tuple[Target, ...], baseline: dict) -> None:
    direct = set(baseline["sha256"])
    references = baseline.get("first_release_reference", {})
    expected = {target.id for target in targets}
    if direct & set(references) or direct | set(references) != expected:
        raise ValueError("ABI baseline must cover exactly the canonical registry")
    if set(baseline["asset_ids"]) != direct or any(source not in direct for source in references.values()):
        raise ValueError("ABI baseline has missing pinned assets or invalid first-release references")


def check_repository(targets: tuple[Target, ...], props: dict[str, str]) -> None:
    validate_plans(targets, props)
    validate_baseline_coverage(targets, json.loads((ROOT / "build-config/api-v2-abi-baseline.json").read_text(encoding="utf-8")))
    validate_lock(targets, json.loads((ROOT / "build-config/modpack-world-join-lock.json").read_text(encoding="utf-8")))


def write_outputs(targets: tuple[Target, ...], props: dict[str, str], path: Path) -> None:
    compat = compatibility_matrix(targets)
    client_views = client_viewer_matrix(targets, props)
    # Emit a compact, single-line JSON object for each matrix, as required by GITHUB_OUTPUT.
    outputs = {"ci_matrix": ci_matrix(targets), "build_matrix": build_matrix(targets),
               "compatibility_matrix": compat, "has_compatibility": bool(compat["include"]),
               "client_viewer_matrix": client_views, "has_client_viewers": bool(client_views["include"]),
               "publication_matrix": publication_matrix(targets, props)}
    with path.open("a", encoding="utf-8") as handle:
        for key, value in outputs.items():
            handle.write(f"{key}={json.dumps(value, separators=(',', ':'))}\n")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("command", choices=("check", "github-outputs", "write-readme", "publish-action"))
    parser.add_argument("--output", type=Path)
    args = parser.parse_args()
    try:
        props = read_properties(TARGETS_PROPERTIES)
        targets = load_targets()
        if args.command == "write-readme":
            path = ROOT / "README.md"
            path.write_text(sync_readme(path.read_text(encoding="utf-8"), targets), encoding="utf-8")
        else:
            check_repository(targets, props)
            if args.command == "github-outputs":
                path = args.output or (Path(os.environ["GITHUB_OUTPUT"]) if "GITHUB_OUTPUT" in os.environ else None)
                if path is None:
                    raise ValueError("--output or GITHUB_OUTPUT is required")
                write_outputs(targets, props, path)
            elif args.command == "publish-action":
                if args.output is None:
                    raise ValueError("--output is required")
                args.output.parent.mkdir(parents=True, exist_ok=True)
                args.output.write_text(json.dumps(publication_action(targets, props), indent=2) + "\n", encoding="utf-8")
        print(f"Validated {len(targets)} canonical build targets")
        return 0
    except (OSError, ValueError, KeyError) as error:
        print(f"Target registry: {error}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
