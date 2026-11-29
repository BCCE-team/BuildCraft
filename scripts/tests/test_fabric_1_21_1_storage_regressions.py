#!/usr/bin/env python3
"""Guard the Fabric 1.21.1 neighbor and tank transaction downports.

The live FabricInfrastructureGameTests still exercises the native lookup and
real Fabric transaction lifecycle. These offline checks verify the maintained
source selection and execute the actual tank mutation methods and journal
against a deliberately small transaction API double.
"""
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
from source_layout import (load_properties, materialize_source_file,
                           resolve_effective_source, target_ids, target_layout)

PREFIX = 'src/main/java/buildcraft/'
DOWNPORT = ROOT / 'source-downports/1.21.X/1.21.1/fabric'
FILES = ('lib/engine/TileEngineBase_BC8.java', 'transport/tile/TilePipeHolder.java',
         'lib/fluid/Tank.java', 'lib/tile/TileBC_Neptune.java', 'factory/tile/TileTank.java')


def extract(source, signature):
    start = source.index(signature)
    opening = source.index('{', start)
    depth = 1
    end = opening + 1
    while depth:
        depth += (source[end] == '{') - (source[end] == '}')
        end += 1
    return source[start:end]


class FabricLegacyStorageRegressions(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.props = load_properties()
        cls.layout = target_layout('1.21.1-fabric', cls.props)
        cls.tmp = tempfile.TemporaryDirectory(prefix='bc-fabric-legacy-storage-')
        cls.addClassCleanup(cls.tmp.cleanup)
        cls.tree = Path(cls.tmp.name) / 'effective'
        for name in (*FILES, 'lib/compat/transfer/TransferJournal.java',
                     'lib/platform/storage/FabricStorageLookups.java'):
            rel = PREFIX + name
            source = resolve_effective_source(cls.layout, cls.props, rel)
            materialize_source_file(cls.layout, cls.props, rel, source, cls.tree / rel)

    def java(self, name):
        return (self.tree / (PREFIX + name)).read_text(encoding='utf-8')

    def test_downport_is_target_local(self):
        for name in FILES:
            rel = PREFIX + name
            for target in target_ids(self.props):
                with self.subTest(file=name, target=target):
                    selected = resolve_effective_source(target_layout(target, self.props), self.props, rel)
                    self.assertEqual(selected == DOWNPORT / rel, target == '1.21.1-fabric')

    def test_neighbor_notifications_use_actual_source_position(self):
        for name, count in ((FILES[0], 4), (FILES[1], 1)):
            calls = re.findall(r'level\.neighborChanged\([^;]+;', self.java(name))
            self.assertEqual(len(calls), count)
            for call in calls:
                self.assertTrue(call.endswith(', worldPosition);'), call)

    def test_native_tank_exposes_owned_column_not_an_independent_buffer(self):
        tile = self.java('factory/tile/TileTank.java')
        self.assertIn('caps.addFluidStorage(this, EnumPipePart.VALUES);', tile)
        provider = extract(tile, 'buildcraftFluidStorage(')
        self.assertIn('getCapability(CapUtil.CAP_FLUIDS, side)', provider)
        self.assertIn('FabricOwnedStorageAdapters.fluids(', provider)
        self.assertIn('handler, this::markChunkDirty', provider)
        self.assertIn('provider.buildcraftFluidStorage(side)', self.java('lib/platform/storage/FabricStorageLookups.java'))
        dirty = extract(self.java('lib/tile/TileBC_Neptune.java'), 'public void markChunkDirty()')
        self.assertLess(dirty.index('TransferJournal.defer'), dirty.index('setChanged()'))

    @unittest.skipUnless(shutil.which('javac') and shutil.which('java'), 'JDK required')
    def test_tank_mutations_and_real_journal_with_transaction_double(self):
        tank = self.java('lib/fluid/Tank.java')
        journal_field = tank.split('public class Tank implements IFluidHandlerAdv, IFluidHandler, IFluidTank {', 1)[1].split('public static final String DEFAULT_HELP_KEY', 1)[0]
        methods = '\n'.join(extract(tank, signature) for signature in (
            'public int fillInternal(FluidStack resource, FluidAction doFill)',
            'public FluidStack drainInternal(int maxDrain, FluidAction doDrain)',
            'public void setFluid(FluidStack residueFluid)',
        ))
        root = Path(self.tmp.name) / 'java-fixture'
        def put(name, text):
            path = root / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(text, encoding='utf-8')
        put('buildcraft/lib/compat/transfer/TransferJournal.java', self.java('lib/compat/transfer/TransferJournal.java'))
        put('net/fabricmc/fabric/api/transfer/v1/transaction/TransactionContext.java', '''package net.fabricmc.fabric.api.transfer.v1.transaction;
import java.util.function.Consumer;
public interface TransactionContext { void addOuterCloseCallback(Consumer<Boolean> cb); }
''')
        put('net/fabricmc/fabric/api/transfer/v1/transaction/base/SnapshotParticipant.java', '''package net.fabricmc.fabric.api.transfer.v1.transaction.base;
import net.fabricmc.fabric.api.transfer.v1.transaction.*;
public abstract class SnapshotParticipant<S> {
    protected abstract S createSnapshot(); protected abstract void readSnapshot(S value);
    protected void onFinalCommit() {}
    public final void updateSnapshots(TransactionContext ctx) { ((Transaction)ctx).record(this); }
    public final Object capture() { return createSnapshot(); }
    @SuppressWarnings("unchecked") public final void restore(Object old) { readSnapshot((S)old); }
    public final void finish() { onFinalCommit(); }
}
''')
        put('net/fabricmc/fabric/api/transfer/v1/transaction/Transaction.java', '''package net.fabricmc.fabric.api.transfer.v1.transaction;
import java.util.*; import java.util.function.Consumer;
import net.fabricmc.fabric.api.transfer.v1.transaction.base.SnapshotParticipant;
public final class Transaction implements TransactionContext, AutoCloseable {
    public enum Lifecycle { NONE, OPEN, OUTER_CLOSING, NESTED_CLOSING }
    private static Lifecycle lifecycle = Lifecycle.NONE;
    private static Transaction current;
    private final Transaction parent;
    private final Map<SnapshotParticipant<?>,Object> snapshots = new LinkedHashMap<>();
    private final List<Consumer<Boolean>> callbacks = new ArrayList<>();
    private boolean committed, closed;
    private Transaction(Transaction parent) { this.parent=parent; current=this; lifecycle=Lifecycle.OPEN; }
    public static Transaction openOuter() { if (current!=null) throw new IllegalStateException(); return new Transaction(null); }
    public static Transaction openNested(TransactionContext ctx) { if (ctx!=current) throw new IllegalStateException(); return new Transaction(current); }
    public static Lifecycle getLifecycle() { return lifecycle; }
    public static boolean isOpen() { return lifecycle!=Lifecycle.NONE; }
    public static TransactionContext getCurrentUnsafe() { if (lifecycle==Lifecycle.OUTER_CLOSING || lifecycle==Lifecycle.NESTED_CLOSING) throw new IllegalStateException("closing"); return current; }
    public void addOuterCloseCallback(Consumer<Boolean> cb) { if (parent!=null) parent.addOuterCloseCallback(cb); else callbacks.add(cb); }
    public void record(SnapshotParticipant<?> p) { if (current!=this || lifecycle!=Lifecycle.OPEN) throw new IllegalStateException(); snapshots.computeIfAbsent(p,k->k.capture()); }
    public void commit() { committed=true; close(); }
    public void close() {
        if (closed) return; closed=true;
        lifecycle=parent==null ? Lifecycle.OUTER_CLOSING : Lifecycle.NESTED_CLOSING;
        if (!committed) { snapshots.forEach((p,v)->p.restore(v)); }
        else if (parent!=null) snapshots.forEach(parent.snapshots::putIfAbsent);
        else snapshots.keySet().forEach(SnapshotParticipant::finish);
        if (parent==null) callbacks.forEach(cb->cb.accept(committed));
        current=parent; lifecycle=parent==null ? Lifecycle.NONE : Lifecycle.OPEN;
    }
}
''')
        put('Probe.java', '''import buildcraft.lib.compat.transfer.TransferJournal;
import net.fabricmc.fabric.api.transfer.v1.transaction.Transaction;
final class FluidStack {
    static final FluidStack EMPTY=new FluidStack(0,0);
    final int kind; int amount;
    FluidStack(int kind,int amount){this.kind=kind;this.amount=amount;}
    boolean isEmpty(){return kind==0 || amount<=0;} int getAmount(){return amount;}
    FluidStack copy(){return isEmpty()?EMPTY:new FluidStack(kind,amount);}
    FluidStack copyWithAmount(int n){return n<=0||isEmpty()?EMPTY:new FluidStack(kind,n);}
    void grow(int n){amount+=n;} void shrink(int n){amount-=n;} void setAmount(int n){amount=n;}
}
final class FluidCompatRegistry {
    static FluidStack canonicalize(FluidStack f){return f;}
    static boolean areEquivalent(FluidStack a,FluidStack b){return a.kind==b.kind;}
}
enum FluidAction { SIMULATE,EXECUTE; boolean simulate(){return this==SIMULATE;} boolean execute(){return this==EXECUTE;} }
final class Tank {
    FluidStack fluid=FluidStack.EMPTY; int capacity=1000; int notifications;
    boolean isFluidValid(FluidStack f){return fluid.isEmpty() || FluidCompatRegistry.areEquivalent(fluid,f);}
    void onContentsChanged(){TransferJournal.notifyAfterCommit(()->notifications++);}
''' + journal_field + methods + '''
}
public final class Probe {
    static void eq(int a,int b){if(a!=b)throw new AssertionError(a+" != "+b);}
    static FluidStack water(int n){return new FluidStack(1,n);}
    public static void main(String[] args){
        Tank tank=new Tank();
        eq(tank.fillInternal(water(400),FluidAction.SIMULATE),400);eq(tank.fluid.amount,0);
        try(Transaction outer=Transaction.openOuter()){
            try(Transaction child=Transaction.openNested(outer)){
                eq(tank.fillInternal(water(400),FluidAction.EXECUTE),400); child.commit();
            }
            eq(tank.fluid.amount,400);eq(tank.notifications,0);
        }
        eq(tank.fluid.amount,0);eq(tank.notifications,0);
        try(Transaction outer=Transaction.openOuter()){
            eq(tank.fillInternal(water(600),FluidAction.EXECUTE),600);
            try(Transaction child=Transaction.openNested(outer)){
                eq(tank.drainInternal(200,FluidAction.EXECUTE).amount,200);
                eq(tank.fluid.amount,400);
            }
            eq(tank.fluid.amount,600);eq(tank.notifications,0);outer.commit();
        }
        eq(tank.fluid.amount,600);eq(tank.notifications,1);
        try(Transaction outer=Transaction.openOuter()){
            tank.setFluid(water(900));eq(tank.fluid.amount,900);
        }
        eq(tank.fluid.amount,600);eq(tank.notifications,1);
        try(Transaction outer=Transaction.openOuter()){
            eq(tank.drainInternal(250,FluidAction.EXECUTE).amount,250);outer.commit();
        }
        eq(tank.fluid.amount,350);eq(tank.notifications,2);
        eq(tank.fillInternal(water(900),FluidAction.EXECUTE),650);eq(tank.fluid.amount,1000);eq(tank.notifications,3);
    }
}
''')
        files = sorted(map(str, root.rglob('*.java')))
        compiled = subprocess.run(['javac', '--release', '21', '-d', str(root / 'classes'), *files], capture_output=True, text=True, timeout=30)
        self.assertEqual(compiled.returncode, 0, compiled.stdout + compiled.stderr)
        executed = subprocess.run(['java', '-cp', str(root / 'classes'), 'Probe'], capture_output=True, text=True, timeout=30)
        self.assertEqual(executed.returncode, 0, executed.stdout + executed.stderr)


if __name__ == '__main__':
    unittest.main()
