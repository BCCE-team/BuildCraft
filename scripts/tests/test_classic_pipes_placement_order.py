#!/usr/bin/env python3
"""Regression for foreign pipes whose connections are calculated in updateShape."""
from pathlib import Path
import shutil
import sys
import unittest

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
from source_config import target_ids
from source_lookup import read_materialized_java
from java_fixture_support import extract_java_member, run_java_probe

HOLDER = 'src/main/java/buildcraft/transport/tile/TilePipeHolder.java'
METHOD = 'private void refreshExternalNeighbourShapes()'


class ClassicPipesPlacementOrder(unittest.TestCase):
    def test_all_targets_schedule_and_flush_after_initialization(self):
        for target in target_ids():
            with self.subTest(target=target):
                holder = read_materialized_java(target, HOLDER)
                placement = extract_java_member(holder, 'public void onPlacedBy(')
                self.assertLess(placement.index('this.pipe = new Pipe('),
                                placement.index('externalShapeRefreshPending = true;'))
                self.assertIn('externalShapeRefreshPending = true;',
                              extract_java_member(holder, 'public void onLoad()'))
                self.assertIn('externalShapeRefreshPending = true;',
                              extract_java_member(holder, 'public PipePluggable replacePluggable('))
                update = extract_java_member(holder, 'public void update()')
                self.assertLess(update.index('refreshExternalNeighbourShapes();'),
                                update.index('pipe.onTick();'))
                refresh = extract_java_member(holder, METHOD)
                self.assertLess(refresh.index('externalShapeRefreshPending = false;'),
                                refresh.index('level.neighborShapeChanged('))
                self.assertLess(refresh.index('level.hasChunkAt(target)'),
                                refresh.index('level.getBlockEntity(target)'))
                self.assertIn('neighbour instanceof TilePipeHolder', refresh)
                self.assertIn('Pipe neighbourPipe = holder.getPipe();', refresh)
                self.assertIn('if (neighbourPipe != Pipe.EMPTY) neighbourPipe.markForUpdate();', refresh)
                self.assertLess(refresh.index('neighbourPipe.markForUpdate();'),
                                refresh.index('level.neighborShapeChanged('))
                self.assertIn('neighbourCapabilities = null;', refresh)
                self.assertIn('pipe.markForUpdate();', refresh)
                legacy = target.split('-')[0] in ('1.19.2', '1.20.1', '1.21.1')
                args = ('side.getOpposite(), state, target, worldPosition' if legacy else
                        'side.getOpposite(), target, worldPosition, state')
                self.assertIn('level.neighborShapeChanged(' + args, refresh)

    @unittest.skipUnless(shutil.which('javac') and shutil.which('java'), 'JDK required')
    def test_actual_refresh_method_with_foreign_pipe_double(self):
        # Compile the actual maintained method against recording doubles for both
        # Minecraft signatures. This does not replace a real two-mod game test.
        for target in ('1.20.1-fabric', '1.21.1-neoforge', '26.2-neoforge'):
            with self.subTest(target=target):
                refresh = extract_java_member(read_materialized_java(target, HOLDER), METHOD)
                signature = ('Direction side, BlockState state, BlockPos target, BlockPos source, int flags, int limit'
                             if target in ('1.20.1-fabric', '1.21.1-neoforge') else
                             'Direction side, BlockPos target, BlockPos source, BlockState state, int flags, int limit')
                source = '''import java.util.*;
public class Probe {
    enum Direction { EAST(1), WEST(-1), UP(10), DOWN(-10), NORTH(100), SOUTH(-100);
        final int step; Direction(int step){this.step=step;}
        Direction getOpposite(){return values()[ordinal()^1];}
    }
    record BlockPos(int p) { BlockPos relative(Direction d){return new BlockPos(p+d.step);} }
    static class Block { static final int UPDATE_ALL=3; }
    static class BlockState {}
    static class BlockEntity { boolean removed; boolean isRemoved(){return removed;} }
    static class ClassicPipe extends BlockEntity { boolean connected; }
    static class Pipe { static final Pipe EMPTY=new Pipe(); int updates; void markForUpdate(){updates++;} }
    static class Level {
        final Map<BlockPos,BlockEntity> entities=new HashMap<>();
        final Set<BlockPos> unloaded=new HashSet<>();
        boolean client; int shapeUpdates; TilePipeHolder holder;
        boolean isClientSide(){return client;}
        boolean hasChunkAt(BlockPos p){return !unloaded.contains(p);}
        BlockEntity getBlockEntity(BlockPos p){check(hasChunkAt(p),"loaded chunk only"); return entities.get(p);}
        void vanillaShapeUpdate(ClassicPipe cp){cp.connected=holder.pipe!=Pipe.EMPTY&&!holder.blocked;}
        void neighborShapeChanged(SIGNATURE){
            check(target.relative(side).equals(source),"side orientation");
            check(state==holder.getBlockState(),"source state");
            check(flags==Block.UPDATE_ALL && limit>0,"vanilla update flags");
            check(!holder.externalShapeRefreshPending,"clear before dispatch");
            ClassicPipe cp=(ClassicPipe)getBlockEntity(target);
            vanillaShapeUpdate(cp); shapeUpdates++;
        }
    }
    static class TilePipeHolder extends BlockEntity {
        static final Direction[] CACHED_DIRECTIONS=Direction.values();
        boolean externalShapeRefreshPending,blocked; Object neighbourCapabilities=new Object();
        final BlockPos worldPosition=new BlockPos(0); final BlockState state=new BlockState();
        Pipe pipe=Pipe.EMPTY; Level level;
        BlockState getBlockState(){return state;}
        Pipe getPipe(){return pipe;}
        REFRESH
    }
    static void check(boolean yes,String reason){if(!yes)throw new AssertionError(reason);}
    public static void main(String[] args){
        Level level=new Level(); TilePipeHolder holder=new TilePipeHolder();
        holder.level=level; level.holder=holder;
        ClassicPipe cp=new ClassicPipe(), removed=new ClassicPipe(), unloaded=new ClassicPipe();
        removed.removed=true; level.entities.put(new BlockPos(1),cp);
        TilePipeHolder internal=new TilePipeHolder(), empty=new TilePipeHolder(), removedInternal=new TilePipeHolder();
        internal.pipe=new Pipe(); removedInternal.pipe=new Pipe(); removedInternal.removed=true;
        level.entities.put(new BlockPos(-1),internal);
        level.entities.put(new BlockPos(100),empty);
        level.entities.put(new BlockPos(-100),removedInternal);
        level.entities.put(new BlockPos(10),removed);
        level.entities.put(new BlockPos(-10),unloaded); level.unloaded.add(new BlockPos(-10));
        // CP first: the vanilla placement shape update sees an uninitialized holder.
        level.vanillaShapeUpdate(cp); check(!cp.connected,"initial miss");
        holder.externalShapeRefreshPending=true;
        holder.refreshExternalNeighbourShapes(); check(level.shapeUpdates==0,"empty holder");
        holder.pipe=new Pipe(); holder.refreshExternalNeighbourShapes();
        check(cp.connected && level.shapeUpdates==1,"CP first recovered");
        check(holder.pipe.updates==1 && holder.neighbourCapabilities==null,"rescan and clear cache");
        check(internal.pipe.updates==1,"native neighbour rechecks after late pipe initialization");
        check(Pipe.EMPTY.updates==0 && removedInternal.pipe.updates==0,"empty and removed holders skipped");
        holder.refreshExternalNeighbourShapes(); check(level.shapeUpdates==1,"no per-tick dispatch");
        check(internal.pipe.updates==1,"no per-tick native invalidation");
        // BCCE first: an ordinary placement already succeeds.
        ClassicPipe second=new ClassicPipe(); level.vanillaShapeUpdate(second);
        check(second.connected,"BCCE first preserved");
        // A plug changing the exposed capability requests one more shape update.
        holder.blocked=true; holder.externalShapeRefreshPending=true; holder.refreshExternalNeighbourShapes();
        check(!cp.connected && level.shapeUpdates==2,"blocking disconnects");
        holder.blocked=false; holder.externalShapeRefreshPending=true; holder.refreshExternalNeighbourShapes();
        check(cp.connected && level.shapeUpdates==3,"unblocking reconnects");
        holder.externalShapeRefreshPending=true; level.client=true; holder.refreshExternalNeighbourShapes();
        check(level.shapeUpdates==3,"no client dispatch");
        level.client=false; holder.removed=true; holder.refreshExternalNeighbourShapes();
        check(level.shapeUpdates==3,"no removed holder dispatch");
        check(!unloaded.connected && !removed.connected,"unloaded and removed targets skipped");
        System.out.println("placement order OK");
    }
}'''.replace('SIGNATURE', signature).replace('REFRESH', refresh)
                self.assertIn('placement order OK', run_java_probe({'Probe.java': source}, 'Probe'))


if __name__ == '__main__':
    unittest.main()
