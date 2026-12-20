"""Source contracts and JVM preview probes for optional native EMI and REI integrations."""
import json
import re
import shutil
import subprocess
import tempfile
from pathlib import Path
import sys
import unittest

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
from source_config import load_properties
from source_lookup import read_materialized_java, resolve_target_source

TARGETS = ('1.19.2-forge', '1.20.1-forge', '1.21.1-neoforge', '1.21.11-neoforge',
           '26.1.2-neoforge', '26.2-neoforge', '26.3-neoforge', '26.3-fabric')
EMI_PLUGIN = 'src/main/java/buildcraft/compat/emi/BuildCraftEmiPlugin.java'
REI_PLUGIN = 'src/main/java/buildcraft/compat/rei/BuildCraftReiPlugin.java'
ADAPTER = 'src/main/java/buildcraft/compat/rei/ReiPlatformAdapter.java'
COMMON_ENTRYPOINT = 'src/main/java/buildcraft/compat/rei/ReiCommonEntrypoint.java'


class RecipeViewerIntegrationTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.emi_sources = {target: read_materialized_java(target, EMI_PLUGIN) for target in TARGETS}
        cls.rei_sources = {target: read_materialized_java(target, REI_PLUGIN) for target in TARGETS}
        cls.adapters = {target: read_materialized_java(target, ADAPTER) for target in TARGETS}

    @unittest.skipUnless(shutil.which('javac') and shutil.which('java'), 'Java is required for the recipe preview probe')
    def test_assembly_fixed_output_fallback_and_hdd_recipe(self):
        # Shared recipe data is checked once per target; both native plugin methods
        # are extracted independently and exercised in the same JVM probe.
        for target in TARGETS:
            with self.subTest(target=target):
                legacy = target in TARGETS[:3]
                resource_folder = 'recipes' if target.endswith('-forge') else 'recipe'
                recipe = json.loads(resolve_target_source(target,
                    f'src/main/resources/data/buildcraftrobotics/{resource_folder}/assembly/hard_disk.json').read_text())
                self.assertEqual('buildcraftrobotics:hard_disk', recipe['result']['item'])
                self.assertEqual([2, 1, 1, 1], recipe['ingredient_counts'])
                self.assertEqual(12_000_000_000, recipe['MJ'])
                helpers = {}
                for viewer, sources in (('emi', self.emi_sources), ('rei', self.rei_sources)):
                    with self.subTest(viewer=viewer):
                        source = sources[target]
                        self.assertIn('for (ItemStack output : assemblyOutputs(recipe))', source)
                        match = re.search(r'private static List<ItemStack> assemblyOutputs\(AssemblyRecipeBasic recipe\) \{.*?\n    \}', source, re.S)
                        self.assertIsNotNone(match)
                        helper = match.group()
                        self.assertEqual(legacy, 'recipe.getResultItem(' in helper)
                        helpers[viewer] = helper.replace('assemblyOutputs(', viewer + 'Outputs(')
                if len(helpers) != 2:
                    continue  # A viewer subtest already recorded the failure.
                if target == '1.19.2-forge':
                    result_accessor = 'ItemStack getResultItem() { return result; }'
                elif legacy:
                    result_accessor = 'ItemStack getResultItem(Object registries) { return result; }'
                else:
                    result_accessor = ''
                fixture = r'''import java.util.*;
public class RecipeViewerPreviewProbe {
    record ItemStack(String id, int data) { boolean isEmpty() { return id.isEmpty(); } }
    static class Minecraft {
        static Minecraft getInstance() { return new Minecraft(); }
        Level level = new Level();
    }
    static class Level { Object registryAccess() { return new Object(); } }
    record AssemblyRecipeBasic(Set<ItemStack> previews, ItemStack result) {
        Set<ItemStack> getOutputPreviews() { return previews; }
        RESULT_ACCESSOR
    }
    EMI_HELPER
    REI_HELPER
    static void verify(String viewer, java.util.function.Function<AssemblyRecipeBasic, List<ItemStack>> outputs) {
        ItemStack hdd = new ItemStack("buildcraftrobotics:hard_disk", 0);
        ItemStack gate = new ItemStack("buildcraftsilicon:plug/gate", 193);
        ItemStack empty = new ItemStack("", 0);
        if (!outputs.apply(new AssemblyRecipeBasic(Set.of(gate), hdd)).equals(List.of(gate)))
            throw new AssertionError(viewer + ": Existing previews must win and preserve item data");
        Set<ItemStack> hddPreviews = LEGACY ? Set.of() : Set.of(hdd);
        if (!outputs.apply(new AssemblyRecipeBasic(hddPreviews, hdd)).equals(List.of(hdd)))
            throw new AssertionError(viewer + ": HDD recipe disappeared");
        if (!outputs.apply(new AssemblyRecipeBasic(Set.of(empty), empty)).isEmpty())
            throw new AssertionError(viewer + ": Empty output must remain hidden");
    }
    public static void main(String[] args) {
        verify("EMI", RecipeViewerPreviewProbe::emiOutputs);
        verify("REI", RecipeViewerPreviewProbe::reiOutputs);
    }
}
'''.replace('RESULT_ACCESSOR', result_accessor).replace('EMI_HELPER', helpers['emi']).replace('REI_HELPER', helpers['rei']).replace('LEGACY', str(legacy).lower())
                with tempfile.TemporaryDirectory(prefix='bcce-recipe-viewer-preview-') as tmp:
                    path = Path(tmp) / 'RecipeViewerPreviewProbe.java'
                    path.write_text(fixture, encoding='utf-8')
                    subprocess.run(['javac', str(path)], cwd=tmp, check=True, capture_output=True, text=True)
                    subprocess.run(['java', '-cp', tmp, 'RecipeViewerPreviewProbe'], cwd=tmp, check=True, capture_output=True, text=True)


    def test_emi_native_categories_and_catalog(self):
        for target, code in self.emi_sources.items():
            with self.subTest(target=target):
                self.assertIn('implements EmiPlugin', code)
                self.assertNotIn('import mezz.jei', code)
                self.assertNotIn('import me.shedaniel.rei', code)
                for name in ('assembly', 'programming', 'integration', 'distillation', 'heatExchange', 'combustion'):
                    self.assertIn(name + ' = category(registry,', code)
                for kind in ('ProgrammingRecipeDefinition', 'StaticIntegrationRecipe', 'DistillationRecipeDefinition', 'HeatExchangeRecipeDefinition'):
                    self.assertIn('definitions(' + kind + '.class)', code)
                self.assertIn('registry.addDeferredRecipes', code)
                self.assertIn('snapshot.authoritative()', code)
                self.assertIn('!snapshot.isDenied(entry.machine(), entry.id())', code)
                self.assertIn('ClientMachineRecipeCatalog.setEmiListener', code)
                self.assertIn('EmiReloadManager.reload()', code)
                for method in ('recipeEnabled', 'fuelEnabled', 'fluidEnabled', 'bucketEnabled'):
                    self.assertIn('OilIndustry.' + method, code)
                self.assertIn('UUID.nameUUIDFromBytes', code)
                self.assertIn('registry.addGenericExclusionArea', code)
        sync = (ROOT / 'source-shared/src/main/java/buildcraft/lib/recipe/ClientMachineRecipeCatalog.java').read_text()
        self.assertRegex(sync, r'notifyRei\(\);\s*notifyEmi\(\);')
        self.assertIn('emiListener = null;', sync)
        for folder in ('1.21.X/neoforge', '26.X/fabric'):
            self.assertIn('ClientMachineRecipeCatalog.notifyEmi()', (ROOT / 'source-family-platforms' / folder / 'src/main/java/buildcraft/silicon/BCSiliconRecipeSync.java').read_text())


    def test_emi_fluid_units_and_data(self):
        logical = 'src/main/java/buildcraft/compat/emi/EmiFluidAdapter.java'
        raw_plugin = (ROOT / 'source-shared' / EMI_PLUGIN).read_text(encoding='utf-8')
        for loader in ('net.minecraftforge', 'net.neoforged', 'net.fabricmc'):
            self.assertNotIn(loader, raw_plugin)
        self.assertNotRegex(raw_plugin, r'(?m)^\s*//\?[^\n]*\b(?:forge|neoforge|fabric)\b')
        for target, code in self.emi_sources.items():
            with self.subTest(target=target):
                adapter = read_materialized_java(target, logical)
                owner = resolve_target_source(target, logical).relative_to(ROOT).as_posix()
                if target.endswith('-fabric'):
                    self.assertTrue(owner.startswith('source-platforms/fabric/'))
                    self.assertIn('return mb * (FluidConstants.BUCKET / 1000L);', adapter)
                    self.assertIn('import net.fabricmc.fabric.api.transfer.v1.fluid.FluidConstants;', adapter)
                else:
                    loader = target.rsplit('-', 1)[1]
                    self.assertTrue(owner.startswith('source-platforms/' + loader + '/'))
                    self.assertIn('return mb;', adapter)
                self.assertIn('stack.getTag()' if target.endswith('-forge') else 'stack.getComponentsPatch()', adapter)
                self.assertIn('entries.add(outputFluid(variant))', adapter)
                self.assertIn('FluidCompatRegistry.getEquivalentStacks(stack, "buildcraftenergy")', adapter)
                self.assertIn('EmiIngredient.of(entries, nativeFluidAmount(stack.getAmount()))', adapter)
                for method in ('fluids', 'outputFluid', 'nativeFluidAmount'):
                    self.assertIn('import static buildcraft.compat.emi.EmiFluidAdapter.' + method + ';', code)


    def test_emi_transfers_and_pipe_replacement(self):
        for code in self.emi_sources.values():
            for token in ('StandardRecipeHandler<ContainerAssemblyTable>', 'menu.slots.subList(36, 48)', 'PhantomHandler<ContainerAutoCraftItems>', 'PhantomHandler<ContainerAdvancedCraftingTable>', 'menu.sendSetPhantomSlots(menu.blueprintInv, grid)', 'crafting.canFit(3, 3)', 'registry.removeRecipes(existing -> existing != replacement', 'registry.addRecipe(replacement)', '!pipe.hasShapedBasePattern()'):
                self.assertIn(token, code)


    def test_rei_every_target_has_native_categories(self):
        for target, source in self.rei_sources.items():
            with self.subTest(target=target):
                self.assertIn('implements REIClientPlugin', source)
                self.assertNotIn('import mezz.jei', source)
                for name in ('ASSEMBLY', 'PROGRAMMING', 'INTEGRATION', 'DISTILLATION', 'HEAT_EXCHANGE', 'COMBUSTION_FUEL'):
                    self.assertIn('category(registry, ' + name, source)
                    self.assertIn('dynamic(registry, ' + name, source)
                adapter = self.adapters[target]
                self.assertNotIn('@me.shedaniel.rei.forge.REIPluginClient', source)
                self.assertEqual('fabric' not in target, '@me.shedaniel.rei.forge.REIPluginClient' in adapter)
                if 'fabric' not in target:
                    self.assertIn('extends BuildCraftReiPlugin', adapter)
                if target not in TARGETS[:3] and target.endswith('-neoforge'):
                    common = read_materialized_java(target, COMMON_ENTRYPOINT)
                    self.assertIn('@me.shedaniel.rei.forge.REIPluginCommon', common)
                    self.assertIn('extends BuildCraftReiCommonPlugin', common)
                self.assertEqual(target in TARGETS[:3], 'registerRecipeFiller(PipeRecipe.class' in source)
                self.assertEqual(target not in TARGETS[:3], 'getSerializer()' in source)


    def test_rei_authoritative_recipe_sources_and_oil_filter(self):
        for source in self.rei_sources.values():
            self.assertIn('ClientMachineRecipeCatalog.visibleRecipes(DistillationRecipeDefinition.class)', source)
            self.assertIn('ClientMachineRecipeCatalog.visibleRecipes(HeatExchangeRecipeDefinition.class)', source)
            self.assertIn('ClientMachineRecipeCatalog.visibleRecipes(StaticIntegrationRecipe.class)', source)
            self.assertIn('ProgrammingRecipeAccess.options(true)', source)
            self.assertIn('ClientMachineRecipeCatalog.isDenied("assembly_table"', source)
            self.assertIn('BuildCraftServices.ENERGY_FLUIDS).fuels()', source)
            self.assertIn('OilIndustry.bucketEnabled', source)
            self.assertIn('OilIndustry.fluidEnabled', source)
            self.assertIn('ClientMachineRecipeCatalog.setReiListener', source)
            self.assertIn('import static buildcraft.compat.rei.ReiPlatformAdapter.fluids;', source)
        for target, adapter in self.adapters.items():
            self.assertIn('FluidStack.bucketAmount() / 1000', adapter)
            self.assertIn('FluidCompatRegistry.getEquivalentStacks(stack, "buildcraftenergy")', adapter)
            self.assertIn('variants.isEmpty() ? List.of(stack) : variants', adapter)
            native = ('buildcraft.lib.fluid.FluidStack' if target.endswith('-fabric') else
                      'net.minecraftforge.fluids.FluidStack' if target.endswith('-forge') else
                      'net.neoforged.neoforge.fluids.FluidStack')
            self.assertIn('import ' + native + ';', adapter)


    def test_rei_workstations_and_transfer(self):
        for source in self.rei_sources.values():
            self.assertIn('registry.addWorkstations(BuiltinPlugin.CRAFTING', source)
            self.assertIn('registry.addWorkstations(BuiltinPlugin.FUEL', source)
            self.assertIn('SimpleTransferHandler.IntRange(36, 48)', source)
            self.assertIn('menu.sendSetPhantomSlots(menu.blueprintInv, grid)', source)
            self.assertIn('shaped.getInputWidth(3, 3)', source)
            self.assertIn('grid.set((i / width) * 3 + i % width, copy)', source)


    def test_fabric_rei_math_is_available_in_rei_dev_runtime_without_bundling(self):
        props = load_properties()
        for target in TARGETS:
            if target.endswith('-fabric'):
                self.assertEqual(props['target.' + target + '.deps.rei_math'],
                                 'me.shedaniel.cloth:basic-math:0.6.1')
        code = (ROOT / 'build-logic/loaders/fabric-target.gradle').read_text()
        self.assertIn("url = 'https://maven.shedaniel.me/'", code)
        self.assertIn("includeModule 'me.shedaniel.cloth', 'basic-math'", code)
        self.assertIn("def reiMathDependency = requiredProperty('deps.rei_math')", code)
        self.assertIn('compileOnly reiMathDependency', code)
        self.assertRegex(code, r"if \(reiRuntimeAvailable && selectedRecipeViewer == 'rei'\) \{\s*"
                               r"add\(modRuntime, reiMathDependency\)")
        self.assertNotRegex(code, r"(?m)^\s*include\b[^\n]*reiMathDependency")


    def test_rei_fabric_entrypoints(self):
        meta = json.loads((ROOT / 'source-family-platforms/26.X/fabric/src/main/resources/fabric.mod.json').read_text())
        self.assertEqual(meta['entrypoints']['rei_client'], ['buildcraft.compat.rei.BuildCraftReiPlugin'])
        self.assertEqual(meta['entrypoints']['rei_common'], ['buildcraft.compat.rei.BuildCraftReiCommonPlugin'])
        self.assertNotIn('roughlyenoughitems', meta['depends'])


    def test_neoforge_viewers_use_compatible_architectury_and_emi_smoke_loader(self):
        props = load_properties()
        self.assertEqual(props['target.26.2-neoforge.deps.rei_architectury'],
                         'maven.modrinth:architectury-api:21.1.13+neoforge')
        self.assertEqual(props['target.26.3-neoforge.deps.rei_architectury'],
                         'maven.modrinth:architectury-api:22.0.6+neoforge')
        self.assertEqual(props['target.26.3-neoforge.deps.neoforge'], '26.3.0.64-beta')
        self.assertEqual(props['target.26.3-neoforge.neoforge.version_range'], '[26.3.0.64-beta,)')
        self.assertEqual(props['target.26.3-neoforge.ci.client.emi.neoforge'], '26.3.0.76')
        self.assertNotIn('target.26.3-neoforge.ci.client.rei.neoforge', props)

        common = (ROOT / 'build-logic/common-target.gradle').read_text(encoding='utf-8')
        self.assertIn('if (ciClientSmoke && (classicPipesWorldJoin || classicPipesRuntimeProfile != recipeViewerMod))',
                      common)
        code = (ROOT / 'build-logic/loaders/neoforge-target.gradle').read_text(encoding='utf-8')
        self.assertRegex(code, r'def clientSmokeNeoForgeVersion = bc\.ciClientSmokeDirectory != null\s*'
                               r'\? optionalProperty\("ci\.client\.\$\{bc\.recipeViewerMod\}\.neoforge"\) : ' r"''")
        self.assertIn('def neoForgeVersion = clientSmokeNeoForgeVersion ?: productionNeoForgeVersion', code)
        self.assertRegex(code, r'neoForge \{\s*version = neoForgeVersion')

    def test_optional_recipe_viewer_dependencies_and_runtime_selection(self):
        props = load_properties()
        self.assertEqual(props['common.recipe_viewer_mod'], 'jei')
        for target in TARGETS:
            with self.subTest(target=target):
                for key in ('rei', 'rei_architectury', 'rei_cloth'):
                    self.assertTrue(props['target.' + target + '.deps.' + key].startswith('maven.modrinth:'))
                dep = props.get('target.' + target + '.deps.emi', '')
                self.assertEqual(bool(dep), target != '1.21.11-neoforge')
                if dep:
                    self.assertTrue(dep.startswith('maven.modrinth:'))
        common = (ROOT / 'build-logic/common-target.gradle').read_text()
        self.assertIn("requiredProperty('recipe_viewer_mod')", common)
        self.assertIn("['jei', 'rei', 'emi']", common)
        for loader in ('forge', 'neoforge', 'fabric'):
            with self.subTest(loader=loader):
                code = (ROOT / 'build-logic/loaders' / (loader+'-target.gradle')).read_text()
                self.assertIn('bc.recipeViewerMod', code)
                self.assertIn("['deps.rei', 'deps.rei_architectury', 'deps.rei_cloth']", code)
                self.assertIn("'deps.emi'", code)
                if loader == 'fabric':
                    # Loom uses remapping-specific configurations on older targets.
                    self.assertIn('def modCompile = remapping ? "modCompileOnly" : "compileOnly"', code)
                    self.assertIn('def modRuntime = remapping ? "modRuntimeOnly" : "runtimeOnly"', code)
                    self.assertIn("add(modCompile, requiredProperty('deps.emi'))", code)
                    self.assertIn("if (selectedRecipeViewer == 'emi') add(modRuntime, requiredProperty('deps.emi'))", code)
                else:
                    self.assertRegex(code, r'compileOnly[^\n]+(?:emiDependency|deps\.emi)')
                    self.assertIn("recipeViewerRuntimeEnabled('emi')", code)
        meta = json.loads((ROOT / 'source-family-platforms/26.X/fabric/src/main/resources/fabric.mod.json').read_text())
        self.assertEqual(meta['entrypoints']['emi'], ['buildcraft.compat.emi.BuildCraftEmiPlugin'])
        self.assertNotIn('emi', meta['depends'])


if __name__ == '__main__':
    unittest.main()
