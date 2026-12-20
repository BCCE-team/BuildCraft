"""Both crafting screens synchronize native slot widgets when the recipe book moves them."""
import unittest

from source_lookup import read_materialized_java


class CraftingRecipeBookSlotPositionsTests(unittest.TestCase):
    def test_move_slot_widgets_after_initial_recipe_book_layout_and_toggle(self):
        for version in ("26.1.2", "26.2", "26.3", "26.4", "26.4.1"):
            for loader in ("fabric", "neoforge"):
                target = f"{version}-{loader}"
                with self.subTest(target=target):
                    root = "src/main/java/buildcraft/"
                    boundary = read_materialized_java(target, root + "lib/compat/minecraft/gui/BCContainerScreen.java")
                    self.assertIn("protected final void syncRecipeBookSlotPositions()", boundary)
                    # Only 26.4 and newer have independently positioned SlotWidgets.
                    self.assertEqual("updateScreenPositions();" in boundary,
                                     version in ("26.4", "26.4.1"))
                    for screen in ("silicon/gui/GuiAdvancedCraftingTable", "factory/gui/GuiAutoCraftItems"):
                        gui = read_materialized_java(target, root + screen + ".java")
                        self.assertEqual(gui.count("leftPos = recipeBook.updateScreenPosition("), 2)
                        self.assertEqual(gui.count("syncRecipeBookSlotPositions();"), 2)
                        self.assertRegex(gui, r"leftPos = recipeBook\.updateScreenPosition\([^;]+;\s*syncRecipeBookSlotPositions\(\);")
                        click = gui.split("public boolean mouseClicked(", 1)[1]
                        self.assertLess(click.index("RenderCompat.mouseClicked(recipeButton"), click.index("super.mouseClicked("))


if __name__ == "__main__":
    unittest.main()
