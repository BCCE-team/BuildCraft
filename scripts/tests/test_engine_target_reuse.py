#!/usr/bin/env python3
"""Exercise the production engine transfer phase for all effective source targets."""
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from source_config import target_ids
from source_lookup import read_materialized_java


def method(source, signature):
    start = source.index(signature)
    opening = source.index('{', start)
    end, depth = opening + 1, 1
    while depth:
        depth += (source[end] == '{') - (source[end] == '}')
        end += 1
    return source[start:end]


HARNESS = r'''public class EngineTargetProbe {
    enum Direction { EAST, WEST }
    enum OperationMode { SIMULATE, EXECUTE }
    static class Level {}
    record MjAmount(long microMj) { static MjAmount ofMicro(long n) { return new MjAmount(n); } }
    record MjTransferResult(MjAmount transferred) {}
    static class MjPort {
        long received, limit = 100;
        int simulations, executions;
        boolean fail;
        MjTransferResult insert(MjAmount offered, OperationMode mode) {
            long accepted = Math.min(offered.microMj(), limit);
            if (mode == OperationMode.SIMULATE) simulations++;
            else {
                executions++;
                if (fail) throw new IllegalStateException("receiver failed");
                received += accepted;
            }
            return new MjTransferResult(MjAmount.ofMicro(accepted));
        }
    }
    Direction currentDirection = Direction.EAST;
    Level level = new Level();
    MjPort east, west;
    long power = 1000;
    int lookups, progressPart;
    double progress;
    boolean pulsed, isRedstonePowered = true, isPumping, active = true;
    static final int NET_RENDER_DATA = 1;
    MjPort getPortToPower(Direction side) { lookups++; return side == Direction.EAST ? east : west; }
    boolean isPulsedPowerReceiver(Direction side) { return pulsed; }
    double getPistonSpeed() { return 0.125; }
    boolean isActive() { return active; }
    void setPumping(boolean pumping) { isPumping = pumping; }
    void sendNetworkUpdate(int id) {}
    long maxPowerExtracted() { return 100; }
    long extractPower(long min, long max, boolean execute) {
        long taken = Math.min(power, max);
        if (taken < min) return 0;
        if (execute) power -= taken;
        return taken;
    }
    /*METHODS*/
    void tick() { /*TRANSFER*/ }
    static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
    public static void main(String[] args) {
        var e = new EngineTargetProbe();
        e.east = new MjPort(); e.east.limit = 37;
        e.tick();
        check(e.lookups == 1 && e.east.received == 37 && e.power == 963, "continuous partial transfer");
        check(e.east.simulations == 2 && e.east.executions == 1, "simulate/execute calls preserved");
        check(!e.reusingPowerTarget && e.powerTarget == null && e.powerTargetLevel == null, "scope cleared");
        MjPort old = e.east; e.east = new MjPort();
        e.tick(); check(e.lookups == 2 && old.received == 37 && e.east.received == 100, "fresh next tick");
        e.beginPowerTargetReuse();
        check(e.getUpdatePowerTarget() == e.east, "first resolution");
        int n = e.lookups;
        check(e.getUpdatePowerTarget() == e.east && e.lookups == n, "same-side reuse");
        e.getPortToPower(Direction.EAST); check(e.lookups == n + 1, "public probe remains fresh");
        e.currentDirection = Direction.WEST; e.west = new MjPort();
        check(e.getUpdatePowerTarget() == e.west && e.lookups == n + 2, "direction invalidates");
        e.level = new Level();
        check(e.getUpdatePowerTarget() == e.west && e.lookups == n + 3, "level invalidates");
        e.endPowerTargetReuse();
        var missing = new EngineTargetProbe(); missing.tick();
        check(missing.lookups == 1, "negative lookup cached");
        missing.east = new MjPort(); missing.tick();
        check(missing.lookups == 2 && missing.east.received == 100, "missing endpoint recovered");
        var pulse = new EngineTargetProbe(); pulse.east = new MjPort(); pulse.pulsed = true;
        for (int i = 0; i < 5; i++) pulse.tick();
        check(pulse.east.received == 0 && pulse.lookups == 1, "no transfer before midpoint");
        pulse.tick(); check(pulse.east.received == 100 && pulse.lookups == 2, "one midpoint pulse");
        pulse.tick(); check(pulse.east.received == 100, "no continuous transfer to pulsed receiver");
        var broken = new EngineTargetProbe(); broken.east = new MjPort(); broken.east.fail = true;
        try { broken.tick(); throw new AssertionError("missing exception"); }
        catch (IllegalStateException expected) {}
        check(!broken.reusingPowerTarget && !broken.powerTargetResolved && broken.powerTarget == null
            && broken.powerTargetLevel == null && broken.power == 1000, "exception clears cache, no debit");
        broken.east = new MjPort(); broken.tick();
        check(broken.lookups == 2 && broken.east.received == 100, "recovery after callback failure");
        var idle = new EngineTargetProbe(); idle.isRedstonePowered = false; idle.tick();
        check(idle.lookups == 0, "inactive engine does not resolve a port");
    }
}
'''


class EngineTargetReuseTest(unittest.TestCase):
    def test_all_effective_engine_transfer_phases(self):
        if not shutil.which('javac') or not shutil.which('java'):
            self.skipTest('JDK required')
        variants = {}
        for target in target_ids():
            source = read_materialized_java(target, 'src/main/java/buildcraft/lib/engine/TileEngineBase_BC8.java')
            start = source.index('    // Only the engine\'s own transfer phase uses this cache.')
            end = source.index('    protected long getPowerToExtract(boolean doExtract)', start)
            helpers = source[start:end]
            helpers += method(source, 'protected long getPowerToExtract(boolean doExtract)')
            helpers += '\n' + method(source, 'protected void sendPower()')
            if 'protected boolean canStartPistonStroke()' in source:
                helpers += '\n' + method(source, 'protected boolean canStartPistonStroke()')
            start = source.index('        beginPowerTargetReuse();', source.index('public void update()'))
            end = source.index('\n        if (!overheat) {', start)
            transfer = source[start:end]
            self.assertIn('finally {\n            endPowerTargetReuse();', transfer, target)
            variants.setdefault((helpers, transfer), []).append(target)
        for (helpers, transfer), targets in variants.items():
            with self.subTest(targets=targets), tempfile.TemporaryDirectory() as tmp:
                path = Path(tmp) / 'EngineTargetProbe.java'
                path.write_text(HARNESS.replace('/*METHODS*/', helpers).replace('/*TRANSFER*/', transfer), encoding='utf-8')
                for args in (['javac', '--release', '17', str(path)], ['java', '-cp', tmp, 'EngineTargetProbe']):
                    result = subprocess.run(args, capture_output=True, text=True, timeout=30)
                    self.assertEqual(result.returncode, 0, result.stdout + result.stderr)


if __name__ == '__main__':
    unittest.main()
