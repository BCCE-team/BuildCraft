#!/usr/bin/env python3
"""Verify that Fabric Loader's declared mixins exist in the selected source layers."""
import json
from pathlib import Path
import sys
import unittest

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
from source_config import load_properties, target_ids, target_layout
from source_layout import resolve_effective_source


class FabricMixinManifestTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.props = load_properties()
        cls.targets = [t for t in target_ids(cls.props) if t.endswith('-fabric')]

    def source(self, target, relative):
        path = resolve_effective_source(target_layout(target, self.props), self.props, relative)
        self.assertIsNotNone(path, f'{target}: missing effective source {relative}')
        return path

    def config(self, target, name):
        return json.loads(self.source(target, 'src/main/resources/' + name).read_text(encoding='utf-8'))

    def test_every_registered_mixin_has_an_effective_class(self):
        self.assertIn('1.21.1-fabric', self.targets)
        for target in self.targets:
            with self.subTest(target=target):
                manifest = self.config(target, 'fabric.mod.json')
                for entry in manifest['mixins']:
                    name = entry if isinstance(entry, str) else entry['config']
                    cfg = self.config(target, name)
                    for side in ('mixins', 'client', 'server'):
                        for mixin in cfg.get(side, []):
                            qualified = cfg['package'] + '.' + mixin
                            path = self.source(target, 'src/main/java/' + qualified.replace('.', '/') + '.java')
                            code = path.read_text(encoding='utf-8')
                            self.assertIn('@Mixin', code, f'{target}: {qualified} is not a mixin')

    def test_gui_accessor_is_registered_only_where_supported(self):
        name = 'buildcraft.fabric263.mixins.json'
        legacy = self.config('1.21.1-fabric', name)
        modern = self.config('1.21.11-fabric', name)
        self.assertIn('GuiGraphicsStateAccess', modern['client'])
        self.assertEqual(legacy['client'], [m for m in modern['client'] if m != 'GuiGraphicsStateAccess'])
        self.assertEqual(legacy['mixins'], modern['mixins'])
        self.assertTrue(legacy['required'])
        self.assertEqual(legacy['injectors']['defaultRequire'], 1)
        self.assertEqual(legacy['compatibilityLevel'], 'JAVA_21')
        self.assertEqual(
            self.source('1.21.1-fabric', 'src/main/resources/' + name),
            target_layout('1.21.1-fabric', self.props).family_platform_downport_root / 'src/main/resources' / name,
        )


if __name__ == '__main__':
    unittest.main()
