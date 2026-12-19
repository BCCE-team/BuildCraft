"""The festive combustion engine uses supplied textures, not a different model."""
import json
import struct
import tempfile
import unittest
from pathlib import Path
import sys

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "scripts"))
from source_config import load_properties
from source_lookup import read_materialized_java, resolve_target_source
from transforms.resources import (
    _generate_christmas_engine_model,
    generate_legacy_resources_from_modern_canonical,
)


class ChristmasEngineTests(unittest.TestCase):
    def test_texture_size_and_engine_only_selection(self):
        path = ROOT / "source-shared/src/main/resources/assets/buildcraftenergy/textures/blocks/engine"
        for face in ("back", "side"):
            with self.subTest(face=face):
                festive = (path / "chocolate" / (face + ".png")).read_bytes()
                normal = (path / "iron" / (face + ".png")).read_bytes()
                self.assertEqual(festive[:8], b"\x89PNG\r\n\x1a\n")
                self.assertEqual(struct.unpack_from(">II", festive, 16), (16, 16))
                self.assertNotEqual(festive, normal)
        for target in load_properties()["targets"].split(","):
            with self.subTest(target=target):
                source = read_materialized_java(
                    target, "src/main/java/buildcraft/core/client/render/RenderEngine_BC8.java"
                )
                for face in ("back", "side"):
                    self.assertIn(f'"blocks/engine/chocolate/{face}"', source.replace("buildcraftenergy:", ""))
                    self.assertIn(f'"blocks/engine/iron/{face}"', source.replace("buildcraftenergy:", ""))
                self.assertIn("ChristmasMode.isActive()", source)
                cases = [line.strip() for line in source.splitlines() if "case " in line]
                for line in cases:
                    if "IRON" not in line:
                        self.assertNotIn("seasonalSprite", line)
                        self.assertNotIn("CHOCOLATE", line)

    def test_body_and_chamber_are_used_by_world_and_inventory_models(self):
        assets = ROOT / "source-shared/src/main/resources/assets/buildcraftenergy"
        textures = assets / "textures/blocks/engine/chocolate"
        for part in ("chamber", "trunk", "trunk_item"):
            data = (textures / f"{part}.png").read_bytes()
            self.assertEqual(struct.unpack_from(">II", data, 16), (16, 16))

        model = json.loads((assets / "models/seasonal/engine_chocolate.json").read_text())
        self.assertEqual(model["parent"], "buildcraftlib:item/engine_base")
        self.assertEqual(model["textures"]["chamber"], "buildcraftenergy:blocks/engine/chocolate/chamber")
        self.assertEqual(model["textures"]["trunk"], "buildcraftenergy:blocks/engine/chocolate/trunk_item")
        block_model = json.loads((assets / "models/seasonal/engine_chocolate_block.json").read_text())
        self.assertEqual(block_model["parent"], "buildcraftlib:block/engine_base")
        self.assertEqual(block_model["textures"]["trunk"], "buildcraftenergy:blocks/engine/chocolate/trunk")

        for target in load_properties()["targets"].split(","):
            with self.subTest(target=target):
                render = read_materialized_java(
                    target, "src/main/java/buildcraft/core/client/render/RenderEngine_BC8.java"
                )
                self.assertIn("blocks/engine/chocolate/chamber", render)
                if "record EngineTextures" in render:
                    self.assertIn("TEX_CHOCOLATE_TRUNK, TEX_CHOCOLATE_CHAMBER", render)
                    self.assertIn("entityCutout(textures.trunk)", render)
                    self.assertIn("entityCutout(textures.chamber)", render)
                    self.assertIn("entityCutout(TEX_LIGHT)", render)
                else:
                    self.assertIn("seasonalSprite(CHOCOLATE_CHAMBER_LOCATION, CHAMBER)", render)
                    if target.endswith("-fabric"):
                        baked = read_materialized_java(
                            target, "src/main/java/buildcraft/fabric/FabricLegacyBakedModels.java"
                        )
                        self.assertIn("blocks/engine/chocolate/trunk", baked)
                        self.assertIn('contains("type=iron")', baked)
                        self.assertIn("!combustion || !ChristmasMode.isActive()", baked)
                    else:
                        event_path = (
                            "src/main/java/buildcraft/core/client/BCCoreClientModEvents.java"
                            if target.endswith("-neoforge") else "src/main/java/buildcraft/core/BCCore.java"
                        )
                        event = read_materialized_java(target, event_path)
                        self.assertIn("createCombustionBlockModel(", event)
                        self.assertIn("blocks/engine/chocolate/trunk", render)


    def test_all_inventory_model_sprites_are_stitched_on_every_target(self):
        relative = "src/main/resources/assets"
        model_path = f"{relative}/buildcraftenergy/models/seasonal/engine_chocolate.json"
        atlas_path = f"{relative}/minecraft/atlases/blocks.json"

        def stitched(sources, texture):
            _, path = texture.split(":", 1)
            for source in sources:
                if source["type"] == "minecraft:single" and source.get("sprite", source["resource"]) == texture:
                    return True
                if source["type"] == "minecraft:directory":
                    directory = source["source"].rstrip("/") + "/"
                    if path.startswith(directory) and path == source["prefix"] + path[len(directory):]:
                        return True
            return False

        for target in load_properties()["targets"].split(","):
            with self.subTest(target=target):
                model = json.loads(resolve_target_source(target, model_path).read_text())
                # Particle is an alias of side; all concrete model sprites must
                # be explicitly stitched because BCCE uses textures/blocks (plural).
                textures = {value for value in model["textures"].values() if not value.startswith("#")}
                self.assertIn("buildcraftenergy:blocks/engine/chocolate/trunk_item", textures)
                for texture in textures:
                    namespace, path = texture.split(":", 1)
                    self.assertTrue(resolve_target_source(target, f"{relative}/{namespace}/textures/{path}.png").is_file())
                if target == "1.19.2-forge":
                    legacy = read_materialized_java(
                        target, "src/main/java/buildcraft/energy/BCEnergySprites.java"
                    )
                    for texture in textures:
                        _, path = texture.split(":", 1)
                        self.assertIn(f'event.addSprite(new ResourceLocation(BCEnergy.MODID, "{path}"))', legacy)
                    continue
                if target == "1.20.1-forge":
                    with tempfile.TemporaryDirectory() as work:
                        generate_legacy_resources_from_modern_canonical(
                            Path(work), minecraft="1.20.1", family="old", platform="forge"
                        )
                        atlas = json.loads((Path(work) / atlas_path).read_text())
                else:
                    atlas = json.loads(resolve_target_source(target, atlas_path).read_text())
                for texture in textures:
                    self.assertTrue(stitched(atlas["sources"], texture), f"{target} does not stitch {texture}")

    def test_fabric_bootstrap_registers_the_version_specific_model_predicate(self):
        for target in load_properties()["targets"].split(","):
            if not target.endswith("-fabric"):
                continue
            with self.subTest(target=target):
                client = read_materialized_java(
                    target, "src/main/java/buildcraft/energy/client/FabricEnergyClient.java"
                )
                self.assertNotIn("FabricChristmasItemModels", client)
                if target in ("1.20.1-fabric", "1.21.1-fabric"):
                    self.assertIn("ChristmasItemModels.register(BCEnergyBlocks.ENGINE_IRON_ITEM.get())", client)
                    self.assertIn("for (var bucket : BCEnergyFluids.OIL_BUCKET)", client)
                    self.assertIn("ChristmasItemModels.register(bucket.get())", client)
                    self.assertNotIn("rangeProperties()", client)
                else:
                    self.assertIn("ChristmasItemModels.register(PlatformClientRegistration.rangeProperties())", client)
                    self.assertNotIn("BCEnergyFluids.OIL_BUCKET", client)

    def test_inventory_model_preserves_old_and_new_stock_fallbacks(self):
        for version in ("1.19.2", "1.20.1", "1.21.1", "1.21.11", "26.4.1"):
            with self.subTest(version=version), tempfile.TemporaryDirectory() as work:
                root = Path(work)
                assets = root / "src/main/resources/assets/buildcraftenergy"
                festive = assets / "models/seasonal/engine_chocolate.json"
                festive.parent.mkdir(parents=True)
                festive.write_text("{}")
                modern = version in ("1.21.11", "26.4.1")
                normal = assets / ("items" if modern else "models/item") / "engine_iron.json"
                normal.parent.mkdir(parents=True)
                stock = {"model": {"type": "minecraft:model", "model": "buildcraftenergy:item/engine_iron"}} \
                    if modern else {"parent": "buildcraftlib:item/engine_base"}
                normal.write_text(json.dumps(stock))
                self.assertEqual(_generate_christmas_engine_model(root, minecraft=version), 1)
                self.assertEqual(_generate_christmas_engine_model(root, minecraft=version), 0)
                data = json.loads(normal.read_text())
                if modern:
                    self.assertEqual(data["model"]["fallback"], stock["model"])
                    self.assertEqual(data["model"]["entries"][0]["model"]["model"],
                                     "buildcraftenergy:seasonal/engine_chocolate")
                else:
                    self.assertEqual(data["parent"], stock["parent"])
                    self.assertEqual(data["overrides"][-1]["model"], "buildcraftenergy:seasonal/engine_chocolate")
