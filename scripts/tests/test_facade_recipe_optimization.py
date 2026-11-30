#!/usr/bin/env python3
"""Compile selected facade recipe hot paths and the actual ItemStackKey with Java doubles."""
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from source_config import target_ids
from source_lookup import read_materialized_java


def member(source, signature):
    start = source.index(signature)
    opening = source.index('{', start)
    end, depth = opening + 1, 1
    while depth:
        depth += (source[end] == '{') - (source[end] == '}')
        end += 1
    return source[start:end]


HARNESS = r'''import java.util.*;
public class FacadeRecipeProbe {
    @interface Nonnull {}
    record CompoundTag(String value) {}
    static class Item {}
    static final ItemPluggableFacade FACADE = new ItemPluggableFacade();
    static final Item STONE = new Item(), WOOD = new Item(), PIPE = new Item();
    static class ItemStack {
        static final ItemStack EMPTY = new ItemStack(null, 0);
        static int copies;
        final Item item;
        int count;
        CompoundTag tag;
        FacadeInstance facade;
        ItemStack(Item item, int count) { this.item = item; this.count = count; }
        boolean isEmpty() { return item == null || count <= 0; }
        Item getItem() { return item; }
        int getCount() { return count; }
        void setCount(int count) { this.count = count; }
        CompoundTag getTag() { return tag; }
        CompoundTag serializeNBT() { return new CompoundTag(System.identityHashCode(item)+":"+count+":"+tag); }
        ItemStack copy() { copies++; var s=new ItemStack(item,count); s.tag=tag; s.facade=facade; return s; }
        static boolean isSameItemSameComponents(ItemStack a, ItemStack b) { return a.item==b.item&&Objects.equals(a.tag,b.tag); }
        static boolean isSameItemSameTags(ItemStack a, ItemStack b) { return isSameItemSameComponents(a,b); }
    }
    static class StackUtil {
        static final ItemStack EMPTY = ItemStack.EMPTY;
        static int hash(ItemStack s) { return Objects.hash(s.item,s.count,s.tag); }
        static boolean contains(ItemStack required,IItemHandlerModifiable inputs) {
            int count=0;
            for(int i=0;i<inputs.getSlots();i++) { var s=inputs.getStackInSlot(i); if(s.item==required.item) count+=s.count; }
            return count>=required.count;
        }
    }
    /*KEY*/
    static class BCSiliconConfig { static boolean enableFacades=true; }
    static class Level { Object registryAccess() { return null; } }
    static class RegistryAccess {}
    static class HolderLookup { interface Provider {} }
    static class CraftingContainer {
        final List<ItemStack> slots;
        CraftingContainer(ItemStack... stacks) { slots=List.of(stacks); }
        int getContainerSize(){return slots.size();} int size(){return slots.size();}
        ItemStack getItem(int i){return slots.get(i);}
    }
    static class CraftingInput extends CraftingContainer { CraftingInput(ItemStack... s) { super(s); } }
    record IItemHandlerModifiable(List<ItemStack> stacks) {
        int getSlots(){return stacks.size();} ItemStack getStackInSlot(int i){return stacks.get(i);}
    }
    static class FacadeBlockStateInfo {
        final ItemStack requiredStack;
        final boolean isVisible;
        FacadeBlockStateInfo(ItemStack stack, boolean visible){requiredStack=stack;isVisible=visible;}
    }
    record FacadeInstance(List<FacadeBlockStateInfo> phases,boolean hollow) {
        FacadeInstance withSwappedIsHollow(){return new FacadeInstance(phases,!hollow);}
        static FacadeInstance createSingle(FacadeBlockStateInfo info,boolean hollow){return new FacadeInstance(List.of(info),hollow);}
    }
    static class ItemPluggableFacade extends Item {
        static int decodes, builds, cached;
        static FacadeInstance getStates(ItemStack stack){decodes++; if(stack.facade==null)throw new IllegalArgumentException("malformed");return stack.facade;}
        ItemStack createItemStack(FacadeInstance state){builds++;var s=new ItemStack(FACADE,1);s.facade=state;return s;}
        ItemStack createCachedSingle(FacadeBlockStateInfo info,boolean hollow){cached++;var s=new ItemStack(FACADE,1);s.facade=FacadeInstance.createSingle(info,hollow);return s;}
    }
    static class BCSiliconItems { static final Handle PLUG_FACADE_ITEM=new Handle(); }
    static class Handle { final ItemPluggableFacade factory=FACADE; ItemPluggableFacade get(){return factory;} }
    static class FacadeStateManager {
        static final Map<ItemStackKey,List<FacadeBlockStateInfo>> stackFacades=new HashMap<>();
        static final Map<Integer,FacadeBlockStateInfo> validFacadeStates=new LinkedHashMap<>();
    }
    static class ImmutableSet {
        static <T> Builder<T> builder(){return new Builder<>();}
        static class Builder<T>{final Set<T> values=new LinkedHashSet<>();void add(T t){values.add(t);}Set<T> build(){return Collections.unmodifiableSet(values);}}
    }
    static class Assembly {
        static ItemStack baseRequirementStack(){return new ItemStack(PIPE,3);}
        /*ASSEMBLY*/
    }
    static class Swap {
        /*SWAP*/
    }
    static void check(boolean b,String label){if(!b)throw new AssertionError(label);}
    public static void main(String[] args) {
        var a=new FacadeBlockStateInfo(new ItemStack(STONE,1),true);
        var b=new FacadeBlockStateInfo(new ItemStack(STONE,1),true);
        var c=new FacadeBlockStateInfo(new ItemStack(WOOD,1),true);
        var stone=new ItemStack(STONE,64); var wood=new ItemStack(WOOD,13);
        int copies=ItemStack.copies;
        var key=ItemStackKey.single(stone);
        check(ItemStack.copies==copies+1 && key.baseStack.getCount()==1 && stone.count==64,"single defensive copy");
        stone.count=32;check(key.baseStack.count==1,"key insulated from input mutation");
        check(key.equals(new ItemStackKey(new ItemStack(STONE,1))),"normalized key equivalence");
        FacadeStateManager.stackFacades.put(new ItemStackKey(a.requiredStack),List.of(a,b));
        FacadeStateManager.stackFacades.put(new ItemStackKey(c.requiredStack),List.of(b,c));
        var inputs=new IItemHandlerModifiable(List.of(new ItemStack(PIPE,3),stone,new ItemStack(STONE,5),ItemStack.EMPTY,wood));
        var assembly=new Assembly();
        copies=ItemStack.copies;int cached=ItemPluggableFacade.cached;
        var result=assembly.getOutputs(inputs);
        check(result.size()==6 && ItemPluggableFacade.cached==cached+6,"one normal and hollow result per unique indexed state");
        check(ItemStack.copies==copies+4,"one copy per occupied slot, none for empty");
        check(stone.count==32 && wood.count==13,"source quantities preserved");
        var first=result.iterator().next(); check(first.count==6,"original output count");
        first.count=99;
        check(assembly.getOutputs(inputs).iterator().next().count==6,"independent result stacks");
        check(assembly.getOutputs(new IItemHandlerModifiable(List.of(stone))).isEmpty(),"base ingredient required");
        FacadeStateManager.validFacadeStates.put(0,new FacadeBlockStateInfo(ItemStack.EMPTY,false));
        FacadeStateManager.validFacadeStates.put(1,a);
        check(assembly.preview().facade.phases().get(0)==a,"visible preview");
        var swap=new Swap();var facade=new ItemStack(FACADE,4);facade.facade=new FacadeInstance(List.of(a,c),false);
        var grid=new CraftingInput(ItemStack.EMPTY,facade,ItemStack.EMPTY);
        int builds=ItemPluggableFacade.builds, decodes=ItemPluggableFacade.decodes;
        check(swap.matches(grid,new Level()),"valid swap");
        check(ItemPluggableFacade.builds==builds && ItemPluggableFacade.decodes==decodes+1,"match decodes but never builds result");
        var swapped=swap.craft(grid);
        check(swapped.count==1&&swapped.facade.hollow()&&swapped.facade.phases().equals(facade.facade.phases())&&!facade.facade.hollow(),"preserve phases and toggle hollow");
        check(!swap.matches(new CraftingInput(facade,facade),new Level()),"two slots rejected");
        check(!swap.matches(new CraftingInput(stone),new Level()),"non-facade rejected");
        check(!swap.matches(new CraftingInput(ItemStack.EMPTY),new Level()),"empty grid rejected");
        cached=ItemPluggableFacade.cached;
        check(Swap.createFacade(a,false).facade.phases().get(0)==a && ItemPluggableFacade.cached==cached+1,"cached single preview");
        BCSiliconConfig.enableFacades=false;
        check(!swap.matches(grid,new Level()) && swap.craft(grid).isEmpty() && assembly.getOutputs(inputs).isEmpty()&&assembly.preview().isEmpty(),"config disabled");
    }
}
'''

# Keep the real key equality implementation, including its legacy tag semantics.
class FacadeRecipeOptimizationTest(unittest.TestCase):
    @unittest.skipUnless(shutil.which('javac') and shutil.which('java'), 'JDK required')
    def test_selected_production_methods(self):
        variants = {}
        for target in target_ids():
            base = 'src/main/java/buildcraft/'
            assembly = read_materialized_java(target, base+'silicon/recipe/FacadeAssemblyRecipes.java')
            swap = read_materialized_java(target, base+'silicon/recipe/FacadeSwapRecipe.java')
            key = read_materialized_java(target, base+'lib/misc/ItemStackKey.java')
            key_class = member(key, 'public class ItemStackKey').replace('public class ItemStackKey','static class ItemStackKey',1)
            assembly_methods = '\n'.join(member(assembly, sig) for sig in ('public Set<ItemStack> getOutputs(', 'public static ItemStack createFacadeStack('))
            preview = member(assembly, 'public ItemStack getResultItem(')
            preview = 'ItemStack preview() '+preview[preview.index('{'):]
            assembly_methods += '\n'+preview
            swap_methods = '\n'.join(member(swap, sig) for sig in ('public boolean matches(', 'public ItemStack assemble(', 'private static ItemStack findInput(', 'private static ItemStack createFacade('))
            if 'assemble(CraftingInput inventory)' in swap or 'assemble(CraftingContainer inv)' in swap:
                invoke = 'assemble(input)'
            else:
                invoke = 'assemble(input, null)'
            swap_methods += '\nItemStack craft(CraftingInput input){return '+invoke+';}'
            if target.startswith('26.'):
                self.assertIn('public boolean isSpecial()', assembly, target)
                self.assertIn('public boolean isSpecial()', swap, target)
            source = HARNESS.replace('/*KEY*/',key_class).replace('/*ASSEMBLY*/',assembly_methods).replace('/*SWAP*/',swap_methods)
            variants.setdefault(source, []).append(target)
        for source, targets in variants.items():
            with self.subTest(targets=targets), tempfile.TemporaryDirectory() as tmp:
                path=Path(tmp)/'FacadeRecipeProbe.java';path.write_text(source, encoding='utf-8')
                for command in (['javac','--release','17',str(path)],['java','-cp',tmp,'FacadeRecipeProbe']):
                    result=subprocess.run(command,capture_output=True,text=True,timeout=30)
                    self.assertEqual(result.returncode,0,result.stdout+result.stderr)
        print(f'Validated {len(variants)} selected source variants across {len(target_ids())} targets')

if __name__ == '__main__':
    unittest.main()
