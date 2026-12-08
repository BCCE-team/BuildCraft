#!/usr/bin/env python3
"""Offline checks for ProjectE petroleum data and version-specific runtime adapter wiring."""
import json
from pathlib import Path
from tempfile import TemporaryDirectory

from source_layout import (load_properties, materialize_source_file, resolve_effective_source,
                           target_ids, target_layout, version_tuple)
from transforms.projecte import generate_projecte_resources
from materialize_project import _forge_build_gradle, _neoforge_build_gradle

EXPECTED_FUELS = (
    ('oil', 2928, 3468, 4008), ('oil_heavy', 6528, 7968, 9408),
    ('oil_dense', 9408, 11568, 13728), ('oil_distilled', 3468, 4143, 4818),
    ('fuel_gaseous', 1848, 2118, 2388), ('fuel_light', 7248, 8868, 10488),
    ('fuel_dense', 26688, 33168, 39648), ('fuel_mixed_light', 2928, 3468, 4008),
    ('fuel_mixed_heavy', 7680, 9408, 11136),
)
EXPECTED = {f'buildcraftenergy:{fluid}/{heat}_bucket': value
            for fluid, *values in EXPECTED_FUELS
            for heat, value in zip(('cool', 'hot', 'searing'), values)}
SUPPORTED = {'1.19.2-forge', '1.20.1-forge', '1.21.1-neoforge', '1.21.1-fabric'}
PKG = 'buildcraft.compat.projecte.'


def validate_dev_runtime(props):
    root = Path(__file__).resolve().parents[1]
    common = (root / 'build-logic/common-target.gradle').read_text(encoding='utf-8')
    assert "def defaultDevRuntime = !classicPipesWorldJoin && !classicPipesGameTest" in common
    assert "classicPipesRuntimeProfile in ['default', 'all']" in common
    assert "!booleanProperty('use_production_jar_runtime', false)" in common
    assert "providers.gradleProperty('bcceProjecteDev')" in common
    assert '.getOrElse(defaultDevRuntime)' in common
    assert 'devProjecteRuntime: devProjecteRuntime' in common
    for loader, dep in {
        'forge': 'runtimeOnly(fg.deobf(projecteDependency))',
        'neoforge': 'localRuntime(projecteDependency)',
        'fabric': 'add(modRuntime, projecteDependency)',
    }.items():
        source = (root / f'build-logic/loaders/{loader}-target.gradle').read_text(encoding='utf-8')
        assert f'if (bc.devProjecteRuntime) {{\n            {dep}' in source, loader
        assert "gradleProperty('bcceProjecteDev')" not in source, loader
    fabric = (root / 'build-logic/loaders/fabric-target.gradle').read_text(encoding='utf-8')
    runtime = fabric.split('if (bc.devProjecteRuntime) {', 1)[1].split('\n        }\n    }', 1)[0]
    for key, variable, coordinate, declaration in (
        ('projecte_permissions', 'projectePermissionsDependency', 'me.lucko:fabric-permissions-api:0.3.1',
         'add(modRuntime, projectePermissionsDependency) { transitive = false }'),
        ('projecte_math', 'projecteMathDependency', 'org.apache.commons:commons-math3:3.6.1',
         'runtimeOnly projecteMathDependency'),
    ):
        assert f"def {variable} = optionalProperty('deps.{key}')" in fabric
        assert f'if ({variable}) {{\n                {declaration}' in runtime
        for target in target_ids(props):
            value = props.get(f'target.{target}.deps.{key}', '')
            assert value == (coordinate if target == '1.21.1-fabric' else ''), (target, key)
    for target in target_ids(props):
        if target.endswith('-fabric'):
            continue  # Standalone exports currently support Forge/NeoForge only.
        forge = target.endswith('-forge')
        gradle = (_forge_build_gradle if forge else _neoforge_build_gradle)(props, target)
        pin = props.get(f'target.{target}.deps.projecte', '')
        if pin:
            assert f"def projecteDependency = '{pin}'" in gradle, target
            assert '.getOrElse(defaultProjecteDevRuntime)' in gradle, target
            dep = 'runtimeOnly(fg.deobf(projecteDependency))' if forge else 'localRuntime(projecteDependency)'
            assert f'if (devProjecteRuntime) {dep}' in gradle, target
            assert "includeModule 'curse.maven', 'projecte-226410'" in gradle, target
        else:
            assert 'def projecteDependency' not in gradle, target
    print('ProjectE default development runtime: all loaders and standalone exports checked')


def validate_residue(root, data, layout, props, minecraft, modern):
    # Confirm the built-in valuation matches the actual crafting yield on each
    # source family, including inherited 26.X recipes. No prices are fixed.
    recipe_folder = 'recipe' if version_tuple(minecraft) >= version_tuple('1.21') else 'recipes'
    for namespace, name in [('buildcrafttransport', 'residue_to_waterproof'),
                            ('buildcraftenergy', 'residue_to_pipe_sealant')]:
        rel = f'src/main/resources/data/{namespace}/{recipe_folder}/{name}.json'
        source = resolve_effective_source(layout, props, rel)
        assert source is not None, rel
        dest = root / rel
        materialize_source_file(layout, props, rel, source, dest)
        recipe = json.loads(dest.read_text(encoding='utf-8'))
        assert recipe['type'] == 'minecraft:crafting_shapeless'
        ingredient, = recipe['ingredients']
        assert (ingredient if isinstance(ingredient, str) else ingredient['item']) == 'buildcraftenergy:oil_residue/cool_bucket'
        output = recipe['result']
        assert output.get('item', output.get('id')) == 'buildcrafttransport:waterproof'
        assert output['count'] == 8
    # The independent slime/dye recipe anchors the graph; residue is not its
    # only source, so no unseeded circular conversion is introduced.
    rel = f'src/main/resources/data/buildcrafttransport/{recipe_folder}/waterproof.json'
    source = resolve_effective_source(layout, props, rel)
    assert source is not None, rel
    dest = root / rel
    materialize_source_file(layout, props, rel, source, dest)
    recipe = json.loads(dest.read_text(encoding='utf-8'))
    alternatives, = recipe['ingredients']
    assert {x if isinstance(x, str) else x['item'] for x in alternatives} == {'minecraft:slime_ball', 'minecraft:green_dye'}
    assert recipe['result'].get('count', 1) == 1
    residue = json.loads((data / 'bcce_residue.json').read_text(encoding='utf-8'))
    assert set(residue) == {'groups'}
    conversions = residue['groups']['residue']['conversions']
    assert len(conversions) == 5
    actual = []
    for rule in conversions:
        assert rule['count'] == 1
        if modern:
            assert rule['output']['type'] == 'projecte:item'
            assert all(i['type'] == 'projecte:item' for i in rule['ingredients'])
            actual.append((rule['output']['id'], {i['id']: i['amount'] for i in rule['ingredients']}))
        else:
            actual.append((rule['output'], rule['ingredients']))
    cold = 'buildcraftenergy:oil_residue/cool_bucket'
    expected = [(cold, {'minecraft:bucket': 1, 'buildcrafttransport:waterproof': 8})]
    for heat in ('hot', 'searing'):
        other = f'buildcraftenergy:oil_residue/{heat}_bucket'
        expected.extend([(other, {cold: 1}), (cold, {other: 1})])
    assert actual == expected


def main():
    props = load_properties()
    validate_dev_runtime(props)
    for target in target_ids(props):
        layout = target_layout(target, props)
        minecraft = props[f'target.{target}.deps.minecraft']
        modern = version_tuple(minecraft) >= version_tuple('1.20.5')
        enabled = target in SUPPORTED
        assert bool(props.get(f'target.{target}.deps.projecte')) == enabled, target
        with TemporaryDirectory() as temp:
            root = Path(temp)
            data = root / 'src/main/resources/data/buildcraftcompat/pe_custom_conversions'
            data.mkdir(parents=True)
            # The old generated recipe snapshot must not survive rematerialization.
            (data / 'bcce_recipes.json').write_text('{}')
            assert generate_projecte_resources(root, minecraft=minecraft) == 2
            assert sorted(p.name for p in data.iterdir()) == ['bcce_fuels.json', 'bcce_residue.json']
            raw = json.loads((data / 'bcce_fuels.json').read_text())
            assert set(raw['values']) == {'after'}
            fuels = raw['values']['after']
            if modern:
                assert len(fuels) == 27 and all(x['type'] == 'projecte:item' for x in fuels)
                fuels = {x['id']: x['emc_value'] for x in fuels}
            assert fuels == EXPECTED, (target, 'fuel values')
            validate_residue(root, data, layout, props, minecraft, modern)
            texts = {}
            for name in ('RecipeMapping', 'BuildCraftRecipeMapper', 'MachineRecipeMappings', 'BuildCraftMachineMapper'):
                rel = f'src/main/java/buildcraft/compat/projecte/{name}.java'
                src = resolve_effective_source(layout, props, rel)
                if name == 'BuildCraftMachineMapper':
                    if minecraft == '1.21.1' and enabled:
                        # The two ProjectE ports expose different addMappings signatures.
                        # Only their explicit 1.21.1 loader downports own these adapters.
                        assert layout.family_platform_downport_root is not None, target
                        assert src == layout.family_platform_downport_root / rel, (target, src)
                    elif version_tuple(minecraft) > version_tuple('1.21.1'):
                        assert src is None, (target, 'unexpected ProjectE machine adapter', src)
                if src is None:
                    assert not enabled, (target, rel)
                    continue
                dest = root / rel
                materialize_source_file(layout, props, rel, src, dest)
                texts[name] = dest.read_text(encoding='utf-8')
                if enabled:
                    assert texts[name].strip(), (target, name)
                elif version_tuple(minecraft) > version_tuple('1.21.1'):
                    assert not texts[name].strip(), (target, name)
            if enabled:
                recipe, machine, helper = (texts[n] for n in ('BuildCraftRecipeMapper', 'BuildCraftMachineMapper', 'RecipeMapping'))
                assert '@RecipeTypeMapper' in recipe and '@EMCMapper' in machine
                assert 'recipe.getInputsFor(output)' in recipe and 'input.count' in recipe
                definitions = texts['MachineRecipeMappings']
                assert 'MachineRecipeMappings.map(collector)' in machine
                assert 'registry.assemblyRecipes()' in definitions and 'registry.recipes(' in definitions
                assert 'input.exactStack()' in definitions
                assert 'collector.addConversion(output.getCount()' in helper
                assert 'NSSItem.createItem(output)' in helper
                assert 'Math.multiplyExact(amount, count)' in helper
                assert 'getOrCreateFakeGroup' in helper
                assert ('RecipeHolder<?> holder' in recipe) == modern
                assert ('group.dummy()' in helper) == modern
                assert ('group.getA()' in helper) != modern
                assert ('CommentedFileConfig config' in machine) != modern
                if target == '1.21.1-neoforge':
                    assert 'ReloadableServerResources resources' in machine
                    assert 'RecipeManager recipes' not in machine
                if target == '1.21.1-fabric':
                    assert 'RecipeManager recipes' in machine
                    assert 'ReloadableServerResources resources' not in machine
                    rel = 'src/main/resources/fabric.mod.json'
                    src = resolve_effective_source(layout, props, rel)
                    assert src is not None
                    # Template substitutions do not affect the custom keys.
                    meta = json.loads(src.read_text(encoding='utf-8'))
                    assert meta['custom']['projecte:recipe_type_mappers'] == [PKG + 'BuildCraftRecipeMapper']
                    assert meta['custom']['projecte:emc_mappers'] == [PKG + 'BuildCraftMachineMapper']
                print(f'{target}: 27 fuel values; residue conversions; runtime adapter materialized')
            else:
                print(f'{target}: 27 fuel values; residue conversions; no unverified Java dependency')
    assert SUPPORTED.issubset(target_ids(props))


if __name__ == '__main__':
    main()
