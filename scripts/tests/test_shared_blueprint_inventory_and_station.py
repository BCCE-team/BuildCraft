#!/usr/bin/env python3
"""Compile the materialized shared algorithms against small API-contract doubles.

The probes cover counts, ordering, exact slot insertion, adversarial handlers,
and saved station identifiers. They are not Minecraft integration tests.
"""
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
import unittest

from scripts.tests.shared_source_fixture import read_materialized_java
from source_config import load_properties, target_ids
from source_lookup import resolve_target_source

PRODUCTION = (
    'buildcraft/builders/snapshot/BlueprintInventoryRequirements.java',
    'buildcraft/builders/snapshot/DeferredSlotInsertion.java',
    'buildcraft/lib/platform/storage/ItemStorage.java',
    'buildcraft/lib/platform/storage/MutableItemStorage.java',
    'buildcraft/robotics/entity/RobotStationData.java',
)
STUBS = {
    'javax/annotation/Nullable.java': 'package javax.annotation; public @interface Nullable {}',
    'net/minecraft/world/item/ItemStack.java': '''package net.minecraft.world.item;
public final class ItemStack {
    public static final ItemStack EMPTY=new ItemStack("", "", 0);
    public final String item,data; private int count;
    public ItemStack(String item,String data,int count){this.item=item;this.data=data;this.count=count;}
    public boolean isEmpty(){return count<=0;}
    public int getCount(){return count;} public int getMaxStackSize(){return 64;}
    public void setCount(int value){count=value;} public void shrink(int n){count-=n;}
    public ItemStack copy(){return new ItemStack(item,data,count);}
    public static boolean STACK_EQUALITY(ItemStack a,ItemStack b){return a.item.equals(b.item)&&a.data.equals(b.data);}
}''',
    'net/minecraft/core/Direction.java': '''package net.minecraft.core;
public enum Direction { DOWN, UP, NORTH, SOUTH, WEST, EAST }''',
    'net/minecraft/core/BlockPos.java': 'package net.minecraft.core; public record BlockPos(int x,int y,int z) {}',
    'net/minecraft/nbt/CompoundTag.java': '''package net.minecraft.nbt;
import java.util.*;
public final class CompoundTag {
    public final Map<String,Object> data=new HashMap<>();
    public void put(String key,CompoundTag value){data.put(key,value);}
    public void putInt(String key,int value){data.put(key,value);}
    public void putByte(String key,byte value){data.put(key,value);}
    NBT_BYTE_ACCESSOR
}''',
    'buildcraft/lib/internal/core/BlockIndex.java': '''package buildcraft.lib.internal.core;
import net.minecraft.nbt.CompoundTag; import net.minecraft.core.BlockPos;
public class BlockIndex {
    public int x,y,z;
    public BlockIndex(int x,int y,int z){this.x=x;this.y=y;this.z=z;}
    public BlockPos toBlockPos(){return new BlockPos(x,y,z);}
    public void writeTo(CompoundTag tag){tag.putInt("x",x);tag.putInt("y",y);tag.putInt("z",z);}
}''',
    'buildcraft/robotics/internal/legacy/robots/DockingStation.java': 'package buildcraft.robotics.internal.legacy.robots; public class DockingStation {}',
    'buildcraft/robotics/internal/legacy/robots/IRobotRegistry.java': '''package buildcraft.robotics.internal.legacy.robots;
import net.minecraft.core.*;
public interface IRobotRegistry {DockingStation getStation(BlockPos pos,Direction side);}''',
    'buildcraft/builders/snapshot/BlueprintInventoryProbe.java': '''package buildcraft.builders.snapshot;
import java.util.*;
import net.minecraft.world.item.ItemStack;
import buildcraft.lib.platform.storage.*;
public final class BlueprintInventoryProbe {
    static void check(boolean value,String label){if(!value)throw new AssertionError(label);}
    static ItemStack stack(String data,int count){return new ItemStack("item",data,count);}
    static class Storage implements MutableItemStorage {
        ItemStack stored; int limit=8; boolean throwAfterSet,failRollback; int writes;
        Storage(ItemStack stored){this.stored=stored;}
        public int getSlots(){return 1;} public int getSlotLimit(int slot){return limit;}
        public ItemStack getStackInSlot(int slot){return stored;}
        public boolean isItemValid(int slot,ItemStack stack){return true;}
        public ItemStack extractItem(int slot,int amount,boolean simulate){throw new UnsupportedOperationException();}
        public ItemStack insertItem(int slot,ItemStack stack,boolean simulate){return stack;}
        public void setStackInSlot(int slot,ItemStack stack){
            writes++;
            if(writes==2&&failRollback)throw new IllegalStateException("rollback refused");
            stored=stack.copy();
            if(writes==1&&throwAfterSet)throw new IllegalStateException("failed after mutation");
        }
    }
    static final class NativeStorage implements ItemStorage {
        ItemStack stored=stack("a",2); boolean throwAfterWrite,invalidRemainder;
        public int getSlots(){return 1;} public int getSlotLimit(int slot){return 6;}
        public ItemStack getStackInSlot(int slot){return stored;}
        public boolean isItemValid(int slot,ItemStack stack){return true;}
        public ItemStack extractItem(int slot,int amount,boolean simulate){throw new UnsupportedOperationException();}
        public ItemStack insertItem(int slot,ItemStack stack,boolean simulate){
            int accepted=Math.min(stack.getCount(),6-stored.getCount());
            if(!simulate){stored.setCount(stored.getCount()+accepted);if(throwAfterWrite)throw new IllegalStateException("failed after insert");}
            return invalidRemainder?new ItemStack("other","wrong",99):stack(stack.data,stack.getCount()-accepted);
        }
    }
    public static void main(String[] args){
        var a=stack("a",5);var b=stack("b",3);
        var available=Arrays.asList(a,null,b,ItemStack.EMPTY);
        check(BlueprintInventoryRequirements.containsAllStacks(available,List.of(stack("a",2),stack("a",3),stack("b",2))),"split requirements");
        check(!BlueprintInventoryRequirements.containsAllStacks(available,List.of(stack("a",3),stack("a",3))),"no double accounting");
        check(!BlueprintInventoryRequirements.containsAllStacks(available,List.of(stack("c",1))),"different metadata");
        check(a.getCount()==5&&b.getCount()==3,"available stacks not mutated");
        var copied=BlueprintInventoryRequirements.copyStacks(available);
        check(copied.size()==2&&copied.get(0)!=a&&BlueprintInventoryRequirements.copyStacks(null).isEmpty(),"defensive ordered copy");
        var pending=new ArrayList<>(List.of(stack("a",4),stack("b",3),stack("a",3)));
        var missing=List.of(stack("a",5),stack("b",1));
        var reconciled=BlueprintInventoryRequirements.retainStillMissing(pending,missing);
        check(reconciled.size()==3&&reconciled.get(0).getCount()==4&&reconciled.get(1).getCount()==1&&reconciled.get(2).getCount()==1,"reconcile in input order");
        check(missing.get(0).getCount()==5&&pending.get(2).getCount()==3,"reconcile never mutates inputs");
        check(BlueprintInventoryRequirements.sameStackCounts(reconciled,List.of(stack("a",4),stack("b",1),stack("a",1))),"compare counts and data");
        BlueprintInventoryRequirements.removeInserted(reconciled,stack("a",5),5);
        check(reconciled.size()==1&&reconciled.get(0).data.equals("b"),"remove across multiple matching stacks");
        var input=stack("a",10);var storage=new Storage(stack("a",3));
        check(DeferredSlotInsertion.insertIntoExactSlot(storage,0,input,true).getCount()==5&&storage.stored.getCount()==3&&storage.writes==0,"simulation has no side effects");
        check(DeferredSlotInsertion.insertIntoExactSlot(storage,0,input,false).getCount()==5&&storage.stored.getCount()==8&&input.getCount()==10,"partial insertion and exact remainder");
        check(DeferredSlotInsertion.insertIntoExactSlot(storage,1,input,false)==input,"invalid slot");
        var mismatch=new Storage(stack("b",1));check(DeferredSlotInsertion.insertIntoExactSlot(mismatch,0,input,false).getCount()==10&&mismatch.writes==0,"reject different metadata");
        var rollback=new Storage(stack("a",3));rollback.throwAfterSet=true;
        check(DeferredSlotInsertion.insertIntoExactSlot(rollback,0,input,false).getCount()==10&&rollback.stored.getCount()==3,"restore previous slot after throw");
        var observed=new Storage(stack("a",3));observed.throwAfterSet=true;observed.failRollback=true;
        check(DeferredSlotInsertion.insertIntoExactSlot(observed,0,input,false).getCount()==5&&observed.stored.getCount()==8,"failed rollback accounts for observed mutation");
        var nativeStore=new NativeStorage();nativeStore.throwAfterWrite=true;
        check(DeferredSlotInsertion.insertIntoExactSlot(nativeStore,0,input,false).getCount()==6&&nativeStore.stored.getCount()==6,"native throw after mutation");
        var invalid=new NativeStorage();invalid.invalidRemainder=true;
        check(DeferredSlotInsertion.insertIntoExactSlot(invalid,0,input,false).getCount()==6&&invalid.stored.getCount()==6,"untrusted remainder reconciled with observed state");
    }
}''',
    'buildcraft/robotics/entity/RobotStationProbe.java': '''package buildcraft.robotics.entity;
import net.minecraft.core.*;import net.minecraft.nbt.CompoundTag;
import buildcraft.lib.internal.core.BlockIndex;
import buildcraft.robotics.internal.legacy.robots.*;
public final class RobotStationProbe {
    static void check(boolean value,String label){if(!value)throw new AssertionError(label);}
    public static void main(String[] args){
        var index=new BlockIndex(7,-4,12);var copy=RobotStationData.copyIndex(index);
        check(copy!=index&&copy.x==7&&copy.y==-4&&copy.z==12&&RobotStationData.copyIndex(null)==null,"defensive index copy");
        index.x=99;check(copy.x==7,"independent index");
        var station=new DockingStation();
        IRobotRegistry registry=(pos,side)->{check(pos.equals(new BlockPos(7,-4,12))&&side==Direction.NORTH,"exact lookup arguments");return station;};
        check(RobotStationData.getStation(registry,copy,Direction.NORTH)==station,"station lookup");
        check(RobotStationData.getStation(null,copy,Direction.NORTH)==null&&RobotStationData.getStation(registry,null,null)==null,"missing lookup");
        for(var direction:Direction.values()){
            var tag=RobotStationData.writeStation(copy,direction);
            check(tag.data.size()==2&&tag.data.get("side").equals((byte)direction.ordinal()),"unchanged persisted side");
            var saved=(CompoundTag)tag.data.get("index");check(saved.data.get("x").equals(7)&&saved.data.get("y").equals(-4)&&saved.data.get("z").equals(12),"nested index");
            check(RobotStationData.readSide(tag)==direction,"station side round trip");
        }
        var empty=RobotStationData.writeStation(copy,null);
        check(empty.data.get("side").equals((byte)-1)&&RobotStationData.readSide(empty)==null,"null side sentinel");
        empty.putByte("side",(byte)127);check(RobotStationData.readSide(empty)==null,"out of range ordinal");
        check(RobotStationData.readSide(new CompoundTag())==Direction.DOWN,"missing side keeps legacy zero default");
        var malformed=new CompoundTag();malformed.put("side",new CompoundTag());
        check(RobotStationData.readSide(malformed)==Direction.DOWN,"wrong tag type keeps zero default");
    }
}''',
}

class SharedBlueprintInventoryAndStation(unittest.TestCase):
    @unittest.skipUnless(shutil.which('javac') and shutil.which('java'), 'JDK required')
    def test_shared_blueprint_and_station(self):
        for target in target_ids(load_properties()):
            with self.subTest(target=target), tempfile.TemporaryDirectory(prefix='bc-blueprint-shared-') as tmp:
                root=Path(tmp);sources=dict(STUBS)
                legacy=target.startswith(('1.19','1.20'))
                stack='net/minecraft/world/item/ItemStack.java'
                sources[stack]=sources[stack].replace('STACK_EQUALITY','isSameItemSameTags' if legacy else 'isSameItemSameComponents')
                sources.update({path:read_materialized_java(target,'src/main/java/'+path) for path in PRODUCTION})
                # Match the actual NBT API cliff. Do not invent a BuildCraft class
                # for targets that do not provide it (old Forge and 1.21.1 NeoForge).
                legacy_nbt = legacy or target.startswith('1.21.1-')
                accessor = ('public byte getByte(String key){Object value=data.get(key);'
                            'return value instanceof Number n?n.byteValue():0;}' if legacy_nbt else
                            'public Optional<Byte> getByte(String key){Object value=data.get(key);'
                            'return value instanceof Number n?Optional.of(n.byteValue()):Optional.empty();}')
                compound = 'net/minecraft/nbt/CompoundTag.java'
                sources[compound] = sources[compound].replace('NBT_BYTE_ACCESSOR', accessor)
                compat = 'buildcraft/lib/compat/NbtCompat.java'
                if resolve_target_source(target, 'src/main/java/'+compat).is_file():
                    # Compile the actual accessor, not a permissive substitute.
                    text = read_materialized_java(target, 'src/main/java/'+compat)
                    method = re.search(r'public static byte getByte\(CompoundTag tag, String key\)\s*\{[^}]*\}', text)
                    self.assertIsNotNone(method)
                    sources[compat] = ('package buildcraft.lib.compat; import net.minecraft.nbt.CompoundTag; '
                                       'public final class NbtCompat {'+method.group(0)+'}')
                paths=[]
                for relative,source in sources.items():
                    path=root/relative;path.parent.mkdir(parents=True,exist_ok=True)
                    path.write_text(source,encoding='utf-8');paths.append(str(path))
                compiled=subprocess.run(['javac','--release','17','-d',str(root/'classes'),*paths],capture_output=True,text=True,timeout=40)
                self.assertEqual(compiled.returncode,0,compiled.stderr)
                for main in ('buildcraft.builders.snapshot.BlueprintInventoryProbe','buildcraft.robotics.entity.RobotStationProbe'):
                    ran=subprocess.run(['java','-cp',str(root/'classes'),main],capture_output=True,text=True,timeout=20)
                    self.assertEqual(ran.returncode,0,ran.stdout+ran.stderr)

if __name__ == '__main__':
    unittest.main()
