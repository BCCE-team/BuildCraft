#!/usr/bin/env python3
"""Compare the selected tank column methods with the former boundary-by-boundary algorithm."""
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

public class TankColumnProbe {
    enum Direction {
        UP, DOWN, EAST, WEST;
        enum Axis { X, Y }
        Axis getAxis() { return this == UP || this == DOWN ? Axis.Y : Axis.X; }
        Direction getOpposite() { return switch(this) {
            case UP -> DOWN; case DOWN -> UP; case EAST -> WEST; case WEST -> EAST;
        }; }
    }
    enum Fluid { A, B, C, D }
    record FluidStack(Fluid fluid, int metadata, int amount) {
        static final FluidStack EMPTY = new FluidStack(null, 0, 0);
        boolean isEmpty() { return amount == 0; }
        Fluid getFluid() { return fluid; }
    }
    static class FluidCompatRegistry {
        // Deliberately overlapping alias groups: A~B and B~C, but A is not equivalent to C.
        static boolean areEquivalent(FluidStack a, FluidStack b) {
            return a.metadata == b.metadata && (a.fluid == b.fluid
                || (a.fluid == Fluid.B && (b.fluid == Fluid.A || b.fluid == Fluid.C))
                || (b.fluid == Fluid.B && (a.fluid == Fluid.A || a.fluid == Fluid.C)));
        }
    }
    static class BlockEntity {}
    static class Tank {
        FluidStack fluid = FluidStack.EMPTY;
        FluidStack getFluid() { fluidReads++; return new FluidStack(fluid.fluid, fluid.metadata, fluid.amount); }
    }
    static int fluidReads, neighbourReads;
    static class TileTank extends BlockEntity {
        Tank tank = new Tank();
        TileTank up, down;
        final BlockEntity getNeighbourTile(Direction side) {
            neighbourReads++;
            return side == Direction.UP ? up : side == Direction.DOWN ? down : null;
        }
        /*METHODS*/
    }
    static class Inherited extends TileTank {}
    static class Custom extends TileTank {
        int checks;
        @Override public boolean canConnectTo(TileTank other, Direction direction) {
            checks++;
            return direction != Direction.UP && super.canConnectTo(other,direction);
        }
    }
    static void link(TileTank a, TileTank b) { a.up=b; b.down=a; }
    static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
    static FluidStack fluid(int code) {
        if (code == 0) return FluidStack.EMPTY;
        return new FluidStack(Fluid.values()[(code-1)%4], (code-1)/4, code*10);
    }
    static TileTank[] column(int[] codes) {
        var tiles = new TileTank[codes.length];
        for (int i=0;i<codes.length;i++) {
            tiles[i] = new TileTank(); tiles[i].tank.fluid = fluid(codes[i]);
            if(i>0) link(tiles[i-1],tiles[i]);
        }
        return tiles;
    }
    // Reference semantics from before the optimization, including the first-fluid comparison
    // (not a transitive closure of compatibility groups).
    static boolean compatible(FluidStack a, FluidStack b) {
        return a.isEmpty() || b.isEmpty() || FluidCompatRegistry.areEquivalent(a,b);
    }
    static FluidStack oldHalf(TileTank start, Direction direction) {
        FluidStack found = FluidStack.EMPTY;
        TileTank current = start;
        while (current != null) {
            FluidStack held = current.tank.getFluid();
            if (!held.isEmpty()) {
                if (found.isEmpty()) found = held;
                else if (!FluidCompatRegistry.areEquivalent(found,held)) return null;
            }
            if (!(current.getNeighbourTile(direction) instanceof TileTank next)) break;
            if (!compatible(current.tank.getFluid(),next.tank.getFluid())) break;
            current=next;
        }
        return found;
    }
    static boolean oldOneWay(TileTank a, TileTank b, Direction direction) {
        if (a instanceof Custom && direction == Direction.UP) return false;
        if (direction.getAxis()!=Direction.Axis.Y) return compatible(a.tank.getFluid(),b.tank.getFluid());
        FluidStack first=oldHalf(a,direction.getOpposite()), second=oldHalf(b,direction);
        return first!=null && second!=null && compatible(first,second);
    }
    static boolean oldConnect(TileTank a,TileTank b,Direction direction) {
        return oldOneWay(a,b,direction) && oldOneWay(b,a,direction.getOpposite());
    }
    static List<TileTank> oldColumn(TileTank tile) {
        Deque<TileTank> result=new ArrayDeque<>(); result.add(tile);
        for (Direction side:new Direction[]{Direction.UP,Direction.DOWN}) {
            TileTank current=tile;
            while (current.getNeighbourTile(side) instanceof TileTank next && oldConnect(current,next,side)) {
                if(side==Direction.UP) result.addLast(next); else result.addFirst(next);
                current=next;
            }
        }
        return new ArrayList<>(result);
    }
    static void compare(TileTank[] tiles) {
        for (int i=0;i<tiles.length;i++) {
            var actual=tiles[i].getConnectedTanks(); var expected=oldColumn(tiles[i]);
            check(actual.equals(expected),"column membership/order at "+i+" of "+tiles.length);
            if (i>0) {
                check(TileTank.canTanksConnect(tiles[i-1],tiles[i],Direction.UP)==oldConnect(tiles[i-1],tiles[i],Direction.UP),"up boundary");
                check(TileTank.canTanksConnect(tiles[i],tiles[i-1],Direction.DOWN)==oldConnect(tiles[i],tiles[i-1],Direction.DOWN),"down boundary");
            }
        }
    }
    public static void main(String[] args) {
        // Exhaustive short columns include mixed identities, tags, aliases and empty bridges.
        for(int code=0;code<59049;code++) {
            int[] values=new int[5]; int n=code;
            for(int i=0;i<values.length;i++) { values[i]=n%9; n/=9; }
            compare(column(values));
        }
        Random random=new Random(9271);
        for(int trial=0;trial<1000;trial++) {
            int[] values=new int[6+random.nextInt(20)];
            Arrays.setAll(values,i->random.nextInt(9)); compare(column(values));
        }
        // A tall ordinary column should use exactly one snapshot read per tank and one
        // neighbour lookup per vertical step (plus the two ends).
        int[] values=new int[256]; Arrays.setAll(values,i->i%3==0?1:0);
        TileTank[] tower=column(values);
        fluidReads=neighbourReads=0;
        List<TileTank> fast=tower[128].getConnectedTanks();
        int fastFluid=fluidReads,fastNeighbour=neighbourReads;
        check(fast.size()==256 && fast.get(0)==tower[0] && fast.get(255)==tower[255],"tall column order");
        check(fastFluid==256 && fastNeighbour==257,"linear snapshot work");
        fluidReads=neighbourReads=0;
        check(oldColumn(tower[128]).equals(fast),"tall reference");
        check(fluidReads>100*fastFluid && neighbourReads>100*fastNeighbour,"quadratic reference work");
        System.out.println("Tall column: fluid reads "+fluidReads+" -> "+fastFluid+", neighbour reads "+neighbourReads+" -> "+fastNeighbour);
        fast.clear(); check(tower[128].getConnectedTanks().size()==256,"returned list must be independent and mutable");
        fluidReads=neighbourReads=0;
        check(TileTank.canTanksConnect(tower[127],tower[128],Direction.UP),"homogeneous boundary");
        check(fluidReads==256 && neighbourReads==256,"duplicate half scans removed");
        // Every lookup sees current state, including rollback-like writes and topology changes.
        TileTank[] bridge=column(new int[]{1,0,4}); compare(bridge);
        check(bridge[1].getConnectedTanks().size()==1,"incompatible empty bridge");
        bridge[2].tank.fluid=fluid(1); check(bridge[1].getConnectedTanks().size()==3,"merge after fluid change");
        bridge[2].tank.fluid=fluid(4); check(bridge[1].getConnectedTanks().size()==1,"rollback visible");
        bridge[2].tank.fluid=fluid(1); bridge[0].up=null; bridge[1].down=null;
        check(bridge[0].getConnectedTanks().size()==1 && bridge[1].getConnectedTanks().size()==2,"removed/unloaded connection");
        link(bridge[0],bridge[1]); check(bridge[0].getConnectedTanks().size()==3,"restored connection");
        // Addons that inherit base rules get the fast path. Explicit overrides are dispatched normally.
        var inherited=new Inherited(); var base=new TileTank(); link(base,inherited);
        check(base.getConnectedTanks().equals(List.of(base,inherited)),"inherited tank rules");
        var custom=new Custom(); link(inherited,custom); var above=new TileTank(); link(custom,above);
        compare(new TileTank[]{base,inherited,custom,above});
        check(custom.checks>0 && above.getConnectedTanks().size()==1,"addon veto was bypassed");
    }
}
'''


class TankColumnLookupTest(unittest.TestCase):
    def test_selected_column_methods(self):
        if not shutil.which('javac') or not shutil.which('java'):
            self.skipTest('JDK required')
        variants = {}
        for target in target_ids():
            source = read_materialized_java(target, 'src/main/java/buildcraft/factory/tile/TileTank.java')
            field = source[source.index('    private static final ClassValue<Boolean> DEFAULT_COLUMN_CONNECTION'):source.index('    private boolean usesDefaultColumnRules()')]
            methods = '\n'.join(member(source, signature) for signature in (
                'private boolean usesDefaultColumnRules()', 'public boolean canConnectTo(',
                'private static boolean fluidsCanShareColumn(', 'private static FluidStack findColumnFluid(',
                'public static boolean canTanksConnect(', 'public List<TileTank> getConnectedTanks()',
                'private List<TileTank> tryGetUniformColumn()', 'private List<TileTank> getConnectedTanksByBoundaries()'))
            variants.setdefault(field+methods, []).append(target)
        for methods, targets in variants.items():
            with self.subTest(targets=targets), tempfile.TemporaryDirectory() as tmp:
                path = Path(tmp)/'TankColumnProbe.java'
                path.write_text(HARNESS.replace('/*METHODS*/', methods), encoding='utf-8')
                for args in (['javac','--release','17',str(path)], ['java','-Xmx256m','-cp',tmp,'TankColumnProbe']):
                    result = subprocess.run(args,capture_output=True,text=True,timeout=60)
                    self.assertEqual(result.returncode,0,result.stdout+result.stderr)
                print(result.stdout.strip())
        print(f'Validated {len(variants)} selected source variants across {len(target_ids())} targets')


if __name__ == '__main__':
    unittest.main()
