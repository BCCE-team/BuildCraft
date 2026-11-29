#!/usr/bin/env python3
"""Exercise the shared implementations extracted from gameplay and renderer classes."""
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest

from scripts.tests.shared_source_fixture import HELPERS, read_materialized_java

STUBS = {
    'net/minecraft/world/item/ItemStack.java': '''package net.minecraft.world.item;
public final class ItemStack {
    public final String item, data;
    private int count;
    public ItemStack(String item, String data, int count) {this.item=item;this.data=data;this.count=count;}
    public boolean isEmpty(){return count<=0;}
    public int getCount(){return count;}
    public void grow(int amount){count+=amount;}
    public ItemStack copy(){return new ItemStack(item,data,count);}
    public static boolean STACK_EQUALITY(ItemStack a,ItemStack b){return a.item.equals(b.item)&&a.data.equals(b.data);}
}''',
    'net/minecraft/network/FriendlyByteBuf.java': '''package net.minecraft.network;
public final class FriendlyByteBuf {
    public final byte[] bytes; public final int index; public int releases; public boolean fail;
    public FriendlyByteBuf(byte[] bytes,int index){this.bytes=bytes;this.index=index;}
    public int readableBytes(){return bytes.length-index;}
    public int readerIndex(){return index;}
    public FriendlyByteBuf getBytes(int pos,byte[] dest){if(fail)throw new IllegalStateException("copy failed");System.arraycopy(bytes,pos,dest,0,dest.length);return this;}
    public boolean release(){releases++;return true;}
}''',
    'net/minecraft/world/level/Level.java': 'package net.minecraft.world.level; public final class Level {}',
    'net/minecraft/nbt/CompoundTag.java': '''package net.minecraft.nbt;
import java.util.*;
public final class CompoundTag {
    public final Map<String,Object> values=new HashMap<>();
    public void put(String key,CompoundTag tag){values.put(key,tag);}
}''',
    'buildcraft/lib/internal/core/BlockIndex.java': '''package buildcraft.lib.internal.core;
import net.minecraft.nbt.CompoundTag;
public record BlockIndex(int x,int y,int z){public void writeTo(CompoundTag tag){tag.values.put("X",x);tag.values.put("Y",y);tag.values.put("Z",z);}}''',
    'buildcraft/robotics/internal/legacy/robots/ResourceIdBlock.java': '''package buildcraft.robotics.internal.legacy.robots;
import buildcraft.lib.internal.core.BlockIndex;
public record ResourceIdBlock(BlockIndex block) {}''',
    'buildcraft/robotics/internal/legacy/robots/EntityRobotBase.java': '''package buildcraft.robotics.internal.legacy.robots;
import net.minecraft.world.level.Level;
public final class EntityRobotBase {
    LEVEL_ACCESS
    public Registry registry;
    public Registry getRegistry(){return registry;}
    public static final class Registry {public ResourceIdBlock released;public void release(ResourceIdBlock id){released=id;}}
}''',
    'buildcraft/lib/client/model/MutableVertex.java': '''package buildcraft.lib.client.model;
public final class MutableVertex {public short colour_a,colour_r,colour_g,colour_b,light_block;}''',
    'buildcraft/lib/client/model/MutableQuad.java': '''package buildcraft.lib.client.model;
public final class MutableQuad {public final MutableVertex[] vertexs={new MutableVertex(),new MutableVertex(),new MutableVertex(),new MutableVertex()};}''',
    'buildcraft/lib/net/SharedHelpersProbe.java': '''package buildcraft.lib.net;
import java.util.*;
import buildcraft.lib.inventory.RequirementStacks;
import buildcraft.lib.client.model.*;
import buildcraft.lib.internal.core.BlockIndex;
import buildcraft.robotics.internal.*;
import buildcraft.robotics.internal.legacy.robots.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.nbt.CompoundTag;
public final class SharedHelpersProbe {
    static void check(boolean value,String label){if(!value)throw new AssertionError(label);}
    static void requirements(){
        List<ItemStack> merged=new ArrayList<>();
        ItemStack a=new ItemStack("stone","a",60), b=new ItemStack("stone","b",2), c=new ItemStack("stone","a",10);
        RequirementStacks.mergeRequirement(merged,null);
        RequirementStacks.mergeRequirement(merged,new ItemStack("stone","a",0));
        check(merged.isEmpty(),"skip null and empty");
        RequirementStacks.mergeRequirement(merged,a);RequirementStacks.mergeRequirement(merged,b);
        check(merged.size()==2&&merged.get(0)!=a&&merged.get(1)!=b,"copy and preserve data distinctions");
        RequirementStacks.mergeRequirement(merged,c);
        check(merged.size()==2&&merged.get(0).getCount()==70&&merged.get(1).getCount()==2,"uncapped first-match merging");
        check(a.getCount()==60&&c.getCount()==10,"source stacks not modified");
    }
    static void packets(){
        check(PacketPayloads.copyAndRelease(null).length==0,"null payload");
        FriendlyByteBuf buf=new FriendlyByteBuf(new byte[]{1,2,3,4},2);
        check(Arrays.equals(PacketPayloads.copyAndRelease(buf),new byte[]{3,4}),"copy readable range");
        check(buf.readerIndex()==2&&buf.releases==1,"leave index and release once");
        FriendlyByteBuf bad=new FriendlyByteBuf(new byte[]{5},0);bad.fail=true;
        try{PacketPayloads.copyAndRelease(bad);throw new AssertionError("expected failure");}
        catch(IllegalStateException expected){check(bad.releases==1,"release after exception");}
        FriendlyByteBuf empty=new FriendlyByteBuf(new byte[0],0);
        check(PacketPayloads.copyAndRelease(empty).length==0&&empty.releases==1,"empty buffer released");
    }
    static void robots(){
        var robot=new EntityRobotBase();check(RobotWorldAccess.robotLevel(robot)==EXPECTED_LEVEL,"level access");
        var target=new BlockIndex(-3,64,7);var tag=new CompoundTag();
        RobotBlockTarget.write(tag,null);check(tag.values.isEmpty(),"no target writes nothing");
        RobotBlockTarget.write(tag,target);var child=(CompoundTag)tag.values.get("blockFound");
        check(child.values.equals(Map.of("X",-3,"Y",64,"Z",7)),"legacy target format");
        RobotBlockTarget.write(tag,null);check(tag.values.get("blockFound")==child,"null does not overwrite existing NBT");
        RobotBlockTarget.releaseReservation(robot,target); // no registry, no operation
        robot.registry=new EntityRobotBase.Registry();RobotBlockTarget.releaseReservation(robot,target);
        check(robot.registry.released.block().equals(target),"release the existing reservation");
    }
    static void rendering(){
        var quad=new MutableQuad();check(QuadRenderValues.lightEmission(quad)==0,"unlit quad");
        var vertex=quad.vertexs[0];vertex.colour_a=(short)0x180;vertex.colour_r=(short)-1;vertex.colour_g=(short)0x234;vertex.colour_b=0x56;
        check(QuadRenderValues.argb(vertex)==0x80ff3456,"unsigned colour packing");
        quad.vertexs[1].light_block=7;quad.vertexs[3].light_block=4;
        check(QuadRenderValues.lightEmission(quad)==7,"maximum vertex emission");
        quad.vertexs[3].light_block=(short)-1;check(QuadRenderValues.lightEmission(quad)==15,"unsigned clamp");
    }
    public static void main(String[] args){requirements();packets();robots();rendering();}
}''',
}


class SharedRefactorHelpersTests(unittest.TestCase):
    @unittest.skipUnless(shutil.which('javac') and shutil.which('java'), 'JDK required')
    def test_materialized_helpers_on_legacy_and_modern_targets(self):
        for target in ('1.19.2-forge','1.20.1-fabric','1.21.1-neoforge','26.3-fabric'):
            with self.subTest(target=target), tempfile.TemporaryDirectory(prefix='bc-shared-helper-') as tmp:
                root=Path(tmp)
                legacy=target.startswith('1.19.2')
                tags=target.startswith(('1.19.2','1.20.1'))
                sources=dict(STUBS)
                sources['net/minecraft/world/item/ItemStack.java']=sources['net/minecraft/world/item/ItemStack.java'].replace(
                    'STACK_EQUALITY','isSameItemSameTags' if tags else 'isSameItemSameComponents')
                robot='buildcraft/robotics/internal/legacy/robots/EntityRobotBase.java'
                sources[robot]=sources[robot].replace('LEVEL_ACCESS',
                    'public final Level level=new Level();' if legacy else
                    'private final Level world=new Level();public Level level(){return world;}')
                probe='buildcraft/lib/net/SharedHelpersProbe.java'
                sources[probe]=sources[probe].replace('EXPECTED_LEVEL','robot.level' if legacy else 'robot.level()')
                for helper in HELPERS:
                    path=helper.replace('.','/')+'.java'
                    sources[path]=read_materialized_java(target,'src/main/java/'+path)
                paths=[]
                for relative,source in sources.items():
                    path=root/relative;path.parent.mkdir(parents=True,exist_ok=True)
                    path.write_text(source,encoding='utf-8');paths.append(str(path))
                compiled=subprocess.run(['javac','--release','17','-d',str(root/'classes'),*paths],
                                        capture_output=True,text=True,timeout=30)
                self.assertEqual(compiled.returncode,0,compiled.stderr)
                executed=subprocess.run(['java','-cp',str(root/'classes'),'buildcraft.lib.net.SharedHelpersProbe'],
                                        capture_output=True,text=True,timeout=15)
                self.assertEqual(executed.returncode,0,executed.stderr)


if __name__ == '__main__':
    unittest.main()
