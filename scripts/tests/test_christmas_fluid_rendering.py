"""Seasonal petroleum sprites, atlas integration and Fabric bucket presentation."""
from __future__ import annotations

import json
from pathlib import Path
import sys
import tempfile
import unittest

from PIL import Image

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "scripts"))
from source_config import load_properties, target_layout
from source_layout import resolve_effective_source
from transforms.resources import (
    LEGACY_ENERGY_FLUIDS,
    _generate_fabric_christmas_bucket_models,
)

PREFIX = "assets/buildcraftenergy/"
ATLAS = "blocks/fluids/christmas"
SEASONS = ("cool", "hot", "searing")


class ChristmasFluidRenderingTest(unittest.TestCase):
    def test_all_original_palettes_have_animated_sheets_with_liquid_alpha(self):
        assets = ROOT / "source-shared/src/main/resources" / PREFIX / "textures"
        for fraction in LEGACY_ENERGY_FLUIDS:
            for index, heat in enumerate(SEASONS):
                for part, width in (("still", 16), ("flow", 32)):
                    with self.subTest(fraction=fraction, heat=heat, part=part):
                        sprite = assets / ATLAS / fraction / f"{heat}_{part}.png"
                        normal = assets / "blocks/fluids" / fraction / sprite.name
                        with Image.open(sprite) as festive, Image.open(normal) as stock:
                            self.assertEqual((width, 32 * width), festive.size)
                            self.assertEqual((254, 254), festive.getchannel("A").getextrema())
                            # The seasonal palettes are separate images, not overrides
                            # of assets other palettes and resource packs already use.
                            self.assertNotEqual(stock.tobytes(), festive.tobytes())
                        animation = json.loads(Path(str(sprite) + ".mcmeta").read_text())["animation"]
                        self.assertEqual(3 - index, animation.get("frametime", 1))
                        self.assertEqual(index < 2, animation.get("interpolate", False))
                bucket = assets / "item/fluid_overlays/christmas" / f"{fraction}_{heat}.png"
                with Image.open(bucket) as icon:
                    self.assertEqual((16, 16), icon.size)
                    self.assertEqual((3, 3, 13, 6), icon.getbbox())

    def test_target_atlases_contain_seasonal_sheets(self):
        properties = load_properties()
        canonical = ROOT / "source-families/1.21.X/src/main/resources/assets/minecraft/atlases/blocks.json"
        for target in properties["targets"].split(","):
            layout = target_layout(target, properties)
            with self.subTest(target=target):
                if target == "1.19.2-forge":
                    sprite_reg = resolve_effective_source(layout, properties,
                        "src/main/java/buildcraft/energy/BCEnergySprites.java")
                    self.assertIn('if (ChristmasMode.isActive())', sprite_reg.read_text())
                    self.assertIn('event.addSprite(new ResourceLocation(BCEnergy.MODID, path + "_flow"))', sprite_reg.read_text())
                else:
                    # The 1.20.1 Forge atlas is explicitly downported from the canonical one.
                    atlas = resolve_effective_source(layout, properties,
                        "src/main/resources/assets/minecraft/atlases/blocks.json") or canonical
                    sources = json.loads(atlas.read_text())["sources"]
                    self.assertIn({"type": "minecraft:directory", "source": ATLAS,
                                   "prefix": f"{ATLAS}/"}, sources)

    def test_fabric_chocolate_bucket_has_upright_model_and_unchanged_stock_fallback(self):
        for minecraft in ("1.20.1", "1.21.1", "1.21.11", "26.4.1"):
            with self.subTest(minecraft=minecraft), tempfile.TemporaryDirectory() as work:
                tmp = Path(work)
                assets = tmp / "src/main/resources" / PREFIX
                modern = minecraft in ("1.21.11", "26.4.1")
                normal = assets / ("items" if modern else "models/item") / "fuel_gaseous/cool_bucket.json"
                normal.parent.mkdir(parents=True)
                default = {"type": "minecraft:model", "model": "buildcraftenergy:item/fluid_overlays/gas_bucket"}
                stock = {"model": default} if modern else {"parent": default["model"]}
                normal.write_text(json.dumps(stock))
                sprite = assets / "textures/item/fluid_overlays/christmas/fuel_gaseous_cool.png"
                sprite.parent.mkdir(parents=True)
                sprite.touch()
                self.assertEqual(2, _generate_fabric_christmas_bucket_models(
                    tmp, minecraft=minecraft, platform="fabric"))
                self.assertEqual(0, _generate_fabric_christmas_bucket_models(
                    tmp, minecraft=minecraft, platform="fabric"))
                data = json.loads(normal.read_text())
                if modern:
                    self.assertEqual(default, data["model"]["fallback"])
                    self.assertEqual("buildcraftenergy:christmas_chocolate", data["model"]["property"])
                    choice = data["model"]["entries"][0]["model"]["model"]
                else:
                    self.assertEqual(stock["parent"], data["parent"])
                    self.assertEqual({"buildcraftenergy:christmas_chocolate": 1.0}, data["overrides"][0]["predicate"])
                    choice = data["overrides"][0]["model"]
                model = assets / "models" / (choice.split(":", 1)[1] + ".json")
                self.assertEqual("minecraft:item/generated", json.loads(model.read_text())["parent"])


if __name__ == "__main__":
    unittest.main()
