"""Regression checks for the next compiler-driven 26.4 migration.

These verify generated sources and event wiring, not Minecraft/JVM compilation.
"""
from pathlib import Path
import re
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
from source_config import load_properties, target_layout
from source_layout import resolve_effective_source, materialize_source_file
from transforms.minecraft264 import upgrade_minecraft_264_apis


class RemainingCompilerErrorsTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.props = load_properties()
        cls.tmp = tempfile.TemporaryDirectory()

    @classmethod
    def tearDownClass(cls):
        cls.tmp.cleanup()

    def materialized(self, target, name):
        layout = target_layout(target, self.props)
        rel = 'src/main/java/buildcraft/' + name + '.java'
        source = resolve_effective_source(layout, self.props, rel)
        self.assertIsNotNone(source, (target, rel))
        dest = Path(self.tmp.name) / target / rel
        materialize_source_file(layout, self.props, rel, source, dest)
        return dest.read_text(encoding='utf-8')

    def test_custom_tooltip_hook_is_invoked_with_live_graphics(self):
        for loader in ('fabric', 'neoforge'):
            target = '26.4.1-' + loader
            base = self.materialized(target, 'lib/gui/GuiBC8')
            self.assertIn('protected void extractTooltip(GuiGraphicsExtractor guiGraphics, int mouseX, int mouseY)', base)
            self.assertNotIn('super.extractTooltip(', base)
            self.assertLess(base.index('super.extractRenderState(guiGraphics)'), base.index('extractTooltip(guiGraphics, mouseX, mouseY);'))
            self.assertLess(base.index('extractTooltip(guiGraphics, mouseX, mouseY);'), base.index('activeGraphics = null;'))
            self.assertIn('mainGui.currentMenu.shouldFullyOverride()', base)
            for name in ('factory/gui/GuiAutoCraftItems', 'factory/gui/GuiTank', 'robotics/gui/GuiRobotProcessor', 'silicon/gui/GuiAdvancedCraftingTable'):
                self.assertIn('super.extractTooltip(', self.materialized(target, name))
            component_base = self.materialized(target, 'lib/gui/ContainerScreenBase')
            self.assertEqual(component_base.count('extractTooltip(guiGraphics, mouseX, mouseY);'), 1)

    def test_gas_quads_and_dispenser_use_new_api(self):
        for loader in ('fabric', 'neoforge'):
            target = '26.4.1-' + loader
            gas = self.materialized(target, 'lib/client/render/fluid/RisingGasRenderer')
            self.assertIn('output.put(info.layer(), x, y, z, quad, tint, brightness, light)', gas)
            self.assertNotIn('output.put(x, y, z', gas)
            stripes = self.materialized(target, 'transport/stripes/StripesHandlerDispenser')
            self.assertIn('DispenseBehavior.dispense(entry.value(), source, stack.copy())', stripes)
            self.assertIn('placeItemBackInInventory(remainder, net.minecraft.util.Prediction.SERVER_ONLY)', stripes)
            self.assertIn('removeItemNoUpdate(i)', stripes)

    def test_neoforge_client_registry_handlers_guard_event_phase(self):
        for name in ('builders/BCBuilders', 'core/client/BCCoreClientModEvents', 'energy/BCEnergyClientProxy', 'factory/BCFactory', 'robotics/BCRobotics', 'silicon/BCSilicon', 'transport/BCTransportEventDist'):
            text = self.materialized('26.4.1-neoforge', name)
            with self.subTest(name=name):
                for obsolete in ('RegisterMenuScreensEvent', 'RegisterRangeSelectItemModelPropertyEvent', 'EntityRenderersEvent.RegisterRenderers', 'RegisterColorHandlersEvent.ItemTintSources', 'RegisterDebugEntriesEvent'):
                    self.assertNotIn(obsolete, text)
                self.assertIn('ClientRegistries.MENU_SCREEN', text)
                handlers = re.findall(r'public static void \w+\(RegisterEvent (\w+)\) \{\s*([^\n]+)', text)
                self.assertTrue(handlers)
                for arg, first_line in handlers:
                    self.assertIn(f'{arg}.getRegistryKey().equals(ClientRegistries.', first_line)
                    self.assertIn('return;', first_line)
        adapter = self.materialized('26.4.1-neoforge', 'lib/platform/client/PlatformClientRegistration')
        for key in ('MENU_SCREEN', 'BLOCK_ENTITY_RENDERER', 'ENTITY_RENDERER', 'RANGE_SELECT_ITEM_MODEL_PROPERTY_TYPE', 'ITEM_TINT_SOURCE_TYPE'):
            self.assertIn(f'event.getRegistryKey().equals(ClientRegistries.{key})', adapter)
            self.assertIn(f'Registry.register(BuiltInClientRegistries.{key}', adapter)
        debug = self.materialized('26.4.1-neoforge', 'core/client/BCCoreClientModEvents')
        self.assertIn('AppendDebugScreenProfilesEvent', debug)
        self.assertIn('event.includeInProfile(BUILDCRAFT_TARGET_DEBUG', debug)
        self.assertIn('RenderTickListener.renderDebugInfo(displayer)', debug)
        robotics = self.materialized('26.4.1-neoforge', 'robotics/BCRobotics')
        for model in ('ROBOT_MODEL', 'ROBOT_POWER_MODEL', 'BOARD_MODEL'):
            self.assertIn('PlatformClientRegistration.rangeProperties(event).register(' + model, robotics)
        self.assertIn('PlatformClientRegistration.tintSources(event).register(', robotics)

    def test_neoforge_fluid_model_extensions_and_sounds(self):
        proxy = self.materialized('26.4.1-neoforge', 'energy/BCEnergyClientProxy')
        for expected in ('event.register(source, model)', 'event.register(BCEnergyFluids.SPOUT_OIL_SOURCE.get(), model)', 'IClientFluidExtensions extensions', 'event.registerFluid(extensions, BCEnergyFluids.OIL_SOURCE.get(i).get())', 'event.registerFluid(extensions, BCEnergyFluids.SPOUT_OIL_SOURCE.get())', 'modifyFogColor(', 'modifyFogRender(', 'getRenderOverlayTexture('):
            self.assertIn(expected, proxy)
        for obsolete in ('IClientFluidTypeExtensions', 'registerFluidType(', 'event.register(model,'):
            self.assertNotIn(obsolete, proxy)
        for name in ('energy/BCEnergyFluids', 'lib/misc/SoundUtil'):
            text = self.materialized('26.4.1-neoforge', name)
            self.assertNotIn('SoundActions.BUCKET_FILL', text)
        self.assertIn('getPickupSound().orElse(null)', self.materialized('26.4.1-neoforge', 'lib/misc/SoundUtil'))
        self.assertIn('import net.minecraft.world.level.LevelReader;', self.materialized('26.4.1-neoforge', 'lib/fluid/BCFluid'))

    def test_neoforge_rendering_and_registry_imports(self):
        target = '26.4.1-neoforge'
        self.assertIn('texture.sampler()', self.materialized(target, 'lib/client/sprite/GuiSpriteRender2612'))
        self.assertIn('getScaledXPos(minecraft.getWindow())', self.materialized(target, 'builders/client/tooltip/BlueprintTooltipOverlay'))
        self.assertIn('dumpAllSprites(', self.materialized(target, 'lib/client/sprite/SpriteHolderRegistry'))
        self.assertNotIn('import net.neoforged.neoforge.fluids.FluidType;', self.materialized(target, 'compat/jei/BuildCraftJeiPlugin'))

    def test_neoforge_264_menu_payloads_use_provider_hook(self):
        target = '26.4.1-neoforge'
        self.assertEqual(self.props['target.' + target + '.deps.neoforge'], '26.4.1.3-beta')
        self.assertEqual(self.props['target.' + target + '.neoforge.version_range'], '[26.4.1.3-beta,)')
        factory = self.materialized(target, 'lib/platform/registry/PlatformMenus')
        self.assertIn('IMenuTypeExtension.create(factory::create)', factory)
        self.assertNotIn('IContainerFactory', factory)
        helper = self.materialized(target, 'lib/platform/registry/MenuPayloadOpening')
        self.assertIn('player.openMenu(new MenuProvider()', helper)
        self.assertLess(helper.index('provider.writeClientSideData('), helper.index('payload.accept('))
        table = self.materialized(target, 'silicon/tile/TileAssemblyTable')
        self.assertIn('MenuPayloadOpening.open(splayer, this, buffer -> buffer.writeBlockPos(worldPosition))', table)
        gate = self.materialized(target, 'silicon/plug/PluggableGate')
        self.assertIn('MenuPayloadOpening.open(splayer, this, buf -> {', gate)
        self.assertLess(gate.index('buf.writeBlockPos(pos)'), gate.index('buf.writeEnum(side)'))
        old = self.materialized('26.3-neoforge', 'silicon/tile/TileAssemblyTable')
        self.assertIn('splayer.openMenu(this, buffer -> buffer.writeBlockPos(worldPosition))', old)
        fabric = self.materialized('26.4.1-fabric', 'silicon/tile/TileAssemblyTable')
        self.assertNotIn('MenuPayloadOpening', fabric)

    def test_neoforge_264_loader_pin_migrates_remaining_abi(self):
        target = '26.4.1-neoforge'
        tile = self.materialized(target, 'lib/block/BlockBCTile_Neptune')
        self.assertNotIn('public void onNeighborChange(', tile)
        self.assertIn('tileBC.onNeighbourBlockChanged(state, neighbourPos)', tile)
        self.assertIn('tileBC.neighbourBlockChanged(state, fromPos, harvest)', tile)
        tank = self.materialized(target, 'lib/fluid/Tank')
        self.assertNotIn('bucketItem.content', tank)
        self.assertIn('new FluidStack(bucketItem.getContent(),', tank)
        self.assertIn('stack.is(Tags.BlockItems.ORES.item())', self.materialized(target, 'lib/recipe/ChangingItemStack'))
        self.assertIn('state.is(Tags.BlockItems.ORES.block())', self.materialized(target, 'robotics/boards/BoardRobotMiner'))

    def test_windows_line_endings_and_old_target_passthrough(self):
        source = ('package test;\r\nimport net.neoforged.neoforge.fluids.FluidType;\r\n'
                  'class Test { int volume = FluidType.BUCKET_VOLUME; }\r\n')
        kwargs = dict(relative='src/main/java/test/Test.java', platform='neoforge')
        self.assertEqual(upgrade_minecraft_264_apis(source, minecraft='26.3', **kwargs), source)
        self.assertNotIn('import net.neoforged.neoforge.fluids.FluidType;', upgrade_minecraft_264_apis(source, minecraft='26.4', **kwargs))
        old = self.materialized('26.3-neoforge', 'core/client/BCCoreClientModEvents')
        self.assertIn('RegisterMenuScreensEvent', old)
        self.assertIn('RegisterDebugEntriesEvent', old)
        self.assertNotIn('AppendDebugScreenProfilesEvent', old)


if __name__ == '__main__':
    unittest.main()
