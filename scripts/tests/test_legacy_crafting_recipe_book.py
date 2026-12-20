#!/usr/bin/env python3
"""Recipe overlay rendering differs between the legacy vanilla screen APIs."""
from pathlib import Path
import sys
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from source_lookup import read_materialized_java

SCREENS = (
    'src/main/java/buildcraft/factory/gui/GuiAutoCraftItems.java',
    'src/main/java/buildcraft/silicon/gui/GuiAdvancedCraftingTable.java',
)
TARGETS = ('1.19.2-forge', '1.20.1-forge', '1.20.1-fabric', '1.21.1-neoforge', '1.21.1-fabric')


class LegacyCraftingRecipeBookTests(unittest.TestCase):
    def test_compact_book_draws_machine_background_once_with_current_context(self):
        for target in TARGETS:
            for path in SCREENS:
                with self.subTest(target=target, screen=path.rsplit('/', 1)[-1]):
                    code = read_materialized_java(target, path)
                    compact = code.split('if (recipeBook.isVisible() && ', 1)[1].split('} else {', 1)[0]
                    self.assertIn('recipeBook.render(', compact)
                    self.assertNotIn('super.render(', compact)
                    if target.startswith('1.19.2-'):
                        self.assertIn('renderBackground(pose);', compact)
                        self.assertIn('drawBackgroundLayer(pose, mouseX, mouseY, partialTicks);', compact)
                    elif target.startswith('1.20.1-'):
                        self.assertIn('renderBackground(guiGraphics);', compact)
                        self.assertIn('drawMachineBackground(guiGraphics, partialTicks);', compact)
                        self.assertIn('drawMachineBackground(getActiveGraphics(), partialTicks);', code)
                        self.assertNotIn('drawBackgroundLayer(', compact)
                    else:
                        self.assertIn('renderBackground(guiGraphics, mouseX, mouseY, partialTicks);', compact)
                        self.assertNotIn('drawBackgroundLayer(', compact)
                    self.assertLess(compact.index('renderBackground('), compact.index('recipeBook.render('))

    def test_toggle_keeps_native_position_and_input(self):
        for target in TARGETS:
            for path in SCREENS:
                with self.subTest(target=target, screen=path.rsplit('/', 1)[-1]):
                    code = read_materialized_java(target, path)
                    self.assertIn('addRenderableWidget(recipeButton);', code)
                    press = code.split('protected void onPress(', 1)[1].split('public boolean mouseClicked(', 1)[0]
                    self.assertLess(press.index('recipeBook.toggleVisibility();'), press.index('recipeBook.updateScreenPosition('))
                    self.assertIn('recipeButton.setPosition(', press)
                    self.assertIn('recipeBook.keyPressed(a, b, c)', code)


if __name__ == '__main__':
    unittest.main()
