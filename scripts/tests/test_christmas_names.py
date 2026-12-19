"""Christmas display hooks survive every loader/version overlay."""
from pathlib import Path
import json
import sys
import unittest

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "scripts"))
from source_config import load_properties
from source_lookup import read_materialized_java


class ChristmasNameTests(unittest.TestCase):
    def test_selected_sources_expose_holiday_names(self):
        for target in load_properties()["targets"].split(","):
            with self.subTest(target=target):
                def assert_hook(name, needle):
                    src = read_materialized_java(target, f"src/main/java/buildcraft/{name}.java")
                    self.assertIn(needle, src, f"{target}: {name}")

                assert_hook("energy/BCEnergyFluids", "ChristmasNames.festiveBucketName(")
                assert_hook("lib/item/MultiBlockItem", "ChristmasNames.engineItemName(")
                assert_hook("energy/tile/TileEngineIron_BC8", "ChristmasNames.engineNameKey(")
                assert_hook("energy/client/gui/GuiEngineIron_BC8", "ChristmasNames.engineNameKey(")
                assert_hook("compat/jade/BuildCraftJadePlugin", "ChristmasNames.festiveFluidName(")
                assert_hook("energy/fluid/BCLiquidBlock", "ChristmasNames.festiveFluidDescription(")
                if target.endswith("-fabric"):
                    assert_hook("energy/BCEnergyFluids", "ChristmasNames.fluidName(")
                elif target in {"26.4-neoforge", "26.4.1-neoforge"}:
                    assert_hook("lib/fluid/BCFluid", "ChristmasNames.festiveFluidDescription(")
                else:
                    assert_hook("energy/fluid/BCFluidType", "ChristmasNames.festiveFluidDescription(")

    def test_original_chocolate_translation_keys(self):
        lang = json.loads((ROOT / "source-shared/src/main/resources/assets/buildcraft/lang/en_us.json")
                          .read_text(encoding="utf-8"))
        engine_key = "buildcraft.christmas.tile.engineIron.name"
        names = (ROOT / "source-shared/src/main/java/buildcraft/energy/event/ChristmasNames.java"
                 ).read_text(encoding="utf-8")
        self.assertIn(f'private static final String ENGINE = "{engine_key}";', names)
        self.assertEqual("Chocolate Engine", lang[engine_key])
        self.assertEqual("%s Bucket", lang["buildcraft.christmas.bucket"])
        for heat, prefix in enumerate(("Melted", "Bubbling", "Searing")):
            key = f"buildcraft.christmas.buildcraft.fluid.heat_{heat}"
            self.assertIn(prefix, lang[key])
            self.assertIn("%s", lang[key])
        for path in ("oil", "oil_residue", "oil_heavy", "oil_dense", "oil_distilled", "fuel",
                     "fuel_dense", "fuel_light", "fuel_mixed_heavy", "fuel_mixed_light", "fuel_gaseous"):
            self.assertIn(f"buildcraft.christmas.fluid.{path}", lang)


if __name__ == "__main__":
    unittest.main()
