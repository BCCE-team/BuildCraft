"""Check pinned optional PneumaticCraft dev runtimes and standalone exports."""
from pathlib import Path
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
from source_config import load_properties, target_ids
from materialize_project import _write_gradle_project, _forge_build_gradle

PINS = {
    '1.19.2-forge': 'maven.modrinth:ncAcdgk7:yl0p1Hfn',
    '1.20.1-forge': 'maven.modrinth:ncAcdgk7:ohRZqkHb',
    '1.21.1-neoforge': 'maven.modrinth:ncAcdgk7:C6xCLJPt',
}


class PneumaticCraftDevRuntimeTests(unittest.TestCase):
    def test_pins_are_only_configured_for_supported_targets(self):
        props = load_properties()
        self.assertEqual('true', props['common.dev_pneumaticcraft'])
        self.assertTrue(PINS.keys() <= set(target_ids(props)))
        for target in target_ids(props):
            with self.subTest(target=target):
                self.assertEqual(PINS.get(target, ''), props.get(f'target.{target}.deps.pneumaticcraft', ''))
        self.assertTrue(props['target.1.19.2-forge.deps.patchouli'])

    def test_shared_runtime_gate_preserves_ci_isolation(self):
        common = (ROOT / 'build-logic/common-target.gradle').read_text()
        self.assertIn("booleanProperty('dev_pneumaticcraft', true) && defaultDevRuntime ? optionalProperty('deps.pneumaticcraft') : ''", common)
        self.assertIn('def defaultDevRuntime = !classicPipesWorldJoin && !classicPipesGameTest', common)
        self.assertIn("classicPipesRuntimeProfile in ['default', 'all']", common)
        self.assertIn("!booleanProperty('use_production_jar_runtime', false)", common)
        self.assertIn('devPneumaticCraftDependency: devPneumaticCraftDependency', common)

    def test_loader_dependencies_are_runtime_only(self):
        for loader, expected in {
            'forge': 'runtimeOnly(fg.deobf(bc.devPneumaticCraftDependency)) { transitive = false }',
            'neoforge': 'localRuntime(bc.devPneumaticCraftDependency) { transitive = false }',
        }.items():
            with self.subTest(loader=loader):
                text = (ROOT / f'build-logic/loaders/{loader}-target.gradle').read_text()
                self.assertIn('if (bc.devPneumaticCraftDependency) {', text)
                self.assertIn(expected, text)
                self.assertEqual(2 if loader == 'neoforge' else 3, text.count('bc.devPneumaticCraftDependency'))
        forge = (ROOT / 'build-logic/loaders/forge-target.gradle').read_text()
        self.assertIn("bc.devPneumaticCraftDependency && minecraftVersion == '1.19.2'", forge)
        self.assertIn("if (pneumaticCraftNeedsPatchouli || (forestryCompatEnabled && runtimeEnabled('forestry', true)))", forge)
        fabric = (ROOT / 'build-logic/loaders/fabric-target.gradle').read_text()
        self.assertNotIn('devPneumaticCraftDependency', fabric)

    def test_standalone_export_uses_same_pins_and_runtime_gate(self):
        props = load_properties()
        for target in target_ids(props):
            if target.endswith('-fabric'):
                continue  # Standalone exports currently support Forge/NeoForge only.
            with self.subTest(target=target), tempfile.TemporaryDirectory() as tmp:
                directory = Path(tmp)
                _write_gradle_project(directory, props, target)
                build = (directory / 'build.gradle').read_text()
                self.assertIn(f"providers.gradleProperty('deps.pneumaticcraft').getOrElse('{PINS.get(target, '')}').trim()", build)
                gate = build.split('def pneumaticCraftRequested = ', 1)[1].split('def pneumaticCraftDependency', 1)[0]
                for token in ("gradleProperty('dev_pneumaticcraft')", 'getOrElse(true)', '!gameTestRunRequested', "!providers.gradleProperty('ci_world_join')", "!providers.gradleProperty('use_production_jar_runtime')", "in ['default', 'all']"):
                    self.assertIn(token, gate)
                expected = 'runtimeOnly(fg.deobf(pneumaticCraftDependency))' if target.endswith('-forge') else 'localRuntime(pneumaticCraftDependency)'
                self.assertIn(f'if (pneumaticCraftDependency) {expected} {{ transitive = false }}', build)
        props['common.dev_pneumaticcraft'] = 'false'
        self.assertIn("gradleProperty('dev_pneumaticcraft').map { it.toBoolean() }.getOrElse(false)", _forge_build_gradle(props, '1.19.2-forge'))

    def test_legacy_patchouli_does_not_depend_on_forestry(self):
        props = load_properties()
        target = '1.19.2-forge'
        patchouli = props[f'target.{target}.deps.patchouli']
        build = _forge_build_gradle(props, target)
        self.assertEqual(1, build.count(f"runtimeOnly fg.deobf('{patchouli}')"))
        props[f'target.{target}.compat.forestry.enabled'] = 'false'
        build = _forge_build_gradle(props, target)
        self.assertIn("if (pneumaticCraftDependency) {\n        def patchouliDependency", build)
        self.assertIn(f"gradleProperty('deps.patchouli').getOrElse('{patchouli}').trim()", build)
        self.assertIn('runtimeOnly fg.deobf(patchouliDependency)', build)
        self.assertNotIn(f"compileOnly fg.deobf('{patchouli}')", build)


if __name__ == '__main__':
    unittest.main()
