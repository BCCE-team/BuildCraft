#!/usr/bin/env python3
"""Verify the scraper recipes and legacy texture route across the target matrix."""

from __future__ import annotations

import json
from pathlib import Path
import sys
import tempfile
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from source_config import load_properties, target_ids, target_layout
from source_layout import materialize_source_file, resolve_effective_source
from source_preprocessor import version_tuple
from transforms.resources import generate_legacy_resources_from_modern_canonical, generate_modern_item_definitions


CORE = 'buildcraftcore:'
BRUSH = CORE + 'paintbrush/'
TAG = CORE + 'colored_paintbrushes'
SCRAPER = CORE + 'scraper'
RECYCLE = BRUSH + 'recycle'
TEXTURE = CORE + 'items/scraper'
RESOURCE = 'src/main/resources/'
COLORS = set(
    'white orange magenta light_blue yellow lime pink gray light_gray cyan purple blue brown green red black'.split()
)


class ScraperResourcesTest(unittest.TestCase):
    def test_effective_recipes_and_atlas_all_targets(self):
        properties = load_properties()
        for target in target_ids(properties):
            with self.subTest(target=target), tempfile.TemporaryDirectory() as temp:
                root = Path(temp)
                layout = target_layout(target, properties)
                minecraft = properties[f'target.{target}.deps.minecraft']
                version = version_tuple(minecraft)
                old = version < (1, 21, 0)
                modern = version >= (1, 21, 11)
                recipe_dir = 'recipes' if old else 'recipe'
                advancement_dir = 'advancements/recipes' if old else 'advancement/recipe'
                tags_dir = 'tags/items' if old else 'tags/item'
                result_field = 'item' if old else 'id'
                trigger_field = 'recipes' if version >= (26, 3) else 'recipe'

                def read(relative, *, required=True):
                    path = RESOURCE + relative
                    source = resolve_effective_source(layout, properties, path)
                    if source is not None:
                        materialize_source_file(layout, properties, path, source, root / path)
                    if (root / path).is_file():
                        return json.loads((root / path).read_text(encoding='utf-8'))
                    if required:
                        self.fail(f'No effective file: {target}: {path}')
                    return None

                def data(relative):
                    return read('data/buildcraftcore/' + relative)

                tag = data(f'{tags_dir}/colored_paintbrushes.json')
                self.assertCountEqual(tag['values'], [BRUSH + color for color in COLORS])
                self.assertNotIn(BRUSH + 'clean', tag['values'])
                self.assertNotIn(SCRAPER, tag['values'])

                def item(key):
                    return key if modern else {'item': key}

                scraper = data(f'{recipe_dir}/scraper.json')
                blank = data(f'{recipe_dir}/paintbrush/clean.json')
                self.assertEqual(scraper['type'], 'minecraft:crafting_shaped')
                self.assertEqual(scraper['pattern'], blank['pattern'])
                key = scraper['key']
                self.assertEqual(key, {**blank['key'], 'i': item('minecraft:iron_nugget'), 'w': item('minecraft:iron_ingot')})
                self.assertEqual(scraper['result'], {result_field: SCRAPER})

                recycle = data(f'{recipe_dir}/paintbrush/recycle.json')
                self.assertEqual(recycle['type'], 'minecraft:crafting_shapeless')
                self.assertEqual(recycle['ingredients'], ['#' + TAG] if modern else [{'tag': TAG}])
                self.assertEqual(recycle['result'], {result_field: BRUSH + 'clean'})

                for name, recipe, criterion, predicate in (
                    ('scraper', SCRAPER, 'has_iron_ingot', {'items': ['minecraft:iron_ingot'] if old else 'minecraft:iron_ingot'}),
                    ('paintbrush/recycle', RECYCLE, 'has_colored_paintbrush', {'tag': TAG} if old else {'items': '#' + TAG}),
                ):
                    advancement = data(f'{advancement_dir}/buildcraft.core/{name}.json')
                    self.assertEqual(advancement['parent'], 'minecraft:recipes/root')
                    self.assertEqual(advancement['criteria'][criterion]['conditions']['items'], [predicate])
                    self.assertEqual(advancement['criteria']['has_the_recipe']['conditions'], {trigger_field: recipe})
                    self.assertEqual(advancement['requirements'], [[criterion, 'has_the_recipe']])
                    self.assertEqual(advancement['rewards']['recipes'], [recipe])

                if old and layout.platform == 'forge':
                    generate_legacy_resources_from_modern_canonical(
                        root, minecraft=minecraft, family=layout.family, platform=layout.platform
                    )
                atlas = read('assets/minecraft/atlases/blocks.json', required=version >= (1, 20, 1))
                if atlas is not None:
                    self.assertIn({'type': 'minecraft:single', 'resource': TEXTURE}, atlas['sources'])
                model = read('assets/buildcraftcore/models/item/scraper.json')
                self.assertEqual(model['parent'], 'minecraft:item/handheld')
                self.assertEqual(model['textures']['layer0'], TEXTURE)
                self.assertEqual(read('assets/buildcraft/lang/en_us.json')['item.buildcraftcore.scraper'], 'Scraper')
                if modern:
                    client_item = 'assets/buildcraftcore/items/scraper.json'
                    read(client_item, required=False)
                    generate_modern_item_definitions(root, minecraft=minecraft, platform=layout.platform)
                    definition = read(client_item)
                    self.assertEqual(definition['model'], {'type': 'minecraft:model', 'model': CORE + 'item/scraper'})


if __name__ == '__main__':
    unittest.main()
