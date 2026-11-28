#!/usr/bin/env python3
"""Offline regression tests for the 1.21.1 Fabric renderer.

These check the effective source/resources and execute the isolated legacy
normal codec with javac. They do not replace a real Fabric client render test.
"""
import json
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
from source_config import load_properties, target_layout, target_ids
from source_layout import materialize_target, resolve_effective_source


class LegacyFabricRendering(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.tmp = tempfile.TemporaryDirectory(prefix='bc-render-1211-')
        cls.addClassCleanup(cls.tmp.cleanup)
        cls.tree = materialize_target('1.21.1-fabric', Path(cls.tmp.name) / 'effective')
        cls.assets = cls.tree / 'src/main/resources/assets'
        cls.java_root = cls.tree / 'src/main/java/buildcraft'

    def java(self, path):
        return (self.java_root / path).read_text(encoding='utf-8')

    def model(self, identifier):
        namespace, path = identifier.split(':', 1)
        return json.loads((self.assets / namespace / 'models' / (path + '.json')).read_text())

    def texture(self, identifier):
        namespace, path = identifier.split(':', 1)
        return self.assets / namespace / 'textures' / (path + '.png')

    def test_engine_geometry_and_variants(self):
        variants = json.loads((self.assets / 'buildcraftcore/blockstates/engine.json').read_text())['variants']
        base = self.model('buildcraftlib:block/engine_base')
        self.assertEqual(len(base['elements']), 2)
        self.assertEqual(base['textures']['particle'], '#back')
        self.assertEqual(len(variants), 10)
        self.assertEqual(len({entry['model'] for entry in variants.values()}), 5)
        for variant, entry in variants.items():
            with self.subTest(variant=variant):
                model = self.model(entry['model'])
                self.assertEqual(model['parent'], 'buildcraftlib:block/engine_base')
                for slot in ('back', 'side'):
                    self.assertTrue(self.texture(model['textures'][slot]).is_file())
        legacy = self.java('fabric/FabricLegacyBakedModels.java')
        self.assertIn('for (Direction facing : Direction.values())', legacy)
        self.assertIn('engine.getCurrentFacing()', legacy)
        self.assertIn('rotate(Direction.UP, facing, 0.5F, 0.5F, 0.5F)', legacy)

    def test_animated_engine_sprites_available_in_atlas(self):
        source = self.java('core/client/render/RenderEngine_BC8.java')
        section = source.split('void reloadAtlas(', 1)[1].split('public static void reloadSprites', 1)[0]
        sprites = re.findall(r'atlas\.getSprite\(ResourceLocation\.parse\("([^"]+)"\)\)', section)
        self.assertEqual(len(sprites), 15)
        atlas = json.loads((self.assets / 'minecraft/atlases/blocks.json').read_text())
        atlas_resources = {source.get('resource') for source in atlas['sources']}
        for sprite in sprites:
            with self.subTest(sprite=sprite):
                self.assertTrue(self.texture(sprite).is_file())
                self.assertIn(sprite, atlas_resources)

    def test_legacy_layers_and_registration(self):
        layers = self.java('fabric/FabricBlockTransparency.java')
        for block in ('FRAME', 'CONSTRUCTION_MARKER', 'TANK_BLOCK', 'MARKER_PATH', 'MARKER_VOLUME'):
            self.assertIn(block + '.get()', layers)
        models = self.java('fabric/FabricLegacyBakedModels.java')
        self.assertIn('HEAT_GLASS, BlendMode.SOLID', models)
        self.assertIn('TABLE_GLASS, BlendMode.CUTOUT', models)
        self.assertIn('blendMode(BlendMode.TRANSLUCENT)', models)
        self.assertIn('glass.equals(quad.getSprite().contents().name())', models)
        fluids = self.java('energy/client/FabricEnergyFluidRendering.java')
        self.assertEqual(fluids.count('putFluids('), 2)
        self.assertIn('RenderType.translucent()', fluids)

    def test_model_lifecycle_and_cache_order(self):
        source = self.java('fabric/FabricModelLifecycle263.java')
        for call in ('FabricLegacyBakedModels.register()', 'context.addModels(id.id())',
                     'manager.getModel(id.id())', 'ModelHolderRegistry.onModelBake(',
                     'VariablePartLed.onTextureStitchPost(', 'PipeModelCacheAll.clearModels()',
                     'BCSiliconModels.clearAtlasDependentCaches()', 'atlasGeneration++',
                     'client.levelRenderer.allChanged()'):
            self.assertIn(call, source)
        self.assertLess(source.index('SpriteUtil.clearAtlasCache()'), source.index('ModelHolderRegistry.reloadVariableModels()'))
        self.assertLess(source.index('ModelHolderRegistry.onModelBake('), source.index('atlasGeneration++'))
        self.assertIn('bakedGeneration != generation', self.java('lib/client/model/ModelPluggableItem.java'))
        self.assertIn('END_CLIENT_TICK.register(FabricModelLifecycle263::refreshIfAtlasChanged)',
                      self.java('fabric/BuildCraftFabric263Client.java'))
        static = self.java('lib/client/model/ModelHolderStatic.java')
        self.assertIn('reloadStandaloneFromResources();', static)
        self.assertIn('event.getModels().get(getBakedModelLocation())', static)

    def test_fluid_shard_empty_and_filled_models(self):
        empty = self.model('buildcraftcore:item/fragile_fluid_shard')
        self.assertNotIn('layer1', empty['textures'])
        override, = empty['overrides']
        self.assertEqual(override['predicate'], {'buildcraftcore:has_fluid': 1})
        filled = self.model(override['model'])
        self.assertEqual(filled['textures']['layer0'], empty['textures']['layer0'])
        self.assertTrue(self.texture(filled['textures']['layer1']).is_file())
        self.assertIn('getFluid(stack).isEmpty() ? 0F : 1F', self.java('core/client/FabricCoreClient.java'))

    def test_laser_colour_precision_and_light(self):
        buffer = self.java('lib/client/render/laser/LaserCompiledBuffer.java')
        self.assertIn('private final int[] colours;', buffer)
        self.assertIn('int c = colours[i];', buffer)
        self.assertIn('colourData.toIntArray()', buffer)
        self.assertIn('buffer.setLight(lmap)', buffer)
        self.assertIn('bufferBuilder.setLight(lmap)', self.java('lib/client/render/laser/LaserCompiledList.java'))
        world = self.java('core/client/CoreWorldGeometry.java')
        self.assertIn('context.positionMatrix()', world)
        self.assertIn('modelView.pushMatrix().identity()', world)
        self.assertIn('modelView.popMatrix()', world)
        self.assertIn('finally {', world)

    @unittest.skipUnless(shutil.which('javac') and shutil.which('java'), 'JDK required')
    def test_normal_codec_runs_on_jdk(self):
        source = self.java('lib/client/model/MutableVertex.java')
        methods = [re.search(pattern, source, re.S).group(0) for pattern in (
            r'public MutableVertex normali\(int combined\) \{.*?\n    \}',
            r'public int normalToPackedInt\(\) \{.*?\n    \}',
            r'private static int normalAsByte\(float norm, int offset\) \{.*?\n    \}',
        )]
        test = Path(self.tmp.name) / 'MutableVertex.java'
        test.write_text('public class MutableVertex { float normal_x, normal_y, normal_z;\n' + '\n'.join(methods) + '''
            public static void main(String[] args) {
                float[][] samples = {{1,0,0},{-1,0,0},{0,1,0},{0,-1,0},{0,0,1},{0,0,-1},
                    {0.5F,-0.5F,0.25F},{-0.707F,0.707F,0}};
                for (float[] s : samples) {
                    var v = new MutableVertex();
                    v.normal_x=s[0]; v.normal_y=s[1]; v.normal_z=s[2];
                    v.normali(v.normalToPackedInt());
                    if (Math.abs(v.normal_x-s[0])>1F/127F || Math.abs(v.normal_y-s[1])>1F/127F
                        || Math.abs(v.normal_z-s[2])>1F/127F) throw new AssertionError();
                }
                if (new MutableVertex().normali(0x80).normal_x != -1) throw new AssertionError();
            }
        }''')
        subprocess.run(['javac', str(test)], check=True, capture_output=True)
        subprocess.run(['java', '-cp', str(test.parent), 'MutableVertex'], check=True, capture_output=True)
        self.assertIn('restoreMissingNormals();', self.java('lib/client/model/MutableQuad.java'))

    def test_target_isolation(self):
        props = load_properties()
        selected = target_layout('1.21.1-fabric', props).family_platform_downport_root
        self.assertIsNotNone(selected)
        self.assertEqual([target for target in target_ids(props) if selected in target_layout(target, props).layers],
                         ['1.21.1-fabric'])
        for rel in ('src/main/java/buildcraft/fabric/FabricLegacyBakedModels.java',
                    'src/main/resources/assets/buildcraftcore/blockstates/engine.json'):
            self.assertEqual(resolve_effective_source(target_layout('1.21.1-fabric', props), props, rel), selected / rel)


if __name__ == '__main__':
    unittest.main()
