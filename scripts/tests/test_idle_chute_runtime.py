#!/usr/bin/env python3
"""Exercise the real chute tick, pickup and output methods against platform doubles."""
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from source_config import target_ids
from source_lookup import read_materialized_java


from java_fixture_support import extract_java_member as member


HARNESS = r'''import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

public class ChuteProbe {
    enum Direction {
        DOWN, UP, NORTH, SOUTH, WEST, EAST;
        Direction getNormal() { return this; }
        Direction getUnitVec3i() { return this; }
        Direction getOpposite() { return values()[ordinal() ^ 1]; }
    }
    record BlockPos(Direction side) {
        BlockPos offset(Direction side) { return new BlockPos(side); }
    }
    record AABB(BlockPos pos) {}
    static class BoundingBoxUtil {
        static AABB extrudeFace(BlockPos pos, Direction side, double length) {
            check(length == .25, "pickup range");
            return new AABB(pos.offset(side));
        }
    }
    static class BlockChute {}
    static class BlockBCBase_Neptune { static final Object BLOCK_FACING_6 = new Object(); }
    record BlockState(Object block, Direction facing) {
        Object getBlock() { return block; }
        Direction getValue(Object property) { return facing; }
    }
    static class EntitySelector { static final Object ENTITY_STILL_ALIVE = new Object(); }
    interface Transactor { Store store(); }
    static class Store implements Transactor {
        int count, capacity;
        Store(int count, int capacity) { this.count = count; this.capacity = capacity; }
        public Store store() { return this; }
        boolean isEmpty() { return count == 0; }
    }
    static class NoSpaceTransactor { static final Store INSTANCE = new Store(0, 0); }
    record BlockEntity(Direction side, Store contents) {}
    static class Entity {
        final Direction side;
        final Store contents;
        Entity(Direction side, Store contents) { this.side = side; this.contents = contents; }
    }
    static class LivingEntity extends Entity {
        LivingEntity(Direction side) { super(side, new Store(0, 100)); }
    }
    static class ItemEntity extends Entity {
        ItemEntity(Direction side, int count) { super(side, new Store(count, 64)); }
    }
    record TransactorEntityItem(ItemEntity entity) implements Transactor {
        public Store store() { return entity.contents; }
    }
    static class ItemTransactorHelper {
        static int moves, directEntityLookups, fallbackEntityLookups;
        static Transactor getTransactor(BlockEntity tile, Direction face) {
            if (tile == null) return NoSpaceTransactor.INSTANCE;
            check(tile.side.getOpposite() == face, "block side");
            return tile.contents;
        }
        static Transactor getTransactor(Entity entity, Direction face) {
            directEntityLookups++;
            return entityInventory(entity, face);
        }
        static Transactor getTransactorForEntity(Entity entity, Direction face) {
            fallbackEntityLookups++;
            return entityInventory(entity, face);
        }
        private static Transactor entityInventory(Entity entity, Direction face) {
            check(!(entity instanceof LivingEntity), "living entity must not be queried");
            check(entity.side.getOpposite() == face, "entity side");
            return entity.contents;
        }
        static int move(Transactor src, Transactor dst, int limit) {
            moves++;
            check(dst != NoSpaceTransactor.INSTANCE, "no-space lookup must not move");
            Store a=src.store(), b=dst.store();
            int moved=Math.min(limit, Math.min(a.count, b.capacity-b.count));
            a.count-=moved; b.count+=moved; return moved;
        }
    }
    static class Level {
        boolean isClientSide, valid = true;
        boolean isClientSide() { return isClientSide; }
        Direction facing=Direction.DOWN;
        long time;
        int pickupQueries;
        final Map<Direction,BlockEntity> blocks=new EnumMap<>(Direction.class);
        final Map<Direction,List<Entity>> entities=new EnumMap<>(Direction.class);
        final List<ItemEntity> pickups=new ArrayList<>();
        final List<Direction> blockQueries=new ArrayList<>(), entityQueries=new ArrayList<>();
        final List<String> order=new ArrayList<>();
        BlockState getBlockState(BlockPos pos) { return new BlockState(valid ? new BlockChute() : new Object(),facing); }
        long getGameTime() { return time; }
        BlockEntity getBlockEntity(BlockPos pos) {
            blockQueries.add(pos.side()); order.add("block"); return blocks.get(pos.side());
        }
        <T extends Entity> List<T> getEntitiesOfClass(Class<T> type,AABB box) {
            entityQueries.add(box.pos().side()); order.add("entity");
            return entities.getOrDefault(box.pos().side(),List.of()).stream().map(type::cast).toList();
        }
        <T extends Entity> List<T> getEntitiesOfClass(Class<T> type,AABB box,Object filter) {
            pickupQueries++;
            check(type == ItemEntity.class && filter == EntitySelector.ENTITY_STILL_ALIVE, "pickup filter");
            check(box.pos().side()==facing, "pickup facing");
            return pickups.stream().filter(e->e.contents.count>0).map(type::cast).toList();
        }
        void clearQueries() { blockQueries.clear(); entityQueries.clear(); order.clear(); }
    }
    static class Battery {
        long stored; int ticks;
        void tick(Level level,BlockPos pos) { ticks++; }
        long extractPower(int min,int max) {
            long moved=Math.min(stored,Math.max(0,max)); stored-=moved; return moved;
        }
    }
    static class Owner { UUID getId() { return new UUID(0,1); } }
    static class GameProfileCompat { static UUID id(Owner owner) { return owner.getId(); } }
    static class AdvancementUtil {
        static int grants;
        static void unlockAdvancement(UUID owner,String advancement) { grants++; }
    }
    static final String ADVANCEMENT_DID_INSERT="buildcraftfactory:retired_hopper";
    static class BalanceConfig {
        static double machine(String id,String key,double fallback) { return fallback; }
        static int machineInt(String id,String key,int fallback) { return fallback; }
        static long machineMj(String id,String key,double fallback) { return Math.round(fallback * 1000000); }
    }
    final BlockPos worldPosition=new BlockPos(null);
    Level level=new Level();
    final Store inv=new Store(0,256);
    final Battery battery=new Battery();
    int progress, dirtyMarks;
    Level getLevel() { return level; }
    BlockPos getBlockPos() { return worldPosition; }
    Owner getOwner() { return new Owner(); }
    void markChunkDirty() { dirtyMarks++; }
    /*METHODS*/
    static void check(boolean value,String name) { if (!value) throw new AssertionError(name); }
    void tick() { level.time++; update(); }
    void blocks(int capacity) {
        for (Direction side:Direction.values()) level.blocks.put(side,new BlockEntity(side,new Store(0,capacity)));
    }
    void entities(int capacity) {
        for (Direction side:Direction.values()) level.entities.put(side,List.of(
            new LivingEntity(side),new Entity(side,new Store(0,capacity)),new Entity(side,new Store(0,capacity))));
    }
    void checkFiveSides(List<Direction> directions) {
        check(directions.size()==5 && new HashSet<>(directions).size()==5 && !directions.contains(level.facing), "five distinct output sides");
    }
    static void idle() {
        var c=new ChuteProbe(); c.blocks(100); c.entities(100);
        int moves=ItemTransactorHelper.moves, grants=AdvancementUtil.grants;
        for(int i=0;i<1000;i++)c.tick();
        check(c.level.blockQueries.isEmpty()&&c.level.entityQueries.isEmpty(),"idle output performs no world searches");
        check(c.battery.ticks==1000 && c.level.pickupQueries==0, "battery still ticks, no unearned pickup");
        check(ItemTransactorHelper.moves==moves&&AdvancementUtil.grants==grants,"idle no transfers/advancement");
        c.level.facing=Direction.UP;
        for(int i=0;i<100;i++)c.tick();
        check(c.level.pickupQueries==1&&c.progress==0,"gravity pickup interval retained");
        check(c.level.blockQueries.isEmpty()&&c.level.entityQueries.isEmpty(),"empty gravity pickup does not search outputs");
        c.level.isClientSide=true;c.tick();check(c.battery.ticks==1100,"client does not tick battery");
        c.level.isClientSide=false;c.level.valid=false;c.tick();check(c.battery.ticks==1100,"non-chute block does not tick");
    }
    static void output() {
        var c=new ChuteProbe(); c.blocks(100); c.entities(100); c.inv.count=1;
        int grants=AdvancementUtil.grants;
        c.tick();
        check(c.inv.count==0&&c.level.blockQueries.size()==1&&c.level.entityQueries.isEmpty(),"stop once one item is drained");
        check(!c.level.blockQueries.contains(c.level.facing)&&AdvancementUtil.grants==grants+1,"output and advancement");
        c.level.clearQueries();c.tick();check(c.level.order.isEmpty(),"next idle tick");
        var full=new ChuteProbe();full.blocks(0);full.entities(0);full.inv.count=10;
        full.tick();full.checkFiveSides(full.level.blockQueries);full.checkFiveSides(full.level.entityQueries);
        check(full.level.blockQueries.equals(full.level.entityQueries),"same shuffled order in both passes");
        check(full.inv.count==10,"blocked destinations keep all items");
        // Destination availability and facing are never cached across ticks.
        full.level.clearQueries();full.level.facing=Direction.NORTH;full.blocks(100);full.entities(100);
        full.tick();full.checkFiveSides(full.level.blockQueries);
        check(full.level.blockQueries.subList(0,full.level.entityQueries.size()).equals(full.level.entityQueries),"entity search uses same prefix of order");
        check(full.level.order.subList(0,5).stream().allMatch("block"::equals),"blocks before entities");
        check(full.inv.count==0,"newly available output used immediately");
        for(Direction d:Direction.values()) {
            int blockCount=full.level.blocks.get(d).contents.count;
            check(blockCount==(d==full.level.facing?0:1),"one item per eligible block");
            for(Entity e:full.level.entities.get(d))check(e.contents.count<=1,"one item per entity destination");
        }
    }
    static void entityOutput() {
        var c=new ChuteProbe();c.blocks(0);c.entities(100);c.inv.count=1;
        int lookups=ItemTransactorHelper.directEntityLookups+ItemTransactorHelper.fallbackEntityLookups;
        c.tick();c.checkFiveSides(c.level.blockQueries);
        check(c.level.entityQueries.size()==1&&c.inv.count==0,"entity search stops at first successful destination");
        check(ItemTransactorHelper.directEntityLookups+ItemTransactorHelper.fallbackEntityLookups==lookups+1,"no extra or living entity probes");
        check(c.level.entityQueries.get(0)==c.level.blockQueries.get(0),"same randomized priority");
    }
    static void pickup() {
        var c=new ChuteProbe();c.blocks(100);c.entities(0);
        c.level.pickups.add(new ItemEntity(Direction.DOWN,10));
        c.battery.stored=99999;c.tick();
        check(c.progress==99999&&c.level.pickupQueries==0&&c.level.order.isEmpty(),"partial credits and no idle output lookup");
        c.battery.stored=1;c.tick();
        check(c.progress==0&&c.battery.stored==0&&c.level.pickupQueries==1,"paid pickup threshold preserved");
        check(c.level.pickups.get(0).contents.count==7,"three items maximum per pickup");
        check(c.inv.count==0&&c.level.blockQueries.size()==3&&c.level.entityQueries.isEmpty(),"fresh pickup distributed in same tick");
        check(c.dirtyMarks==1,"completed pickup persisted");
    }
    public static void main(String[] args) { idle(); output(); entityOutput(); pickup(); }
}
'''


class IdleChuteRuntimeTest(unittest.TestCase):
    def test_selected_tick_and_transfer_methods(self):
        if not shutil.which('javac') or not shutil.which('java'):
            self.skipTest('JDK required')
        variants = {}
        for target in target_ids():
            source = read_materialized_java(target, 'src/main/java/buildcraft/factory/tile/TileChute.java')
            inventory = read_materialized_java(target, 'src/main/java/buildcraft/lib/tile/item/ItemHandlerSimple.java')
            self.assertIn('public boolean isEmpty()', inventory, target)
            self.assertIn('import java.util.concurrent.ThreadLocalRandom;', source, target)
            self.assertIn('BalanceConfig.machineInt("buildcraftfactory:chute", "pickup_items_per_cycle", 3)', source, target)
            methods = '\n'.join(member(source, signature) for signature in (
                'private void pickupItems(', 'private void putInNearInventories(', 'public void update()'))
            self.assertIn('if (inv.isEmpty()) return;', methods, target)
            self.assertNotIn('Stream.concat', methods, target)
            self.assertIn('battery.tick(getLevel(), getBlockPos());', methods, target)
            variants.setdefault(methods, []).append(target)
        for methods, targets in variants.items():
            with self.subTest(targets=targets), tempfile.TemporaryDirectory() as tmp:
                path = Path(tmp)/'ChuteProbe.java'
                path.write_text(HARNESS.replace('/*METHODS*/', methods), encoding='utf-8')
                for command in (['javac','--release','17',str(path)], ['java','-cp',tmp,'ChuteProbe']):
                    result = subprocess.run(command, capture_output=True, text=True, timeout=30)
                    self.assertEqual(result.returncode, 0, result.stdout+result.stderr)
        print(f'Validated {len(variants)} chute implementations across {len(target_ids())} targets')


if __name__ == '__main__':
    unittest.main()
