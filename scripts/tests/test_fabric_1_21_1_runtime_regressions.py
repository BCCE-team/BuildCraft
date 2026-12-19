#!/usr/bin/env python3
"""Offline regressions for 1.21.1's recipe reload and the Indigo item-quad crash.

The Java fixture runs the production quad methods against a minimal atlas/vertex
implementation. It does not substitute for launching Minecraft or decoding the
resources through Mojang's live recipe registry.
"""
import json
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
from source_config import load_properties, target_ids, target_layout
from source_layout import materialize_target, resolve_effective_source


def recipe_ingredients(data):
    kind = data['type']
    if kind == 'minecraft:crafting_shaped':
        yield from data['key'].values()
    elif kind in ('minecraft:crafting_shapeless', 'buildcraftsilicon:assembly'):
        yield from data['ingredients']
    elif kind == 'buildcrafttransport:pipe':
        for field in ('left', 'middle', 'right', 'from', 'additional'):
            if field in data:
                yield data[field]


def legacy_ingredient(value):
    if isinstance(value, str):
        return {'tag': value[1:]} if value.startswith('#') else {'item': value}
    if isinstance(value, list):
        return [legacy_ingredient(child) for child in value]
    return value


class Fabric1211RuntimeRegressions(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.tmp = tempfile.TemporaryDirectory(prefix='bc-fabric-1211-runtime-')
        cls.addClassCleanup(cls.tmp.cleanup)
        cls.props = load_properties()
        cls.layout = target_layout('1.21.1-fabric', cls.props)
        cls.tree = materialize_target('1.21.1-fabric', Path(cls.tmp.name) / 'effective')
        cls.resources = cls.tree / 'src/main/resources'

    def java(self, path):
        return (self.tree / 'src/main/java/buildcraft' / path).read_text()

    def assert_legacy_ingredient(self, value):
        if isinstance(value, list):
            self.assertTrue(value)
            for choice in value:
                self.assert_legacy_ingredient(choice)
        else:
            self.assertIsInstance(value, dict)
            if 'fabric:type' in value:
                self.assertEqual(value['fabric:type'], 'buildcraftlib:strict_nbt')
                self.assertIsInstance(value['item'], str)
                self.assertGreater(value.get('count', 1), 0)
            else:
                self.assertIn(set(value), ({'item'}, {'tag'}))
                self.assertTrue(all(isinstance(v, str) and ':' in v for v in value.values()))

    def test_all_recipe_json_and_legacy_ingredient_slots(self):
        recipes = list((self.resources / 'data').glob('*/recipe/**/*.json'))
        self.assertGreaterEqual(len(recipes), 322)
        for path in recipes:
            with self.subTest(recipe=path.relative_to(self.resources)):
                data = json.loads(path.read_text())
                for ingredient in recipe_ingredients(data):
                    self.assert_legacy_ingredient(ingredient)
                if data['type'] == 'buildcraftsilicon:assembly':
                    self.assertEqual(len(data['ingredients']), len(data['ingredient_counts']))
                    self.assertTrue(all(isinstance(n, int) and n > 0 for n in data['ingredient_counts']))

    def test_all_26_rejected_recipes_preserve_payload(self):
        paths = [f'assembly/gate/modifier/{logic}_{material}_{modifier}'
                 for logic in ('and', 'or') for material in ('gold', 'iron', 'nether_brick')
                 for modifier in ('diamond', 'lapis', 'quartz')]
        paths += [f'assembly/gate/{logic}_nether_brick_no_modifier' for logic in ('and', 'or')]
        paths += ['assembly/lens/lens_regular', 'assembly/lens/lens_filter']
        paths += ['plug_gate_create/' + recipe for recipe in (
            'clay_brick_no_modifier', 'nether_brick_no_modifier', 'iron_lapis', 'iron_quartz')]
        self.assertEqual(len(paths), 26)
        for name in paths:
            rel = Path('src/main/resources/data/buildcraftsilicon/recipe') / (name + '.json')
            with self.subTest(recipe=name):
                base = json.loads((self.layout.family_platform_base_root / rel).read_text())
                if base['type'] == 'minecraft:crafting_shaped':
                    base['key'] = {k: legacy_ingredient(v) for k, v in base['key'].items()}
                else:
                    base['ingredients'] = legacy_ingredient(base['ingredients'])
                self.assertEqual(json.loads((self.tree / rel).read_text()), base)
                self.assertEqual(resolve_effective_source(self.layout, self.props, rel),
                                 self.layout.family_platform_downport_root / rel)

    def test_pack_accepts_both_vanilla_formats(self):
        pack = json.loads((self.resources / 'pack.mcmeta').read_text())['pack']
        self.assertEqual(pack['pack_format'], 34)
        self.assertEqual(pack['supported_formats'], [34, 48])
        self.assertNotIn('forge:data_pack_format', pack)
        self.assertNotIn('forge:resource_pack_format', pack)

    def test_rei_entrypoints_only_reference_classes_available_to_loader(self):
        meta = json.loads((self.resources / 'fabric.mod.json').read_text())
        self.assertNotIn('rei_common', meta['entrypoints'])
        self.assertEqual(meta['entrypoints']['rei_client'], ['buildcraft.compat.rei.BuildCraftReiPlugin'])
        self.assertNotIn('roughlyenoughitems', meta['depends'])
        self.assertIn('implements REIClientPlugin', self.java('compat/rei/BuildCraftReiPlugin.java'))
        self.assertIn('ReiItemComparators.register(registry);', self.java('compat/rei/BuildCraftReiPlugin.java'))

    def test_sprite_boundary_and_target_isolation(self):
        layer = self.layout.family_platform_downport_root
        self.assertEqual([target for target in target_ids(self.props)
                          if layer in target_layout(target, self.props).layers], ['1.21.1-fabric'])
        model = self.java('lib/client/model/ModelItemSimple.java')
        self.assertIn('map(ModelItemSimple::ensureSprite)', model)
        self.assertIn('BakedQuad quad = ensureSprite(original);', model)
        self.assertIn('return new MutableQuad(quad).toBakedItem();', model)
        pipe = self.java('transport/client/model/ModelPipeItem.java')
        self.assertEqual(pipe.count('copy.texFromSprite(sprite);'), 2)

    @unittest.skipUnless(shutil.which('javac') and shutil.which('java'), 'JDK required')
    def test_actual_quad_sprite_and_uv_methods(self):
        source = self.java('lib/client/model/MutableQuad.java')
        # Copy exactly the maintained methods used by ModelPipeItem and both bake paths.
        patterns = [
            r'public MutableQuad copyFrom\(MutableQuad from\) \{.*?\n    \}',
            r'private static TextureAtlasSprite resolveSprite\(TextureAtlasSprite sprite\) \{.*?\n    \}',
            r'public void setSprite\(TextureAtlasSprite sprite\) \{.*?\n    \}',
            r'public void setSpriteAndUVs\(TextureAtlasSprite sprite\) \{.*?\n    \}',
            r'public TextureAtlasSprite getSprite\(\) \{.*?\n    \}',
            r'private MutableQuad forBake\(\) \{.*?\n    \}',
            r'public BakedQuad toBakedBlock\(\) \{.*?\n    \}',
            r'public BakedQuad toBakedItem\(\) \{.*?\n    \}',
            r'public MutableQuad texFromSprite\(TextureAtlasSprite sprite\) \{.*?\n    \}',
        ]
        methods = '\n'.join(re.search(pattern, source, re.S).group(0) for pattern in patterns)
        vertex_source = self.java('lib/client/model/MutableVertex.java')
        map_uv = re.search(r'public MutableVertex texFromSprite\(TextureAtlasSprite sprite\) \{.*?\n    \}',
                           vertex_source, re.S).group(0)
        fixture = Path(self.tmp.name) / 'MutableQuad.java'
        fixture.write_text('''import java.util.Objects;
            class TextureAtlasSprite {
                final float u0,v0,u1,v1;
                TextureAtlasSprite(float a,float b,float c,float d){u0=a;v0=b;u1=c;v1=d;}
                float getU0(){return u0;} float getU1(){return u1;}
                float getV0(){return v0;} float getV1(){return v1;}
                float getU(float x){return u0+x*(u1-u0);}
                float getV(float y){return v0+y*(v1-v0);}
            }
            class SpriteUtil {
                static final TextureAtlasSprite missing = new TextureAtlasSprite(0.1F,0.2F,0.2F,0.3F);
                static TextureAtlasSprite missingSprite(){return missing;}
            }
            record BakedQuad(int[] data,int tintIndex,Object face,TextureAtlasSprite sprite,boolean shade){}
            class MutableVertex {
                float tex_u=.25F, tex_v=.75F;
                void copyFrom(MutableVertex v){tex_u=v.tex_u;tex_v=v.tex_v;}
                void toBakedBlock(int[] d,int i){d[i+4]=Float.floatToIntBits(tex_u);d[i+5]=Float.floatToIntBits(tex_v);}
                void toBakedItem(int[] d,int i){toBakedBlock(d,i);}
            ''' + map_uv + '''}
            public class MutableQuad {
                final MutableVertex vertex_0=new MutableVertex(),vertex_1=new MutableVertex(),
                    vertex_2=new MutableVertex(),vertex_3=new MutableVertex();
                final MutableVertex[] vertexs={vertex_0,vertex_1,vertex_2,vertex_3};
                int tintIndex=-1; Object face=new Object(); boolean shade=false; TextureAtlasSprite sprite;
                MutableQuad(){} MutableQuad(MutableQuad from){copyFrom(from);}
            ''' + methods + '''
                static void require(boolean value){if(!value)throw new AssertionError();}
                static void close(float a,float b){require(Math.abs(a-b)<.00001F);}
                static void check(BakedQuad q,TextureAtlasSprite sprite){
                    require(q.sprite()==sprite);
                    for(int i=0;i<32;i+=8){close(Float.intBitsToFloat(q.data()[i+4]),sprite.getU(.25F));
                        close(Float.intBitsToFloat(q.data()[i+5]),sprite.getV(.75F));}
                }
                public static void main(String[] args){
                    var a=new TextureAtlasSprite(.3F,.4F,.5F,.6F);
                    var b=new TextureAtlasSprite(.6F,.7F,.8F,.9F);
                    var template=new MutableQuad();
                    var copy=new MutableQuad(template).texFromSprite(a);
                    require(copy.getSprite()==a);
                    check(copy.toBakedItem(),a); check(copy.toBakedBlock(),a);
                    check(new MutableQuad(copy).toBakedItem(),a);
                    copy.setSpriteAndUVs(b); check(copy.toBakedItem(),b);
                    copy.setSpriteAndUVs(b); check(copy.toBakedBlock(),b);
                    check(template.toBakedItem(),SpriteUtil.missing);
                    check(template.toBakedBlock(),SpriteUtil.missing);
                    require(template.getSprite()==null); close(template.vertex_0.tex_u,.25F);
                    template.setSpriteAndUVs(a); check(template.toBakedBlock(),a);
                    check(new MutableQuad().texFromSprite(null).toBakedItem(),SpriteUtil.missing);
                }
            }
        ''')
        subprocess.run(['javac', str(fixture)], check=True, capture_output=True)
        subprocess.run(['java', '-cp', str(fixture.parent), 'MutableQuad'], check=True, capture_output=True)


if __name__ == '__main__':
    unittest.main()
