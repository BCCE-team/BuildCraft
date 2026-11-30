"""Machine balance settings belong to the independently switched INI configuration."""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[2]


def content(path):
    return (ROOT / path).read_text(encoding="utf-8")


class BalanceIntegrationTest(unittest.TestCase):
    def test_machine_balance_config_is_ini_only(self):
        core = content("source-shared/src/main/java/buildcraft/core/BCCoreConfig.java")
        for key in ("propPumpMaxDistance", "propMarkerMaxDistance", "propMiningMultiplier",
                    "propMiningMaxDepth", "propPumpsConsumeWater"):
            self.assertNotIn(key, core)
        quarry = content("source-shared/src/main/java/buildcraft/builders/BCBuildersConfig.java")
        self.assertNotIn("BCConfigSpec", quarry)
        self.assertIn("BalanceConfig.machineInt", quarry)
        for branch in ("version-src/1.19.2-forge/src/main/java/buildcraft/builders/BCBuilders.java",
                       "version-src/1.20.1-forge/src/main/java/buildcraft/builders/BCBuilders.java",
                       "source-platforms/neoforge/src/main/java/buildcraft/builders/BCBuilders.java"):
            with self.subTest(branch=branch):
                self.assertNotIn("registerConfig(Type.COMMON, ConfigBinding.bind(BCBuildersConfig.config))", content(branch))


if __name__ == "__main__":
    unittest.main()
