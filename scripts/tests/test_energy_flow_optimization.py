#!/usr/bin/env python3
"""Offline regression probes for the actual selected MJ/FE server tick methods.

The doubles below model pipe neighbours, consumers and routing callbacks; this
is not a loader/Minecraft integration test. Compile the production methods for
all maintained source variants and exercise them without a game runtime.
"""
from pathlib import Path
import hashlib
import subprocess
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
from source_config import target_ids
from source_lookup import read_materialized_java

BASE = ROOT / 'source-shared/src/main/java/buildcraft'


def method(source, signature):
    start = source.index(signature)
    opening = source.index('{', start)
    depth = 1
    end = opening + 1
    while depth:
        depth += (source[end] == '{') - (source[end] == '}')
        end += 1
    return source[start:end]


def flow_class(source, mj):
    number = 'long' if mj else 'int'
    name = 'PipeFlowPower' if mj else 'PipeFlowForgeEnergy'
    extra = 'long powerResistance;' if mj else 'int resistancePpm, lossRemainder;'
    sink = '''IMjReceiver getPowerSink(Direction face) { return pipe.getHolder().pipe.sinks.get(face); }''' if mj else '''EnergyStorage nativeEnergy(Direction face) { return pipe.getHolder().pipe.sinks.get(face); }'''
    methods = []
    tick = method(source, 'public void onTick()')
    # The unchanged client animation prefix requires actual Minecraft vectors.
    methods.append('public void onTick() {\n' + tick[tick.index('        step();'):])
    for signature in ('private boolean isIdle()', 'private void distributePower()',
                      'private void updatePowerDisplay()', 'private void pollLocalConsumers()',
                      'private void propagatePowerRequests()', 'private void syncPowerDisplay()',
                      'private void step()', 'private void requestPower(',
                      'public '+number+' getPowerRequested(',
                      'private '+number+' effectiveResistance()', 'private '+number+' grossForLoss(',
                      'private static '+number+' saturatingAdd(', 'public boolean requiresPeriodicSave()'):
        methods.append(method(source, signature))
    if mj:
        for signature in ('private long sumOtherQueries(', 'private long applyResistance(', 'private long getInputForDelivered('):
            methods.append(method(source, signature))
    section = source[source.index('public class Section'):]
    section_methods = '\n'.join(method(section, signature) for signature in (
        'private boolean hasPendingState()', 'void step()', number+' getEffectivePowerQuery()',
        number+' receivePowerInternal('))
    # Count the actual method calls, not just results inferred from an idle flag.
    result = f'''
    static class {name} {{
        final IPipe pipe;
        static final Direction[] DIRECTIONS = Direction.values();
        final EnumMap<Direction, Section> sections = new EnumMap<>(Direction.class);
        final EnumFlow[] lastObservedFlows = new EnumFlow[6];
        final int[] lastObservedDisplayPower = new int[6];
        final Journal transferJournal = new Journal();
        final Tracker networkTracker = new Tracker();
        static final int NET_POWER_AMOUNTS = 2;
        long currentWorldTime = Long.MIN_VALUE;
        {number} maxPower = 10000;
        {extra}
        boolean disabled, isReceiver, networkUpdatePending;
        {number}[] transferQueries;
        int distributions, displays, polls, sectionSteps, sentPackets, extractions;
        {number} extractedRequest;
        {name}(Pipe pipe) {{
            this.pipe = pipe;
            pipe.flow = this;
            for (Direction side : DIRECTIONS) sections.put(side, new Section());
        }}
        void ensureConfigured() {{}}
        void sendPayload(int id) {{ sentPackets++; }}
        {number} apiPowerLimit(PowerMovementPhase phase, Direction side, {number} amount, boolean simulate) {{
            return amount;
        }}
        void tryExtractPower({number} amount, Direction side) {{ extractions++; extractedRequest = amount; }}
        {sink}
        class Section {{
            {number} powerQuery, nextPowerQuery, internalPower, internalNextPower;
            {number} debugPowerInput, debugPowerOutput, debugPowerOffered;
            int displayPower;
            EnumFlow displayFlow = EnumFlow.STATIONARY;
            final AverageInt powerAverage = new AverageInt(10);
            {section_methods}
        }}
        {' '.join(methods)}
    }}
'''
    for sig, count in (('private void distributePower() {', 'distributions'),
                       ('private void updatePowerDisplay() {', 'displays'),
                       ('private void pollLocalConsumers() {', 'polls'),
                       ('void step() {', 'sectionSteps')):
        result = result.replace(sig, sig+' '+count+'++;', 1)
    # Only the first "void step()" belongs to Section, as generated above.
    return (result.replace('buildcraft.api.v2.pipe.', '').replace('@Nullable ', '').replace('buildcraft.lib.compat.neoforge263.fluids.IFluidHandler.FluidAction', 'FluidAction'))


DOUBLES = r'''
import java.util.*;
import java.math.BigInteger;
import buildcraft.lib.logic.distribution.WeightedAllocation;
import buildcraft.lib.logic.energy.EnergyMath;
import buildcraft.lib.logic.energy.PipeEnergyLoss;
import buildcraft.lib.misc.data.AverageInt;

public class CLASSNAME {
    enum Direction { DOWN, UP, NORTH, SOUTH, WEST, EAST;
        Direction getOpposite() { return values()[ordinal() ^ 1]; }
    }
    enum EnumFlow { IN, OUT, STATIONARY }
    enum ConnectedType { TILE, PIPE, NONE }
    enum FluidAction { EXECUTE }
    enum PowerMovementPhase { SEND, RECEIVE, REQUEST }
    interface MjRouteComponent {}
    interface ExternalEnergyRouteComponent {}
    interface IPipeTransportPowerHook { long requestPower(Direction side, long amount); }
    interface IPipeTransportForgeEnergyHook { int requestPower(Direction side, int amount); }
    record MjAmount(long amount) {
        static final long MICRO_MJ_PER_MJ = 1000000;
        static MjAmount ofMicro(long amount) { return new MjAmount(amount); }
    }
    static class BCTransportConfig { static boolean energyLossEnabled; }
    static class Journal { void record() {} }
    static class Tracker { boolean ready = true; boolean markTimeIfDelay(World world) { return ready; } }
    static class World { long time; long getGameTime() { return time; } }
    interface IMjReceiver {
        boolean canReceive(); long getPowerRequested(); long receivePower(long offered, FluidAction action);
    }
    interface EnergyStorage { boolean canReceive(); int receiveEnergy(int offered, boolean simulate); }
    static class Consumer implements IMjReceiver, EnergyStorage {
        long demand, received, maxAccept = Long.MAX_VALUE;
        int pollCount;
        Consumer(long demand) { this.demand = demand; }
        public boolean canReceive() { return true; }
        public long getPowerRequested() { pollCount++; return demand; }
        public long receivePower(long offered, FluidAction action) {
            long accepted = Math.min(offered, maxAccept); received += accepted; return offered - accepted;
        }
        public int receiveEnergy(int offered, boolean simulate) {
            if (simulate) { pollCount++; return (int)Math.min(offered, demand); }
            int accepted = (int)Math.min(offered, maxAccept); received += accepted; return accepted;
        }
    }
    interface IPipe { Object getFlow(); boolean isConnected(Direction face);
        Holder getHolder(); IPipe getConnectedPipe(Direction face); Object getBehaviour(); ConnectedType getConnectedType(Direction face); }
    static class Pipe implements IPipe {
        static final Pipe EMPTY = new Pipe(new World());
        Object flow;
        final World world;
        final EnumMap<Direction, Pipe> neighbours = new EnumMap<>(Direction.class);
        final EnumMap<Direction, Consumer> sinks = new EnumMap<>(Direction.class);
        final EnumSet<Direction> connections = EnumSet.noneOf(Direction.class);
        final List<Object> components = new ArrayList<>();
        final Holder holder;
        int routeCalls;
        Direction blocked;
        Pipe(World world) { this.world=world; holder=new Holder(this); }
        public Object getFlow() { return flow; }
        public boolean isConnected(Direction face) { return connections.contains(face); }
        public Holder getHolder() { return holder; }
        public IPipe getConnectedPipe(Direction face) { return neighbours.get(face); }
        public Object getBehaviour() { return null; }
        public ConnectedType getConnectedType(Direction face) {
            return sinks.containsKey(face) ? ConnectedType.TILE : neighbours.containsKey(face) ? ConnectedType.PIPE : ConnectedType.NONE;
        }
        List<Object> components() { return components; }
        Map<Direction, Long> weights(Set<Direction> candidates) {
            routeCalls++;
            var result = new EnumMap<Direction, Long>(Direction.class);
            for (Direction face : candidates) result.put(face, face==blocked ? 0L : 1L);
            return result;
        }
        Map<Direction, Long> applyMjRouting(Direction input, MjAmount amount, Set<Direction> candidates) { return weights(candidates); }
        Map<Direction, Long> applyExternalEnergyRouting(Direction input, long amount, Set<Direction> candidates) { return weights(candidates); }
        void sink(Direction face, Consumer consumer) { sinks.put(face,consumer); connections.add(face); }
        void link(Direction face, Pipe other) { neighbours.put(face,other); connections.add(face); other.neighbours.put(face.getOpposite(),this); other.connections.add(face.getOpposite()); }
    }
    record Holder(Pipe pipe) {
        World getPipeWorld() { return pipe.world; }
        IPipe getNeighbourPipe(Direction face) { return pipe.neighbours.getOrDefault(face, Pipe.EMPTY); }
        EnergyStorage getCapabilityFromPipe(Direction face, Object capability) { return pipe.getHolder().pipe.sinks.get(face); }
    }
    static class PlatformStorage { static EnergyStorage pipeEnergy(Holder holder, Direction face) { return holder.pipe.sinks.get(face); } }
    static class StorageAdapters { static EnergyStorage fromNativeEnergy(EnergyStorage storage) { return storage; } }
    static class CapUtil { static final Object CAP_FE = new Object(); }
    static class Capabilities { static class EnergyStorage { static final Object BLOCK = new Object(); } }
    static long checks;
    static void eq(long actual, long expected, String message) { checks++; if (actual != expected) throw new AssertionError(message+": "+actual+" != "+expected); }
    static void ok(boolean value, String message) { eq(value ? 1 : 0,1,message); }
'''


def cases(mj):
    name = 'PipeFlowPower' if mj else 'PipeFlowForgeEnergy'
    typ = 'long' if mj else 'int'
    bound = 'Long.MAX_VALUE' if mj else 'Integer.MAX_VALUE'
    resistance = 'powerResistance' if mj else 'resistancePpm'
    router = 'MjRouteComponent' if mj else 'ExternalEnergyRouteComponent'
    return f'''
    static void test{name}() {{
        World world = new World(); Pipe pipe = new Pipe(world);
        var flow = new {name}(pipe);
        Consumer empty = new Consumer(0); pipe.sink(Direction.UP, empty);
        flow.onTick();
        int initialPackets = flow.sentPackets, initialDistributions = flow.distributions, initialDisplays = flow.displays;
        for (int i=0;i<50;i++) {{ world.time++; flow.onTick(); }}
        eq(flow.polls,51,"local poll every tick"); eq(empty.pollCount,51,"consumer poll every tick");
        eq(flow.sectionSteps,0,"no empty section steps"); eq(flow.distributions,initialDistributions,"idle skips routing");
        eq(flow.displays,initialDisplays,"idle skips average computations"); eq(flow.sentPackets,initialPackets,"idle avoids packets");
        ok(flow.transferQueries==null,"idle avoids scratch array");
        // A consumer starts demanding energy, and a request reaches the upstream pipe on the original tick schedule.
        Pipe upstream = new Pipe(world); var upstreamFlow = new {name}(upstream); pipe.link(Direction.DOWN,upstream);
        empty.demand = 40; world.time++; flow.onTick();
        eq(flow.sections.get(Direction.UP).nextPowerQuery,40,"idle wakes from local request");
        eq(upstreamFlow.sections.get(Direction.UP).nextPowerQuery,0,"request not propagated prematurely");
        world.time++; flow.onTick();
        eq(upstreamFlow.sections.get(Direction.UP).nextPowerQuery,40,"request forwarded next tick");
        ok(flow.transferQueries!=null,"active demand allocated scratch");
        {typ}[] scratch=flow.transferQueries; world.time++; flow.onTick(); ok(scratch==flow.transferQueries,"reuse scratch");
        // Buffered input arriving outside the tick, including API transactions, must wake a previously idle pipe.
        world=new World(); pipe=new Pipe(world); flow=new {name}(pipe); flow.onTick();
        Consumer one=new Consumer(30), two=new Consumer(70); pipe.sink(Direction.UP,one); pipe.sink(Direction.NORTH,two);
        flow.sections.get(Direction.DOWN).internalNextPower=100;
        flow.sections.get(Direction.UP).nextPowerQuery=30; flow.sections.get(Direction.NORTH).nextPowerQuery=70;
        pipe.components.add(new Object()); world.time++; flow.onTick();
        eq(one.received,30,"first proportional share"); eq(two.received,70,"second proportional share");
        eq(pipe.routeCalls,0,"no route map for unrelated components"); ok(!flow.requiresPeriodicSave(),"buffers drained");
        // API routing remains authoritative when there is a matching route component.
        one.received=two.received=0; pipe.components.add(new {router}(){{}}); pipe.blocked=Direction.UP;
        flow.sections.get(Direction.DOWN).internalNextPower=100; world.time++; flow.onTick();
        eq(one.received,0,"addon blocked route"); eq(two.received,70,"addon eligible route"); eq(pipe.routeCalls,1,"addon callback invoked");
        // Preserve loss calculation and partial acceptance, then drain the display window and pending sync.
        world=new World(); pipe=new Pipe(world); flow=new {name}(pipe); flow.onTick();
        Consumer lossSink=new Consumer(1000); pipe.sink(Direction.UP,lossSink);
        BCTransportConfig.energyLossEnabled=true; flow.{resistance}=1000;
        flow.sections.get(Direction.DOWN).internalNextPower=1000; flow.sections.get(Direction.UP).nextPowerQuery=1000;
        world.time++; flow.onTick(); eq(lossSink.received,999,"loss unchanged");
        BCTransportConfig.energyLossEnabled=false; lossSink.demand=0; flow.networkTracker.ready=false;
        for (int i=0;i<15;i++) {{ world.time++; flow.onTick(); }}
        ok(flow.networkUpdatePending,"deferred final zero display still pending");
        ok(!flow.isIdle(),"pending sync prevents idle"); flow.networkTracker.ready=true; world.time++; flow.onTick();
        ok(flow.isIdle(),"display decay and synchronization finish");
        // Reject part of the transfer: only energy actually consumed and the corresponding loss are debited.
        world=new World(); pipe=new Pipe(world); flow=new {name}(pipe);
        Consumer partial=new Consumer(1000); partial.maxAccept=500; pipe.sink(Direction.UP,partial);
        BCTransportConfig.energyLossEnabled=true; flow.{resistance}=1000;
        flow.sections.get(Direction.DOWN).internalNextPower=1000; flow.sections.get(Direction.UP).nextPowerQuery=1000;
        flow.onTick(); eq(partial.received,500,"partial delivery");
        eq(flow.sections.get(Direction.DOWN).internalPower,{499 if mj else 500},"partial gross debit");
        {'' if mj else 'eq(flow.lossRemainder,500000,"fractional remainder only for accepted amount");'}
        BCTransportConfig.energyLossEnabled=false;
        // An actual pipe-to-pipe transfer wakes a remote pipe without a special sleeping flag.
        world=new World(); pipe=new Pipe(world); flow=new {name}(pipe);
        Pipe remote=new Pipe(world); var remoteFlow=new {name}(remote); pipe.link(Direction.UP,remote);
        remoteFlow.onTick(); flow.sections.get(Direction.DOWN).internalNextPower=55;
        flow.sections.get(Direction.UP).nextPowerQuery=55; flow.onTick();
        eq(remoteFlow.sections.get(Direction.DOWN).internalNextPower,55,"remote buffer accepted");
        ok(!remoteFlow.isIdle(),"remote receive wakes idle flow");
        // Overflow-safe sum excluding the ingress side; test the fallback and stale disconnected entries.
        world=new World(); pipe=new Pipe(world); flow=new {name}(pipe); flow.maxPower={bound};
        pipe.connections.addAll(EnumSet.allOf(Direction.class));
        flow.sections.get(Direction.DOWN).powerQuery={bound}; flow.sections.get(Direction.UP).powerQuery=7;
        flow.sections.get(Direction.NORTH).powerQuery=11; flow.propagatePowerRequests();
        eq(flow.transferQueries[Direction.DOWN.ordinal()],18,"exclude huge ingress from saturated total");
        eq(flow.transferQueries[Direction.UP.ordinal()],{bound},"clamp other huge demands");
        pipe.connections.remove(Direction.DOWN); flow.propagatePowerRequests();
        eq(flow.transferQueries[Direction.DOWN.ordinal()],0,"clear reused disconnected entry");
        // Same-side return is FE-only, as in the original distribution algorithm.
        world=new World(); pipe=new Pipe(world); flow=new {name}(pipe); Consumer same=new Consumer(80);
        pipe.sink(Direction.DOWN,same); flow.sections.get(Direction.DOWN).internalNextPower=80;
        flow.sections.get(Direction.DOWN).nextPowerQuery=80; flow.onTick();
        eq(same.received,{0 if mj else 80},"same-side transfer policy");
    }}
'''


ARITHMETIC = r'''
    static void arithmetic() {
        Random rng = new Random(0xBCCE);
        for (int round=0;round<10000;round++) {
            WeightedAllocation allocation=new WeightedAllocation();
            BigInteger remaining=BigInteger.ZERO;
            long[] demands=new long[6], weights=new long[6];
            for (int i=0;i<6;i++) {
                demands[i]=round%2==0 ? rng.nextInt(256000001) : rng.nextLong() & Long.MAX_VALUE;
                weights[i]=round%2==0 ? rng.nextInt(5) : rng.nextLong() & Long.MAX_VALUE;
                allocation.add(demands[i],weights[i]);
                remaining=remaining.add(BigInteger.valueOf(demands[i]).multiply(BigInteger.valueOf(weights[i])));
            }
            long available=round%2==0 ? rng.nextInt(256000001) : rng.nextLong() & Long.MAX_VALUE;
            for (int i=0;i<6;i++) {
                BigInteger term=BigInteger.valueOf(demands[i]).multiply(BigInteger.valueOf(weights[i]));
                long expected=0;
                if (available>0 && term.signum()>0 && remaining.signum()>0) {
                    expected=BigInteger.valueOf(available).multiply(term).divide(remaining).longValue();
                    remaining=remaining.subtract(term);
                }
                eq(allocation.offer(available,demands[i],weights[i]),expected,"exact weighted allocation");
                eq(allocation.hasDemand()?1:0,remaining.signum()>0?1:0,"denominator parity");
                // Simulate rejected or partially accepted offers, as in a real pipe.
                available-=expected/2;
            }
        }
        AverageInt average = new AverageInt(10);
        ok(average.isEmpty(),"new average empty"); average.push(7); ok(!average.isEmpty(),"pending sample");
        average.tick(); average.push(-7); average.tick();
        eq((long)average.getAverage(),0,"nonempty samples can cancel"); ok(!average.isEmpty(),"cancelled sum is not empty");
        for (int i=0;i<10;i++) average.tick(); ok(average.isEmpty(),"rolling window expired");
        average.push(1); average.clear(); ok(average.isEmpty(),"clear resets pending and rolling state");
    }
'''


class EnergyFlowOptimization(unittest.TestCase):
    def test_selected_tick_methods_and_exact_allocation(self):
        classes = {}
        for target in target_ids():
            sources = [read_materialized_java(target, 'src/main/java/buildcraft/transport/pipe/flow/'+name+'.java')
                       for name in ('PipeFlowPower', 'PipeFlowForgeEnergy')]
            generated = flow_class(sources[0], True) + flow_class(sources[1], False)
            digest = hashlib.sha256(generated.encode()).hexdigest()
            classes.setdefault(digest, (generated, []))[1].append(target)
        with tempfile.TemporaryDirectory(prefix='bcce-energy-optimization-') as td:
            work = Path(td)
            files = [BASE/'lib/logic/distribution/WeightedAllocation.java', BASE/'lib/logic/energy/EnergyMath.java',
                     BASE/'lib/logic/energy/PipeEnergyLoss.java', BASE/'lib/misc/data/AverageInt.java']
            for i, (generated, targets) in enumerate(classes.values()):
                name = 'EnergyFlowProbe'+str(i)
                main = 'public static void main(String[] args) { testPipeFlowPower(); testPipeFlowForgeEnergy(); '
                if i == 0: main += 'arithmetic(); '
                main += 'System.out.println("'+', '.join(targets)+': "+checks+" checks passed"); } }'
                path = work/(name+'.java')
                path.write_text(DOUBLES.replace('CLASSNAME', name)+generated+cases(True)+cases(False)+ARITHMETIC+main, encoding='utf-8')
                files.append(path)
            subprocess.run(['javac','--release','17','-d',td,*map(str, files)], check=True, timeout=60)
            for i in range(len(classes)):
                subprocess.run(['java','-cp',td,'EnergyFlowProbe'+str(i)], check=True, timeout=30)


if __name__ == '__main__':
    unittest.main(verbosity=2)
