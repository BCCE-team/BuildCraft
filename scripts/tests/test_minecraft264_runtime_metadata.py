"""Protect 26.4's loader metadata and JEI development runtime dependency."""
import json
from pathlib import Path
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
from source_config import load_properties, target_layout
from target_matrix import parse_targets
from source_layout import resolve_effective_source, materialize_source_file
from materialize_project import _neoforge_build_gradle


class Minecraft264RuntimeMetadataTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.props = load_properties()

    def metadata(self, target):
        relative = 'src/main/resources/fabric.mod.json'
        layout = target_layout(target, self.props)
        source = resolve_effective_source(layout, self.props, relative)
        self.assertIsNotNone(source)
        with tempfile.TemporaryDirectory() as tmp:
            dest = Path(tmp) / relative
            materialize_source_file(layout, self.props, relative, source, dest)
            return json.loads(dest.read_text(encoding='utf-8'))

    def test_fabric_metadata_matches_target(self):
        current = self.metadata('26.4.1-fabric')
        prior = self.metadata('26.3-fabric')
        for target, metadata in [('26.4.1-fabric', current), ('26.4-fabric', self.metadata('26.4-fabric')), ('26.3-fabric', prior)]:
            self.assertEqual(metadata['depends']['minecraft'], self.props[f'target.{target}.deps.minecraft'])
            self.assertEqual(metadata['custom']['buildcraft:port_target'], target)
            self.assertEqual(metadata['version'], '${version}')
        self.assertEqual(current['depends']['fabricloader'], '>=0.20.1')
        self.assertEqual(current['depends']['fabric-api'], '>=0.170.0')
        for key in ('id', 'provides', 'entrypoints', 'mixins', 'accessWidener', 'suggests'):
            self.assertEqual(current[key], prior[key])
        self.assertNotIn('mezz_config', current['depends'])

    def test_jei_config_is_pinned_per_loader(self):
        for loader, file_id in [('fabric', 'eIOqHf2u'), ('neoforge', 'orSEuevm')]:
            with self.subTest(loader=loader):
                coordinate = self.props[f'target.26.4.1-{loader}.deps.jei_config']
                self.assertEqual(coordinate, f'maven.modrinth:mezzconfig:{file_id}')
                self.assertFalse(self.props.get(f'target.26.3-{loader}.deps.jei_config'))
                adapter = (ROOT / f'build-logic/loaders/{loader}-target.gradle').read_text(encoding='utf-8')
                self.assertIn("includeModule 'curse.maven', 'mezzconfig-1689768'", adapter)
                self.assertIn("optionalProperty('deps.jei_config')", adapter)
                if loader == 'fabric':
                    self.assertIn('add(modRuntime, jeiConfigDependency)', adapter)
                    self.assertLess(adapter.index("if (selectedRecipeViewer == 'jei')"), adapter.index("optionalProperty('deps.jei_config')"))
                else:
                    self.assertIn('localRuntime(jeiConfigDependency)', adapter)
                    self.assertLess(adapter.index("if (jeiRuntimeAvailable && recipeViewerRuntimeEnabled('jei'))"), adapter.index("optionalProperty('deps.jei_config')"))

    def test_2641_neoforge_world_join_has_the_compatible_jei_runtime(self):
        target = '26.4.1-neoforge'
        current = _neoforge_build_gradle(self.props, target)
        pin = 'maven.modrinth:jei:InkqZHxK'
        self.assertEqual(self.props[f'target.{target}.deps.jei'], pin)
        self.assertEqual(self.props[f'target.{target}.compat.jei.runtime.enabled'], 'true')
        self.assertIn(f"compileOnly '{pin}'", current)
        self.assertIn(f"localRuntime '{pin}'", current)
        self.assertIn("localRuntime('maven.modrinth:mezzconfig:orSEuevm')", current)

    def test_world_join_still_fails_if_jei_runtime_is_disabled(self):
        target = '26.4.1-neoforge'
        disabled = {**self.props, f'target.{target}.compat.jei.runtime.enabled': 'false'}
        current = _neoforge_build_gradle(disabled, target)
        pin = self.props[f'target.{target}.deps.jei']
        self.assertIn(f"compileOnly '{pin}'", current)
        self.assertNotIn(f"localRuntime '{pin}'", current)
        self.assertNotIn("localRuntime('maven.modrinth:mezzconfig:", current)
        adapter = (ROOT / 'build-logic/loaders/neoforge-target.gradle').read_text(encoding='utf-8')
        guard = adapter.split("!jeiRuntimeAvailable && ciWorldJoin && recipeViewerRuntimeEnabled('jei')", 1)[1]
        guard = guard.split("dependencies {", 1)[0]
        self.assertIn("tasks.matching { it.name in ['runClient', 'runServer'] }.configureEach", guard)
        self.assertLess(guard.index("doFirst {"), guard.index("throw new GradleException"))

    def test_26_4_is_a_downport_of_the_same_overlay(self):
        targets = {t.id for t in parse_targets(self.props)}
        self.assertTrue({'26.4-fabric', '26.4-neoforge',
                         '26.4.1-fabric', '26.4.1-neoforge'} <= targets)
        for loader in ('fabric', 'neoforge'):
            with self.subTest(loader=loader):
                old = target_layout(f'26.4-{loader}', self.props)
                current = target_layout(f'26.4.1-{loader}', self.props)
                self.assertEqual(self.props[f'target.26.4-{loader}.minecraft.version_range'], '[26.4]')
                self.assertEqual(self.props[f'target.26.4.1-{loader}.minecraft.version_range'], '[26.4.1]')
                self.assertEqual(self.props[f'target.26.3-{loader}.minecraft.version_range'], '[26.3,26.4)')
                self.assertEqual(old.overlay_root, current.overlay_root)
                self.assertIsNone(current.overlay_downport_root)
                if loader == 'fabric':
                    self.assertIsNotNone(old.overlay_downport_root)
                    self.assertEqual(old.layers[-2:], (current.overlay_root, old.overlay_downport_root))
                    for file in ('src/main/resources/fabric.mod.json', 'src/gametest/resources/fabric.mod.json'):
                        self.assertTrue(resolve_effective_source(old, self.props, file).is_relative_to(old.overlay_downport_root))
                else:
                    self.assertIsNone(old.overlay_downport_root)
                    self.assertEqual(old.layers, current.layers)


if __name__ == '__main__':
    unittest.main()
