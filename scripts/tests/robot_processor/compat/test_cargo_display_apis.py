"""Guard cargo names and wrapped labels after the full target source pipeline."""
from pathlib import Path
import sys
import unittest

ROOT = Path(__file__).resolve().parents[4]
sys.path.insert(0, str(ROOT / 'scripts'))
from source_lookup import read_materialized_java

TARGETS = ('1.21.11-neoforge', '26.1.2-neoforge', '26.2-neoforge',
           '26.3-neoforge', '26.3-fabric')





class CargoDisplayApis(unittest.TestCase):
    def test_native_fluid_names_and_registry_lookup(self):
        for target in TARGETS:
            with self.subTest(target=target):
                gui = read_materialized_java(target, 'src/main/java/buildcraft/robotics/gui/GuiRobotProcessor.java')
                compat = read_materialized_java(target, 'src/main/java/buildcraft/lib/compat/FluidCompat.java')
                stack = ('buildcraft.lib.fluid.FluidStack' if target.endswith('-fabric')
                         else 'net.neoforged.neoforge.fluids.FluidStack')
                self.assertIn(f'import {stack};', compat)
                self.assertIn('BuiltInRegistries.FLUID.getOptional(Identifier.parse(id)).orElse(Fluids.EMPTY)', gui)
                self.assertNotIn('.map(net.minecraft.core.Holder.Reference::value)', gui)
                name = gui.split('private Component cargoFluidName(', 1)[1].split('\n    }', 1)[0]
                self.assertIn('cargoFluid(entry.fluidId())', name)
                for loader in ('net.minecraftforge', 'net.neoforged', 'net.fabricmc'):
                    self.assertNotIn(loader, gui)
                self.assertIn('FuelApiBridge.stackOfVariant(FluidVariant.of(BuiltInRegistries.FLUID.getKey(fluid))', name)
                self.assertIn('FluidCompat.getDisplayName(stack)', name)
                self.assertNotIn('getFluidType()', name)
                self.assertIn('stack.getHoverName()', compat)

    def test_wrapped_text_uses_formatted_sequence_overload(self):
        for target in TARGETS:
            with self.subTest(target=target):
                gui = read_materialized_java(target, 'src/main/java/buildcraft/robotics/gui/GuiRobotProcessor.java')
                graphics = read_materialized_java(target, 'src/main/java/buildcraft/lib/compat/minecraft/gui/BCGraphics.java')
                wrap = gui.split('private void panelWrappedText(', 1)[1].split('\n    }', 1)[0]
                self.assertIn('font.split(', wrap)
                self.assertIn('BCGraphics.text(graphics, font, line,', wrap)
                self.assertNotIn('drawString(graphics, font, line,', wrap)
                self.assertRegex(graphics, r'public static void text\([^\n]*FormattedCharSequence text,')


if __name__ == '__main__':
    unittest.main()
