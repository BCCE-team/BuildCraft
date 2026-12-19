"""Focused regression checks for the forward-only 26.4.1 migration."""
from pathlib import Path
import sys
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from transforms.minecraft264 import upgrade_minecraft_264_apis
from source_config import read_properties, TARGETS_PROPERTIES


class Minecraft264Tests(unittest.TestCase):
    def test_targets(self):
        props = read_properties(TARGETS_PROPERTIES)
        for loader in ('fabric', 'neoforge'):
            target = f'26.4.1-{loader}'
            self.assertIn(target, props['targets'].split(','))
            self.assertEqual(props[f'target.{target}.deps.minecraft'], '26.4.1')
            self.assertEqual(props[f'target.{target}.java.version'], '25')
            self.assertEqual(props[f'target.{target}.support.status'], 'experimental')

    def test_gui_is_forward_only(self):
        java = 'public void extractRenderState(GuiGraphicsExtractor graphics, int x, int y, float ticks) { super.extractRenderState(graphics, x, y, ticks); }'
        kwargs = dict(relative='src/main/java/example/Screen.java', platform='fabric')
        self.assertEqual(upgrade_minecraft_264_apis(java, minecraft='26.3', **kwargs), java)
        actual = upgrade_minecraft_264_apis(java, minecraft='26.4.1', **kwargs)
        self.assertIn('extractRenderState(GuiGraphicsExtractor graphics)', actual)
        self.assertIn('int x = graphics.mouseX();', actual)
        self.assertIn('super.extractRenderState(graphics);', actual)

    def test_slot_arity(self):
        java = 'new Slot(inventory, i, x, y); new Slot(machine, i, x, y, Slot.Section.CONTAINER);'
        actual = upgrade_minecraft_264_apis(java, minecraft='26.4.1', relative='example/Menu.java', platform='neoforge')
        self.assertEqual(actual, 'new Slot(inventory, i, x, y, Slot.Section.INVENTORY); new Slot(machine, i, x, y, Slot.Section.CONTAINER);')

    def test_fluid_calls(self):
        java = 'fluid.getFluidType().getDensity(); tank.getFluidType(); FluidType.BUCKET_VOLUME;'
        actual = upgrade_minecraft_264_apis(java, minecraft='26.4.1', relative='example/Machine.java', platform='neoforge')
        self.assertIn('FluidPhysics264.density(fluid)', actual)
        self.assertIn('tank.getFluidType()', actual)
        self.assertIn('FluidPhysics264.BUCKET_VOLUME', actual)


if __name__ == '__main__':
    unittest.main()
