#!/usr/bin/env python3
"""Native pipe endpoint interoperability, including old and modern target selection."""
from pathlib import Path
import shutil
import sys
import unittest

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
from source_config import target_ids
from source_lookup import read_materialized_java
from java_fixture_support import run_java_probe

P = 'src/main/java/buildcraft/'


class ClassicPipesInterop(unittest.TestCase):
    def test_native_pipe_endpoints_in_every_target(self):
        for target in target_ids():
            with self.subTest(target=target):
                holder = read_materialized_java(target, P + 'transport/tile/TilePipeHolder.java')
                transport = read_materialized_java(target, P + 'transport/BCTransport.java')
                flow = read_materialized_java(target, P + 'transport/pipe/flow/PipeFlowItems.java')
                if target.endswith('-fabric'):
                    self.assertIn('new buildcraft.lib.platform.storage.FabricPipeItemStorage(input)', holder)
                    self.assertIn('transferJournal.record();', flow)
                    self.assertIn('TransferJournal.defer(() -> sendItemDataToClient(item))', flow)
                    tile = read_materialized_java(target, P + 'lib/tile/TileBC_Neptune.java')
                    self.assertIn('buildcraftFluidStorage(', holder + tile)
                elif target.endswith('-forge') or target == '1.21.1-neoforge':
                    self.assertIn('PipeItemInput.find(this, facing)', holder)
                    if target.endswith('-neoforge'):
                        self.assertIn('registerBlockEntity(event, CapUtil.CAP_ITEMS, pipeHolderType)', transport)
                else:
                    self.assertIn('TransferInterop.exportItemSink(', transport)

    @unittest.skipUnless(shutil.which('javac') and shutil.which('java'), 'JDK required')
    def test_actual_item_input_with_flow_double(self):
        files = {}
        for rel in ('transport/pipe/flow/PipeItemInput.java', 'lib/platform/storage/ItemStorage.java'):
            files['buildcraft/' + rel] = (ROOT / 'source-shared' / (P + rel)).read_text()
        files.update({
            'javax/annotation/Nullable.java': 'package javax.annotation; public @interface Nullable {}',
            'net/minecraft/core/Direction.java': 'package net.minecraft.core; public enum Direction { EAST, WEST }',
            'net/minecraft/world/item/ItemStack.java': '''package net.minecraft.world.item;
public class ItemStack {
    public static final ItemStack EMPTY = new ItemStack(0,64,0);
    private int count; public final int max, component;
    public ItemStack(int count, int max, int component) { this.count=count; this.max=max; this.component=component; }
    public boolean isEmpty() { return count<=0; } public int getCount() { return count; }
    public int getMaxStackSize() { return max; } public void setCount(int n) { count=n; }
    public ItemStack copy() { return new ItemStack(count,max,component); }
    public void shrink(int n) { count-=n; }
}''',
            'net/minecraft/world/level/Level.java': '''package net.minecraft.world.level;
public class Level { public boolean client; public boolean isClientSide() { return client; } }''',
            'buildcraft/transport/pipe/Pipe.java': '''package buildcraft.transport.pipe;
public class Pipe { public static final Pipe EMPTY=new Pipe(); public Object flow;
    public Object getFlow() { return flow; }
}''',
            'buildcraft/transport/tile/TilePipeHolder.java': '''package buildcraft.transport.tile;
import buildcraft.transport.pipe.Pipe; import net.minecraft.core.Direction; import net.minecraft.world.level.Level;
public class TilePipeHolder {
    public Pipe pipe=new Pipe(); public boolean removed; public boolean blocked; public Level level=new Level();
    public Pipe getPipe() { return pipe; } public boolean isRemoved() { return removed; }
    public Level getLevel() { return level; }
    public Plug getPluggable(Direction side) { return new Plug(blocked); }
    public record Plug(boolean isBlocking) {}
}''',
            'buildcraft/transport/pipe/flow/PipeFlowItems.java': '''package buildcraft.transport.pipe.flow;
import net.minecraft.core.Direction; import net.minecraft.world.item.ItemStack;
public class PipeFlowItems {
    public boolean connected; public int capacity=5, received, lastComponent;
    public boolean canInjectItems(Direction side) { return connected && side==Direction.WEST; }
    public ItemStack injectItem(ItemStack stack, boolean execute, Direction side, Object colour, double speed) {
        if (!canInjectItems(side)) throw new AssertionError("wrong face");
        int accepted=Math.min(capacity,stack.getCount());
        if (execute) { received+=accepted; lastComponent=stack.component; }
        stack.shrink(accepted); return stack;
    }
}''',
            'Probe.java': '''import buildcraft.transport.pipe.Pipe;
import buildcraft.transport.pipe.flow.*; import buildcraft.transport.tile.TilePipeHolder;
import net.minecraft.core.Direction; import net.minecraft.world.item.ItemStack;
public class Probe {
    static void check(boolean value, String reason) { if (!value) throw new AssertionError(reason); }
    public static void main(String[] args) {
        TilePipeHolder holder=new TilePipeHolder(); PipeFlowItems flow=new PipeFlowItems();
        check(PipeItemInput.find(holder,Direction.WEST)==null,"wrong medium"); holder.pipe.flow=flow;
        check(PipeItemInput.find(holder,null)==null,"unsided");
        PipeItemInput input=PipeItemInput.find(holder,Direction.WEST);
        check(input!=null,"discovery must precede connection");
        ItemStack stack=new ItemStack(20,16,42);
        check(input.insertItem(0,stack,false)==stack && flow.received==0,"disconnected");
        flow.connected=true;
        check(input.insertItem(0,stack,true).getCount()==15 && flow.received==0,"simulation");
        check(input.insertItem(0,stack,false).getCount()==15 && flow.received==5,"partial insert");
        check(stack.getCount()==20 && flow.lastComponent==42,"components and input preserved");
        flow.capacity=100;
        check(input.insertItem(0,stack,false).getCount()==4,"stack limit");
        check(input.insertItem(0,new ItemStack(2,64,42),false).isEmpty(),"full insert");
        check(input.getSlots()==1 && input.getStackInSlot(0).isEmpty() && input.extractItem(0,64,false).isEmpty(),"no transit extraction");
        holder.blocked=true;
        check(PipeItemInput.find(holder,Direction.WEST)==null && input.insertItem(0,stack,false)==stack,"blocked face");
        holder.blocked=false; holder.level.client=true;
        check(input.insertItem(0,stack,false)==stack,"client mutation");
        holder.level.client=false; holder.pipe=Pipe.EMPTY;
        check(!input.isAvailable() && input.insertItem(0,stack,false)==stack,"stale handler");
        holder.pipe=new Pipe(); holder.pipe.flow=flow; holder.removed=true;
        check(PipeItemInput.find(holder,Direction.WEST)==null && input.insertItem(0,stack,false)==stack,"removed holder");
        System.out.println("pipe input OK");
    }
}'''
        })
        self.assertIn('pipe input OK', run_java_probe(files, 'Probe'))


if __name__ == '__main__':
    unittest.main()
