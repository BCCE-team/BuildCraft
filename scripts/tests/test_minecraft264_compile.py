"""Check compiler-driven changes without claiming a Java compilation."""
from pathlib import Path
import sys
import tempfile
import unittest
import json

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
from transforms.minecraft264 import upgrade_minecraft_264_apis
from source_layout import resolve_effective_source, materialize_source_file
from source_config import load_properties, target_layout


class CompilerMigrationTests(unittest.TestCase):
    def test_removed_core_apis(self):
        source = '''import net.minecraft.core.HolderLookup;
HolderLookup.Provider lookup;
int value = Mth.clamp(amount, 0, 100);
var event = new KeyEvent(key, scanCode, modifiers);
boolean active = searchBox.visible;
renameField.visible = false;
boolean tagged = fluid.is(tag);
'''
        kwargs = dict(relative='src/main/java/example/Example.java', platform='fabric')
        self.assertEqual(source, upgrade_minecraft_264_apis(source, minecraft='26.3', **kwargs))
        updated = upgrade_minecraft_264_apis(source, minecraft='26.4', **kwargs)
        for expected in ('HolderGetter.Provider lookup', 'Math.clamp(amount, 0, 100)', 'new KeyEvent(key, scanCode, modifiers, false)', 'searchBox.isVisible()', 'renameField.setVisible(false)', 'fluid.defaultFluidState().is(tag)'):
            self.assertIn(expected, updated)

    def test_selected_sources_both_loaders(self):
        checks = {
            'buildcraft/lib/gui/GuiBC8.java': ('extractWithoutMouse', 'mainGui.drawTooltips(guiGraphics)'),
            'buildcraft/lib/gui/ContainerScreenBase.java': ('extractTooltip(guiGraphics, mouseX, mouseY)', 'components[i].renderTooltip'),
            'buildcraft/lib/gui/GuiIcon.java': ('BCDynamicTexture264',),
            'buildcraft/lib/client/sprite/SingleSpriteSet.java': ('int size() { return 1; }',),
            'buildcraft/energy/generation/features/OilStructure.java': ('world.hasChunk(x >> 4, z >> 4)', 'spotSurfaceY == Integer.MIN_VALUE'),
            'buildcraft/transport/recipe/PipeRecipe.java': ('vanilla.getColor() == stainedGlass.getColor()',),
            'buildcraft/transport/stripes/StripesHandlerDispenser.java': ('DataComponents.DISPENSE_BEHAVIOR', 'DispenseBehavior.dispense'),
            'buildcraft/factory/block/BlockWaterGel.java': ('Registries.BLOCK_SOUND_SET', 'getSounds(BlockState state)'),
            'buildcraft/lib/client/render/fluid/RisingGasRenderer.java': ('new BakedQuad(', 'output.put('),
        }
        props = load_properties()
        for loader in ('fabric', 'neoforge'):
            layout = target_layout('26.4.1-' + loader, props)
            with tempfile.TemporaryDirectory() as tmp:
                for name, expectations in checks.items():
                    rel = 'src/main/java/' + name
                    with self.subTest(loader=loader, file=name):
                        source = resolve_effective_source(layout, props, rel)
                        self.assertIsNotNone(source)
                        dest = Path(tmp) / rel
                        materialize_source_file(layout, props, rel, source, dest)
                        text = dest.read_text(encoding='utf-8')
                        for expected in expectations:
                            self.assertIn(expected, text)
                        for removed in ('Mth.clamp(', 'import net.minecraft.client.renderer.texture.DynamicTexture;', 'DispenseItemBehavior', 'import net.minecraft.world.level.block.SoundType;'):
                            self.assertNotIn(removed, text)

    def test_gel_sound_sets(self):
        for loader in ('fabric', 'neoforge'):
            base = ROOT / 'version-src' / ('26.4.1-' + loader) / 'src/main/resources/data/buildcraftfactory/block_sound_set/water_gel'
            files = sorted(base.glob('*.json'))
            self.assertEqual(len(files), 7)
            for f in files:
                data = json.loads(f.read_text())
                self.assertGreater(data['pitch'], 0)
                self.assertLessEqual(data['pitch'], 2)
                self.assertEqual(data['break_sound'], 'minecraft:block.slime_block.break')


if __name__ == '__main__':
    unittest.main()
