#!/usr/bin/env python3
"""Recipe button dispatch and the native slot-group boundary for the Auto Workbench."""
from pathlib import Path
import sys
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from source_config import load_properties
from source_lookup import read_materialized_java

SCREEN = 'src/main/java/buildcraft/factory/gui/GuiAutoCraftItems.java'
MENU = 'src/main/java/buildcraft/factory/container/ContainerAutoCraftItems.java'


class AutoWorkbenchRecipeBookTests(unittest.TestCase):
    def test_native_groups_exclude_only_rendering_widgets_for_hidden_filters(self):
        for target in self.targets():
            with self.subTest(target=target):
                screen = read_materialized_java(target, SCREEN)
                if target.startswith(('26.4-', '26.4.1-')):
                    update = screen.split('protected void updateSlotWidgets()', 1)[1].split('public void containerTick()', 1)[0]
                    self.assertIn('List.of(container.filtterSlots)', update)
                    self.assertIn('setSlotWidgets(menu.slots.stream()', update)
                    self.assertIn('.filter(slot -> !hiddenFilters.contains(slot))', update)
                    self.assertIn('new SlotWidget(slot, minecraft, imageWidth, leftPos, topPos, SlotWidget.defaultTooltip(minecraft))', update)
                    menu = read_materialized_java(target, MENU)
                    self.assertIn('addSlot(filtterSlots[x] = new SlotPhantom(invMaterialFilter, x, -1000000, -1000000))', menu)
                    self.assertIn('iter.iterate(container.materialSlots[s], filter)', screen)
                else:
                    self.assertNotIn('void updateSlotWidgets()', screen)

    def test_modern_book_takes_precedence_over_container_groups_and_dismisses_compact(self):
        for target in self.targets():
            if not target.startswith('26.'):
                continue
            with self.subTest(target=target):
                screen = read_materialized_java(target, SCREEN)
                click = screen.split('public boolean mouseClicked(', 1)[1].split('public boolean keyPressed(', 1)[0]
                modal = click.split('if (widthTooNarrow && recipeBook.isVisible())', 1)[1].split('}', 1)[0]
                self.assertIn('RenderCompat.mouseClicked(recipeBook', modal)
                self.assertIn('return true;', modal)
                self.assertLess(click.index('RenderCompat.mouseClicked(recipeButton'), click.index('super.mouseClicked('))
                escape = screen.split('public boolean keyPressed(', 1)[1].split('public boolean charTyped(', 1)[0]
                self.assertIn('widthTooNarrow && recipeBook.isVisible() && keyCode == InputConstants.KEY_ESCAPE', escape)
                self.assertIn('onPress(recipeButton);', escape)

    @staticmethod
    def targets():
        return [key.removeprefix('target.').removesuffix('.deps.minecraft') for key in load_properties()
                if key.startswith('target.') and key.endswith('.deps.minecraft')]


if __name__ == '__main__':
    unittest.main()
