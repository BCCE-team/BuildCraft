#!/usr/bin/env python3
"""Offline checks for legacy bucket layering and installed pluggable materials."""
import json
from pathlib import Path
import re
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
from source_config import load_properties, target_ids, target_layout
from source_layout import materialize_target, resolve_effective_source


class Fabric1211Materials(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.tmp = tempfile.TemporaryDirectory(prefix='bc-fabric-1211-materials-')
        cls.addClassCleanup(cls.tmp.cleanup)
        cls.props = load_properties()
        cls.layout = target_layout('1.21.1-fabric', cls.props)
        cls.tree = materialize_target('1.21.1-fabric', Path(cls.tmp.name) / 'effective')
        cls.assets = cls.tree / 'src/main/resources/assets'
        cls.bucket_models = cls.assets / 'buildcraftenergy/models/item'
        cls.java_root = cls.tree / 'src/main/java/buildcraft'

    def test_all_30_bucket_models_preserve_shell_and_fluid(self):
        material = (ROOT / 'source-shared/src/main/java/buildcraft/energy/fluid/BoatFluidMaterial.java').read_text()
        tiers = {f: int(t) for f, t in re.findall(r'"([a-z_]+)"\s*,\s*new int\[\]\s*\{\d+,\s*\d+,\s*(\d+)\}', material)}
        self.assertEqual(len(tiers), 10)
        self.assertEqual(sum(3 - v for v in tiers.values()), 10)
        for family, gas_from in tiers.items():
            for i, tier in enumerate(('cool', 'hot', 'searing')):
                with self.subTest(family=family, tier=tier):
                    model = json.loads((self.bucket_models / family / f'{tier}_bucket.json').read_text())
                    overlay = f'item/fluid_overlays/{family}_{tier}'
                    self.assertEqual(model['textures'], {
                        'layer0': 'minecraft:item/bucket',
                        'layer1': 'buildcraftenergy:' + overlay,
                    })
                    self.assertTrue((self.assets / 'buildcraftenergy/textures' / (overlay + '.png')).is_file())
                    if i >= gas_from:
                        self.assertEqual(model['parent'], 'buildcraftenergy:item/fluid_overlays/gas_bucket')
                    else:
                        self.assertEqual(model['parent'], 'minecraft:item/generated')
                    self.assertNotIn('display', model)
        parent = json.loads((self.bucket_models / 'fluid_overlays/gas_bucket.json').read_text())
        self.assertEqual(parent['display']['gui']['rotation'], [0, 0, 180])
        self.assertEqual(len(parent['display']), 8)

    def test_facade_does_not_attenuate_source_alpha(self):
        code = (self.java_root / 'silicon/client/model/plug/PlugBakerFacade.java').read_text()
        # Texture alpha remains in the source BakedQuad, and tint indices still
        # identify the correct facade side for biome-aware block colours.
        self.assertIn('new MutableQuad().fromBakedBlock(quad)', code)
        self.assertIn('quad.setTint(tint * Direction.values().length + key.side.ordinal())', code)
        self.assertNotIn('.multColour', code)
        self.assertNotIn('.colour_a =', code)
        self.assertIn('quad.toBakedBlock()', code)

    def test_lens_shading_preserves_source_alpha_and_geometry_pass(self):
        code = (self.java_root / 'silicon/client/model/plug/PlugBakerLens.java').read_text()
        self.assertIn('key.isFilter ? filterCutout : lensCutout', code)
        self.assertIn('key.isFilter ? filterTranslucent : lensTranslucent', code)
        self.assertIn('MutableQuad baked = new MutableQuad(quad);', code)
        self.assertIn('baked.multShade();', code)
        self.assertIn('result.add(baked.toBakedBlock());', code)
        self.assertNotRegex(code, r'\.colour_a\s*=')
        self.assertNotIn('multColour', code)
        # Follow the real RGB shading implementation to its alpha multiplier.
        vertex = (self.java_root / 'lib/client/model/MutableVertex.java').read_text()
        self.assertIn('return multColourd(MutableQuad.diffuseLight(normal_x, normal_y, normal_z));', vertex)
        self.assertIn('return multColouri(by, by, by, 255);', vertex)
        self.assertIn('colour_a = (short) (colour_a * a / 255);', vertex)

    def test_patch_layer_is_exclusive_to_fabric_1211(self):
        layer = self.layout.family_platform_downport_root
        self.assertEqual([target for target in target_ids(self.props)
                          if layer in target_layout(target, self.props).layers], ['1.21.1-fabric'])
        for name in ('PlugBakerFacade', 'PlugBakerLens'):
            rel = Path(f'src/main/java/buildcraft/silicon/client/model/plug/{name}.java')
            self.assertEqual(resolve_effective_source(self.layout, self.props, rel), layer / rel)


if __name__ == '__main__':
    unittest.main()
