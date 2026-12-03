#!/usr/bin/env python3
"""Original BC8 engine/gel hardness and mining tags across the shipping matrix."""
import json
from pathlib import Path
import re
import shutil
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
from source_config import load_properties, target_ids, target_layout
from source_lookup import read_materialized_java, resolve_target_source
from source_layout import resolve_effective_source, effective_source_files, materialize_source_file
from java_fixture_support import extract_java_member, run_java_probe

JAVA = 'src/main/java/buildcraft/'
MIXIN = JAVA + 'lib/mixin/WaterGelHardnessMixin.java'
GEL = JAVA + 'factory/block/BlockWaterGel.java'
MINING = JAVA + 'lib/BCMiningTags.java'
STAGES = {'SPREAD_0': 3.0, 'SPREAD_1': 3.0, 'SPREAD_2': 3.0, 'SPREAD_3': 3.0,
          'GELLING_0': 0.6, 'GELLING_1': 0.6, 'GEL': 0.1}
REGISTRIES = {
    'BCBuildersBlocks': ('builders', 'buildcraftbuilders'),
    'BCCoreBlocks': ('core', 'buildcraftcore'),
    'BCEnergyBlocks': ('energy', 'buildcraftenergy'),
    'BCFactoryBlocks': ('factory', 'buildcraftfactory'),
    'BCRoboticsBlocks': ('robotics', 'buildcraftrobotics'),
    'BCSiliconBlocks': ('silicon', 'buildcraftsilicon'),
    'BCTransportBlocks': ('transport', 'buildcrafttransport'),
}

class BlockMiningParity(unittest.TestCase):
    def test_engine_hardness_and_existing_tool_contract(self):
        for target in target_ids():
            with self.subTest(target=target):
                core = read_materialized_java(target, JAVA + 'core/BCCoreBlocks.java')
                engine = re.search(r'ENGINE_BC8\s*=\s*.*?;', core, re.S).group(0)
                self.assertIn('.strength(5.0f).explosionResistance(10.0f)', engine)
                self.assertIn('.requiresCorrectToolForDrops()', engine)
                self.assertNotIn('.strength(25', core)

    def test_complete_static_tag_matches_datagen_and_registered_ids(self):
        props = load_properties()
        for target in target_ids(props):
            with self.subTest(target=target):
                layout = target_layout(target, props)
                folder = 'blocks' if layout.family == 'old' else 'block'
                tag = json.loads(resolve_target_source(target, f'src/main/resources/data/minecraft/tags/{folder}/mineable/pickaxe.json').read_text())
                self.assertFalse(tag['replace'])
                values = tag['values']
                self.assertEqual(len(values), 30)
                self.assertEqual(len(set(values)), len(values))
                self.assertTrue({'buildcraftrobotics:robot_processor', 'buildcraftenergy:mj_dynamo',
                                 'buildcraftbuilders:marker_construction'} <= set(values))
                self.assertNotIn('buildcraftfactory:tank', values)
                helper = read_materialized_java(target, MINING)
                refs = re.findall(r'\b(BC\w+Blocks)\.(\w+)\.get\(\)', helper)
                generated = []
                sources = {cls: read_materialized_java(target, JAVA + f'{module}/{cls}.java')
                           for cls, (module, namespace) in REGISTRIES.items()}
                for cls, field in refs:
                    module, namespace = REGISTRIES[cls]
                    registration = re.search(r'\b' + field + r'\s*=\s*(?:\w+\.)?register\(\s*"([^"\n]+)"', sources[cls])
                    # Some loader implementations use RegistryCompat.registerBlock.
                    if not registration:
                        registration = re.search(r'\b' + field + r'\s*=\s*RegistryCompat\.registerBlock\(\s*[^,]+,\s*"([^"\n]+)"', sources[cls])
                    self.assertIsNotNone(registration, (target, cls, field))
                    generated.append(namespace + ':' + registration.group(1))
                self.assertEqual(generated, values)
                provider_path = resolve_effective_source(layout, props, JAVA + 'lib/BCTagsProvider.java')
                if provider_path is not None:
                    provider = read_materialized_java(target, JAVA + 'lib/BCTagsProvider.java')
                    self.assertIn('tag(BlockTags.MINEABLE_WITH_PICKAXE).add(BCMiningTags.pickaxeBlocks())', provider)
                # No block-specific higher-tier restrictions are introduced.
                for key, path in effective_source_files(layout, props).items():
                    if re.search(r'/tags/blocks?/(?:needs_(?:stone|iron|diamond)_tool|incorrect_for_\w+_tool)\.json$', key):
                        self.assertFalse(any(isinstance(v, str) and v.startswith('buildcraft')
                                             for v in json.loads(path.read_text())['values']), key)

    def test_water_gel_all_stages_and_common_mixin_registration(self):
        for target in target_ids():
            with self.subTest(target=target):
                gel = read_materialized_java(target, GEL)
                stages = dict((stage, float(hardness)) for stage, hardness in re.findall(
                    r'^\s*(SPREAD_[0-3]|GELLING_[01]|GEL)\([\d.]+f,\s*(?:true|false),\s*([\d.]+)f?\)', gel, re.M))
                self.assertEqual(stages, STAGES)
                self.assertIn('.destroyTime(GelStage.SPREAD_0.hardness).explosionResistance(10f)', gel)
                self.assertNotIn('getExplosionResistance(', gel)
                mixin = read_materialized_java(target, MIXIN)
                self.assertIn('@Mixin(BlockBehaviour.BlockStateBase.class)', mixin)
                self.assertIn('@Inject(method = "initCache", at = @At("HEAD"))', mixin)
                self.assertIn('@Shadow @Final @Mutable private float destroySpeed;', mixin)
                cfg = json.loads(resolve_target_source(target, 'src/main/resources/buildcraft.shard-drops.mixins.json').read_text())
                self.assertIn('WaterGelHardnessMixin', cfg['mixins'])
                self.assertNotIn('WaterGelHardnessMixin', cfg['client'])

    def test_glass_and_protected_blocks_remain_unchanged(self):
        for target in target_ids():
            with self.subTest(target=target):
                tank = read_materialized_java(target, JAVA + 'factory/block/BlockTank.java')
                self.assertIn('.strength(0.3f, 10.0f)', tank)
                self.assertNotIn('requiresCorrectToolForDrops()', tank)
                for name in ('factory/block/BlockTube', 'core/block/BlockSpring', 'builders/block/BlockQuarryDrillCollision'):
                    code = read_materialized_java(target, JAVA + name + '.java')
                    self.assertIn('.strength(-1.0F, 3600000.0F)', code)

    def test_runtime_gametest_is_selected_for_all_targets(self):
        props = load_properties()
        base = 'src/gametest/java/buildcraft/gametest/'
        for target in target_ids(props):
            with self.subTest(target=target), tempfile.TemporaryDirectory() as d:
                layout = target_layout(target, props)
                def read(relative):
                    path = resolve_effective_source(layout, props, relative)
                    self.assertIsNotNone(path, relative)
                    out = Path(d) / path.name
                    materialize_source_file(layout, props, relative, path, out)
                    return out.read_text(encoding='utf-8')
                registration = read(base + ('FabricParityGameTests.java' if layout.platform == 'fabric'
                                            else 'CoreIntegrityGameTests.java'))
                self.assertIn('originalMiningHardnessAndPickaxeTags', registration)
                if layout.platform == 'fabric':
                    self.assertIn('buildcraft.gametest.CoreIntegrityGameTests.originalMiningHardnessAndPickaxeTags(helper)',
                                  registration)
                    registration = read(base + 'CoreIntegrityGameTests.java')
                    self.assertIn('public static void originalMiningHardnessAndPickaxeTags(GameTestHelper helper)',
                                  registration)
                self.assertIn('BlockMiningGameTestSupport.verify(helper)', registration)
                body = read(base + 'BlockMiningGameTestSupport.java')
                self.assertIn('Items.WOODEN_PICKAXE', body)
                self.assertIn('isCorrectToolForDrops(state)', body)
                self.assertIn('getDestroySpeed(helper.getLevel()', body)

    @unittest.skipUnless(shutil.which('javac') and shutil.which('java'), 'JDK required')
    def test_actual_mixin_handler_against_state_doubles(self):
        # Execute the real handler body, not a separately implemented hardness formula.
        # The doubles do not prove Mixin application or Minecraft startup.
        src = read_materialized_java('1.19.2-forge', MIXIN)
        handler = extract_java_member(src, 'private void bcce$initWaterGelHardness(')
        gel = read_materialized_java('1.19.2-forge', GEL)
        enum_values = re.search(r'public enum GelStage.*?\{(.*?);', gel, re.S).group(1)
        probe = '''public class Probe {
            static class CallbackInfo {}
            static class BlockWaterGel {
                static final Object PROP_STAGE = new Object();
                enum GelStage { ENUM_VALUES;
                    final float hardness;
                    GelStage(float pitch, boolean spreading, float hardness) {this.hardness=hardness;}
                }
            }
            static class BlockState {
                float destroySpeed; Object block; BlockWaterGel.GelStage stage;
                BlockState(Object b, BlockWaterGel.GelStage s, float base) {block=b;stage=s;destroySpeed=base;}
                Object getBlock() {return block;}
                BlockWaterGel.GelStage getValue(Object property) {if(block instanceof BlockWaterGel)return stage;throw new AssertionError("non-gel property lookup");}
                HANDLER
            }
            public static void main(String[] args) {
                float[] expected = {3f,3f,3f,3f,.6f,.6f,.1f};
                for (BlockWaterGel.GelStage stage : BlockWaterGel.GelStage.values()) {
                    BlockState state = new BlockState(new BlockWaterGel(),stage,3f);
                    state.bcce$initWaterGelHardness(new CallbackInfo());
                    state.bcce$initWaterGelHardness(new CallbackInfo());
                    if (state.destroySpeed != expected[stage.ordinal()]) throw new AssertionError(stage);
                }
                for(float value : new float[]{-1f,0f,.25f,5f,50f}) {
                    BlockState state = new BlockState(new Object(),null,value);
                    state.bcce$initWaterGelHardness(new CallbackInfo());
                    if(state.destroySpeed != value)throw new AssertionError("other block changed");
                }
                System.out.println("gel hardness OK");
            }
        }'''.replace('ENUM_VALUES', enum_values).replace('HANDLER', handler)
        self.assertIn('gel hardness OK', run_java_probe({'Probe.java': probe}, 'Probe'))

if __name__ == '__main__':
    unittest.main()
