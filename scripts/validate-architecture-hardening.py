#!/usr/bin/env python3
"""Validate source ownership invariants and report architecture metrics.

File, branch, downport and transform counts are informational, not CI budgets.
The remaining failures indicate structural inconsistencies (for example,
loader leakage, duplicate ownership, or a changed canonical source).
"""
from __future__ import annotations

import argparse
from collections import Counter
from difflib import SequenceMatcher
import hashlib
import json
from pathlib import Path
import re
import sys
import tempfile
from typing import Iterable

SCRIPT_DIR = Path(__file__).resolve().parent
if str(SCRIPT_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPT_DIR))

from source_layout import (
    ROOT, effective_source_files, load_properties, materialize_source_file,
    resolve_effective_source, target_ids, target_layout,
)
from source_config import SOURCE_LAYER_MARKER
from source_preprocessor import version_tuple

ALLOWLIST_FILE = ROOT / "build-config" / "platform-gameplay-allowlist.txt"
EXPECTED_CANONICAL_121X = "1.21.11"
FROZEN_12111_API_OVERLAYS = frozenset({
    "src/main/java/buildcraft/api/v2/recipe/CountedIngredient.java",
})

CONDITIONAL_IF_RE = re.compile(r"^[ \t]*(?://\?|/\*\?)[ \t]*if\b", re.MULTILINE)
IF_LINE_RE = re.compile(r"^\s*(?://\?|/\*\?)\s*if\b.*\{\s*(?:\*/)?\s*$")
ELSE_IF_LINE_RE = re.compile(r"^\s*(?://\?|/\*\?)\s*}\s*else\s+if\b.*\{\s*(?:\*/)?\s*$")
ELSE_LINE_RE = re.compile(r"^\s*(?://\?|/\*\?)\s*}\s*else\s*\{\s*(?:\*/)?\s*$")
END_LINE_RE = re.compile(r"^\s*(?://\?|/\*\?)\s*}\s*(?:\*/)?\s*$")
PACKAGE_RE = re.compile(r"^\s*package\s+([^;]+);", re.MULTILINE)
FORBIDDEN_PACKAGE_PREFIXES = (
    "net.minecraft.",
    "net.minecraftforge.",
    "net.neoforged.",
    "net.fabricmc.",
    "com.mojang.",
)
GAMEPLAY_NAME_RE = re.compile(r"^(?:Tile|Pipe|Robot|Gate|Builder|Engine).*\.java$")
JAVA_LITERAL_RE = re.compile(r"[\"']([^\"']+\.java)[\"']")
BUILDCRAFT_JAVA_PATH_RE = re.compile(r"buildcraft/[A-Za-z0-9_./$-]+\.java")


def fail(message: str) -> None:
    print(f"ERROR: {message}", file=sys.stderr)
    raise SystemExit(1)


def digest(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as handle:
        for chunk in iter(lambda: handle.read(1024 * 1024), b""):
            h.update(chunk)
    return h.hexdigest()


def normalized_lines(path: Path) -> tuple[str, ...] | None:
    try:
        text = path.read_text(encoding="utf-8")
    except (UnicodeDecodeError, OSError):
        return None
    return tuple(line.rstrip() for line in text.replace("\r\n", "\n").replace("\r", "\n").split("\n"))


def similarity(left: Path, right: Path) -> float | None:
    a = normalized_lines(left)
    b = normalized_lines(right)
    if a is None or b is None:
        return None
    if a == b:
        return 1.0
    return SequenceMatcher(None, a, b, autojunk=False).ratio()


def file_map(root: Path) -> dict[str, Path]:
    if not root.exists():
        return {}
    return {
        path.relative_to(root).as_posix(): path
        for path in sorted(root.rglob("*"))
        if path.is_file() and path.name != SOURCE_LAYER_MARKER
    }


def java_files(root: Path) -> list[Path]:
    return sorted(root.rglob("*.java")) if root.exists() else []


def maintained_java_roots() -> list[Path]:
    roots = [
        ROOT / "source-shared",
        ROOT / "source-families",
        ROOT / "source-platforms",
        ROOT / "source-family-platforms",
        ROOT / "source-downports",
        ROOT / "version-src",
    ]
    return [root for root in roots if root.exists()]


def conditional_metrics() -> dict[str, object]:
    files = 0
    blocks = 0
    max_blocks = 0
    max_block_files: list[str] = []
    long_branches: list[dict[str, object]] = []

    source_roots = [
        ROOT / "source-shared",
        ROOT / "source-families",
        ROOT / "source-platforms",
        ROOT / "source-family-platforms",
    ]
    for root in source_roots:
        if not root.exists():
            continue
        for path in java_files(root):
            text = path.read_text(encoding="utf-8", errors="replace")
            count = len(CONDITIONAL_IF_RE.findall(text))
            if count:
                files += 1
                blocks += count
                rel = path.relative_to(ROOT).as_posix()
                if count > max_blocks:
                    max_blocks = count
                    max_block_files = [rel]
                elif count == max_blocks:
                    max_block_files.append(rel)

            # Branch-span diagnostics. A parent span intentionally includes nested
            # directives: large alternate implementations should become a facade or
            # complete source variant instead of hiding behind inline conditions.
            stack: list[dict[str, int]] = []
            for line_no, line in enumerate(text.splitlines(), 1):
                if IF_LINE_RE.match(line):
                    stack.append({"start": line_no + 1, "directive": line_no})
                    continue
                if ELSE_IF_LINE_RE.match(line) or ELSE_LINE_RE.match(line):
                    if stack:
                        frame = stack[-1]
                        length = max(0, line_no - frame["start"])
                        if length > 20:
                            long_branches.append({"path": path.relative_to(ROOT).as_posix(), "line": frame["directive"], "lines": length})
                        frame["start"] = line_no + 1
                        frame["directive"] = line_no
                    continue
                if END_LINE_RE.match(line):
                    if stack:
                        frame = stack.pop()
                        length = max(0, line_no - frame["start"])
                        if length > 20:
                            long_branches.append({"path": path.relative_to(ROOT).as_posix(), "line": frame["directive"], "lines": length})
                    continue

    return {
        "files": files,
        "blocks": blocks,
        "max_blocks_per_file": max_blocks,
        "max_block_files": sorted(max_block_files),
        "branches_over_20_lines": sorted(long_branches, key=lambda item: (-int(item["lines"]), str(item["path"]), int(item["line"]))),
    }


def target_overlay_metrics(props: dict[str, str]) -> dict[str, dict[str, int]]:
    result: dict[str, dict[str, int]] = {}
    for target in target_ids(props):
        layout = target_layout(target, props)
        mapping = file_map(layout.overlay_root)
        java = sum(1 for path in mapping.values() if path.suffix == ".java")
        resources = sum(1 for rel in mapping if rel.startswith("src/main/resources/"))
        api_java = sum(1 for rel, path in mapping.items() if path.suffix == ".java" and rel.startswith("src/main/java/buildcraft/api/"))
        result[target] = {
            "java": java,
            "resources": resources,
            "api_java": api_java,
            "gameplay_lib_java": java - api_java,
        }
    return result


def platform_roots() -> list[tuple[str, str, Path]]:
    result: list[tuple[str, str, Path]] = []
    root = ROOT / "source-platforms"
    if root.exists():
        for platform_root in sorted(path for path in root.iterdir() if path.is_dir()):
            result.append((platform_root.name, f"source-platforms/{platform_root.name}", platform_root))
    family_root = ROOT / "source-family-platforms"
    if family_root.exists():
        for family in sorted(path for path in family_root.iterdir() if path.is_dir()):
            for platform_root in sorted(path for path in family.iterdir() if path.is_dir()):
                result.append((platform_root.name, f"source-family-platforms/{family.name}/{platform_root.name}", platform_root))
    return result


def platform_metrics() -> dict[str, object]:
    own_token = {
        "forge": "net.minecraftforge",
        "neoforge": "net.neoforged",
        "fabric": "net.fabricmc",
    }
    props = load_properties()
    by_root: dict[str, int] = {}
    neutral: list[str] = []
    gameplay: list[str] = []
    for platform, label, root in platform_roots():
        paths = java_files(root)
        by_root[label] = len(paths)
        token = own_token.get(platform)
        ownership_exemptions: tuple[str, ...] = ()
        ownership_manifest: set[str] = set()
        parts = label.split("/")
        if len(parts) == 3 and parts[0] == "source-family-platforms":
            key = f"source.family_platform.{parts[1]}.{parts[2]}.allow_loader_neutral"
            ownership_exemptions = tuple(
                value.strip().rstrip("/")
                for value in props.get(key, "").split(",")
                if value.strip()
            )
            manifest_key = f"source.family_platform.{parts[1]}.{parts[2]}.allow_loader_neutral_manifest"
            manifest_name = props.get(manifest_key, "").strip()
            if manifest_name:
                manifest_path = ROOT / manifest_name
                if not manifest_path.is_file():
                    fail(f"missing explicit loader-neutral platform manifest {manifest_name}")
                ownership_manifest = {
                    entry.strip() for entry in manifest_path.read_text(encoding="utf-8").splitlines()
                    if entry.strip() and not entry.strip().startswith("#")
                }
                stale = ownership_manifest - {p.relative_to(ROOT).as_posix() for p in paths}
                if stale:
                    fail(f"stale loader-neutral platform ownership entry: {sorted(stale)[0]}")
        for path in paths:
            relative_in_root = path.relative_to(root).as_posix()
            explicitly_owned = path.relative_to(ROOT).as_posix() in ownership_manifest or any(
                relative_in_root == prefix or relative_in_root.startswith(prefix + "/")
                for prefix in ownership_exemptions
            )
            text = path.read_text(encoding="utf-8", errors="replace")
            if not explicitly_owned and token and token not in text:
                neutral.append(path.relative_to(ROOT).as_posix())
            if not explicitly_owned and "/src/main/java/" in path.as_posix() and GAMEPLAY_NAME_RE.match(path.name):
                gameplay.append(path.relative_to(ROOT).as_posix())
    return {
        "by_root": dict(sorted(by_root.items())),
        "java_total": sum(by_root.values()),
        "loader_neutral_java": sorted(neutral),
        "gameplay_override_candidates": sorted(gameplay),
    }


def read_allowlist() -> set[str]:
    if not ALLOWLIST_FILE.is_file():
        fail(f"missing {ALLOWLIST_FILE.relative_to(ROOT)}")
    values: set[str] = set()
    for raw in ALLOWLIST_FILE.read_text(encoding="utf-8").splitlines():
        line = raw.strip()
        if not line or line.startswith("#"):
            continue
        values.add(line)
    return values


def byte_identical_fallback(layout, props: dict[str, str], relative: str, source: Path) -> Path | None:
    """Return the real replacement only if deleting source keeps its emitted bytes.

    Cross-loader canonical similarity is a diagnostic, not proof of duplicate
    ownership: intermediate platform layers can override the canonical source,
    and downports/native Fabric layers intentionally bypass some rewrites.
    """
    fallback = resolve_effective_source(layout, props, relative, excluded_sources=frozenset({source}))
    if fallback is None or digest(source) != digest(fallback):
        return None
    with tempfile.TemporaryDirectory(prefix="bcce-architecture-fallback-") as temp:
        original = Path(temp) / "original"
        replacement = Path(temp) / "replacement"
        materialize_source_file(layout, props, relative, source, original)
        materialize_source_file(layout, props, relative, fallback, replacement)
        if digest(original) != digest(replacement):
            return None
    return fallback


def downport_metrics(props: dict[str, str]) -> dict[str, object]:
    canonical_target = "1.21.11-neoforge"
    canonical_layout = target_layout(canonical_target, props)
    canonical_effective = effective_source_files(canonical_layout, props)

    roots: list[tuple[str, Path]] = []
    seen: set[Path] = set()
    for target in target_ids(props):
        layout = target_layout(target, props)
        for root in (layout.family_downport_root, layout.family_platform_downport_root):
            if root is not None and root not in seen:
                seen.add(root)
                roots.append((root.relative_to(ROOT).as_posix(), root))

    by_root: dict[str, int] = {}
    identical: list[str] = []
    similar_ge_90: list[dict[str, object]] = []
    total = 0
    for label, root in sorted(roots):
        paths = java_files(root)
        by_root[label] = len(paths)
        total += len(paths)
        for path in paths:
            rel = path.relative_to(root).as_posix()
            canonical = canonical_effective.get(rel)
            if canonical is None or canonical.suffix != ".java":
                continue
            if digest(path) == digest(canonical):
                identical.append(f"{path.relative_to(ROOT).as_posix()} == {canonical.relative_to(ROOT).as_posix()}")
                continue
            score = similarity(path, canonical)
            if score is not None and score >= 0.90:
                similar_ge_90.append({
                    "path": path.relative_to(ROOT).as_posix(),
                    "canonical": canonical.relative_to(ROOT).as_posix(),
                    "similarity": round(score, 6),
                })

    # Validate redundancy against the actual resolution order of every target.
    # A shared downport is removable only when all targets selecting it have
    # the same byte-identical, materialized fallback. Inactive files and
    # cross-loader matches alone are not evidence that deletion is safe.
    downport_uses: dict[Path, list[tuple[str, Path | None]]] = {}
    overlay_duplicates: list[str] = []
    for target in target_ids(props):
        layout = target_layout(target, props)
        downport_roots = tuple(root for root in (
            layout.family_downport_root, layout.family_platform_downport_root
        ) if root is not None)
        if not downport_roots:
            continue
        for rel, source in effective_source_files(layout, props).items():
            if any(source.is_relative_to(root) for root in downport_roots):
                if source.suffix == ".java":
                    fallback = byte_identical_fallback(layout, props, rel, source)
                    downport_uses.setdefault(source, []).append((target, fallback))
            elif source.is_relative_to(layout.overlay_root):
                fallback = byte_identical_fallback(layout, props, rel, source)
                if fallback is not None and any(fallback.is_relative_to(root) for root in downport_roots):
                    overlay_duplicates.append(f"{target}:{rel}")
    redundant = []
    for source, uses in sorted(downport_uses.items()):
        if all(fallback is not None for _, fallback in uses):
            targets = ", ".join(target for target, _ in uses)
            redundant.append(f"{source.relative_to(ROOT).as_posix()} (identical effective fallback on {targets})")

    return {
        "by_root": dict(sorted(by_root.items())),
        "java_total": total,
        "identical_to_canonical": sorted(identical),
        "redundant_downports": redundant,
        "similar_to_canonical_ge_90": sorted(similar_ge_90, key=lambda item: (-float(item["similarity"]), str(item["path"]))),
        "target_overlay_duplicates": overlay_duplicates,
    }


def transform_metrics() -> dict[str, object]:
    violations: list[str] = []
    literal_count = 0
    transform_root = ROOT / "scripts" / "transforms"
    for path in sorted(transform_root.glob("*.py")):
        text = path.read_text(encoding="utf-8", errors="replace")
        for match in BUILDCRAFT_JAVA_PATH_RE.finditer(text):
            violations.append(f"{path.relative_to(ROOT).as_posix()}:{match.group(0)}")
        for literal in JAVA_LITERAL_RE.findall(text):
            if literal in {".java", "*.java"}:
                continue
            # Any named Java file in a transform is a class-specific source rewrite.
            literal_count += 1
            violations.append(f"{path.relative_to(ROOT).as_posix()}:{literal}")
    return {
        "class_specific_java_rewrites": len(set(violations)),
        "java_path_literals": literal_count,
        "violations": sorted(set(violations)),
    }


def foreign_package_metrics() -> dict[str, object]:
    violations: list[str] = []
    by_prefix: Counter[str] = Counter()
    for root in maintained_java_roots():
        for path in java_files(root):
            text = path.read_text(encoding="utf-8", errors="replace")
            match = PACKAGE_RE.search(text)
            if not match:
                continue
            package = match.group(1).strip()
            for prefix in FORBIDDEN_PACKAGE_PREFIXES:
                if package.startswith(prefix):
                    violations.append(path.relative_to(ROOT).as_posix())
                    by_prefix[prefix[:-1]] += 1
                    break
    return {
        "count": len(violations),
        "by_prefix": dict(sorted(by_prefix.items())),
        "violations": sorted(violations),
    }


def canonical_metrics(props: dict[str, str]) -> dict[str, object]:
    canonical = props.get("source.family.1.21.X.canonical_minecraft", "").strip()
    family_121x_targets = [target for target in target_ids(props) if target_layout(target, props).family == "1.21.X"]
    family_121x_versions = {target: props.get(f"target.{target}.deps.minecraft", "").strip() for target in family_121x_targets}
    newest = max(family_121x_versions.values(), key=version_tuple) if family_121x_versions else ""
    canonical_target = next((target for target, version in family_121x_versions.items() if version == canonical), None)
    has_downport = False
    if canonical_target:
        layout = target_layout(canonical_target, props)
        has_downport = layout.family_downport_root is not None or layout.family_platform_downport_root is not None
    return {
        "configured": canonical,
        "newest_1_21_x": newest,
        "target": canonical_target,
        "canonical_target_uses_downport": has_downport,
    }


def current_metrics() -> dict[str, object]:
    props = load_properties()
    conditions = conditional_metrics()
    targets = target_overlay_metrics(props)
    platform = platform_metrics()
    downports = downport_metrics(props)
    transforms = transform_metrics()
    foreign = foreign_package_metrics()
    canonical = canonical_metrics(props)
    allowlist = read_allowlist()
    candidates = set(platform["gameplay_override_candidates"])
    return {
        "schema_version": 1,
        "canonical": canonical,
        "targets": targets,
        "conditions": conditions,
        "downports": downports,
        "platform": {
            **platform,
            "loader_neutral_count": len(platform["loader_neutral_java"]),
            "gameplay_override_count": len(platform["gameplay_override_candidates"]),
            "gameplay_allowlist_entries": len(allowlist),
            "gameplay_unallowlisted": sorted(candidates - allowlist),
            "gameplay_stale_allowlist": sorted(allowlist - candidates),
        },
        "transforms": transforms,
        "foreign_packages": foreign,
    }


def validate(metrics: dict[str, object]) -> list[str]:
    errors: list[str] = []
    # Keep source ownership checks; file-count and transform statistics are informational.

    targets = metrics["targets"]
    frozen_api = FROZEN_12111_API_OVERLAYS
    t1_21_11 = targets.get("1.21.11-neoforge", {})
    if int(t1_21_11.get("gameplay_lib_java", -1)) != 0:
        errors.append(f"1.21.11 target gameplay/lib overrides must be 0, got {t1_21_11.get('gameplay_lib_java')}")
    if int(t1_21_11.get("api_java", -1)) != len(frozen_api):
        errors.append(f"1.21.11 frozen API override count must be {len(frozen_api)}, got {t1_21_11.get('api_java')}")
    layout = target_layout("1.21.11-neoforge", load_properties())
    actual_target_java = {
        rel for rel, path in file_map(layout.overlay_root).items()
        if path.suffix == ".java"
    }
    if actual_target_java != frozen_api:
        errors.append(
            "1.21.11 target Java must contain only frozen API exceptions; "
            f"actual={sorted(actual_target_java)}, expected={sorted(frozen_api)}"
        )

    platform = metrics["platform"]
    if platform["loader_neutral_java"]:
        errors.append(f"loader-neutral Java leaked into platform ownership: {platform['loader_neutral_java'][0]}")
    if platform["gameplay_unallowlisted"]:
        errors.append(f"platform gameplay override missing explicit allowlist entry: {platform['gameplay_unallowlisted'][0]}")
    if platform["gameplay_stale_allowlist"]:
        errors.append(f"stale platform gameplay allowlist entry: {platform['gameplay_stale_allowlist'][0]}")

    downports = metrics["downports"]
    if downports["redundant_downports"]:
        errors.append(f"byte-identical downport must be deleted: {downports['redundant_downports'][0]}")
    if downports["target_overlay_duplicates"]:
        errors.append(f"target override duplicates its downport: {downports['target_overlay_duplicates'][0]}")

    foreign = metrics["foreign_packages"]
    if int(foreign["count"]) != 0:
        errors.append(f"foreign package declaration in maintained source: {foreign['violations'][0]}")

    canonical = metrics["canonical"]
    expected_canonical = EXPECTED_CANONICAL_121X
    if canonical["configured"] != expected_canonical:
        errors.append(f"1.21.X canonical Minecraft changed unexpectedly: {canonical['configured']} != {expected_canonical}")
    if canonical["configured"] != canonical["newest_1_21_x"]:
        errors.append(f"1.21.X canonical source is not newest-first: canonical={canonical['configured']} newest={canonical['newest_1_21_x']}")
    if canonical["canonical_target_uses_downport"]:
        errors.append("canonical 1.21.X target must not resolve through an older-version downport")

    return errors


def markdown(metrics: dict[str, object], errors: list[str]) -> str:
    lines = [
        "# Source architecture diagnostics",
        "",
        f"Structural checks: **{'FAIL' if errors else 'PASS'}**",
        "",
        "Source counts and class-specific transforms are reported, not limited.",
        "",
        "## Target overlay counts (informational)",
        "",
        "| Target | Java | Resources |",
        "|---|---:|---:|",
    ]
    for target, stats in sorted(metrics["targets"].items()):
        lines.append(f"| `{target}` | {stats['java']} | {stats['resources']} |")

    cond = metrics["conditions"]
    lines.extend([
        "",
        "## Condition diagnostics",
        "",
        f"- Conditional files: **{cond['files']}**",
        f"- Conditional blocks: **{cond['blocks']}**",
        f"- Max blocks in one Java file: **{cond['max_blocks_per_file']}**",
        f"- Branches over 20 lines: **{len(cond['branches_over_20_lines'])}** (warning only)",
    ])
    for item in cond["branches_over_20_lines"][:10]:
        lines.append(f"  - `{item['path']}:{item['line']}` - {item['lines']} lines")

    down = metrics["downports"]
    lines.extend([
        "",
        "## Downports",
        "",
        f"- Java downports: **{down['java_total']}**",
        f"- Byte-identical to NeoForge canonical (informational): **{len(down['identical_to_canonical'])}**",
        f"- Redundant downports with identical effective fallback: **{len(down['redundant_downports'])}**",
        f"- >=90% similar to canonical: **{len(down['similar_to_canonical_ge_90'])}** (warning; candidates for cleanup)",
    ])
    for item in down["similar_to_canonical_ge_90"][:10]:
        lines.append(f"  - `{item['path']}` - {float(item['similarity']) * 100:.1f}%")

    transforms = metrics["transforms"]
    lines.extend([
        "",
        "## Java transform diagnostics (informational)",
        "",
        f"- Class-specific Java transform references: **{transforms['class_specific_java_rewrites']}**",
    ])
    for violation in transforms["violations"][:12]:
        lines.append(f"  - `{violation}`")

    plat = metrics["platform"]
    lines.extend([
        "",
        "## Platform ownership",
        "",
        f"- Platform Java: **{plat['java_total']}**",
        f"- Loader-neutral Java in platform layers: **{len(plat['loader_neutral_java'])}**",
        f"- Explicit gameplay override allowlist: **{plat['gameplay_allowlist_entries']}** entries",
        f"- Unallowlisted gameplay overrides: **{len(plat['gameplay_unallowlisted'])}**",
        "",
        "| Platform root | Java |",
        "|---|---:|",
    ])
    for root, count in plat["by_root"].items():
        lines.append(f"| `{root}` | {count} |")

    if errors:
        lines.extend(["", "## Errors", ""])
        for error in errors:
            lines.append(f"- {error}")
    return "\n".join(lines) + "\n"


def write_json(path: Path, value: object) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(value, indent=2, sort_keys=True, ensure_ascii=False) + "\n", encoding="utf-8", newline="")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--json", type=Path, help="write current architecture metrics as JSON")
    parser.add_argument("--markdown", type=Path, help="write a human-readable CI summary")
    args = parser.parse_args()

    metrics = current_metrics()
    errors = validate(metrics)

    report = {
        "schema_version": 1,
        "metrics": metrics,
        "errors": errors,
    }
    if args.json:
        write_json(args.json, report)
    text = markdown(metrics, errors)
    if args.markdown:
        args.markdown.parent.mkdir(parents=True, exist_ok=True)
        args.markdown.write_text(text, encoding="utf-8", newline="")

    print(text, end="")
    if errors:
        for error in errors:
            print(f"ERROR: {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
