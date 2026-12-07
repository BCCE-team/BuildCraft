"""Exercise optional Forestry fuel profiles against the real API v2 registry.

The probes compile materialized production Java with tiny Minecraft registry
and JSON doubles. Full game integration still requires Forestry installed.
"""
from pathlib import Path
import shutil
import sys
import unittest
import subprocess

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
from source_config import target_ids
from source_lookup import read_materialized_java
from java_fixture_support import extract_java_member, run_java_probe
from test_fuel_temperature_tiers import API_CLASSES

COMPAT = 'buildcraft/energy/fluid/ForestryFluidCompat.java'
LOADER = 'buildcraft/lib/recipe/MachineRecipeDatapackReloadListener.java'
SOURCES = [COMPAT, 'buildcraft/energy/OilIndustry.java',
    'buildcraft/lib/internal/api/v2/EnergyFluidRegistryImpl.java',
    *('buildcraft/api/v2/' + name + '.java' for name in API_CLASSES),
    *('buildcraft/api/v2/fuels/' + name + '.java' for name in (
        'CoolantProfile', 'CoolantProfileData', 'CoolingRule', 'ConstantCoolingRule',
        'EnergyFluidService', 'ProfileMatch', 'SolidCoolantProfile', 'SolidCoolantConversion')),
    *('buildcraft/api/v2/reload/' + name + '.java' for name in (
        'DefinitionEntry', 'DefinitionProvenance', 'DefinitionSnapshot',
        'ReloadDiagnostic', 'ReloadGeneration', 'ResolvedDefinition')),
    *('buildcraft/lib/internal/api/v2/reload/' + name + '.java' for name in (
        'ReloadableDefinitionRegistry', 'ReloadTransaction', 'ReloadPhase', 'DefinitionValidator')),
    *('buildcraft/lib/internal/api/v2/fuels/' + name + '.java' for name in (
        'EnergyFluidRegistration', 'EnergyFluidReloadResult')),
    'buildcraft/api/v2/energy/MjAmount.java', 'buildcraft/api/v2/item/ItemMatcher.java',
]

HARNESS = r'''import java.util.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.registries.BuiltInRegistries;
import buildcraft.api.v2.fluid.*;
import buildcraft.api.v2.fuels.*;
import buildcraft.energy.OilIndustry;
import buildcraft.energy.fluid.ForestryFluidCompat;
import buildcraft.lib.internal.api.v2.EnergyFluidRegistryImpl;

public final class ForestryExercise {
    static ResourceLocation id(String s) { return ResourceLocation.tryParse(s); }
    static FluidVariant variant(String name) { return FluidVariant.of(id("forestry:" + name)); }
    static final FluidMatchContext NO_TAGS = (a,b) -> false;
    static void check(boolean yes, String message) { if (!yes) throw new AssertionError(message); }
    static EnergyFluidRegistryImpl load(String... names) {
        BuiltInRegistries.FLUID.clear();
        for (String name : names) BuiltInRegistries.FLUID.add(id("forestry:" + name));
        var registry = new EnergyFluidRegistryImpl();
        ForestryFluidCompat.register(registry);
        return registry;
    }
    static void fuel(EnergyFluidService registry, String name, int mj, int ticks) {
        var profile = registry.findFuel(variant(name), NO_TAGS).orElseThrow().profile();
        check(profile.powerPerTickMicroMj() == mj * 1_000_000L, name + " power");
        check(profile.heatPerTickMicroMj() == mj * 1_000_000L, name + " heat");
        check(profile.burnTicksPerBucket() == ticks, name + " duration");
        check(!profile.hasResidue(), name + " residue");
    }
    static void coolant(EnergyFluidService registry, String name) {
        var profile = registry.findCoolant(variant(name), NO_TAGS).orElseThrow().profile();
        check(Math.abs(profile.degreesPerMilliBucket(variant(name), 100) - 0.023) < 1e-12, "ice cooling");
        check(registry.findFuel(variant(name), NO_TAGS).isEmpty(), "ice burns");
    }
    static class JsonElement {
        boolean isJsonArray() { return this instanceof JsonArray; }
        boolean isJsonPrimitive() { return this instanceof JsonPrimitive; }
        JsonArray getAsJsonArray() { return (JsonArray) this; }
        JsonPrimitive getAsJsonPrimitive() { return (JsonPrimitive) this; }
        String getAsString() { return ((JsonPrimitive)this).value; }
    }
    static class JsonArray extends JsonElement implements Iterable<JsonElement> {
        final List<JsonElement> values;
        JsonArray(JsonElement... values) { this.values=List.of(values); }
        public Iterator<JsonElement> iterator() { return values.iterator(); }
    }
    static class JsonPrimitive extends JsonElement {
        final String value;
        JsonPrimitive(String value) { this.value=value; }
        boolean isString() { return value!=null; }
    }
    static class JsonObject extends JsonElement {
        final Map<String,JsonElement> data=new HashMap<>();
        boolean has(String name) { return data.containsKey(name); }
        JsonElement get(String name) { return data.get(name); }
        JsonObject put(String name,JsonElement value) { data.put(name,value); return this; }
    }
    static JsonArray strings(String... names) {
        return new JsonArray(Arrays.stream(names).map(JsonPrimitive::new).toArray(JsonElement[]::new));
    }
    static JsonObject recipe(String ethanol, boolean legacy) {
        var doc = new JsonObject().put("required_fluids", strings("forestry:biomass", "forestry:" + ethanol));
        if (legacy) doc.put("absent_fluids", strings("forestry:ethanol"));
        return doc;
    }
    CONDITIONS
    REGISTERED
    static void recipes(boolean old, boolean modern) {
        check(fluidRequirementsMet(recipe("bio_ethanol",true)) == old, "legacy recipe condition");
        check(fluidRequirementsMet(recipe("ethanol",false)) == modern, "modern recipe condition");
        check(fluidRequirementsMet(new JsonObject()), "ordinary recipe unexpectedly disabled");
    }
    public static void main(String[] args) {
        check(load().snapshot().definitions().isEmpty(), "missing mod published definitions");
        recipes(false,false);
        var legacy = load("bio_ethanol","biomass","seed_oil","honey","juice","ice","glass","short_mead","wax","experience");
        check(legacy.fuels().size()==5 && legacy.coolants().size()==1,"legacy counts");
        fuel(legacy,"bio_ethanol",4,15_000); fuel(legacy,"biomass",5,2500); fuel(legacy,"seed_oil",3,2500);
        fuel(legacy,"honey",2,2500); fuel(legacy,"juice",1,2500); coolant(legacy,"ice"); recipes(true,false);
        check(legacy.findFuel(variant("glass"),NO_TAGS).isEmpty(),"glass burns");
        check(legacy.findFuel(variant("short_mead"),NO_TAGS).isEmpty(),"mead burns");
        check(legacy.findFuel(variant("ethanol"),NO_TAGS).isEmpty(),"unregistered alias published");
        check(legacy.findFuel(variant("bio_ethanol_flowing"),NO_TAGS).isEmpty(),"flowing alias published");
        OilIndustry.setServerMode(OilIndustry.Mode.CLASSIC);
        fuel(legacy,"bio_ethanol",4,15_000); coolant(legacy,"ice");
        OilIndustry.setServerMode(OilIndustry.Mode.MODERN);
        check(legacy.reloadData(List.of()).published(),"empty datapack reload failed");
        fuel(legacy,"biomass",5,2500);
        var modern = load("ethanol","biomass","seed_oil","honey","fruit_juice","crushed_ice");
        check(modern.fuels().size()==5 && modern.coolants().size()==1,"modern counts");
        fuel(modern,"ethanol",4,15_000); fuel(modern,"fruit_juice",1,2500); coolant(modern,"crushed_ice");
        recipes(false,true);
        var both = load("ethanol","bio_ethanol","biomass","juice","fruit_juice","ice","crushed_ice");
        fuel(both,"ethanol",4,15_000); fuel(both,"bio_ethanol",4,15_000); recipes(false,true);
        load("ethanol","bio_ethanol"); recipes(false,false);
        load("biomass"); recipes(false,false);
        try {
            fluidRequirementsMet(new JsonObject().put("required_fluids", strings("forestry:not_present"))
                .put("absent_fluids", new JsonArray(new JsonPrimitive(null))));
            throw new AssertionError("malformed condition accepted after false requirement");
        } catch (IllegalArgumentException expected) {}
        System.out.println("Forestry optional fuel, coolant and recipe conditions PASS");
    }
}'''


class ForestryFluidCompatibilityTest(unittest.TestCase):
    def test_all_targets_register_and_compile(self):
        compiled = set()
        for target in target_ids():
            with self.subTest(target=target):
                recipes = read_materialized_java(target, 'src/main/java/buildcraft/energy/BCEnergyRecipes.java')
                self.assertEqual(recipes.count('ForestryFluidCompat.register(energyFluids());'), 1)
                self.assertLess(recipes.index('ForestryFluidCompat.register('), recipes.index('bootstrapBundled();'))
                source = read_materialized_java(target, 'src/main/java/' + COMPAT)
                loader = read_materialized_java(target, 'src/main/java/' + LOADER)
                self.assertIn('if (!fluidRequirementsMet(json)) continue;', loader)
                self.assertIn('if (MANAGED.contains(machine) && !fluidRequirementsMet(json)) continue;', loader)
                self.assertIn('if (!registeredFluid(id)) throw new IllegalArgumentException("Unknown fluid: " + id);', loader)
                # There are three actual registry / identifier API shapes. Materialize all
                # targets, compile each distinct shape instead of repeating identical builds.
                identifier = 'Identifier' if 'import net.minecraft.resources.Identifier;' in source else 'ResourceLocation'
                registered = extract_java_member(loader, '    private static boolean registeredFluid(')
                condition = extract_java_member(loader, '    private static boolean fluidRequirementsMet(')
                key = (source, registered, condition)
                if key in compiled:
                    continue
                if not shutil.which('javac') or not shutil.which('java'):
                    self.skipTest('Java toolchain required')
                compiled.add(key)
                stub_id = '''package net.minecraft.resources;
public record TYPE(String value) {
 public static TYPE tryParse(String s) { return s!=null && s.matches("[a-z0-9_.-]+:[a-z0-9_./-]+") ? new TYPE(s) : null; }
 public String getNamespace(){return value.split(":",2)[0];}
 public String getPath(){return value.split(":",2)[1];}
 public String toString(){return value;}
}'''.replace('TYPE', identifier)
                files = {path:read_materialized_java(target, 'src/main/java/' + path) for path in SOURCES}
                files.update({
                    f'net/minecraft/resources/{identifier}.java':stub_id,
                    'net/minecraft/core/registries/BuiltInRegistries.java':f'''package net.minecraft.core.registries;
import java.util.HashSet; import net.minecraft.resources.{identifier};
public class BuiltInRegistries {{public static final FluidRegistry FLUID=new FluidRegistry();
 public static class FluidRegistry extends HashSet<{identifier}> {{public boolean containsKey({identifier} id){{return contains(id);}}}}
}}''',
                    'net/minecraft/core/Registry.java': 'package net.minecraft.core; public class Registry {public static final net.minecraft.core.registries.BuiltInRegistries.FluidRegistry FLUID=net.minecraft.core.registries.BuiltInRegistries.FLUID;}',
                    'net/minecraft/world/item/ItemStack.java': 'package net.minecraft.world.item; public class ItemStack {public boolean isEmpty(){return false;} public ItemStack copy(){return this;}}',
                    'ForestryExercise.java': HARNESS.replace('CONDITIONS',condition).replace('REGISTERED',registered).replace('ResourceLocation',identifier),
                })
                try:
                    result = run_java_probe(files, 'ForestryExercise')
                except subprocess.CalledProcessError as e:
                    self.fail(f'{target}: {e.stderr}\n{e.stdout}')
                self.assertIn('PASS',result)
        self.assertEqual(len(compiled),3)

if __name__ == '__main__':
    unittest.main()
