"""Standalone test of the actual production batching helper (no Minecraft bootstrap)."""
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest

STUBS = {
    'net/minecraft/world/item/ItemStack.java': '''package net.minecraft.world.item;
public class ItemStack {
    public static final ItemStack EMPTY = new ItemStack(null, 0, "");
    private final Object item;
    private int count;
    public final String data;
    public ItemStack(Object item, int count, String data) { this.item = item; this.count = count; this.data = data; }
    public Object getItem() { return item; }
    public int getCount() { return count; }
    public boolean isEmpty() { return count <= 0 || item == null; }
    public ItemStack copy() { return new ItemStack(item, count, data); }
    public void setCount(int count) { this.count = count; }
    public void grow(int count) { this.count += count; }
    public void shrink(int count) { this.count -= count; }
}''',
    'buildcraft/core/item/ItemFragileFluidContainer.java': '''package buildcraft.core.item;
public class ItemFragileFluidContainer {}''',
    'buildcraft/lib/misc/StackUtil.java': '''package buildcraft.lib.misc;
import net.minecraft.world.item.ItemStack;
public class StackUtil {
    public static boolean canMerge(ItemStack a, ItemStack b) { return a.getItem() == b.getItem() && a.data.equals(b.data); }
}''',
    'net/minecraft/core/BlockPos.java': '''package net.minecraft.core;
public class BlockPos { public int getX(){return 0;} public int getY(){return 0;} public int getZ(){return 0;} }''',
    'net/minecraft/world/level/Level.java': 'package net.minecraft.world.level; public class Level {}',
    'net/minecraft/world/Containers.java': '''package net.minecraft.world;
import net.minecraft.world.level.Level;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
public class Containers {
    public static int vanillaCalls;
    public static void dropItemStack(Level level, double x, double y, double z, ItemStack stack) {
        vanillaCalls++;
        while (!stack.isEmpty()) {
            ItemStack one = stack.copy();
            one.setCount(1);
            ((ServerLevel)level).addFreshEntity(new ItemEntity(level,x,y,z,one));
            stack.shrink(1);
        }
    }
}''',
    'net/minecraft/server/level/ServerLevel.java': '''package net.minecraft.server.level;
import net.minecraft.world.level.Level;
import net.minecraft.world.entity.item.ItemEntity;
import java.util.Random;
public class ServerLevel extends Level {
    public boolean accept = true;
    public ItemEntity spawned;
    public int entities;
    public Random getRandom() { return new Random(0); }
    public boolean addFreshEntity(ItemEntity entity) { if (!accept) return false; spawned = entity; entities++; return true; }
}''',
    'net/minecraft/world/entity/item/ItemEntity.java': '''package net.minecraft.world.entity.item;
import net.minecraft.world.level.Level;
import net.minecraft.world.item.ItemStack;
public class ItemEntity {
    private ItemStack stack;
    public boolean removed;
    public ItemEntity(Level level, double x, double y, double z, ItemStack stack) { this.stack = stack; }
    public ItemStack getItem() { return stack; }
    public void setItem(ItemStack stack) { this.stack = stack; }
    public void discard() { removed = true; }
}''',
    'Probe.java': '''import java.util.*;
import buildcraft.lib.misc.GroundShardDrops;
import buildcraft.core.item.ItemFragileFluidContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.core.BlockPos;

public class Probe {
    static final Object SHARD = new ItemFragileFluidContainer();
    static ItemStack shard(int count, String data) { return new ItemStack(SHARD, count, data); }
    static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
    public static void main(String[] args) {
        List<ItemStack> input = new ArrayList<>();
        for (int i=0; i<130; i++) input.add(shard(1,"water:500"));
        input.add(shard(1,"water:251"));
        input.add(shard(1,"oil:500"));
        ItemStack unrelated = new ItemStack(new Object(), 64, "iron");
        input.add(unrelated);
        List<ItemStack> packed = GroundShardDrops.pack(input, false);
        check(packed.size()==6, "130 identical shards should form three piles; variants remain separate");
        check(packed.get(0).getCount()==64 && packed.get(1).getCount()==64 && packed.get(2).getCount()==2, "64/64/2");
        check(packed.get(3).data.equals("water:251") && packed.get(4).data.equals("oil:500"), "variants mixed");
        check(packed.get(5)==unrelated, "ordinary stack changed");
        check(input.get(0).getCount()==1, "loot list mutated");
        int water = packed.stream().filter(s -> s.data.startsWith("water:")).mapToInt(s -> s.getCount()*Integer.parseInt(s.data.split(":")[1])).sum();
        check(water==65251, "fluid quantity changed");
        GroundShardDrops.pack(input,true);
        check(input.get(0).isEmpty() && unrelated.getCount()==64, "explicit drop must consume only source shards");
        ItemStack original = shard(64,"water:500");
        ItemStack left = GroundShardDrops.insertOne(original,s -> { check(s.getCount()==1,"illegal insertion");return ItemStack.EMPTY; });
        check(left.getCount()==63 && original.getCount()==64,"one shard transfer");
        check(GroundShardDrops.insertOne(original,s -> s)==original,"rejected transfer must keep whole pile");
        int[] slots={3};
        left=GroundShardDrops.insertSingles(original,s -> { check(s.getCount()==1,"illegal insertion");if(slots[0]==0)return s;slots[0]--;return ItemStack.EMPTY; });
        check(left.getCount()==61 && slots[0]==0 && original.getCount()==64,"partial inventory lost items");
        ServerLevel world=new ServerLevel();
        ItemStack drop=shard(64,"water:500");
        check(GroundShardDrops.spawnPacked(world,new BlockPos(),drop),"packed spawn failed");
        check(world.entities==1 && world.spawned.getItem().getCount()==64 && drop.isEmpty(),"expected a single entity");
        GroundShardDrops.consumeOne(world.spawned);
        check(world.spawned.getItem().getCount()==63 && !world.spawned.removed,"pickup discarded pile");
        ServerLevel creativeWorld = new ServerLevel();
        List<ItemStack> creativeDrops = new ArrayList<>();
        for (int i=0;i<32;i++) creativeDrops.add(shard(1,"water:500"));
        check(GroundShardDrops.dropContents(creativeWorld,new BlockPos(),creativeDrops),"creative/container path not intercepted");
        check(creativeWorld.entities==1 && creativeWorld.spawned.getItem().getCount()==32,"creative path must not split pile");
        check(creativeDrops.stream().allMatch(ItemStack::isEmpty),"creative source shards were not consumed");
        check(net.minecraft.world.Containers.vanillaCalls==0,"packed shards passed through vanilla splitting");
        List<ItemStack> normalDrops = List.of(new ItemStack(new Object(), 5, "iron"));
        check(!GroundShardDrops.dropContents(creativeWorld,new BlockPos(),normalDrops) && normalDrops.get(0).getCount()==5,
            "ordinary container drops must be left to vanilla");
        check(!GroundShardDrops.dropContents(new net.minecraft.world.level.Level(),new BlockPos(),List.of(shard(1,"water:500"))),
            "client-side drop intercepted");
        ServerLevel mixedWorld = new ServerLevel();
        List<ItemStack> mixed = new ArrayList<>();
        mixed.add(shard(1,"water:500"));mixed.add(shard(1,"water:500"));
        mixed.add(new ItemStack(new Object(),1,"iron"));
        check(GroundShardDrops.dropContents(mixedWorld,new BlockPos(),mixed),"mixed contents not intercepted");
        check(mixedWorld.entities==2 && net.minecraft.world.Containers.vanillaCalls==1,"ordinary item lost or packed pile split");
        check(mixed.stream().allMatch(ItemStack::isEmpty),"mixed contents not consumed");
        world.accept=false;
        ItemStack failed=shard(5,"water:500");
        check(!GroundShardDrops.spawnPacked(world,new BlockPos(),failed) && failed.getCount()==5,"failed spawn consumed shards");
    }
}''',
}

class GroundShardStackingTest(unittest.TestCase):
    def test_batch_and_partial_pickup(self):
        javac, java = shutil.which('javac'), shutil.which('java')
        if not javac or not java:
            self.skipTest('JDK not installed')
        local = Path(__file__).with_name('GroundShardDrops.java')
        helper = local if local.exists() else Path(__file__).resolve().parents[2] / 'source-shared/src/main/java/buildcraft/lib/misc/GroundShardDrops.java'
        self.assertTrue(helper.is_file(), str(helper))
        with tempfile.TemporaryDirectory() as work:
            root = Path(work)
            for path, code in STUBS.items():
                file = root / path
                file.parent.mkdir(parents=True, exist_ok=True)
                file.write_text(code, encoding='utf-8')
            target = root / 'buildcraft/lib/misc/GroundShardDrops.java'
            target.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(helper, target)
            subprocess.run([javac, '--release', '17', '-d', str(root/'classes'), *map(str, root.rglob('*.java'))], check=True)
            subprocess.run([java, '-cp', str(root/'classes'), 'Probe'], check=True)

if __name__ == '__main__':
    unittest.main()
