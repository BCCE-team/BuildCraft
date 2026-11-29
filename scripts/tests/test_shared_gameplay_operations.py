#!/usr/bin/env python3
"""Compile shared gameplay operations against small native API doubles.

The production algorithms and the two transactor interfaces are materialized from
real sources. The doubles model inventory capacity and adversarial acceptance,
not the transfer or routing algorithms being exercised.
"""
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest

from scripts.tests.shared_source_fixture import read_materialized_java

PRODUCTION = (
    'buildcraft/lib/inventory/ItemTransferOperations.java',
    'buildcraft/lib/internal/inventory/IItemTransactor.java',
    'buildcraft/lib/internal/core/IStackFilter.java',
    'buildcraft/transport/pipe/PipeRouteWeights.java',
    'buildcraft/energy/generation/features/OilTerrainPaths.java',
)
STUBS = {
    'javax/annotation/Nonnull.java': 'package javax.annotation; public @interface Nonnull {}',
    'javax/annotation/Nullable.java': 'package javax.annotation; public @interface Nullable {}',
    'net/minecraftforge/common/capabilities/AutoRegisterCapability.java': 'package net.minecraftforge.common.capabilities; public @interface AutoRegisterCapability {}',
    'net/neoforged/neoforge/capabilities/AutoRegisterCapability.java': 'package net.neoforged.neoforge.capabilities; public @interface AutoRegisterCapability {}',
    'net/minecraft/core/Direction.java': '''package net.minecraft.core;
public enum Direction { NORTH, SOUTH, WEST, EAST, UP, DOWN }''',
    'net/minecraft/core/NonNullList.java': '''package net.minecraft.core;
import java.util.ArrayList;
public class NonNullList<T> extends ArrayList<T> {
    public static <T> NonNullList<T> create(){return new NonNullList<T>();}
    public static <T> NonNullList<T> withSize(int size,T value){var list=NonNullList.<T>create();for(int i=0;i<size;i++)list.add(value);return list;}
}''',
    'net/minecraft/world/item/ItemStack.java': '''package net.minecraft.world.item;
public final class ItemStack {
    public static final ItemStack EMPTY=new ItemStack("", "", 0);
    public final String item, data; private int count;
    public ItemStack(String item,String data,int count){this.item=item;this.data=data;this.count=count;}
    public boolean isEmpty(){return count<=0;}
    public int getCount(){return count;}
    public void setCount(int value){count=value;}
    public ItemStack copy(){return new ItemStack(item,data,count);}
}''',
    'buildcraft/lib/misc/StackUtil.java': '''package buildcraft.lib.misc;
import net.minecraft.world.item.ItemStack;
public final class StackUtil {
    public static boolean canMerge(ItemStack a,ItemStack b){return !a.isEmpty()&&!b.isEmpty()&&a.item.equals(b.item)&&a.data.equals(b.data);}
}''',
    'buildcraft/lib/internal/debug/BCLog.java': '''package buildcraft.lib.internal.debug;
public final class BCLog {
    public static final Log logger=new Log();
    public static final class Log { public int warnings,errors; public void warn(String message,Throwable cause){warnings++;} public void error(String message,Throwable cause){errors++;} public void error(String message){errors++;} }
}''',
    'buildcraft/lib/inventory/ItemTransferProbe.java': '''package buildcraft.lib.inventory;
import buildcraft.lib.internal.core.IStackFilter;
import buildcraft.lib.internal.inventory.IItemTransactor;
import buildcraft.lib.internal.debug.BCLog;
import net.minecraft.core.NonNullList;
import net.minecraft.world.item.ItemStack;
public final class ItemTransferProbe {
    static void check(boolean value,String label){if(!value)throw new AssertionError(label);}
    static final class Storage implements IItemTransactor {
        final Object identity; int count,capacity,realLimit=Integer.MAX_VALUE; boolean throwOnCommit,changedExtract;
        int insertCommits,extractCommits; String data="tag";
        Storage(int count,int capacity){this(count,capacity,new Object());}
        Storage(int count,int capacity,Object identity){this.count=count;this.capacity=capacity;this.identity=identity;}
        public Object backingIdentity(){return identity;}
        public ItemStack insert(ItemStack stack,boolean all,boolean simulate){
            if(!simulate){insertCommits++;if(throwOnCommit)throw new IllegalStateException("destination");}
            if(!stack.item.equals("item")||(!data.equals(stack.data)&&count>0))return stack.copy();
            int accepted=Math.min(stack.getCount(),Math.max(0,capacity-count));
            if(!simulate)accepted=Math.min(accepted,realLimit);
            if(all&&accepted!=stack.getCount())accepted=0;
            if(!simulate){count+=accepted;if(accepted>0)data=stack.data;}
            return new ItemStack(stack.item,stack.data,stack.getCount()-accepted);
        }
        public ItemStack extract(IStackFilter filter,int min,int max,boolean simulate){
            int n=Math.min(count,max);if(n<min)return ItemStack.EMPTY;
            var stack=new ItemStack("item",data,n);
            if(filter!=null&&!filter.matches(stack))return ItemStack.EMPTY;
            if(!simulate){extractCommits++;count-=n;if(changedExtract)stack=new ItemStack("item","changed",n);}
            return stack;
        }
    }
    public static void main(String[] args){
        var src=new Storage(20,64);var dst=new Storage(0,8);
        check(ItemTransferOperations.moveSingle(src,dst,null,12,true,false)==8,"source dry-run");
        check(ItemTransferOperations.moveSingle(src,dst,null,12,false,true)==8,"destination dry-run");
        check(src.count==20&&dst.count==0&&src.extractCommits==0&&dst.insertCommits==0,"simulation has no side effects");
        check(ItemTransferOperations.move(src,dst,stack->false,20)==0,"user filter respected");
        check(ItemTransferOperations.move(src,dst,null,20)==8&&src.count==12&&dst.count==8,"capacity and conservation");
        var alias=new Storage(0,64,src.identity);
        check(ItemTransferOperations.move(src,alias,null,10)==0&&src.count==12&&alias.count==0,"same backing identity");
        check(ItemTransferOperations.move(null,dst,null,10)==0&&ItemTransferOperations.move(src,dst,null,0)==0,"null and zero");
        var partial=new Storage(0,64);partial.realLimit=3;
        check(ItemTransferOperations.moveSingle(src,partial,null,10,false,false)==3&&src.count==9&&partial.count==3,"rollback partial destination");
        var throwing=new Storage(0,64);throwing.throwOnCommit=true;
        check(ItemTransferOperations.moveSingle(src,throwing,null,6,false,false)==0&&src.count==9&&throwing.count==0,"rollback throwing destination");
        check(BCLog.logger.warnings==1&&BCLog.logger.errors==0,"original logging path");
        var different=new Storage(1,64);different.changedExtract=true;
        var target=new Storage(0,64);
        check(ItemTransferOperations.moveSingle(different,target,null,1,false,false)==0&&different.count==1&&target.count==0&&different.data.equals("changed"),"rollback changed stack");
        var marked=new Storage(1,64);marked.data="other";
        check(ItemTransferOperations.move(src,marked,null,3)==0,"different item data not merged");
        var list=NonNullList.<ItemStack>create();list.add(new ItemStack("item","tag",6));list.add(new ItemStack("item","tag",2));
        var sink=new Storage(0,5);var left=ItemTransferOperations.insertAllBypass(sink,list,false);
        check(sink.count==5&&left.size()==2&&left.get(0).getCount()==1&&left.get(1).getCount()==2,"bulk insertion keeps overflow order");
    }
}''',
    'buildcraft/transport/pipe/PipeRouteProbe.java': '''package buildcraft.transport.pipe;
import java.util.*;
import net.minecraft.core.Direction;
import static net.minecraft.core.Direction.*;
public final class PipeRouteProbe {
    static void check(boolean value,String label){if(!value)throw new AssertionError(label);}
    public static void main(String[] args){
        var weights=PipeRouteWeights.initialRouteWeights(List.of(NORTH,SOUTH,NORTH,UP));
        check(new ArrayList<>(weights.keySet()).equals(List.of(NORTH,SOUTH,UP)),"preserve candidate order and deduplicate");
        PipeRouteWeights.applyRouteDecision(weights,Map.of(NORTH,3,SOUTH,0,WEST,7));
        check(weights.equals(Map.of(NORTH,3L,SOUTH,0L,UP,1L)),"multiply, disable, ignore absent candidate");
        check(new ArrayList<>(PipeRouteWeights.activeDirections(weights)).equals(List.of(NORTH,UP)),"active route order");
        weights.put(NORTH,Long.MAX_VALUE-1);
        PipeRouteWeights.applyRouteDecision(weights,Map.of(NORTH,2,UP,-1));
        check(weights.get(NORTH)==Long.MAX_VALUE&&weights.get(UP)==0L,"saturating and negative multipliers");
        var before=new LinkedHashMap<>(weights);var bad=new LinkedHashMap<Direction,Integer>();bad.put(NORTH,0);bad.put(SOUTH,null);
        try{PipeRouteWeights.applyRouteDecision(weights,bad);throw new AssertionError("null route weight not rejected");}
        catch(NullPointerException expected){check(weights.equals(before),"invalid decision is atomic");}
    }
}''',
    'buildcraft/energy/generation/features/OilTerrainProbe.java': '''package buildcraft.energy.generation.features;
public final class OilTerrainProbe {
    static void check(boolean value,String label){if(!value)throw new AssertionError(label);}
    public static void main(String[] args){
        for(String path:new String[]{"cobblestone","prismarine","stone_bricks","oak_planks","glass","oak_stairs","smooth_stone","rail"})
            check(OilTerrainPaths.isProtectedConstructionPath(path),"protected "+path);
        for(String path:new String[]{"stone","deepslate","iron_ore","red_sand","coarse_dirt","blue_ice","end_stone"})
            check(OilTerrainPaths.isNaturalTerrainPath(path)&&!OilTerrainPaths.isProtectedConstructionPath(path),"terrain "+path);
        for(String path:new String[]{"grass","fern","kelp","bamboo","oak_sapling","red_tulip"})
            check(OilTerrainPaths.isNaturalDecorationPath(path),"decoration "+path);
        for(String path:new String[]{"lodestone","smooth_stone","blue_glazed_terracotta","diamond_block"})
            check(!OilTerrainPaths.isNaturalTerrainPath(path),"not terrain "+path);
    }
}''',
}

class SharedGameplayOperations(unittest.TestCase):
    @unittest.skipUnless(shutil.which('javac') and shutil.which('java'), 'JDK required')
    def test_inventory_routing_and_oil_rules(self):
        for target in ('1.19.2-forge','1.20.1-fabric','1.21.1-neoforge','26.3-fabric','26.3-neoforge'):
            with self.subTest(target=target), tempfile.TemporaryDirectory(prefix='bc-gameplay-operations-') as tmp:
                root=Path(tmp)
                sources=dict(STUBS)
                sources.update({path:read_materialized_java(target,'src/main/java/'+path) for path in PRODUCTION})
                paths=[]
                for relative,source in sources.items():
                    path=root/relative;path.parent.mkdir(parents=True,exist_ok=True)
                    path.write_text(source,encoding='utf-8');paths.append(str(path))
                compiled=subprocess.run(['javac','--release','17','-d',str(root/'classes'),*paths],capture_output=True,text=True,timeout=30)
                self.assertEqual(compiled.returncode,0,compiled.stderr)
                for main in ('buildcraft.lib.inventory.ItemTransferProbe','buildcraft.transport.pipe.PipeRouteProbe','buildcraft.energy.generation.features.OilTerrainProbe'):
                    ran=subprocess.run(['java','-cp',str(root/'classes'),main],capture_output=True,text=True,timeout=15)
                    self.assertEqual(ran.returncode,0,ran.stderr)

if __name__ == '__main__':
    unittest.main()
