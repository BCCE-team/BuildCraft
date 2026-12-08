"""Issue #97: mapped resource calls, and an isolated exercise of the selected adapter."""
from __future__ import annotations

from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
from source_config import target_ids
from source_lookup import read_materialized_java

ADAPTER = 'src/main/java/buildcraft/lib/recipe/MachineRecipeResources.java'
LOADER = 'src/main/java/buildcraft/lib/recipe/MachineRecipeDatapackReloadListener.java'


class RecipeResourceAccessTests(unittest.TestCase):
    def test_selected_loader_and_adapter_for_every_target(self):
        for target in target_ids():
            with self.subTest(target=target):
                adapter = read_materialized_java(target, ADAPTER)
                loader = read_materialized_java(target, LOADER)
                self.assertIn('manager.getResource(id).orElseGet', adapter)
                self.assertIn('resource.open()', loader)
                self.assertIn('MachineRecipeResources.stackedResources(manager, prefix)', loader)
                self.assertIn('for (Resource resource : entry.getValue())', loader)
                self.assertNotIn('.getMethod(', loader)
                self.assertNotIn('.invoke(', loader)
                if target.startswith('26.'):
                    self.assertIn('acceptAll(stacked.getParameterTypes()[1])', adapter)
                else:
                    self.assertIn('manager.listResourceStacks(prefix, id -> true)', adapter)
                    self.assertIn('resource.sourcePackId()', adapter)
                    for token in ('.getMethod(', '.getMethods(', '.invoke(', 'Proxy.newProxyInstance('):
                        self.assertNotIn(token, adapter)

    def test_real_materialized_adapter_bytecode_and_pack_priority(self):
        # Compile the actual helper against minimal mapped API fixtures. The 26.X
        # fixture models the selector boundary; it is not a full Minecraft runtime.
        for target, id_type, selector_api in (
                ('1.20.1-forge', 'ResourceLocation', False),
                ('1.21.11-fabric', 'Identifier', False),
                ('26.3-neoforge', 'Identifier', True)):
            with self.subTest(target=target), tempfile.TemporaryDirectory(prefix='bcce-recipe-resources-') as td:
                base = Path(td)
                selector = 'Selector' if selector_api else f'java.util.function.Predicate<{id_type}>'
                selector_definition = f'public interface Selector {{ boolean test({id_type} id, String path); }}' if selector_api else ''
                predicate = 'filter.test(ID, prefix)' if selector_api else 'filter.test(ID)'
                # The direct branch must also work with non-public implementations.
                visibility = 'public' if selector_api else 'private'
                stubs = {
                    f'net/minecraft/resources/{id_type}.java': f'''
                        package net.minecraft.resources;
                        public record {id_type}(String value) {{}}
                    ''',
                    'net/minecraft/server/packs/resources/Resource.java': '''
                        package net.minecraft.server.packs.resources;
                        public record Resource(String sourcePackId) {}
                    ''',
                    'net/minecraft/server/packs/resources/ResourceManager.java': f'''
                        package net.minecraft.server.packs.resources;
                        import java.util.*;
                        import net.minecraft.resources.{id_type};
                        public interface ResourceManager {{
                            {selector_definition}
                            Map<{id_type}, List<Resource>> listResourceStacks(String prefix, {selector} filter);
                            Optional<Resource> getResource({id_type} id);
                        }}
                    ''',
                    'buildcraft/lib/recipe/ResourceExercise.java': f'''
                        package buildcraft.lib.recipe;
                        import java.util.*;
                        import net.minecraft.resources.{id_type};
                        import net.minecraft.server.packs.resources.*;
                        public final class ResourceExercise {{
                            static final {id_type} ID = new {id_type}("bc:test");
                            static final Resource LOW = new Resource("lower"), HIGH = new Resource("higher");
                            {visibility} static class Manager implements ResourceManager {{
                                boolean present = true;
                                public Map<{id_type}, List<Resource>> listResourceStacks(String prefix, {selector} filter) {{
                                    if (!{predicate} || !prefix.equals("blacklist_recipes")) throw new AssertionError("selector");
                                    return Map.of(ID, List.of(LOW, HIGH));
                                }}
                                public Optional<Resource> getResource({id_type} id) {{
                                    return present ? Optional.of(LOW) : Optional.empty();
                                }}
                            }}
                            public static void main(String[] args) throws Exception {{
                                var manager = new Manager();
                                var stack = MachineRecipeResources.stackedResources(manager, "blacklist_recipes").get(ID);
                                if (!stack.equals(List.of(LOW, HIGH))) throw new AssertionError("lost blacklist layers");
                                if (!MachineRecipeResources.packName(LOW).equals("lower")) throw new AssertionError("pack provenance");
                                if (MachineRecipeResources.winningResource(manager, ID, stack) != LOW) throw new AssertionError("ignored authoritative resource");
                                manager.present = false;
                                if (MachineRecipeResources.winningResource(manager, ID, stack) != HIGH) throw new AssertionError("stack fallback");
                            }}
                        }}
                    ''',
                    'buildcraft/lib/recipe/MachineRecipeResources.java': read_materialized_java(target, ADAPTER),
                }
                sources = []
                for name, body in stubs.items():
                    path = base / name
                    path.parent.mkdir(parents=True, exist_ok=True)
                    path.write_text(body, encoding='utf-8')
                    sources.append(str(path))
                classes = base / 'classes'
                compiled = subprocess.run(['javac', '--release', '17', '-d', str(classes), *sources],
                                          capture_output=True, text=True, timeout=30)
                self.assertEqual(compiled.returncode, 0, compiled.stderr)
                result = subprocess.run(['java', '-cp', str(classes), 'buildcraft.lib.recipe.ResourceExercise'],
                                        capture_output=True, text=True, timeout=10)
                self.assertEqual(result.returncode, 0, result.stderr)
                if not selector_api:
                    # ForgeGradle/Loom remap member references, not reflection strings.
                    code = subprocess.check_output(['javap', '-c', '-p', '-classpath', str(classes),
                                                    'buildcraft.lib.recipe.MachineRecipeResources'], text=True)
                    self.assertIn('InterfaceMethod net/minecraft/server/packs/resources/ResourceManager.listResourceStacks:', code)
                    self.assertIn('Method net/minecraft/server/packs/resources/Resource.sourcePackId:', code)
                    self.assertIn('InterfaceMethod net/minecraft/server/packs/resources/ResourceManager.getResource:', code)
                    self.assertNotIn('java/lang/reflect/', code)


if __name__ == '__main__':
    unittest.main()
