"""Generate petroleum EMC defaults and the non-fuel residue valuation rule.

Actual recipes are mapped at runtime by ProjectE and BCCE's optional mappers.
"""
from __future__ import annotations

import json
from pathlib import Path
from source_preprocessor import version_tuple

# Source: BCCE_Fuel_EMC_Values.md, including the empty bucket's 768 EMC.
FUEL_BUCKET_EMC = {
    "oil": (2928, 3468, 4008),
    "oil_heavy": (6528, 7968, 9408),
    "oil_dense": (9408, 11568, 13728),
    "oil_distilled": (3468, 4143, 4818),
    "fuel_gaseous": (1848, 2118, 2388),
    "fuel_light": (7248, 8868, 10488),
    "fuel_dense": (26688, 33168, 39648),
    "fuel_mixed_light": (2928, 3468, 4008),
    "fuel_mixed_heavy": (7680, 9408, 11136),
}
HEAT_NAMES = ("cool", "hot", "searing")
RESIDUE_BUCKET = "buildcraftenergy:oil_residue/cool_bucket"
SEALANT = "buildcrafttransport:waterproof"
# One cold residue bucket makes eight sealants and returns an empty bucket.
# This is a material valuation rule, not an additional crafting recipe.
RESIDUE_SEALANT_YIELD = 8


def _conversion(output: str, ingredients: dict[str, int], *, modern: bool) -> dict:
    if modern:
        return {
            "output": {"type": "projecte:item", "id": output},
            "count": 1,
            "ingredients": [{"type": "projecte:item", "id": item, "amount": amount}
                            for item, amount in sorted(ingredients.items())],
        }
    return {"output": output, "count": 1, "ingredients": dict(sorted(ingredients.items()))}


def _residue_conversions(*, modern: bool) -> dict:
    # Residue is a non-combustible by-product. Material-only distillation
    # cannot determine its EMC consistently with the energy-priced fuels.
    # Let PE price residue from the actual alternative sealant crafts. The
    # inverse valuation cancels the returned bucket and preserves the 8:1 yield.
    rules = [_conversion(RESIDUE_BUCKET, {
        "minecraft:bucket": 1, SEALANT: RESIDUE_SEALANT_YIELD,
    }, modern=modern)]
    # Heat changes do not add material value to non-combustible residue.
    for heat in HEAT_NAMES[1:]:
        bucket = f"buildcraftenergy:oil_residue/{heat}_bucket"
        rules.append(_conversion(bucket, {RESIDUE_BUCKET: 1}, modern=modern))
        rules.append(_conversion(RESIDUE_BUCKET, {bucket: 1}, modern=modern))
    return {"groups": {"residue": {
        "comment": "Non-fuel residue valuation: one bucket plus eight sealants; equal temperature variants. Not gameplay recipes.",
        "conversions": rules,
    }}}


def _fuel_values(*, modern: bool) -> dict:
    items = {f"buildcraftenergy:{fluid}/{heat}_bucket": emc
             for fluid, values in FUEL_BUCKET_EMC.items()
             for heat, emc in zip(HEAT_NAMES, values)}
    if modern:
        return {"after": [{"type": "projecte:item", "id": item, "emc_value": emc}
                          for item, emc in sorted(items.items())]}
    return {"after": dict(sorted(items.items()))}


def _write(path: Path, data: dict) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(data, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")


def generate_projecte_resources(destination_root: Path, *, minecraft: str) -> int:
    modern = version_tuple(minecraft) >= version_tuple("1.20.5")
    destination = destination_root / "src/main/resources/data/buildcraftcompat/pe_custom_conversions"
    # Remove the obsolete build-time recipe snapshot if rematerializing.
    (destination / "bcce_recipes.json").unlink(missing_ok=True)
    _write(destination / "bcce_fuels.json", {
        "comment": "BCCE petroleum bucket EMC: 768 + 0.072 * MJ per bucket. Fixed after mapping.",
        "values": _fuel_values(modern=modern),
    })
    _write(destination / "bcce_residue.json", _residue_conversions(modern=modern))
    return 2
