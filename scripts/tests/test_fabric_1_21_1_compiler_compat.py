#!/usr/bin/env python3
"""Offline regression checks for the 1.21.1 Fabric port, not a game compilation."""
from pathlib import Path
import re
import shutil
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
from source_config import load_properties, target_layout
from source_layout import materialize_target, resolve_effective_source
from minecraft_compat_fixture import parse_sources


class Fabric1211CompilerCompatibilityTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.props = load_properties()
        cls.temp = tempfile.TemporaryDirectory(prefix='bc-fabric-1211-compile-')
        cls.addClassCleanup(cls.temp.cleanup)
        cls.tree = materialize_target('1.21.1-fabric', Path(cls.temp.name) / 'effective')

    def java(self, path):
        return (self.tree / 'src/main/java/buildcraft' / path).read_text(encoding='utf-8')

    def test_build_layer_order_matches_materializer(self):
        gradle = (ROOT / 'build-logic/common-target.gradle').read_text(encoding='utf-8')
        roots = re.search(r'def sourceLayers = \[(.*?)\]\.findAll', gradle, re.S)
        self.assertIsNotNone(roots)
        names = [name.strip() for name in roots.group(1).split(',')]
        fields = {
            'sharedSourceRoot': 'shared_root', 'familyBaseSourceRoot': 'family_base_root',
            'familySourceRoot': 'family_root', 'familyDownportSourceRoot': 'family_downport_root',
            'platformSourceRoot': 'platform_root', 'familyPlatformBaseSourceRoot': 'family_platform_base_root',
            'familyPlatformSourceRoot': 'family_platform_root',
            'familyPlatformDownportSourceRoot': 'family_platform_downport_root',
            'targetOverlayRoot': 'overlay_root',
        }
        self.assertIn('sourceLayers.reverse().collect', gradle)
        self.assertIn("optionalProperty('source.family_downport_root')", gradle)
        self.assertIn("optionalProperty('source.family_platform_downport_root')", gradle)
        for target in self.props['targets'].split(','):
            with self.subTest(target=target):
                layout = target_layout(target, self.props)
                roots = tuple(p for name in names if (p := getattr(layout, fields[name])) is not None)
                self.assertEqual(roots, layout.layers)
                relative = ('src/main/resources/buildcraft.accesswidener' if layout.platform == 'fabric'
                            else 'src/main/resources/META-INF/accesstransformer.cfg')
                gradle_file = next((p / relative for p in reversed(roots) if (p / relative).is_file()), None)
                self.assertIsNotNone(gradle_file)
                self.assertEqual(gradle_file, resolve_effective_source(layout, self.props, relative))

    def test_legacy_access_widener(self):
        relative = 'src/main/resources/buildcraft.accesswidener'
        layout = target_layout('1.21.1-fabric', self.props)
        selected = resolve_effective_source(layout, self.props, relative)
        self.assertEqual(selected, layout.family_platform_downport_root / relative)
        aw = (self.tree / relative).read_text(encoding='utf-8')
        self.assertEqual(aw, selected.read_text(encoding='utf-8'))
        for entry in (
            'accessible method net/minecraft/client/renderer/block/model/ItemOverrides <init> ()V',
            'accessible field net/minecraft/world/item/BucketItem content Lnet/minecraft/world/level/material/Fluid;',
            'accessible field net/minecraft/client/gui/screens/inventory/AbstractContainerScreen leftPos I',
            'accessible field net/minecraft/client/gui/screens/inventory/AbstractContainerScreen topPos I',
        ):
            self.assertIn(entry, aw)
        self.assertNotIn('BlockModelWrapper', aw)

    def test_replacer_uses_live_vanilla_container_slots(self):
        menu = self.java('builders/gui/MenuReplacer.java')
        self.assertIn('new BuildersItemContainer263(snapshot, from, to)', menu)
        self.assertIn('filteredSlot(Container handler', menu)
        self.assertIn('new Slot(handler, index, x, y)', menu)
        self.assertIn('handler.canPlaceItem(index, stack)', menu)
        self.assertEqual(menu.count('filteredSlot(machineInventory,'), 3)
        self.assertNotIn('SlotItemHandler', menu)

    def test_tooltip_world_is_side_safe(self):
        proxy = self.java('lib/BCLibProxy.java')
        self.assertIn('getEnvironmentType() == EnvType.CLIENT ? ClientAccess.getPlayer() : null', proxy)
        for name in ('ItemSnapshot', 'ItemSchematicSingle'):
            tooltip = self.java(f'builders/item/{name}.java').split('void appendHoverText(', 1)[1]
            self.assertIn('BCLibProxy.getClientPlayer()', tooltip)
            self.assertIn('tooltipPlayer == null ? null : tooltipPlayer.level()', tooltip)
            self.assertNotIn('context.getLevel()', tooltip)

    def test_native_signatures(self):
        arrow = self.java('lib/inventory/ItemTransactorHelper.java')
        self.assertIn('import net.minecraft.world.entity.projectile.AbstractArrow;', arrow)
        self.assertNotIn('projectile.arrow.AbstractArrow', arrow)
        self.assertEqual(self.java('energy/BCEnergyFluids.java').count('.noCollission()'), 2)
        self.assertIn('Level level = context.level();', self.java('lib/internal/mj/MjApi2PlatformBridge.java'))
        self.assertIn('import net.minecraft.core.HolderLookup;', self.java('robotics/entity/EntityRobot.java'))
        render = self.java('lib/platform/client/PlatformClientRegistration.java')
        self.assertIn('BlockEntityRenderers.register(type, factory);', render)
        self.assertIn('EntityRendererRegistry.register(type, factory);', render)
        self.assertNotIn('Blocknet.', render)

    def test_robot_pipe_storage_matches_fabric_reference(self):
        station = self.java('robotics/DockingStationPipe.java')
        def adapter(source):
            return source.split('private final FluidStorage<FluidStack> injectableFluidPipe', 1)[1].split('public DockingStationPipe()', 1)[0].strip()
        reference = (ROOT / 'source-family-platforms/26.X/fabric/src/main/java/buildcraft/robotics/DockingStationPipe.java').read_text(encoding='utf-8')
        self.assertEqual(adapter(station), adapter(reference))
        self.assertIn('simulate ? FluidAction.SIMULATE : FluidAction.EXECUTE', station)
        self.assertIn('? injectableFluidPipe : null', station)
        self.assertNotIn('import buildcraft.lib.compat.neoforge263.fluids.IFluidHandler;', station)

    def test_inherited_junit_sources_use_legacy_minecraft_identifier(self):
        paths = ('buildcraft/lib/fluid/FabricTankStateTest.java',
                 'buildcraft/lib/internal/api/v2/FabricApiV2PortTester.java')
        for path in paths:
            with self.subTest(path=path):
                relative = 'src/test/java/' + path
                actual = (self.tree / relative).read_text(encoding='utf-8')
                canonical = (ROOT / 'source-family-platforms/26.X/fabric' / relative).read_text(encoding='utf-8')
                # Both suites must remain present, with all assertions intact.
                self.assertIn('import net.minecraft.resources.Identifier;', canonical)
                self.assertEqual(re.sub(r'\bIdentifier\b', 'ResourceLocation', canonical), actual)
                self.assertGreater(actual.count('@Test'), 0)

    @unittest.skipUnless(shutil.which('javac') and shutil.which('java'), 'JDK required')
    def test_all_java_source_sets_parse(self):
        roots = [self.tree / 'src' / name / 'java' for name in ('main', 'test', 'gametest')]
        result = parse_sources(roots)
        print(result, flush=True)
        self.assertEqual(result.count('0 errors (parse only)'), len(roots), result)


if __name__ == '__main__':
    unittest.main()
