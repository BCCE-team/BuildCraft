"""Protect 26.4's loader metadata and JEI development runtime dependency."""
import json
from pathlib import Path
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
from source_config import load_properties, target_layout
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
        current = self.metadata('26.4-fabric')
        prior = self.metadata('26.3-fabric')
        for target, metadata in [('26.4-fabric', current), ('26.3-fabric', prior)]:
            self.assertEqual(metadata['depends']['minecraft'], self.props[f'target.{target}.deps.minecraft'])
            self.assertEqual(metadata['custom']['buildcraft:port_target'], target)
            self.assertEqual(metadata['version'], '${version}')
        self.assertEqual(current['depends']['fabricloader'], '>=0.20.1')
        self.assertEqual(current['depends']['fabric-api'], '>=0.169.3')
        for key in ('id', 'provides', 'entrypoints', 'mixins', 'accessWidener', 'suggests'):
            self.assertEqual(current[key], prior[key])
        self.assertNotIn('mezz_config', current['depends'])

    def test_jei_config_is_pinned_per_loader(self):
        for loader, file_id in [('fabric', '10160449'), ('neoforge', '10160450')]:
            with self.subTest(loader=loader):
                coordinate = self.props[f'target.26.4-{loader}.deps.jei_config']
                self.assertEqual(coordinate, f'curse.maven:mezzconfig-1689768:{file_id}')
                self.assertFalse(self.props.get(f'target.26.3-{loader}.deps.jei_config'))
                adapter = (ROOT / f'build-logic/loaders/{loader}-target.gradle').read_text(encoding='utf-8')
                self.assertIn("includeModule 'curse.maven', 'mezzconfig-1689768'", adapter)
                self.assertIn("optionalProperty('deps.jei_config')", adapter)
                if loader == 'fabric':
                    self.assertIn('add(modRuntime, jeiConfigDependency)', adapter)
                    self.assertLess(adapter.index("if (selectedRecipeViewer == 'jei')"), adapter.index("optionalProperty('deps.jei_config')"))
                else:
                    self.assertIn('localRuntime(jeiConfigDependency)', adapter)
                    self.assertLess(adapter.index("if (recipeViewerRuntimeEnabled('jei'))"), adapter.index("optionalProperty('deps.jei_config')"))

    def test_neoforge_standalone_export_preserves_jei_dependency(self):
        current = _neoforge_build_gradle(self.props, '26.4-neoforge')
        previous = _neoforge_build_gradle(self.props, '26.3-neoforge')
        self.assertIn("localRuntime('curse.maven:mezzconfig-1689768:10160450')", current)
        self.assertIn("includeModule 'curse.maven', 'mezzconfig-1689768'", current)
        self.assertNotIn("localRuntime('curse.maven:mezzconfig-1689768:", previous)


if __name__ == '__main__':
    unittest.main()
