"""Check the inherited Fabric JUnit guards against their selected source/resource schemas.

This is an offline materialization regression, not a Minecraft or JUnit execution.
The real JUnit suite runs as part of the target's Gradle test task.
"""
from __future__ import annotations

import json
from pathlib import Path
import re
import shutil
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
from source_config import load_properties, target_ids, target_layout
from source_layout import materialize_source_file, resolve_effective_source
from minecraft_compat_fixture import parse_sources

TEST = 'src/test/java/buildcraft/resources/FabricGameplayParityTester.java'
ASSEMBLY = 'src/main/java/buildcraft/lib/recipe/AssemblyRecipe.java'
RESOURCE = 'src/main/resources/data/buildcraftsilicon/recipe/'
RECIPES = (
    ('assembly/lens/lens_filter.json', 'minecraft:glass'),
    ('assembly/lens/lens_regular.json', 'minecraft:glass'),
    ('plug_gate_create/clay_brick_no_modifier.json', 'minecraft:brick'),
    ('plug_gate_create/nether_brick_no_modifier.json', 'minecraft:nether_brick'),
)


class FabricRecipeParityTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.props = load_properties()
        cls.temp = tempfile.TemporaryDirectory(prefix='bc-fabric-recipe-parity-')
        cls.addClassCleanup(cls.temp.cleanup)
        cls.trees = {}
        for target in target_ids(cls.props):
            if not target.endswith('-fabric'):
                continue
            layout = target_layout(target, cls.props)
            if resolve_effective_source(layout, cls.props, TEST) is None:
                if target == '1.20.1-fabric':
                    # The old family does not inherit this 26.X test suite.
                    continue
                raise AssertionError(f'{target}: missing Fabric parity tests')
            tree = Path(cls.temp.name) / target
            for relative in (TEST, ASSEMBLY, *(RESOURCE + name for name, _ in RECIPES)):
                source = resolve_effective_source(layout, cls.props, relative)
                if source is None:
                    raise AssertionError(f'{target}: missing {relative}')
                materialize_source_file(layout, cls.props, relative, source, tree / relative)
            cls.trees[target] = tree

    def test_selected_recipe_reader_matches_native_schema(self):
        self.assertIn('1.21.1-fabric', self.trees)
        self.assertIn('1.21.11-fabric', self.trees)
        self.assertIn('26.3-fabric', self.trees)
        for target, tree in self.trees.items():
            with self.subTest(target=target):
                test = (tree / TEST).read_text(encoding='utf-8')
                # Choose the expected schema by target, not by inspecting the JSON.
                legacy = target == '1.21.1-fabric'
                reader = ('return ingredient.getAsJsonObject().get("item").getAsString();'
                          if legacy else 'return ingredient.getAsString();')
                self.assertIn(reader, test)
                self.assertEqual(test.count('return ingredient.'), 1)
                self.assertEqual(test.count('ingredientItem('), 5)
                for name, expected in RECIPES:
                    recipe = json.loads((tree / (RESOURCE + name)).read_text(encoding='utf-8'))
                    ingredient = (recipe['ingredients'][0] if name.startswith('assembly/')
                                  else recipe['key']['m'])
                    self.assertEqual(ingredient, {'item': expected} if legacy else expected)
                    self.assertIn('"' + expected + '"', test)
                    if name.endswith('lens_filter.json'):
                        self.assertEqual(recipe['group'], 'buildcraftsilicon:lens_filters')

    def test_selected_assembly_guard_retains_version_specific_checks(self):
        for target, tree in self.trees.items():
            with self.subTest(target=target):
                test = (tree / TEST).read_text(encoding='utf-8')
                assembly = (tree / ASSEMBLY).read_text(encoding='utf-8')
                # Read the actual strings checked by the selected Java test, including
                # its escaped quotes, so stale guards fail before starting Gradle.
                fragments = [json.loads(value) for value in re.findall(
                    r'Assertions\.assertTrue\(java\.contains\(("(?:[^"\\]|\\.)*")\)\);', test)]
                if target.startswith('26.'):
                    required = ('private final LegacyResult deferredResult;',
                                'private ItemStackTemplate resultTemplate()',
                                'new ItemStack(item).isDamageableItem()',
                                'return ImmutableSet.of(resultTemplate().create());',
                                'patch.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));')
                else:
                    required = ('private static final Codec<ItemStack> LEGACY_RESULT_CODEC',
                                'this.output = output.copy();',
                                '? ImmutableSet.of(output.copy())',
                                'return hasRequiredInputs(input) ? output.copy() : ItemStack.EMPTY;',
                                'if (tag.contains("Damage") && stack.isDamageableItem()) {',
                                'tag.remove("Damage");',
                                'stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));')
                self.assertEqual(set(fragments), set(required))
                for fragment in fragments:
                    self.assertIn(fragment, assembly)
                # Keep the unrelated security and NBT regression guard intact.
                self.assertEqual(test.count('@Test'), 4)
                for fragment in ('BuildCraftServices.PERMISSIONS', 'WorldOperationKind.BLOCK_INTERACT',
                                 'MAX_EXPANDED_BUDGET', 'chargeCopy(value, 0);'):
                    self.assertIn(fragment, test)

    @unittest.skipUnless(shutil.which('javac') and shutil.which('java'), 'JDK required')
    def test_selected_junit_source_parses(self):
        result = parse_sources([tree / 'src/test/java' for tree in self.trees.values()])
        self.assertEqual(result.count('1 units, 0 errors (parse only)'), len(self.trees), result)


if __name__ == '__main__':
    unittest.main()
