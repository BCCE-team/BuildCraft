"""Protect the original chocolate palette and dynamic liquid behavior."""
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]


@unittest.skipUnless(shutil.which("javac") and shutil.which("java"), "JDK required")
class ChristmasPetroleumTests(unittest.TestCase):
    def test_upstream_palettes_and_off_mode(self):
        java = ROOT / "source-shared/src/main/java/buildcraft/energy/event"
        probe = """package buildcraft.energy.event;
        public final class Probe {
            private static void require(boolean value) {
                if (!value) throw new AssertionError();
            }

            public static void main(String[] args) {
                String[] families = {
                    "oil", "oil_residue", "oil_heavy", "oil_dense", "oil_distilled",
                    "fuel_dense", "fuel_mixed_heavy", "fuel_light",
                    "fuel_mixed_light", "fuel_gaseous"
                };
                int[] light = {
                    0xC07534, 0xD48239, 0xD48239, 0xD48239, 0xC07534,
                    0x4F332F, 0x88442D, 0x9B6139, 0xC07534, 0xD6C990
                };
                int[] dark = {
                    0x5A1D0C, 0xD87D33, 0x5A1D0C, 0x300E05, 0x8A3D1C,
                    0x300E05, 0x5A1D0C, 0x945931, 0xB3682C, 0xCFBF8E
                };
                for (int i = 0; i < families.length; i++) {
                    var palette = ChristmasPetroleum.palette(families[i]);
                    require(palette.light() == light[i] && palette.dark() == dark[i]);
                    ChristmasMode.apply("always");
                    require(ChristmasPetroleum.active(palette));
                    require(ChristmasPetroleum.density(palette, -300) == 300);
                    require(ChristmasPetroleum.density(palette, 750) == 750);
                    ChristmasMode.apply("disabled");
                    require(!ChristmasPetroleum.active(palette));
                    require(ChristmasPetroleum.density(palette, -300) == -300);
                }
                ChristmasMode.apply("always");
                require(ChristmasPetroleum.palette("water") == null);
                require(ChristmasPetroleum.density(null, -300) == -300);
            }
        }
        """
        with tempfile.TemporaryDirectory() as work:
            runner = Path(work) / "Probe.java"
            runner.write_text(probe, encoding="utf-8")
            subprocess.run(
                ["javac", "-d", work, str(java / "ChristmasMode.java"),
                 str(java / "ChristmasPetroleum.java"), str(runner)],
                text=True, capture_output=True, check=True,
            )
            subprocess.run(
                ["java", "-cp", work, "buildcraft.energy.event.Probe"],
                text=True, capture_output=True, check=True,
            )
