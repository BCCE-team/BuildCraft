#!/usr/bin/env python3
"""Deterministic resource transforms and generators for all BCCE targets.

Maintained resources stay semantic source assets. Mechanical compatibility
formats are produced here at materialization time so version overlays remain
small and boring.
"""
from __future__ import annotations

import json
from pathlib import Path
import re
import shutil

from source_preprocessor import version_tuple

ROOT = Path(__file__).resolve().parents[2]
_version_tuple = version_tuple

def _rewrite_legacy_ingredient_json(value):
    if isinstance(value, dict):
        if set(value.keys()) == {"item"} and isinstance(value.get("item"), str):
            return value["item"]
        if set(value.keys()) == {"tag"} and isinstance(value.get("tag"), str):
            return "#" + value["tag"]
        rewritten = {key: _rewrite_legacy_ingredient_json(child) for key, child in value.items()}
        ingredient_type = rewritten.get("type")
        if isinstance(ingredient_type, str) and ":" in ingredient_type and "neoforge:ingredient_type" not in rewritten:
            rewritten = dict(rewritten)
            rewritten["neoforge:ingredient_type"] = rewritten.pop("type")
        return rewritten
    if isinstance(value, list):
        return [_rewrite_legacy_ingredient_json(child) for child in value]
    return value


def _rewrite_1_21_11_recipe_json(text: str, normalized: str) -> str:
    if "/data/" not in normalized or "/recipe/" not in normalized or not normalized.endswith(".json"):
        return text
    try:
        data = json.loads(text)
    except json.JSONDecodeError:
        return text
    if not isinstance(data, dict):
        return text

    recipe_type = data.get("type")
    changed = False

    if recipe_type == "minecraft:crafting_shaped" and isinstance(data.get("key"), dict):
        data["key"] = {
            key: _rewrite_legacy_ingredient_json(value)
            for key, value in data["key"].items()
        }
        changed = True
    elif recipe_type == "minecraft:crafting_shapeless" and "ingredients" in data:
        data["ingredients"] = _rewrite_legacy_ingredient_json(data["ingredients"])
        changed = True
    elif recipe_type == "buildcraftsilicon:assembly" and "ingredients" in data:
        data["ingredients"] = _rewrite_legacy_ingredient_json(data["ingredients"])
        changed = True
    elif recipe_type == "buildcrafttransport:pipe":
        for key in ("left", "middle", "right", "from", "additional"):
            if key in data:
                data[key] = _rewrite_legacy_ingredient_json(data[key])
                changed = True

    if not changed:
        return text
    return json.dumps(data, indent=2, ensure_ascii=False) + "\n"


def _generated_item_model(texture: str) -> str:
    return json.dumps({
        "parent": "minecraft:item/generated",
        "textures": {
            "layer0": texture,
            "particle": texture,
        },
    }, indent=2, ensure_ascii=False) + "\n"


def _minecraft_model_client_item(model: str) -> str:
    return json.dumps({
        "model": {
            "type": "minecraft:model",
            "model": model,
        },
    }, indent=2, ensure_ascii=False) + "\n"


def _dynamic_fluid_bucket_client_item_1_21_11(fluid: str, *, minecraft: str) -> str:
    # For 26.2+, the vanilla bucket has a new pixel layout. Its visible
    # liquid occupies *only* the open mouth (rows 3-5 of the 16x16 sprite).
    # The old NeoForge mask covers part of the metal body and cannot be reused.
    # Use our pixel-exact surface mask so metal pixels are never tinted and the
    # 26.2/26.3 buckets use the current vanilla metal artwork, not legacy icons.
    # Keep the earlier 1.21.11 and 26.1.2 model output unchanged.
    textures = {
        "particle": "minecraft:item/bucket",
        "base": "minecraft:item/bucket",
        "fluid": (
            "buildcraftenergy:block/mask/bucket_surface"
            if _version_tuple(minecraft) >= _version_tuple("26.2")
            else "neoforge:item/mask/bucket_fluid"
        ),
    }
    model = {
        "type": "neoforge:fluid_container",
        "textures": textures,
        "fluid": fluid,
        "flip_gas": True,
        "apply_fluid_luminosity": False,
    }
    if _version_tuple(minecraft) == _version_tuple("1.21.11"):
        textures["cover"] = "neoforge:item/mask/bucket_fluid_cover"
        model["cover_is_mask"] = True
    return json.dumps({"model": model}, indent=2, ensure_ascii=False) + "\n"


def _buildcraftenergy_bucket_fluid_id_1_21_11(item_path: str) -> str | None:
    parts = item_path.split("/")
    if len(parts) != 2:
        return None
    family, bucket_name = parts
    if not bucket_name.endswith("_bucket"):
        return None

    heat = bucket_name.removesuffix("_bucket")
    if heat == "cool":
        fluid_path = family
    elif heat == "hot":
        fluid_path = f"{family}_heat_1"
    elif heat == "searing":
        fluid_path = f"{family}_heat_2"
    else:
        return None
    return f"buildcraftenergy:{fluid_path}"


def _buildcraftenergy_bucket_item_path_1_21_11(normalized: str, marker: str) -> str | None:
    if marker not in normalized or not normalized.endswith(".json"):
        return None
    item_path = normalized.split(marker, 1)[1].removesuffix(".json")
    return item_path if "/" in item_path and item_path.endswith("_bucket") else None


PIPE_ITEM_TEXTURE_ALIASES_1_21_11 = {
    # Match PipeDefinitionBuilder.itemTex(...) / the inherited texture suffixes
    # used by BCTransportPipes.  The old dynamic ModelPipeItem selected these
    # sprites at runtime; 1.21.11 no longer installs that legacy baked model.
    "wood_item": "wood_item_clear",
    "wood_fluid": "wood_fluid_clear",
    "wood_power": "wood_power_clear",
    "wood_fe": "wood_fe_clear",
    "iron_item": "iron_item_clear",
    "iron_fluid": "iron_fluid_clear",
    "diamond_item": "diamond_item_itemstack",
    "diamond_fluid": "diamond_fluid_itemstack",
    "iron_power": "iron_power_m128",
    "diamond_power": "diamond_power_m128",
    "iron_fe": "iron_fe_m128",
    "diamond_fe": "diamond_fe_m128",
    "diamond_wood_item": "diamond_wood_item_clear",
    "diamond_wood_fluid": "diamond_wood_fluid_clear",
    "diamond_wood_power": "diamond_wood_power_clear",
    "diamond_wood_fe": "diamond_wood_fe_clear",
    "lapis_item": "lapis_item_base",
    "daizuli_item": "daizuli_item_filled",
    "emzuli_item": "emzuli_item_clear",
}


def _pipe_item_texture_1_21_11(item: str) -> str:
    return PIPE_ITEM_TEXTURE_ALIASES_1_21_11.get(item, item)


def _pipe_3d_item_model_1_21_11(texture: str) -> str:
    """Recreate the legacy ModelPipeItem body with vanilla 1.21.11 model JSON.

    ModelPipeItem renders an 8x16x8 cuboid (x/z 4..12) using 4..12 cap UVs
    and 4..12 x 0..16 side UVs.  Keeping the texture in the block atlas is
    intentional: the same sprite is used by the in-world pipe renderer and it
    avoids modifying/replacing Minecraft's item atlas.
    """
    side_uv = [4, 0, 12, 16]
    cap_uv = [4, 4, 12, 12]
    return json.dumps({
        "parent": "minecraft:block/block",
        "ambientocclusion": False,
        "gui_light": "front",
        "textures": {
            "pipe": texture,
            "particle": texture,
        },
        "elements": [{
            "from": [4, 0, 4],
            "to": [12, 16, 12],
            "shade": False,
            "faces": {
                "down": {"uv": cap_uv, "texture": "#pipe"},
                "up": {"uv": cap_uv, "texture": "#pipe"},
                "north": {"uv": side_uv, "texture": "#pipe"},
                "south": {"uv": side_uv, "texture": "#pipe"},
                "west": {"uv": side_uv, "texture": "#pipe"},
                "east": {"uv": side_uv, "texture": "#pipe"},
            },
        }],
    }, indent=2, ensure_ascii=False) + "\n"


def _is_1_21_11_buildcraftenergy_bucket_client_item(normalized: str) -> bool:
    return _buildcraftenergy_bucket_item_path_1_21_11(normalized, "/assets/buildcraftenergy/items/") is not None


def _is_1_21_11_buildcraftenergy_bucket_item_model(normalized: str) -> bool:
    return _buildcraftenergy_bucket_item_path_1_21_11(normalized, "/assets/buildcraftenergy/models/item/") is not None


def _buildcraftenergy_bucket_client_item_1_21_11(normalized: str, *, minecraft: str) -> str:
    item_path = _buildcraftenergy_bucket_item_path_1_21_11(normalized, "/assets/buildcraftenergy/items/")
    if item_path is None:
        return normalized
    fluid = _buildcraftenergy_bucket_fluid_id_1_21_11(item_path)
    if fluid is None:
        return normalized
    return _dynamic_fluid_bucket_client_item_1_21_11(fluid, minecraft=minecraft)


def _buildcraftenergy_bucket_generated_model_1_21_11(normalized: str, *, minecraft: str) -> str:
    item_path = _buildcraftenergy_bucket_item_path_1_21_11(normalized, "/assets/buildcraftenergy/models/item/")
    if item_path is None:
        return ""
    # The dynamic client-item definition renders the filled bucket. Its
    # fallback model deliberately uses vanilla *empty* bucket artwork, never
    # the pre-26.2 BuildCraft sprites that have the wrong metal silhouette.
    return _generated_item_model("minecraft:item/bucket")


def _fallback_1_21_11_item_model(normalized: str, text: str) -> str | None:
    """Return a simple generated item model for legacy dynamic item models.

    Keep only the compatibility fallback for legacy item-pipe models that still
    have a bare block/block parent. Pluggables are deliberately excluded here:
    static pluggables have real 3D JSON models and dynamic silicon pluggables
    are supplied by the native 1.21.11 ItemModel bridge during model baking.
    """
    if "/assets/buildcrafttransport/models/item/" in normalized:
        item = normalized.rsplit("/", 1)[-1].removesuffix(".json")
        if "/models/item/wire/" in normalized or "/models/item/pipewire/" in normalized:
            return None
        if item == "waterproof":
            return None
        if item == "wire":
            return _generated_item_model("buildcrafttransport:items/wire/white")
        if item == "filtered_buffer":
            return None
        stripped = text.strip().replace(" ", "")
        if stripped == '{"parent":"block/block"}' or '"parent": "block/block"' in text:
            texture = _pipe_item_texture_1_21_11(item)
            return _pipe_3d_item_model_1_21_11(f"buildcrafttransport:pipes/{texture}")

    return None


def _apply_1_21_11_resource_compat(text: str, *, minecraft: str, relative: str) -> str:
    """Apply 1.21.11 resource-pack/model compatibility rewrites.

    Minecraft 1.21.11 validates packs above format 64 with the newer
    min_format/max_format metadata pair. Keep the generated pack in the
    1.21.11-compatible window explicitly so the create-world data reload
    accepts the bundled mod resources.
    The recipe ingredient JSON shape also changed from legacy {item/tag}
    objects to holder strings, and NeoForge 21.11 no longer exposes the old
    fluid-container JSON model loaders that the 1.21.1 resource layer used.
    Keep this as a materialization-only bridge so the maintained 1.21.X
    resources can still serve 1.21.1.
    """
    if _version_tuple(minecraft) < _version_tuple("1.21.11"):
        return text

    normalized = relative.replace("\\", "/")

    if normalized.endswith("src/main/resources/pack.mcmeta") or normalized.endswith("pack.mcmeta"):
        text = re.sub(r'\n\s*"min_format"\s*:\s*(?:\[[^\]]+\]|\$\{pack_format\}|\d+(?:\.\d+)?)\s*,?', "", text)
        text = re.sub(r'\n\s*"max_format"\s*:\s*(?:\[[^\]]+\]|\$\{pack_format\}|\d+(?:\.\d+)?)\s*,?', "", text)
        text = re.sub(r'\n\s*"supported_formats"\s*:\s*(?:\[[^\]]+\]|\{[^}]+\})\s*,?', "", text)
        if _version_tuple(minecraft) == _version_tuple("1.21.11"):
            # Pack format 75 is in the legacy-supported range 17..81. Minecraft
            # rejects min_format/max_format for this range without supported_formats.
            text = text.replace(
                '"pack_format": ${pack_format},',
                '"pack_format": ${pack_format},\n    "supported_formats": [${pack_format}, 81],',
            )
        else:
            # Format 82+ uses the newer min/max format declarations.
            # Native Fabric pack files have a numeric value rather than a template.
            text = re.sub(
                r'("pack_format"\s*:\s*)(\$\{pack_format\}|\d+(?:\.\d+)?),',
                r'\1\2,\n    "min_format": \2,\n    "max_format": \2,',
                text,
                count=1,
            )
        return text

    if normalized.endswith(".json") and "/recipe/" in normalized and "/data/" in normalized:
        text = _rewrite_1_21_11_recipe_json(text, normalized)

    if _is_1_21_11_buildcraftenergy_bucket_client_item(normalized):
        return _buildcraftenergy_bucket_client_item_1_21_11(normalized, minecraft=minecraft)

    if _is_1_21_11_buildcraftenergy_bucket_item_model(normalized):
        return _buildcraftenergy_bucket_generated_model_1_21_11(normalized, minecraft=minecraft)

    if not normalized.endswith(".json") or "/models/item/" not in normalized:
        return text

    if '"loader": "buildcraftcore:fragile_fluid_container"' in text:
        return _generated_item_model("buildcraftcore:items/fragile_fluid_shard_base")

    fallback = _fallback_1_21_11_item_model(normalized, text)
    if fallback is not None:
        return fallback

    return text





def _upgrade_263_advancement_triggers(text: str, *, minecraft: str, normalized: str) -> str:
    """Translate legacy advancement criteria into Minecraft 26.3's codecs.

    Keep the maintained 1.21.X advancement JSON unchanged. In 26.3 the
    minecraft:recipe_unlocked trigger renamed `recipe` to `recipes`, and
    minecraft:enter_block renamed `block` to `blocks`. Both new fields still
    accept a single namespaced ID. Do not change recipe rewards, the criteria
    names, or the OR requirements: that would change player progression.
    """
    if (_version_tuple(minecraft) < _version_tuple("26.3")
            or not normalized.endswith(".json")
            or "/data/" not in normalized
            or "/advancement/" not in normalized):
        return text

    data = json.loads(text)
    if not isinstance(data, dict) or not isinstance(data.get("criteria"), dict):
        return text

    changed = False
    renamed = {
        "minecraft:recipe_unlocked": ("recipe", "recipes"),
        "minecraft:enter_block": ("block", "blocks"),
    }
    for name, criterion in data["criteria"].items():
        if not isinstance(criterion, dict):
            continue
        fields = renamed.get(criterion.get("trigger"))
        conditions = criterion.get("conditions")
        if fields is None or not isinstance(conditions, dict):
            continue
        old_key, new_key = fields
        if old_key not in conditions:
            continue
        if new_key in conditions:
            raise ValueError(f"{normalized}: conflicting {old_key}/{new_key} in criterion {name}")
        conditions[new_key] = conditions.pop(old_key)
        changed = True

    return json.dumps(data, indent=2, ensure_ascii=False) + "\n" if changed else text


def apply_resource_transforms(text: str, *, minecraft: str, relative: str) -> str:
    text = _apply_1_21_11_resource_compat(text, minecraft=minecraft, relative=relative)
    normalized = relative.replace("\\", "/")
    text = _upgrade_263_advancement_triggers(text, minecraft=minecraft, normalized=normalized)
    text = _downport_legacy_oil_placement(text, minecraft=minecraft, normalized=normalized)
    text = _augment_legacy_120_block_atlas(text, minecraft=minecraft, normalized=normalized)
    if (_version_tuple(minecraft) >= _version_tuple("26.2")
            and normalized.endswith("assets/minecraft/atlases/blocks.json")):
        # NeoForge's fluid-container textures are read from the *block* atlas.
        # The item atlas alone cannot supply the bucket-fluid surface mask.
        atlas = json.loads(text)
        entry = {
            "type": "minecraft:single",
            "resource": "buildcraftenergy:block/mask/bucket_surface",
        }
        if entry not in atlas["sources"]:
            atlas["sources"].append(entry)
            return json.dumps(atlas, indent=2, ensure_ascii=False) + "\n"
    return text


def generate_modern_item_definitions(destination_root: Path, *, minecraft: str, platform: str = "neoforge") -> int:
    """Generate mechanical modern client-item definitions from item models.

    For models without legacy predicate overrides, each definition is fully
    deterministic: it either points at the same item model or uses NeoForge's
    fluid-container model for BuildCraft Energy buckets. Predicate-driven items are maintained as canonical 1.21.X resources in the
    1.21.X family; only one-to-one definitions are generated here.
    """
    if _version_tuple(minecraft) < _version_tuple("1.21.11"):
        return 0

    assets = destination_root / "src" / "main" / "resources" / "assets"
    if not assets.is_dir():
        return 0

    generated = 0
    for namespace_root in sorted(path for path in assets.iterdir() if path.is_dir()):
        namespace = namespace_root.name
        if not namespace.startswith("buildcraft"):
            continue
        model_root = namespace_root / "models" / "item"
        if not model_root.is_dir():
            continue
        for model_path in sorted(model_root.rglob("*.json")):
            try:
                model_json = json.loads(model_path.read_text(encoding="utf-8"))
            except (OSError, json.JSONDecodeError):
                continue
            # Predicate-driven definitions need range_dispatch; this generator handles
            # only mechanical one-to-one item-model definitions.
            if isinstance(model_json, dict) and model_json.get("overrides"):
                continue

            item_rel = model_path.relative_to(model_root)
            item_path = item_rel.with_suffix("").as_posix()
            # Fabric uses vanilla item definitions for non-overlay items; the
            # NeoForge-only fluid overlay models are not supported on Fabric.
            if platform == "fabric" and namespace == "buildcraftenergy" and item_rel.parts[0] == "fluid_overlays":
                continue
            output = namespace_root / "items" / item_rel
            if output.exists():
                continue

            content: str
            fluid = (
                _buildcraftenergy_bucket_fluid_id_1_21_11(item_path)
                if namespace == "buildcraftenergy"
                else None
            )
            if fluid is not None:
                content = _dynamic_fluid_bucket_client_item_1_21_11(fluid, minecraft=minecraft)
            else:
                content = _minecraft_model_client_item(f"{namespace}:item/{item_path}")

            output.parent.mkdir(parents=True, exist_ok=True)
            output.write_text(content, encoding="utf-8", newline="")
            generated += 1
    return generated


LEGACY_ENERGY_FLUIDS = (
    "fuel_dense",
    "fuel_gaseous",
    "fuel_light",
    "fuel_mixed_heavy",
    "fuel_mixed_light",
    "oil",
    "oil_dense",
    "oil_distilled",
    "oil_heavy",
    "oil_residue",
)


def _optional_id(value: str) -> dict[str, object]:
    return {"id": value, "required": False}


def _legacy_energy_tag_values(base: str, heat: int, *, include_ic2: bool) -> list[object]:
    suffix = "" if heat == 0 else f"_heat_{heat}"
    fluid = f"{base}{suffix}"
    values: list[object] = [
        f"buildcraftenergy:{fluid}",
    ]
    if base == "oil" and heat == 0:
        values.append("buildcraftenergy:spout_oil")
    if include_ic2:
        if heat == 0:
            aliases = (
                base,
                f"{base}_cool",
            )
        elif heat == 1:
            aliases = (
                f"{base}_heat_1",
                f"hot_{base}",
                f"{base}_hot",
            )
        else:
            aliases = (
                f"{base}_heat_2",
                f"searing_{base}",
                f"{base}_searing",
            )
        values.extend(_optional_id(f"ic2:{alias}") for alias in aliases)
    values.append(f"buildcraftenergy:{fluid}_flowing")
    if base == "oil" and heat == 0:
        values.append("buildcraftenergy:spout_oil_flowing")
    if include_ic2:
        if heat == 0:
            flow_aliases = (
                f"{base}_flowing",
                f"flowing_{base}",
                f"{base}_cool_flowing",
                f"flowing_{base}_cool",
            )
        elif heat == 1:
            flow_aliases = (
                f"{base}_heat_1_flowing",
                f"flowing_{base}_heat_1",
                f"hot_{base}_flowing",
                f"flowing_hot_{base}",
                f"{base}_hot_flowing",
                f"flowing_{base}_hot",
            )
        else:
            flow_aliases = (
                f"{base}_heat_2_flowing",
                f"flowing_{base}_heat_2",
                f"searing_{base}_flowing",
                f"flowing_searing_{base}",
                f"{base}_searing_flowing",
                f"flowing_{base}_searing",
            )
        values.extend(_optional_id(f"ic2:{alias}") for alias in flow_aliases)
    return values


def _write_generated_json(path: Path, data: object) -> None:
    if path.exists():
        raise ValueError(f"generated resource would overwrite maintained source: {path}")
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(data, indent=2, ensure_ascii=False) + "\n", encoding="utf-8", newline="")


def _write_generated_text(path: Path, text: str) -> None:
    if path.exists():
        raise ValueError(f"generated resource would overwrite maintained source: {path}")
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(text, encoding="utf-8", newline="")


def generate_legacy_forge_energy_tags(
    destination_root: Path, *, minecraft: str, family: str, platform: str
) -> int:
    if family != "old" or platform != "forge":
        return 0
    if _version_tuple(minecraft) not in {_version_tuple("1.19.2"), _version_tuple("1.20.1")}:
        return 0

    include_ic2 = _version_tuple(minecraft) < _version_tuple("1.20")
    root = destination_root / "src/main/resources/data/forge/tags/fluids"
    generated = 0
    for base in LEGACY_ENERGY_FLUIDS:
        for heat, prefix in ((0, ""), (1, "hot_"), (2, "searing_")):
            _write_generated_json(
                root / f"{prefix}{base}.json",
                {
                    "replace": False,
                    "values": _legacy_energy_tag_values(base, heat, include_ic2=include_ic2),
                },
            )
            generated += 1
    return generated


def _ic2_cell_model(fluid: str) -> dict[str, object]:
    return {
        "parent": "forge:item/default",
        "loader": "forge:fluid_container",
        "fluid": f"buildcraftenergy:{fluid}",
        "flip_gas": False,
        "cover_is_mask": False,
        "apply_fluid_luminosity": True,
        "apply_tint": False,
        "textures": {
            "particle": "ic2:item/cells/empty",
            "base": "ic2:item/cells/empty",
            "fluid": "buildcraftenergy:items/ic2_cell_fluid",
        },
    }


def generate_legacy_ic2_cell_models(
    destination_root: Path, *, minecraft: str, family: str, platform: str
) -> int:
    if family != "old" or platform != "forge" or _version_tuple(minecraft) >= _version_tuple("1.20"):
        return 0
    root = destination_root / "src/main/resources/assets/buildcraftenergy/models/item/ic2_cell"
    generated = 0
    for base in LEGACY_ENERGY_FLUIDS:
        for heat in (0, 1, 2):
            fluid = base if heat == 0 else f"{base}_heat_{heat}"
            _write_generated_json(root / f"{fluid}.json", _ic2_cell_model(fluid))
            generated += 1
    return generated


def _downport_legacy_oil_placement(text: str, *, minecraft: str, normalized: str) -> str:
    if not normalized.endswith("/data/buildcraftenergy/worldgen/placed_feature/oil_placed_feature.json"):
        return text
    if _version_tuple(minecraft) >= _version_tuple("1.20"):
        return text
    try:
        data = json.loads(text)
    except json.JSONDecodeError:
        return text
    try:
        settings = data["feature"]["config"]["oilStructureSetting"]
        for key in (
            "enableOilSpouts",
            "smallSpoutMinHeight",
            "smallSpoutMaxHeight",
            "largeSpoutMinHeight",
            "largeSpoutMaxHeight",
        ):
            settings.pop(key, None)
        for placement in data.get("placement", []):
            if placement.get("type") == "minecraft:count":
                placement["type"] = "count"
    except (KeyError, TypeError, AttributeError):
        return text
    return json.dumps(data, indent=2, ensure_ascii=False) + "\n"


PROPOLIS_ATLAS_RESOURCES = (
    "buildcraftcompat:pipes/propolis",
    "buildcraftcompat:pipes/propolis_down",
    "buildcraftcompat:pipes/propolis_up",
    "buildcraftcompat:pipes/propolis_north",
    "buildcraftcompat:pipes/propolis_south",
    "buildcraftcompat:pipes/propolis_west",
    "buildcraftcompat:pipes/propolis_east",
    "buildcraftcompat:pipes/propolis_itemstack",
)


def _augment_legacy_120_block_atlas(text: str, *, minecraft: str, normalized: str) -> str:
    if not normalized.endswith("/assets/minecraft/atlases/blocks.json"):
        return text
    if _version_tuple(minecraft) != _version_tuple("1.20.1"):
        return text
    try:
        data = json.loads(text)
    except json.JSONDecodeError:
        return text
    sources = data.get("sources")
    if not isinstance(sources, list):
        return text
    existing = {
        source.get("resource")
        for source in sources
        if isinstance(source, dict) and isinstance(source.get("resource"), str)
    }
    for resource in PROPOLIS_ATLAS_RESOURCES:
        if resource not in existing:
            sources.append({"type": "minecraft:single", "resource": resource})
    return json.dumps(data, indent=2, ensure_ascii=False) + "\n"


CANONICAL_121X_RESOURCE_ROOT = ROOT / "source-families/1.21.X/src/main/resources"
VERSIONED_RESOURCE_ROOT = ROOT / "resource-src"


def install_versioned_resource_sources(
    destination_root: Path, *, minecraft: str, family: str
) -> int:
    """Install hand-authored resource variants for a source family.

    Versioned resource sources stay outside normal Java/resource source roots so
    every maintained JSON remains valid JSON.  Eligible version directories are
    overlaid oldest-to-newest before mechanical generators run, allowing later
    variants to replace lower-family resources deliberately without target
    overlays or comment-based selectors inside JSON.
    """
    family_root = VERSIONED_RESOURCE_ROOT / family
    if not family_root.is_dir():
        return 0

    eligible: list[tuple[tuple[int, ...], Path]] = []
    current = _version_tuple(minecraft)
    for version_root in family_root.iterdir():
        if not version_root.is_dir():
            continue
        try:
            version = _version_tuple(version_root.name)
        except (TypeError, ValueError):
            continue
        if version <= current:
            eligible.append((version, version_root))

    installed = 0
    output_root = destination_root / "src/main/resources"
    for _, version_root in sorted(eligible, key=lambda entry: entry[0]):
        for source in sorted(path for path in version_root.rglob("*") if path.is_file()):
            relative = source.relative_to(version_root)
            output = output_root / relative
            output.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(source, output)
            installed += 1
    if family == "26.X" and _version_tuple(minecraft) >= _version_tuple("26.3"):
        # ConfiguredFeature registry was removed. The entire Feature config is now inline
        # inside the placed feature JSON; do not emit a stale configured_feature resource.
        obsolete = output_root / "data/buildcraftenergy/worldgen/configured_feature/oil_configured_feature.json"
        obsolete.unlink(missing_ok=True)
    return installed


def generate_legacy_resources_from_modern_canonical(
    destination_root: Path, *, minecraft: str, family: str, platform: str
) -> int:
    """Downport selected newest-format resources into the old family.

    These resources are identical between 1.20.1 and modern, or have a small
    deterministic 1.19/1.20 compatibility transform. Keeping one authoritative
    copy avoids large target overlays without moving version conditions into
    the shared source layer.
    """
    if family != "old" or platform != "forge":
        return 0

    always = (
        "data/buildcraftenergy/worldgen/placed_feature/oil_placed_feature.json",
    )
    from_120 = (
        "assets/buildcraftcore/models/block/engine_trunk_light_sprite.json",
        "assets/buildcraftlib/models/block/engine_chamber_sprite.json",
        "assets/minecraft/atlases/blocks.json",
    )
    rels = list(always)
    if _version_tuple(minecraft) >= _version_tuple("1.20"):
        rels.extend(from_120)

    generated = 0
    for rel in rels:
        source = CANONICAL_121X_RESOURCE_ROOT / rel
        if not source.is_file():
            raise ValueError(f"missing canonical 1.21.X resource: {source}")
        text = source.read_text(encoding="utf-8")
        normalized = f"src/main/resources/{rel}"
        text = _downport_legacy_oil_placement(text, minecraft=minecraft, normalized=normalized)
        text = _augment_legacy_120_block_atlas(text, minecraft=minecraft, normalized=normalized)
        _write_generated_text(destination_root / "src/main/resources" / rel, text)
        generated += 1
    return generated


CHRISTMAS_MODEL_PROPERTY = "buildcraftenergy:christmas_chocolate"


def _add_christmas_model(normal: Path, model_id: str, *, modern: bool) -> bool:
    data = json.loads(normal.read_text(encoding="utf-8"))
    if modern:
        stock = data["model"]
        if stock.get("property") == CHRISTMAS_MODEL_PROPERTY:
            return False
        data["model"] = {
            "type": "minecraft:range_dispatch",
            "property": CHRISTMAS_MODEL_PROPERTY,
            "fallback": stock,
            "entries": [{"threshold": 1.0, "model": {"type": "minecraft:model", "model": model_id}}],
        }
    else:
        overrides = data.setdefault("overrides", [])
        if any(CHRISTMAS_MODEL_PROPERTY in override.get("predicate", {}) for override in overrides):
            return False
        overrides.append({"predicate": {CHRISTMAS_MODEL_PROPERTY: 1.0}, "model": model_id})
    normal.write_text(json.dumps(data, indent=2) + "\n", encoding="utf-8")
    return True


def _generate_christmas_engine_model(destination_root: Path, *, minecraft: str) -> int:
    energy = destination_root / "src/main/resources/assets/buildcraftenergy"
    if not (energy / "models/seasonal/engine_chocolate.json").is_file():
        return 0
    modern = _version_tuple(minecraft) >= _version_tuple("1.21.11")
    stock = energy / ("items" if modern else "models/item") / "engine_iron.json"
    return int(_add_christmas_model(stock, "buildcraftenergy:seasonal/engine_chocolate", modern=modern))


def _generate_fabric_christmas_bucket_models(destination_root: Path, *, minecraft: str, platform: str) -> int:
    """Wrap stock Fabric models, leaving vanilla/normal overlays intact when off."""
    if platform != "fabric":
        return 0
    energy = destination_root / "src/main/resources/assets/buildcraftenergy"
    textures = energy / "textures/item/fluid_overlays/christmas"
    if not textures.is_dir():
        return 0
    model_root = energy / "models/item"
    item_root = energy / "items"
    modern = _version_tuple(minecraft) >= _version_tuple("1.21.11")
    generated = 0
    for overlay in sorted(textures.glob("*.png")):
        fuel, heat = overlay.stem.rsplit("_", 1)
        if fuel not in LEGACY_ENERGY_FLUIDS or heat not in ("cool", "hot", "searing"):
            continue
        model_path = f"fluid_overlays/christmas/{overlay.stem}_bucket"
        model_id = f"buildcraftenergy:item/{model_path}"
        normal = (item_root if modern else model_root) / fuel / f"{heat}_bucket.json"
        if not normal.is_file():
            raise ValueError(f"Missing normal Fabric bucket model for {fuel}/{heat}")
        if not _add_christmas_model(normal, model_id, modern=modern):
            continue
        model = {
            "parent": "minecraft:item/generated",
            "textures": {
                "layer0": "minecraft:item/bucket",
                "layer1": f"buildcraftenergy:item/fluid_overlays/christmas/{overlay.stem}",
            },
        }
        _write_generated_text(model_root / f"{model_path}.json", json.dumps(model, indent=2) + "\n")
        generated += 2
    return generated


def generate_target_resources(
    destination_root: Path, *, minecraft: str, family: str, platform: str
) -> int:
    generated = 0
    # Hand-authored version variants must exist before mechanical generation so
    # special item definitions win over one-to-one generated definitions.
    generated += install_versioned_resource_sources(
        destination_root, minecraft=minecraft, family=family
    )
    generated += generate_modern_item_definitions(destination_root, minecraft=minecraft, platform=platform)
    generated += _generate_christmas_engine_model(destination_root, minecraft=minecraft)
    generated += _generate_fabric_christmas_bucket_models(destination_root, minecraft=minecraft, platform=platform)
    generated += generate_legacy_forge_energy_tags(
        destination_root, minecraft=minecraft, family=family, platform=platform
    )
    generated += generate_legacy_ic2_cell_models(
        destination_root, minecraft=minecraft, family=family, platform=platform
    )
    generated += generate_legacy_resources_from_modern_canonical(
        destination_root, minecraft=minecraft, family=family, platform=platform
    )
    if _version_tuple(minecraft) >= _version_tuple("26.4"):
        for path in destination_root.glob("src/main/resources/data/*/tags/fluid/*.json"):
            data = json.loads(path.read_text(encoding="utf-8"))
            values = data.get("values", [])
            def legacy_flowing(entry):
                identifier = entry if isinstance(entry, str) else entry.get("id", "")
                return identifier.startswith("buildcraftenergy:") and identifier.endswith("_flowing")
            filtered = [entry for entry in values if not legacy_flowing(entry)]
            if filtered != values:
                data["values"] = filtered
                path.write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
                generated += 1
    return generated
