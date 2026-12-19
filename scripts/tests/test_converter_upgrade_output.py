#!/usr/bin/env python3
"""Exercise the resolved converter production and extraction methods, with Java API doubles.

This is an offline method-level test, not a Minecraft/loader integration test.
"""
from pathlib import Path
import re
import subprocess
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
sys.path[:0] = [str(ROOT / 'scripts'), str(ROOT / 'scripts/tests')]
from source_config import load_properties, target_ids, target_layout
from source_layout import resolve_effective_source, materialize_source_file
from target_matrix import load_targets
from dynamo_rotation_fixture import extract_method
from minecraft_compat_fixture import parse_sources

PREFIX = 'src/main/java/'
TILE = 'buildcraft/energy/tile/'

STUBS = {
    'javax/annotation/Nullable.java': 'package javax.annotation; public @interface Nullable {}',
    'net/minecraft/resources/ResourceLocation.java': """package net.minecraft.resources;
public record ResourceLocation(String id) { public static ResourceLocation tryParse(String s) { return new ResourceLocation(s); } }""",
    'net/minecraft/core/Registry.java': """package net.minecraft.core;
public class Registry { public static final Object ITEM_REGISTRY=new Object(); }""",
    'net/minecraft/core/registries/Registries.java': """package net.minecraft.core.registries;
public class Registries { public static final Object ITEM=new Object(); }""",
    'net/minecraft/tags/TagKey.java': """package net.minecraft.tags;
import net.minecraft.resources.ResourceLocation;
public record TagKey<T>(ResourceLocation location) {
    public static <T> TagKey<T> create(Object registry, ResourceLocation id) { return new TagKey<T>(id); }
}""",
    'net/minecraft/world/item/Item.java': """package net.minecraft.world.item;
import java.util.*;
public class Item {
    public final Set<String> tags = new HashSet<>();
    public Item(String... tags) { this.tags.addAll(List.of(tags)); }
}""",
    'net/minecraft/world/item/ItemStack.java': '''package net.minecraft.world.item;
public record ItemStack(Item item, int count) {
    public static final ItemStack EMPTY = new ItemStack(null, 0);
    public boolean isEmpty() { return item == null || count <= 0; }
    public Item getItem() { return item; }
    public boolean is(net.minecraft.tags.TagKey<Item> tag) { return !isEmpty() && item.tags.contains(tag.location().id()); }
    public int getCount() { return count; }
}''',
    'buildcraft/lib/tile/item/IItemHandlerAdv.java': '''package buildcraft.lib.tile.item;
import net.minecraft.world.item.ItemStack;
public interface IItemHandlerAdv { int getSlots(); ItemStack getStackInSlot(int i); }''',
    'buildcraft/lib/tile/item/StackChangeCallback.java': '''package buildcraft.lib.tile.item;
public interface StackChangeCallback {}''',
    'buildcraft/lib/tile/item/ItemHandlerSimple.java': '''package buildcraft.lib.tile.item;
import java.util.*; import java.util.function.*; import net.minecraft.world.item.*;
public class ItemHandlerSimple implements IItemHandlerAdv {
    final ItemStack[] stacks; BiPredicate<Integer, ItemStack> checker; int insertionLimit=64;
    public ItemHandlerSimple(int slots, StackChangeCallback cb) { stacks=new ItemStack[slots]; Arrays.fill(stacks,ItemStack.EMPTY); }
    public ItemHandlerSimple setChecker(BiPredicate<Integer, ItemStack> f) { checker=f; return this; }
    public ItemHandlerSimple setLimitedInsertor(int v) { insertionLimit=v; return this; }
    public int getSlotLimit(int i) { return 64; }
    public int getSlots() { return stacks.length; }
    public ItemStack getStackInSlot(int i) { return stacks[i]; }
    public void setStackInSlot(int i, ItemStack s) { stacks[i]=s; }
}''',
}

HARNESS = '''import java.util.*;
import net.minecraft.world.item.*;
import buildcraft.api.v2.energy.MjAmount;
import buildcraft.energy.tile.ConverterUpgradeInventory;
import buildcraft.lib.tile.item.*;
class BCCoreItems {
    record Entry(Item get) {}
    static final Entry GEAR_IRON=new Entry(new Item()), GEAR_GOLD=new Entry(new Item());
}
class BuildCraftServices { static final Object ENERGY=new Object(); }
class BuildCraftApi {
    static long ratio=100000;
    static BuildCraftApi service(Object key) { return new BuildCraftApi(); }
    BuildCraftApi conversion() { return this; }
    long microMjPerFe() { return ratio; }
}
class Journal { void record() {} }
class Battery {
    long energy;
    long getStored() { return energy; }
    boolean extractPower(long cost) { if (energy<cost) return false; energy-=cost; return true; }
}
enum OperationMode { SIMULATE, EXECUTE }
enum Stage { BLUE, GREEN, YELLOW, RED, OVERHEAT }
class EngineBase {
    static final int MAX_FE=10000;
    static final long MJ=MjAmount.MICRO_MJ_PER_MJ, MAX_MJ=1000*MJ;
    static final double HEAT_RATE=.06;
    final Journal transferJournal=new Journal(), feJournal=new Journal();
    final Battery mjBattery=new Battery();
    int currentFe;
    long power, currentOutput, lastPower;
    double heat;
    boolean isRedstonePowered=true;
    Stage getPowerStage() { return Stage.BLUE; }
    long getMaxPower() { return MAX_MJ; }
    void addPower(long v) { power=Math.min(getMaxPower(),power+v); }
    void markChunkDirty() {} void markEnergyStateDirty() {}
    long maxPowerExtracted() { throw new AssertionError(); }
    '''


def methods(code, signatures):
    return '\n'.join(extract_method(code, s) for s in signatures)


class ConverterOutput(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.tmp = tempfile.TemporaryDirectory(prefix='bc-converter-output-')
        cls.addClassCleanup(cls.tmp.cleanup)
        cls.path = Path(cls.tmp.name)
        cls.props = load_properties()
        cls.targets = target_ids(cls.props)
        cls.resolved = {}
        names = [TILE + name + '.java' for name in ('TileEngineFE', 'TileDynamoMJ', 'ConverterUpgradeInventory')]
        names += ['buildcraft/lib/engine/TileEngineBase_BC8.java',
                  'buildcraft/energy/menu/ContainerEngineFE.java', 'buildcraft/energy/menu/ContainerDynamoMJ.java']
        for target in cls.targets:
            layout = target_layout(target, cls.props)
            result = {}
            for name in names:
                logical = PREFIX + name
                source = resolve_effective_source(layout, cls.props, logical)
                if source is None:
                    raise AssertionError((target, logical))
                dest = cls.path / target / name
                materialize_source_file(layout, cls.props, logical, source, dest)
                result[name.rsplit('/',1)[1][:-5]] = dest.read_text(encoding='utf-8')
            cls.resolved[target] = result

    def test_all_targets_share_upgrade_inventory_and_rate(self):
        self.assertEqual(set(self.resolved), {target.id for target in load_targets()})
        # The compatibility transform removes @Override from getSlotLimit on newer APIs.
        variants = set()
        for code in self.resolved.values():
            # Registry constants and identifier names vary with the Minecraft generation.
            body = re.sub(r'return TagKey.create\([^;]*;', 'return tag;', code['ConverterUpgradeInventory'])
            body = re.sub(r'//[^\n]*|/\*.*?\*/|@Override|\s+', '', body, flags=re.DOTALL)
            variants.add(body.replace('importnet.minecraft.resources.Identifier;', 'importnet.minecraft.resources.ResourceLocation;'))
        self.assertEqual(len(variants), 1, 'all targets must share upgrade behavior')
        for target, code in self.resolved.items():
            with self.subTest(target=target):
                for name in ('TileEngineFE', 'TileDynamoMJ'):
                    s=code[name]
                    self.assertIn('new ConverterUpgradeInventory', s)
                    self.assertIn('ConverterUpgradeInventory.maxMicroMjPerTick(upgrades, FE_UPGRADES)', s)
                    self.assertIn('return ConverterUpgradeInventory.bonusFor(stack, FE_UPGRADES) != null;', s)
                    self.assertNotIn('pistonSpeed(', s)
                    self.assertIn('case BLUE -> 0.04;', s)
                self.assertIn('return getMjPerTick();', extract_method(code['TileEngineFE'], 'public long maxPowerExtracted()'))
                self.assertIn('return getFeGenerationRate();', extract_method(code['TileDynamoMJ'], 'public long maxPowerExtracted()'))
                for menu in ('ContainerEngineFE', 'ContainerDynamoMJ'):
                    self.assertIn('new ConverterUpgradeInventory', code[menu])
                self.assertIn('return 1;', extract_method(code['ConverterUpgradeInventory'], 'public int getSlotLimit('))
                self.assertIn('Math.min(currentFe, maxPowerExtracted())', extract_method(code['TileDynamoMJ'], 'public long extract(long requested, OperationMode mode)'))
                self.assertIn('Math.min(currentFe, maxPowerExtracted())', extract_method(code['TileDynamoMJ'], 'public int extractEnergy(int maxExtract, boolean simulate)'))
                for signature in ('protected long getPowerToExtract(boolean doExtract)', 'protected void sendPower()'):
                    self.assertIn('maxPowerExtracted()', extract_method(code['TileDynamoMJ'], signature))
                self.assertIn('maxPowerExtracted()', extract_method(code['TileEngineBase_BC8'], 'public long extractPower(long min, long max, boolean doExtract)'))

    def test_materialized_methods_generate_and_export_energy_in_java(self):
        src=self.path/'fixture'
        src.mkdir()
        for name,text in STUBS.items():
            p=src/name; p.parent.mkdir(parents=True,exist_ok=True); p.write_text(text)
        p=src/'buildcraft/api/v2/energy/MjAmount.java'; p.parent.mkdir(parents=True,exist_ok=True)
        p.write_text((ROOT/'source-shared/src/main/java/buildcraft/api/v2/energy/MjAmount.java').read_text())
        p=src/TILE/'ConverterUpgradeInventory.java'; p.parent.mkdir(parents=True,exist_ok=True)
        p.write_text(next(iter(self.resolved.values()))['ConverterUpgradeInventory'])
        common=('private static void ensureUpgradeMap()', 'public static boolean isValidUpgrade(ItemStack stack)',
                'public static long getMjPerTick(IItemHandlerAdv upgrades)', 'public long getMjPerTick()',
                'protected void burn()', 'public long maxPowerExtracted()', 'public double getPistonSpeed()')
        # Compile and execute every distinct resolved method set, rather than a handwritten copy of the formula.
        variants={}
        for target, code in self.resolved.items():
            engine=methods(code['TileEngineFE'],common+('public static int getFeConsumptionRate(IItemHandlerAdv upgrades)', 'public int getFeConsumptionRate()'))
            dynamo=methods(code['TileDynamoMJ'],common+('public static int getFeGenerationRate(IItemHandlerAdv upgrades)', 'public int getFeGenerationRate()', 'public long extractPower(long min, long max, boolean doExtract)', 'public int extractEnergy(int maxExtract, boolean simulate)', 'public long extract(long requested, OperationMode mode)'))
            if 'convertibleFe(ratio)' in dynamo:
                dynamo += '\n' + extract_method(code['TileDynamoMJ'], 'private int convertibleFe(long ratio)')
            base=extract_method(code['TileEngineBase_BC8'],'public long extractPower(long min, long max, boolean doExtract)')
            variants.setdefault((engine,dynamo,base),[]).append(target)
        java=HARNESS+'}\n'
        calls=[]
        for i,((engine,dynamo,base),targets) in enumerate(variants.items()):
            for kind,body in [('Engine',engine+'\n'+base),('Dynamo',dynamo)]:
                cls=f'{kind}{i}'
                java+=f'''class {cls} extends EngineBase {{
static final Map<Item,Long> FE_UPGRADES=new LinkedHashMap<>();
final ConverterUpgradeInventory invUpgrades=new ConverterUpgradeInventory({cls}::isValidUpgrade,null);
{body}
}}\n'''
            calls.append(f'test{i}();')
        java+='public class ConverterHarness {\nstatic int checks; static final long MJ=1000000;\nstatic void eq(long a,long b) { checks++; if(a!=b) throw new AssertionError(a+" != "+b); }\n'
        java+='''static void put(ConverterUpgradeInventory inv, int iron, int gold) {
    for(int i=0;i<4;i++) inv.setStackInSlot(i, i<iron ? new ItemStack(BCCoreItems.GEAR_IRON.get(),1) : i<iron+gold ? new ItemStack(BCCoreItems.GEAR_GOLD.get(),1) : ItemStack.EMPTY);
}
'''
        for i in range(len(variants)):
            java+=f'''static void test{i}() {{
    var e=new Engine{i}(); var d=new Dynamo{i}();
    eq(e.invUpgrades.getSlots(),4); eq(e.invUpgrades.getSlotLimit(0),1);
    for(int iron=0;iron<=4;iron++) for(int gold=0;gold<=4-iron;gold++) {{
        put(e.invUpgrades,iron,gold); put(d.invUpgrades,iron,gold);
        long mj=(4+2*iron+3*gold)*MJ;
        for(long ratio:new long[]{{100000,200000,123457,100}}) {{
            BuildCraftApi.ratio=ratio;
            long fe=mj/ratio;
            eq(e.getMjPerTick(),mj); eq(d.getMjPerTick(),mj);
            eq(e.getFeConsumptionRate(),fe); eq(d.getFeGenerationRate(),fe);
            eq(e.maxPowerExtracted(),mj); eq(d.maxPowerExtracted(),fe);
            // Available input and free buffer space, not the piston, bound production.
            e.currentFe=10000; e.power=0; e.burn(); long used=Math.min(fe,10000);
            eq(e.currentFe,10000-used); eq(e.power,used*ratio); eq(e.currentOutput,used*ratio);
            eq(e.extractPower(0,Long.MAX_VALUE,false),used*ratio); eq(e.power,used*ratio);
            eq(e.extractPower(0,Long.MAX_VALUE,true),used*ratio); eq(e.power,0);
            d.currentFe=0; d.mjBattery.energy=1000*MJ; d.burn(); long produced=Math.min(fe,10000);
            eq(d.currentFe,produced); eq(d.currentOutput,produced); eq(d.mjBattery.energy,1000*MJ-produced*ratio);
            eq(d.extractEnergy(Integer.MAX_VALUE,true),produced); eq(d.currentFe,produced);
            eq(d.extract(Long.MAX_VALUE,OperationMode.SIMULATE),produced); eq(d.currentFe,produced);
            eq(d.extractEnergy(Integer.MAX_VALUE,false),produced); eq(d.currentFe,0);
            d.currentFe=10000; eq(d.extract(Long.MAX_VALUE,OperationMode.EXECUTE),Math.min(10000,fe));
            eq(d.currentFe,10000-Math.min(10000,fe));
            e.currentFe=10000; e.power=1000*MJ; e.burn(); eq(e.currentFe,10000);
            d.currentFe=9999; d.mjBattery.energy=1000*MJ; d.burn(); eq(d.currentFe,10000); eq(d.mjBattery.energy,1000*MJ-ratio);
            d.burn(); eq(d.mjBattery.energy,1000*MJ-ratio);
            // Less than one FE worth of MJ headroom must never consume any FE.
            e.currentFe=10000; e.power=1000*MJ-ratio+1; e.burn();
            eq(e.currentFe,10000); eq(e.power,1000*MJ-ratio+1);
            // Exactly one FE fits; consume only that much, even if the configured rate is higher.
            e.power=1000*MJ-ratio; e.burn(); eq(e.currentFe,9999); eq(e.power,1000*MJ);
            // Insufficient MJ input must not produce a fractional FE.
            d.currentFe=0; d.mjBattery.energy=ratio-1; d.burn();
            eq(d.currentFe,0); eq(d.mjBattery.energy,ratio-1);
            // Disabled converters must not create output or consume input in burn().
            e.isRedstonePowered=false; d.isRedstonePowered=false;
            e.currentFe=10000; e.power=0; d.currentFe=0; d.mjBattery.energy=1000*MJ;
            e.burn(); d.burn(); eq(e.currentFe,10000); eq(e.power,0);
            eq(d.currentFe,0); eq(d.mjBattery.energy,1000*MJ);
            e.isRedstonePowered=true; d.isRedstonePowered=true;
        }}
        eq(Double.doubleToLongBits(e.getPistonSpeed()),Double.doubleToLongBits(.04));
        eq(Double.doubleToLongBits(d.getPistonSpeed()),Double.doubleToLongBits(.04));
    }}
    // Each tag namespace can supply either material; lookups follow tag changes.
    for (String namespace : new String[]{{"c", "forge"}}) {{
        Item ironGear=new Item(namespace+":gears/iron"), goldGear=new Item(namespace+":gears/gold");
        ItemStack iron=new ItemStack(ironGear,1), gold=new ItemStack(goldGear,1);
        for (var inv : List.of(e.invUpgrades,d.invUpgrades)) {{
            put(inv,0,0);
            inv.setStackInSlot(0,iron);
            inv.setStackInSlot(1,gold);
        }}
        eq(Engine{i}.isValidUpgrade(iron) && Engine{i}.isValidUpgrade(gold) ? 1:0,1);
        eq(Dynamo{i}.isValidUpgrade(iron) && Dynamo{i}.isValidUpgrade(gold) ? 1:0,1);
        eq(e.getMjPerTick(),9*MJ); eq(d.getMjPerTick(),9*MJ);
        ItemStack untagged=new ItemStack(new Item(namespace+":gears"),1);
        eq(Engine{i}.isValidUpgrade(untagged) || Dynamo{i}.isValidUpgrade(untagged) ? 1:0,0);
        goldGear.tags.clear();
        eq(e.getMjPerTick(),6*MJ); eq(d.getMjPerTick(),6*MJ);
        eq(Engine{i}.isValidUpgrade(gold) || Dynamo{i}.isValidUpgrade(gold) ? 1:0,0);
        goldGear.tags.add(namespace+":gears/iron");
        goldGear.tags.add(namespace+":gears/gold");
        eq(e.getMjPerTick(),9*MJ); eq(d.getMjPerTick(),9*MJ);
    }}
    // Legacy overstacking is not destructive and cannot exceed four upgrades.
    put(e.invUpgrades,0,0); put(d.invUpgrades,0,0);
    e.invUpgrades.setStackInSlot(0,new ItemStack(BCCoreItems.GEAR_GOLD.get(),64));
    d.invUpgrades.setStackInSlot(0,new ItemStack(BCCoreItems.GEAR_IRON.get(),4));
    eq(e.getMjPerTick(),16*MJ); eq(d.getMjPerTick(),12*MJ);
    eq(e.invUpgrades.getStackInSlot(0).getCount(),64);
    e.invUpgrades.setStackInSlot(1,new ItemStack(BCCoreItems.GEAR_IRON.get(),1));
    eq(e.getMjPerTick(),15*MJ);
    e.invUpgrades.setStackInSlot(0,ItemStack.EMPTY); eq(e.getMjPerTick(),6*MJ);
    d.invUpgrades.setStackInSlot(0,new ItemStack(new Item(),64)); eq(d.getMjPerTick(),4*MJ);
}}\n'''
        java+='public static void main(String[] args) {'+''.join(calls)+'System.out.println(checks+" assertions PASS");}}'
        (src/'ConverterHarness.java').write_text(java)
        out=self.path/'classes'; out.mkdir()
        compiled = subprocess.run(['javac','--release','17','-encoding','UTF-8','-d',str(out),*map(str,src.rglob('*.java'))],capture_output=True,text=True)
        self.assertEqual(compiled.returncode, 0, compiled.stdout + compiled.stderr)
        result=subprocess.run(['java','-cp',str(out),'ConverterHarness'],capture_output=True,text=True)
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        print(f'{len(variants)} resolved method combinations: {result.stdout.strip()}')
        self.assertIn('assertions PASS',result.stdout)

    def test_java_syntax_all_resolved_targets(self):
        for target in self.targets:
            with self.subTest(target=target):
                parse_sources([self.path / target])

if __name__ == '__main__':
    unittest.main()
