"""Protect real GameTest discovery and migrated assertions on Minecraft 26.4.

These checks materialize the maintained GameTest source sets and verify their
registrations. They are not a substitute for compiling/running a game server.
"""
from collections import Counter
import json
from pathlib import Path
import re
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
from source_config import load_properties, target_layout
from source_layout import effective_source_files, materialize_source_file, resolve_effective_source
from transforms.gametest import generate_gametest_registry
from transforms.minecraft264_gametest import migrate_gametest_calls

GAME = 'src/gametest/'
JAVA = GAME + 'java/buildcraft/gametest/'
FABRIC_ANNOTATION = re.compile(r'^\s*(@GameTest(?:\([^)]*\))?)\s+public void (\w+)\(GameTestHelper \w+\)', re.M)
MARKER = re.compile(r'^\s*// bc-gametest-v2: (\{[^\n]+\})$', re.M)


class Minecraft264GameTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        tmp = tempfile.TemporaryDirectory(prefix='bcce-264-gametest-')
        cls.addClassCleanup(tmp.cleanup)
        cls.root = Path(tmp.name)
        props = load_properties()
        for version in ('26.3', '26.4.1'):
            for loader in ('fabric', 'neoforge'):
                target = version + '-' + loader
                layout = target_layout(target, props)
                dest = cls.root / target
                for relative, source in effective_source_files(layout, props).items():
                    if relative.startswith(GAME):
                        materialize_source_file(layout, props, relative, source, dest / relative)
                generate_gametest_registry(dest, minecraft=version, family=layout.family, platform=loader)

    def code(self, target, name):
        return (self.root / target / JAVA / (name + '.java')).read_text(encoding='utf-8')

    def markers(self, target):
        entries = []
        for path in (self.root / target / GAME / 'java').rglob('*.java'):
            source = path.read_text(encoding='utf-8')
            for marker in MARKER.findall(source):
                entry = json.loads(marker)
                self.assertRegex(source, r'public static void ' + re.escape(entry['method']) + r'\(GameTestHelper \w+\)')
                entries.append(entry)
        return sorted(entries, key=lambda entry: (entry['test_namespace'], entry['method'], entry['owner']))

    def test_fabric_packs_match_resource_and_data_formats(self):
        props = load_properties()
        for version in ('26.1.2', '26.2', '26.3', '26.4', '26.4.1'):
            target = version + '-fabric'
            with self.subTest(target=target):
                layout = target_layout(target, props)
                relative = 'src/main/resources/pack.mcmeta'
                source = resolve_effective_source(layout, props, relative)
                self.assertIsNotNone(source)
                path = self.root / target / relative
                materialize_source_file(layout, props, relative, source, path)
                pack = json.loads(path.read_text(encoding='utf-8'))['pack']
                for key in ('pack_format', 'min_format', 'max_format', 'forge:resource_pack_format'):
                    self.assertEqual(pack[key], float(props[f'target.{target}.pack.resource_format']))
                self.assertEqual(pack['forge:data_pack_format'], float(props[f'target.{target}.pack.data_format']))

    def test_neoforge_preserves_functions_instances_and_metadata(self):
        before = self.markers('26.3-neoforge')
        after = self.markers('26.4.1-neoforge')
        self.assertGreaterEqual(len(after), 227)
        self.assertEqual(before, after)
        generated = self.code('26.4.1-neoforge', 'BuildCraftGeneratedGameTests')
        expected = Counter((e['method'].lower(), e['owner'] + '::' + e['method']) for e in after)
        registered = Counter(re.findall(r'registry\.register\(Identifier\.fromNamespaceAndPath\([^,]+, "([^"]+)"\), helper -> invoke\(helper, ([\w.:]+)\)\);', generated))
        self.assertEqual(expected, registered)
        self.assertEqual(generated.count('event.registerTest('), len(after))
        self.assertEqual(generated.count('net.minecraft.world.level.Level.OVERWORLD,'), len(after))
        self.assertEqual(generated.count('Rotation.NONE, false, 1, 1, false, 1'), len(after))
        # Removing only the new vanilla TestData arguments must restore the
        # old registry byte-for-byte, including structure names and timeouts.
        self.assertEqual(generated.replace('                net.minecraft.world.level.Level.OVERWORLD,\n', '')
                         .replace('Rotation.NONE, false, 1, 1, false, 1', 'Rotation.NONE'),
                         self.code('26.3-neoforge', 'BuildCraftGeneratedGameTests'))
        for structure in ('empty3x3x3', 'empty7x3x7'):
            self.assertTrue((self.root / '26.4.1-neoforge' / GAME / 'resources/data/buildcraftlib/structure' / (structure + '.nbt')).is_file())
        print(f'NeoForge: {len(after)} unchanged GameTest IDs and metadata')

    def fabric_entries(self, target):
        metadata = json.loads((self.root / target / GAME / 'resources/fabric.mod.json').read_text(encoding='utf-8'))
        entrypoints = metadata['entrypoints']['fabric-gametest']
        entries = []
        for entrypoint in entrypoints:
            path = self.root / target / GAME / 'java' / (entrypoint.replace('.', '/') + '.java')
            source = path.read_text(encoding='utf-8')
            methods = FABRIC_ANNOTATION.findall(source)
            self.assertTrue(methods, entrypoint)
            for annotation, method in methods:
                # Fabric API 26.4.1 requires public, non-static, single-helper methods.
                entries.append((entrypoint, method, annotation))
                structure = re.search(r'structure\s*=\s*"buildcraftlib:([^"]+)"', annotation)
                if structure:
                    self.assertTrue((self.root / target / GAME / 'resources/data/buildcraftlib/gametest/structure' / (structure.group(1) + '.snbt')).is_file())
        self.assertEqual(len(entries), len({(owner, method) for owner, method, _ in entries}))
        return metadata, sorted(entries)

    def test_fabric_preserves_all_discoverable_annotations(self):
        old, before = self.fabric_entries('26.3-fabric')
        new, after = self.fabric_entries('26.4.1-fabric')
        self.assertGreaterEqual(len(after), 232)
        self.assertEqual(old['id'], new['id'])
        self.assertEqual(old['entrypoints'], new['entrypoints'])
        self.assertEqual(before, after)
        self.assertEqual(new['depends']['minecraft'], '26.4.1')
        self.assertEqual(new['depends']['java'], '>=25')
        # Every delegated static test body remains reachable from its wrapper.
        parity = self.code('26.4.1-fabric', 'FabricParityGameTests')
        calls = re.findall(r'([A-Z]\w+GameTests)\.(\w+)\(helper\);', parity)
        self.assertTrue(calls)
        sources = {p.stem: p.read_text(encoding='utf-8') for p in
                   (self.root / '26.4.1-fabric' / GAME / 'java').rglob('*.java')}
        for owner, method in calls:
            self.assertIn(owner, sources)
            self.assertRegex(sources[owner], r'public static void ' + re.escape(method) + r'\(GameTestHelper \w+\)')
        print(f'Fabric: {len(after)} unchanged GameTest annotations across {len(new["entrypoints"]["fabric-gametest"])} entrypoints')

    def test_single_fluid_family_assertions_keep_registration_contracts(self):
        for loader in ('fabric', 'neoforge'):
            with self.subTest(loader=loader):
                code = self.code('26.4.1-' + loader, 'BuildCraftGameTests')
                for expected in ('source.getFlowing(7)', '!source.getSource().isSource()',
                                 'source.getSource().getType() != source', 'flowing.isSource()',
                                 'flowing.getType() != source', 'flowing.getAmount() != 7',
                                 'BuiltInRegistries.FLUID.getValue(fluidId) != source',
                                 'BuiltInRegistries.ITEM.getValue(source.getBucket())',
                                 'source.getSource().createLegacyBlock().getBlock()',
                                 'flowing.createLegacyBlock().getBlock()'):
                    self.assertIn(expected, code)
                for registry in ('OIL_SOURCE', 'OIL_BLOCK', 'OIL_BUCKET'):
                    self.assertIn(f'BCEnergyFluids.{registry}.get(index).getId()', code)
                self.assertNotIn('expectedFlowingId', code)
                self.assertNotIn('source.getFlowing()', code)
                self.assertIn('source.bcPhysics() != BCEnergyFluids.OIL_TYPE.get(index)' if loader == 'neoforge' else
                              'BCEnergyFluids.allFluids.get(index) != source', code)

    def test_pump_and_bucket_tests_use_native_fluid_and_item_identity(self):
        neo = self.code('26.4.1-neoforge', 'BuildCraftLogicGameTests')
        self.assertNotIn('getFluidType().getFluidType()', neo)
        self.assertNotIn('oil.getFluidType()', neo)
        self.assertNotRegex(neo, r'readField\(pump, "scanFluid"\)\)\.getFluidType\(')
        self.assertIn('tank.getFluidAmount() == 1_000 && tank.getFluidType() == oil', neo)
        self.assertIn('readField(pump, "scanFluid") == BCEnergyFluids.OIL_SOURCE.get(0).get()', neo)
        for loader in ('fabric', 'neoforge'):
            code = self.code('26.4.1-' + loader, 'BuildCraftLogicGameTests')
            self.assertNotIn('new ItemStack(fuel.getBucket())', code)
            self.assertEqual(code.count('BuiltInRegistries.ITEM.getValue(fuel.getBucket())'), 2)
            self.assertIn('player.getItemInHand(InteractionHand.MAIN_HAND).is(Items.BUCKET)', code)
            self.assertIn('menu.getCarried().is(Items.BUCKET)', code)
            self.assertIn('tank.getFluidAmount() == 1_000 && tank.getFluidType() == Fluids.WATER', code)

    def test_world_source_assertions_are_not_weakened(self):
        for loader in ('fabric', 'neoforge'):
            target = '26.4.1-' + loader
            code = self.code(target, 'WaterloggingGameTests')
            self.assertIn('!wet.getFluidState().isSource()', code)
            self.assertIn('!stored.getFluidState().isSource()', code)
            code = self.code(target, 'BuildCraftGameTests')
            for pos in ('oilPos', 'waterPos'):
                self.assertIn(f'!helper.getLevel().getFluidState(helper.absolutePos({pos})).isSource()', code)
            code = self.code(target, 'SystemFluidReconfigurationGameTests')
            self.assertEqual(code.count('helper.getLevel().getFluidState(absolute).isSource()'), 2)
            self.assertIn('helper.getLevel().getFluidState(helper.absolutePos(intake)).isSource()',
                          self.code(target, 'BuildCraftLogicGameTests'))

    def test_older_targets_and_main_source_are_not_rewritten(self):
        old = self.code('26.3-neoforge', 'BuildCraftLogicGameTests')
        self.assertIn('tank.getFluidType().getFluidType() == oil.getFluidType()', old)
        self.assertIn('new ItemStack(fuel.getBucket())', old)
        old_fabric = self.code('26.3-fabric', 'BuildCraftGameTests')
        self.assertIn('source.getFlowing()', old_fabric)
        self.assertIn('expectedFlowingId', old_fabric)
        self.assertEqual(migrate_gametest_calls(old, relative='src/main/java/example/BuildCraftLogicGameTests.java', platform='neoforge'), old)


if __name__ == '__main__':
    unittest.main()
