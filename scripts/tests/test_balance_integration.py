"""Machine and robot balance uses the regular editor backed by separate INI files."""
from pathlib import Path
import unittest
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[2]


def content(path):
    return (ROOT / path).read_text(encoding="utf-8")


class BalanceIntegrationTest(unittest.TestCase):
    def test_ini_generation_runtime_and_migration(self):
        with tempfile.TemporaryDirectory() as temporary:
            work = Path(temporary)
            classes = work / "classes"
            classes.mkdir()
            balance = ROOT / "source-shared/src/main/java/buildcraft/lib/balance"
            tests = ROOT / "scripts/tests"
            java = balance.parent.parent
            sources = list((java / "api/v2/config").glob("*.java"))
            sources += [java / p for p in ("lib/internal/config/ConfigurationRegistry.java", "lib/platform/config/BCConfigSpec.java",
                "lib/platform/config/ConfigBinding.java", "lib/platform/config/LegacyToml.java", "lib/net/ConfigurationWire.java",
                "lib/client/config/ConfigurationTree.java", "lib/client/config/ConfigurationBalanceNavigation.java")]
            subprocess.run(["javac", "--release", "17", "-d", str(classes), *map(str, sources),
                            str(balance / "BalanceIni.java"), str(balance / "BalanceConfig.java"), str(balance / "EntityBalanceMode.java"),
                            str(tests / "BalanceIniTester.java"), str(tests / "BalanceConfigRuntimeTester.java"),
                            str(tests / "BalanceNavigationTester.java")],
                           check=True, timeout=60)
            subprocess.run(["java", "-cp", str(classes), "BalanceIniTester"], cwd=work, check=True, timeout=30)
            navigation = work / "navigation"
            navigation.mkdir()
            subprocess.run(["java", "-cp", str(classes), "buildcraft.lib.client.config.BalanceNavigationTester"],
                           cwd=navigation, check=True, timeout=30)
            for mode in ("editor", "fresh", "restart", "panel-migration", "panel-precedence", "switches", "default-off"):
                with self.subTest(mode=mode):
                    game = work / ("editor" if mode == "restart" else mode)
                    game.mkdir(exist_ok=True)
                    subprocess.run(["java", "-cp", str(classes), "BalanceConfigRuntimeTester", mode], cwd=game, check=True, timeout=30)
                    for name in ("bcce-machine-balance.ini", "bcce-robotics-balance.ini"):
                        self.assertTrue((game / "config/buildcraft" / name).is_file())
                        self.assertFalse((game / "config" / name).exists())
                        self.assertRegex((game / "config/buildcraft" / name).read_text(), r"(?m)^use_config = (true|false)$")

    def test_shared_runtime_on_all_configured_targets(self):
        from scripts.source_config import target_ids
        import sys
        sys.path.insert(0, str(ROOT / "scripts"))
        from source_lookup import read_materialized_java
        for target in target_ids():
            with self.subTest(target=target):
                def read(relative):
                    return read_materialized_java(target, "src/main/java/buildcraft/" + relative + ".java")
                balance = read("lib/balance/BalanceConfig")
                self.assertIn("ConfigurationRegistry.INSTANCE.installBalanceStorage", balance)
                self.assertIn("Section.BALANCE", balance)
                self.assertIn('Section.WORLD, List.of("Operating Modes", "Robotics")', balance)
                self.assertIn("ConfigurationRegistry.INSTANCE.robotPanelEnabled()", balance)
                self.assertIn("ApplyPolicy.WORLD_RESTART", balance)
                registry = read("lib/internal/config/ConfigurationRegistry")
                self.assertIn("balanceStorage.stageEditorChanges", registry)
                self.assertIn("propertiesValues(scope, next)", registry)
                store = read("lib/balance/BalanceIni")
                self.assertIn('"bcce-machine-balance.ini"', store)
                self.assertIn('"bcce-robotics-balance.ini"', store)
                self.assertIn('configRoot.resolve("buildcraft")', store)
                self.assertIn('synchronizeSchema(kind, rawFiles.get(kind)', store)
                self.assertIn('hasCustomValues(kind, raw)', store)
                self.assertIn('if (machineKey ? !machinesEnabled : !robotsEnabled) return;', registry)
                screen = read("lib/client/config/BuildCraftConfigurationScreen")
                navigation = read("lib/client/config/ConfigurationBalanceNavigation")
                self.assertIn('List.of(group, "General")', balance)
                self.assertIn('definition.category().equals(category) && !enabled(id, edited)', navigation)
                self.assertIn('category == null || !query.isBlank()', navigation)
                self.assertIn('lockedBalanceSwitch()', screen)
                self.assertIn('enableBalanceButton=addWidget(createButton(tr("enable_balance")', screen)
                self.assertIn('(VALUE_TOP+bottom-TAB_HEIGHT)/2', screen)
                self.assertIn('drawTabFrame(f,bounds.x(),bounds.y(),bounds.width()', screen)
                self.assertIn('drawTabFrame(f,x,TAB_TOP,w,selected,hovered,enabled,count)', screen)
                self.assertIn('.filter(this::inSection).filter(this::balanceEditable)', screen)
                self.assertIn('List<ConfigDefinition> filtered=locked!=null?List.of()', screen)
                self.assertIn('thenComparing(d->!ConfigurationBalanceNavigation.isSwitch(d.id()))', screen)
                self.assertIn('edited.put(locked,"true")', screen)
                self.assertNotIn('if(locked.size()==2) nodes.clear()', screen)
                lifecycle = read("lib/internal/config/ConfigurationLifecycle")
                self.assertIn("ConfigurationRegistry.INSTANCE.openWorld(root)", lifecycle)
                self.assertIn("balanceStorage.migrateWorld(nextFile)", registry)
                self.assertIn("BCBuildersConfig.reloadConfig", lifecycle)

    def test_builder_entity_balance_schema_on_all_targets(self):
        import sys
        sys.path.insert(0, str(ROOT / "scripts"))
        from source_config import target_ids
        from source_lookup import read_materialized_java
        results = {}
        for target in target_ids():
            with self.subTest(target=target):
                prefix = "src/main/java/buildcraft/"
                schema = read_materialized_java(target, prefix + "lib/balance/BalanceIni.java")
                mode = read_materialized_java(target, prefix + "lib/balance/EntityBalanceMode.java")
                variant = (schema, mode)
                if variant not in results:
                    with tempfile.TemporaryDirectory() as temporary:
                        work = Path(temporary)
                        (work / "BalanceIni.java").write_text(schema, encoding="utf-8")
                        (work / "EntityBalanceMode.java").write_text(mode, encoding="utf-8")
                        (work / "SchemaProbe.java").write_text('''import buildcraft.lib.balance.BalanceIni;
public class SchemaProbe {
    public static void main(String[] args) {
        for (var p : BalanceIni.runtimeParameters()) {
            if (p.section().equals("machine.buildcraftbuilders:builder") && p.key().startsWith("entity_")) {
                System.out.println(p.key() + ":" + p.defaultValue() + ":" + p.minimum() + ":" + p.maximum());
            }
        }
    }
}
''', encoding="utf-8")
                        subprocess.run(["javac", "--release", "17", "-d", str(work),
                                        *map(str, work.glob("*.java"))], check=True, timeout=60)
                        result = subprocess.run(["java", "-cp", str(work), "SchemaProbe"],
                                                capture_output=True, text=True, check=True, timeout=30)
                        results[variant] = result.stdout.strip().splitlines()
                buffer_mode = target in {"1.21.1-fabric", "1.21.1-neoforge", "1.21.11-neoforge"}
                key = "entity_required_buffer_fraction" if buffer_mode else "entity_action_energy_mj"
                expected = key + (":1.0:0.0:1.0" if buffer_mode else ":4.0:0.001:100000.0")
                self.assertEqual(results[variant], [expected])
                builder = read_materialized_java(target, prefix + "builders/snapshot/BlueprintBuilder.java")
                self.assertIn('"' + key + '"', builder)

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
