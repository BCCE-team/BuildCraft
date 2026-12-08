"""BC8 gas tick intervals and effective registry wiring across all targets."""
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
from minecraft_compat_fixture import parse_sources

REGISTRY = 'src/main/java/buildcraft/energy/BCEnergyFluids.java'
HELPER = 'src/main/java/buildcraft/energy/fluid/BCFluidFlowTiming.java'


class GasFlowTimingTests(unittest.TestCase):
    def test_registry_uses_shared_timing_in_every_target(self):
        for target in target_ids():
            with self.subTest(target=target), tempfile.TemporaryDirectory() as temp:
                code = read_materialized_java(target, REGISTRY)
                self.assertIn('import buildcraft.energy.fluid.BCFluidFlowTiming;', code)
                if target.endswith('-fabric'):
                    self.assertIn('.tickDelay(BCFluidFlowTiming.worldTickDelay(density, viscosity, heat))', code)
                    self.assertIn('.tickDelay(30).density(DATA[0][0])', code)
                else:
                    self.assertIn('.tickRate(BCFluidFlowTiming.worldTickDelay(boilAdjustedDensity, tempAdjustedViscosity, heat))', code)
                    self.assertIn('.tickRate(30)', code)
                self.assertIn('temperatureAdjustedViscosity / 200', read_materialized_java(target, HELPER))
                path = Path(temp) / 'BCEnergyFluids.java'
                path.write_text(code, encoding='utf8')
                self.assertIn('0 errors', parse_sources([path]))

    @unittest.skipUnless(shutil.which('javac') and shutil.which('java'), 'Java toolchain required')
    def test_original_gaseous_phases_and_unchanged_liquid_phases(self):
        with tempfile.TemporaryDirectory() as temp:
            path = Path(temp) / 'GasTimingProbe.java'
            path.write_text('''import buildcraft.energy.fluid.BCFluidFlowTiming;
public final class GasTimingProbe {
    public static void main(String[] args) {
        // BC8 petroleum table: density, base viscosity, boiling tier, expected tick rates.
        int[][] rows = {
            {900, 2000, 3, 30, 20, 10},
            {1200, 4000, 3, 30, 20, 10},
            {850, 1800, 3, 30, 20, 10},
            {950, 1600, 3, 30, 20, 10},
            {750, 1400, 2, 30, 20, 3},
            {600, 800, 2, 30, 20, 2},
            {700, 1000, 2, 30, 20, 2},
            {400, 600, 1, 30, 2, 1},
            {650, 900, 1, 30, 3, 2},
            {300, 500, 0, 2, 1, 1}
        };
        for (int[] row : rows) {
            for (int heat = 0; heat < 3; heat++) {
                int density = heat >= row[2] ? -row[0] : row[0];
                int viscosity = row[1] * (4 - heat) / 4;
                int actual = BCFluidFlowTiming.worldTickDelay(density, viscosity, heat);
                if (actual != row[3 + heat]) throw new AssertionError(density + ": " + actual);
            }
        }
        if (BCFluidFlowTiming.worldTickDelay(-300, 1, 0) != 1) throw new AssertionError("zero tick delay");
    }
}''', encoding='utf8')
            subprocess.run(['javac', '-d', temp, str(ROOT / 'source-shared' / HELPER), str(path)], check=True)
            subprocess.run(['java', '-cp', temp, 'GasTimingProbe'], check=True)


if __name__ == '__main__':
    unittest.main()
