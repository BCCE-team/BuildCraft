#!/usr/bin/env python3
"""Exercise the actual collision reconciliation schedule from each quarry implementation."""
from __future__ import annotations

import shutil
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
from source_config import load_properties, target_layout
from source_layout import resolve_effective_source


def method(source, name):
    start = source.index(name)
    opening = source.index('{', start)
    depth, end = 1, opening + 1
    while depth:
        depth += (source[end] == '{') - (source[end] == '}')
        end += 1
    return source[start:end]


HARNESS = '''import java.util.*;
public class QuarrySchedule {
    record BlockPos(int x, int y, int z) {
        int getX() { return x; } int getY() { return y; } int getZ() { return z; }
    }
    record Vec3(double x, double y, double z) {}
    static class Level {
        boolean isClientSide; long time;
        boolean isClientSide() { return isClientSide; }
        long getGameTime() { return time; }
    }
    static class Frame { boolean initialized = true; boolean isInitialized() { return initialized; } }
    private final Frame frameBox = new Frame();
    private Level level = new Level();
    private Vec3 drillPos;
    private final Set<BlockPos> collisionBlockPoses = new HashSet<>();
    private final Set<BlockPos> placed = new HashSet<>();
    private int reconciliations;
    private void updateQuarryCollisionBlocks() {
        reconciliations++;
        collisionBlockPoses.clear(); placed.clear();
        if (drillPos != null && frameBox.isInitialized()) {
            var pos = new BlockPos(floorToBlock(drillPos.x), floorToBlock(drillPos.y), floorToBlock(drillPos.z));
            collisionBlockPoses.add(pos); placed.add(pos);
        }
    }
    private void removeCollisionBlock(BlockPos pos) { placed.remove(pos); }
    static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
    public static void main(String[] args) {
        var q = new QuarrySchedule();
        var p = new BlockPos(-2, 4, 8);
        q.drillPos = new Vec3(-1.9, 4.1, 8.5);
        q.ensureCollisionBlocksCurrent();
        q.updateCollisionBlocksIfNeeded();
        check(q.reconciliations == 1 && q.placed.contains(p), "initial mask must be built once, including negative positions");
        q.placed.clear(); // simulate externally removed block
        for (int tick = 1; tick < 20; tick++) {
            q.level.time = tick;
            q.drillPos = new Vec3(-1.9 + tick * .04, 4.1, 8.5);
            for (int child = 0; child < 100; child++) q.ensureCollisionBlocksCurrent();
            q.updateCollisionBlocksIfNeeded();
            check(q.reconciliations == 1, "fractional motion rebuilt the mask");
        }
        q.level.time = 20;
        q.updateCollisionBlocksIfNeeded();
        check(q.reconciliations == 2 && q.placed.contains(p), "watchdog failed to restore removed block");
        q.drillPos = new Vec3(-1, 4, 8.5);
        q.ensureCollisionBlocksCurrent(); q.updateCollisionBlocksIfNeeded();
        check(q.reconciliations == 3 && q.placed.contains(new BlockPos(-1,4,8)), "cell crossing not reconciled immediately");
        q.collisionBlocksCurrent = false; // frame changed, same drill cell
        q.updateCollisionBlocksIfNeeded();
        check(q.reconciliations == 4, "frame invalidation ignored");
        q.drillPos = null; q.clearQuarryCollisionBlocks(); q.updateCollisionBlocksIfNeeded();
        check(q.reconciliations == 5 && q.placed.isEmpty(), "drill removal did not clear mask");
        q.level.time++;
        q.clearQuarryCollisionBlocks(); q.updateCollisionBlocksIfNeeded();
        check(q.reconciliations == 5, "idle null drill rescanned");
        q.drillPos = new Vec3(-1, 4, 8.5); q.updateCollisionBlocksIfNeeded();
        check(q.reconciliations == 6, "drill restart not reconciled");
        q.level.isClientSide = true; q.drillPos = new Vec3(1,4,8);
        q.ensureCollisionBlocksCurrent(); q.updateCollisionBlocksIfNeeded();
        check(q.reconciliations == 6, "client changed server collision blocks");
    }
'''


class QuarryCollisionReconcileTest(unittest.TestCase):
    def test_schedule_on_all_targets(self):
        if not shutil.which('javac') or not shutil.which('java'):
            self.skipTest('JDK required')
        props = load_properties()
        selected = {}
        for target in props['targets'].split(','):
            p = resolve_effective_source(target_layout(target, props), props,
                'src/main/java/buildcraft/builders/tile/TileQuarry.java')
            self.assertIsNotNone(p, target)
            selected.setdefault(p, []).append(target)
        for source, targets in selected.items():
            with self.subTest(targets=targets), tempfile.TemporaryDirectory() as temp:
                code = source.read_text()
                start = code.index('    private static final long COLLISION_RECHECK_TICKS')
                end = code.index('    private long nextCollisionBlocksCheckTick;', start) + len('    private long nextCollisionBlocksCheckTick;')
                fields = code[start:end]
                methods = [method(code, name) for name in (
                    'private void updateCollisionBlocksIfNeeded()', 'private boolean isCollisionDrillBlockCurrent()',
                    'private void reconcileCollisionBlocks(long now)', 'private void ensureCollisionBlocksCurrent()',
                    'private void clearQuarryCollisionBlocks()', 'private static int floorToBlock(double value)')]
                path = Path(temp) / 'QuarrySchedule.java'
                path.write_text(HARNESS + '\n' + fields + '\n' + '\n'.join(methods) + '\n}\n')
                subprocess.run(['javac', '--release', '17', str(path)], check=True, capture_output=True, text=True)
                subprocess.run(['java', '-cp', temp, 'QuarrySchedule'], check=True, capture_output=True, text=True)


if __name__ == '__main__':
    unittest.main()
