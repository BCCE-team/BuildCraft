"""Replay the effective screen callbacks without starting the Minecraft renderer."""
from pathlib import Path
import re
import subprocess
import tempfile
import unittest

from source_lookup import read_materialized_java


def method(source, name):
    start = re.search(rf"    (?:public|protected) [\w<>]+ {name}\([^\n]*\)\s*\{{", source)
    if start is None:
        raise AssertionError(f"missing production method {name}")
    end = re.search(r"^    }", source[start.end():], re.M)
    return source[start.start():start.end() + end.end()]


class CraftingRecipeBookInteractionTests(unittest.TestCase):
    def test_wide_layout_and_compact_modal_through_actual_callbacks(self):
        java = Path(__file__).with_name("crafting_recipe_book_probe.java").read_text(encoding="utf-8")
        cases = []
        calls = []
        root = "src/main/java/buildcraft/"
        for version in ("1.21.11", "26.1.2", "26.2", "26.3", "26.4", "26.4.1"):
            for loader in ("fabric", "neoforge"):
                target = f"{version}-{loader}"
                book = read_materialized_java(target, root + "lib/gui/recipe/GuiRecipeBookPhantom.java")
                for path in ("factory/gui/GuiAutoCraftItems", "silicon/gui/GuiAdvancedCraftingTable"):
                    screen = read_materialized_java(target, root + path + ".java")
                    idx = len(cases)
                    layout = method(book, "updateScreenPosition")
                    callbacks = "\n".join(method(screen, name) for name in ("onPress", "mouseClicked", "keyPressed"))
                    cases.append(f"""
                        static class Screen{idx} extends Screen {{
                            class Book{idx} extends Book {{ {layout} }}
                            Screen{idx}() {{ recipeBook = new Book{idx}(); }}
                            {callbacks}
                        }}
                    """)
                    calls.append(f'test("{target}/{path.rsplit("/", 1)[-1]}", new Screen{idx}());')
        source = java.replace("/* CASES */", "\n".join(cases)).replace("/* CHECKS */", "\n".join(calls))
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "CraftingRecipeBookProbe.java"
            path.write_text(source, encoding="utf-8")
            built = subprocess.run(["javac", path.name], cwd=tmp, capture_output=True, text=True, timeout=30)
            self.assertEqual(built.returncode, 0, built.stderr)
            ran = subprocess.run(["java", "CraftingRecipeBookProbe"], cwd=tmp, capture_output=True, text=True, timeout=30)
            self.assertEqual(ran.returncode, 0, ran.stdout + ran.stderr)
            self.assertIn(f"{len(cases)} screen/target combinations OK", ran.stdout)
