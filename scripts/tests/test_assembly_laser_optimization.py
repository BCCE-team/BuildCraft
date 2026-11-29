#!/usr/bin/env python3
"""Exercise the selected Assembly Table and Laser tick logic without a game runtime."""
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
from source_config import target_ids
from source_lookup import read_materialized_java


def method(source, signature):
    start = source.index(signature)
    opening = source.index('{', start)
    depth, end = 1, opening + 1
    while depth:
        depth += (source[end] == '{') - (source[end] == '}')
        end += 1
    return source[start:end]


HARNESS = r'''import java.util.*;
public class SiliconTickProbe {
    enum EnumAssemblyRecipeState { POSSIBLE, SAVED, SAVED_ENOUGH, SAVED_ENOUGH_ACTIVE }
    enum Direction { NORTH, SOUTH }
    record BlockPos(int x) { long asLong() { return x; } }
    record GameProfile(UUID getId) {}
    static class GameProfileCompat { static UUID id(GameProfile p) { return p.getId(); } }
    static class AdvancementUtil {
        static boolean complete;
        static int attempts;
        static boolean tryUnlockAdvancement(UUID id, String advancement) { attempts++; return complete; }
    }
    static class Level {
        long time;
        Set<BlockPos> blocked = new HashSet<>(), unloaded = new HashSet<>();
        long getGameTime() { return time; }
        boolean isLoaded(BlockPos p) { return !unloaded.contains(p); }
        boolean isEmptyBlock(BlockPos p) { return !blocked.contains(p); }
    }
    static class PositionUtil {
        static List<BlockPos> getAllOnPath(BlockPos from, BlockPos to) {
            List<BlockPos> result = new ArrayList<>();
            for (int x = from.x(); x > to.x();) result.add(new BlockPos(--x));
            return result;
        }
    }
    static class Recipe { boolean enough = true; }
    static class ApiAssemblyRecipeAdapter extends Recipe {}
    record AssemblyInstruction(Recipe recipe) {}
    static class Table {
        static final long STATE_RECHECK_INTERVAL = 20L;
        static final int NET_GUI_DATA = 1;
        static final String ADVANCEMENT = "precision_crafting";
        boolean statesDirty = true, hasDynamicRecipes;
        GameProfile advancementAwardedFor;
        GameProfile owner = new GameProfile(UUID.randomUUID());
        GameProfile getOwner() { return owner; }
        final Level level = new Level();
        final BlockPos worldPosition = new BlockPos(0);
        final Map<AssemblyInstruction, EnumAssemblyRecipeState> recipesStates = new LinkedHashMap<>();
        int checks, dynamicChecks, packets;
        boolean dirtyDuringCallback;
        boolean canConsume(AssemblyInstruction i, boolean simulate) {
            if (i.recipe instanceof ApiAssemblyRecipeAdapter) dynamicChecks++; else checks++;
            if (dirtyDuringCallback) statesDirty = true;
            return i.recipe.enough;
        }
        void sendNetworkGuiUpdate(int id) { packets++; }
        void refresh() { boolean changed = false;
        STATE_LOOP
        ACTIVE_RECIPE
        AWARD_METHOD
    }
    static class Laser {
        static final long MIN_RESCAN_INTERVAL = 10L;
        boolean levelHasUpdated = true;
        long lastScanTime = Long.MIN_VALUE;
        Direction lastScanSide;
        final Level level = new Level();
        final BlockPos worldPosition = new BlockPos(0);
        RESCAN_METHOD
        PATH_METHOD
    }
    static void check(boolean b, String m) { if (!b) throw new AssertionError(m); }
    public static void main(String[] args) {
        Table t = new Table(); Recipe r = new Recipe(); AssemblyInstruction i = new AssemblyInstruction(r);
        t.recipesStates.put(i, EnumAssemblyRecipeState.SAVED); t.refresh();
        check(t.getActiveRecipe() == i && t.checks == 1 && t.packets == 1, "initial recipe activation");
        for (int tick = 1; tick < 20; tick++) { t.level.time = tick; t.refresh(); }
        check(t.checks == 1 && t.packets == 1, "stable recipe rescanned");
        t.level.time = 20; r.enough = false; t.refresh();
        check(t.getActiveRecipe() == null && t.checks == 2 && t.packets == 2, "periodic fallback");
        t.level.time = 21; r.enough = true; t.statesDirty = true; t.refresh();
        check(t.getActiveRecipe() == i && t.checks == 3, "inventory invalidation");
        ApiAssemblyRecipeAdapter api = new ApiAssemblyRecipeAdapter(); AssemblyInstruction j = new AssemblyInstruction(api);
        t.recipesStates.put(j, EnumAssemblyRecipeState.SAVED); t.statesDirty = true; t.refresh();
        int nativeChecks = t.checks, apiChecks = t.dynamicChecks;
        t.level.time = 22; api.enough = false; t.refresh();
        check(t.recipesStates.get(j) == EnumAssemblyRecipeState.SAVED && t.dynamicChecks == apiChecks + 1
            && t.checks == nativeChecks, "dynamic API recipe must remain live without rechecking static recipes");
        t.dirtyDuringCallback = true; t.refresh(); check(t.statesDirty, "lost reentrant invalidation");
        t.awardPrecisionCrafting(); t.awardPrecisionCrafting();
        check(AdvancementUtil.attempts == 2, "offline/missing advancement must retry");
        AdvancementUtil.complete = true; t.awardPrecisionCrafting(); t.awardPrecisionCrafting();
        check(AdvancementUtil.attempts == 3, "completed advancement must not repeat");
        t.owner = new GameProfile(UUID.randomUUID()); t.awardPrecisionCrafting();
        check(AdvancementUtil.attempts == 4, "changed owner must be considered");
        Laser l = new Laser(); Direction side = Direction.NORTH;
        check(l.shouldRescan(1, side), "initial scan"); l.lastScanTime = 1; l.lastScanSide = side;
        for (int tick = 2; tick < 11; tick++) check(!l.shouldRescan(tick, side), "event rescan burst");
        check(l.shouldRescan(11, side), "deferred rescan");
        check(l.shouldRescan(2, Direction.SOUTH), "rotation must bypass cooldown");
        check(l.shouldRescan(0, side), "clock reset");
        l.levelHasUpdated = false; check(!l.shouldRescan(99, side) && l.shouldRescan(100, side), "periodic scan");
        BlockPos target = new BlockPos(4); l.level.blocked.add(l.worldPosition);
        l.level.blocked.add(target); check(l.isTargetPathClear(target), "laser and target endpoints are exempt");
        l.level.blocked.add(new BlockPos(2)); check(!l.isTargetPathClear(target), "occluded target");
        l.level.blocked.remove(new BlockPos(2)); l.level.unloaded.add(new BlockPos(2));
        check(!l.isTargetPathClear(target), "unloaded intermediate cell");
        l.level.unloaded.clear(); l.level.unloaded.add(target); check(!l.isTargetPathClear(target), "unloaded target");
    }
}
'''


class AssemblyLaserOptimizationTest(unittest.TestCase):
    def test_selected_tick_logic(self):
        if not shutil.which('javac') or not shutil.which('java'):
            self.skipTest('JDK required')
        fixtures = {}
        for target in target_ids():
            base = 'src/main/java/buildcraft/'
            table = read_materialized_java(target, base + 'silicon/tile/TileAssemblyTable.java')
            laser = read_materialized_java(target, base + 'silicon/tile/TileLaser.java')
            advancement = read_materialized_java(target, base + 'lib/misc/AdvancementUtil.java')
            self.assertIn('return !verifyCompletion || tracker.getOrStartProgress(advancement).isDone();', advancement, target)
            self.assertIn('connected.connection != null && awardAdvancement(connected, advancementName, true)', advancement, target)
            self.assertIn('if (position == null || (levelHasUpdated && !isTargetPathClear(position))) return null;', laser, target)
            self.assertIn('!targetPositions.contains(targetPos)', laser, target)
            self.assertIn('statesDirty = true;', method(table, 'private void activateNextRecipe()'), target)
            self.assertNotIn('@Override\n    private void awardPrecisionCrafting()', table, target)
            update = method(table, 'private void updateRecipes()')
            fixture = HARNESS.replace('STATE_LOOP', update[update.index('boolean checkAll ='):])
            fixture = fixture.replace('ACTIVE_RECIPE', method(table, 'private AssemblyInstruction getActiveRecipe()'))
            fixture = fixture.replace('AWARD_METHOD', method(table, 'private void awardPrecisionCrafting()').replace('com.mojang.authlib.GameProfile', 'GameProfile'))
            fixture = fixture.replace('RESCAN_METHOD', method(laser, 'private boolean shouldRescan('))
            fixture = fixture.replace('PATH_METHOD', method(laser, 'private boolean isTargetPathClear('))
            fixtures.setdefault(fixture, []).append(target)
        with tempfile.TemporaryDirectory(prefix='bcce-silicon-ticks-') as tmp:
            path = Path(tmp) / 'SiliconTickProbe.java'
            for fixture, targets in fixtures.items():
                with self.subTest(targets=targets):
                    path.write_text(fixture, encoding='utf-8')
                    result = subprocess.run(['javac', '--release', '17', str(path)], cwd=tmp, capture_output=True, text=True, timeout=30)
                    self.assertEqual(0, result.returncode, result.stderr)
                    result = subprocess.run(['java', '-cp', tmp, 'SiliconTickProbe'], cwd=tmp, capture_output=True, text=True, timeout=30)
                    self.assertEqual(0, result.returncode, result.stderr)


if __name__ == '__main__':
    unittest.main()
