"""Compile optional PNC fuel registration and exercise the real Energy Fluid API.

The registry doubles cover the supported Minecraft API shapes; this is not a
full Minecraft/PneumaticCraft integration test.
"""
from pathlib import Path
import shutil
import subprocess
import sys
import unittest

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
from source_config import target_ids
from source_lookup import read_materialized_java
from java_fixture_support import run_java_probe
from test_api_forestry_fluids import SOURCES as FORESTRY_SOURCES

COMPAT = 'buildcraft/energy/fluid/PneumaticCraftFluidCompat.java'
SOURCES = [COMPAT, *FORESTRY_SOURCES]

HARNESS = r'''import java.util.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.registries.BuiltInRegistries;
import buildcraft.api.v2.fluid.*;
import buildcraft.api.v2.fuels.*;
import buildcraft.energy.OilIndustry;
import buildcraft.energy.fluid.ForestryFluidCompat;
import buildcraft.energy.fluid.PneumaticCraftFluidCompat;
import buildcraft.lib.internal.api.v2.EnergyFluidRegistryImpl;

public final class PneumaticCraftExercise {
    static ResourceLocation id(String s) { return ResourceLocation.tryParse(s); }
    static FluidVariant variant(String s) { return FluidVariant.of(id(s)); }
    static final FluidMatchContext NO_TAGS = (a,b) -> false;
    static void check(boolean yes, String message) { if (!yes) throw new AssertionError(message); }
    static EnergyFluidRegistryImpl load(String... names) {
        BuiltInRegistries.FLUID.clear();
        for (String name : names) BuiltInRegistries.FLUID.add(id(name));
        var registry = new EnergyFluidRegistryImpl();
        ForestryFluidCompat.register(registry);
        PneumaticCraftFluidCompat.register(registry);
        return registry;
    }
    static void fuel(EnergyFluidService registry, String name, long power, int ticks, long totalMj) {
        var fluid = variant("pneumaticcraft:" + name);
        var match = registry.findFuel(fluid, NO_TAGS).orElseThrow();
        check(match.id().equals(id("buildcraftcompat:pneumaticcraft/fuel/" + name)), name + " definition id");
        var profile = match.profile();
        check(profile.powerPerTickMicroMj() == power, name + " power");
        check(profile.heatPerTickMicroMj() == power, name + " heat");
        check(profile.burnTicksPerBucket() == ticks, name + " duration");
        check(power * ticks == totalMj * 1_000_000L, name + " total energy");
        check(!profile.hasResidue(), name + " residue");
        check(profile.representativeVariant().orElseThrow().equals(fluid), name + " viewer fluid");
        check(registry.findCoolant(fluid, NO_TAGS).isEmpty(), name + " coolant");
        var decoded = FuelProfile.CODEC.decode(FuelProfile.CODEC.encode(profile).valueOrThrow()).valueOrThrow();
        check(decoded.powerPerTickMicroMj() == power && decoded.heatPerTickMicroMj() == power
            && decoded.burnTicksPerBucket() == ticks && !decoded.hasResidue()
            && decoded.matcher().matches(fluid, NO_TAGS), name + " codec");
    }
    static void allFuels(EnergyFluidService registry) {
        fuel(registry, "diesel", 3_200_000L, 12_500, 40_000);
        fuel(registry, "kerosene", 4_000_000L, 11_000, 44_000);
        fuel(registry, "gasoline", 6_000_000L, 10_000, 60_000);
        fuel(registry, "lpg", 5_000_000L, 14_400, 72_000);
    }
    public static void main(String[] args) {
        check(load().snapshot().definitions().isEmpty(), "missing mods published definitions");
        var partial = load("pneumaticcraft:diesel", "other:gasoline", "pneumaticcraft:flowing_gasoline");
        check(partial.fuels().size() == 1, "partial installation");
        fuel(partial, "diesel", 3_200_000L, 12_500, 40_000);
        check(partial.findFuel(variant("pneumaticcraft:gasoline"), NO_TAGS).isEmpty(), "missing source fluid published");
        var registry = load("pneumaticcraft:diesel", "pneumaticcraft:kerosene", "pneumaticcraft:gasoline", "pneumaticcraft:lpg",
            "pneumaticcraft:oil", "pneumaticcraft:lubricant", "pneumaticcraft:plastic", "pneumaticcraft:ethanol",
            "pneumaticcraft:biodiesel", "pneumaticcraft:flowing_diesel", "pneumaticcraft:diesel_flowing",
            "other:diesel", "forestry:ethanol", "forestry:ice");
        check(registry.fuels().size() == 5 && registry.coolants().size() == 1, "unexpected profiles or missing Forestry profiles");
        allFuels(registry);
        for (String name : List.of("pneumaticcraft:oil", "pneumaticcraft:lubricant", "pneumaticcraft:plastic",
            "pneumaticcraft:ethanol", "pneumaticcraft:biodiesel", "pneumaticcraft:flowing_diesel",
            "pneumaticcraft:diesel_flowing", "other:diesel")) {
            check(registry.findFuel(variant(name), NO_TAGS).isEmpty(), name + " should not be registered by this integration");
        }
        var forestry = registry.findFuel(variant("forestry:ethanol"), NO_TAGS).orElseThrow().profile();
        check(forestry.powerPerTickMicroMj() == 4_000_000L && forestry.burnTicksPerBucket() == 15_000,
            "Forestry fuel balance changed");
        OilIndustry.setServerMode(OilIndustry.Mode.CLASSIC);
        allFuels(registry);
        check(registry.reloadData(List.of()).published(), "datapack reload failed");
        allFuels(registry);
        OilIndustry.setServerMode(OilIndustry.Mode.MODERN);
        allFuels(registry);
        System.out.println("PneumaticCraft optional fuel profiles PASS");
    }
}'''


class PneumaticCraftFuelCompatibilityTest(unittest.TestCase):
    def test_all_targets_register_and_compile(self):
        compiled = set()
        for target in target_ids():
            with self.subTest(target=target):
                recipes = read_materialized_java(target, 'src/main/java/buildcraft/energy/BCEnergyRecipes.java')
                registration = 'PneumaticCraftFluidCompat.register(energyFluids());'
                self.assertEqual(recipes.count(registration), 1)
                self.assertLess(recipes.index(registration), recipes.index('bootstrapBundled();'))
                source = read_materialized_java(target, 'src/main/java/' + COMPAT)
                identifier = 'Identifier' if 'import net.minecraft.resources.Identifier;' in source else 'ResourceLocation'
                if source in compiled:
                    continue
                if not shutil.which('javac') or not shutil.which('java'):
                    self.skipTest('Java toolchain required')
                compiled.add(source)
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
                    'PneumaticCraftExercise.java': HARNESS.replace('ResourceLocation',identifier),
                })
                try:
                    result = run_java_probe(files, 'PneumaticCraftExercise')
                except subprocess.CalledProcessError as e:
                    self.fail(f'{target}: {e.stderr}\n{e.stdout}')
                self.assertIn('PASS',result)
        self.assertEqual(len(compiled),3)


if __name__ == '__main__':
    unittest.main()
