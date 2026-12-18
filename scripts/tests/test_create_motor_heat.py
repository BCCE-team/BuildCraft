"""Executable motor thermal policy & effective-loader wiring checks."""
import pathlib
import subprocess
import sys
import tempfile
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "scripts"))
from source_config import load_properties, target_layout
from source_layout import effective_source_files

COMMON = ROOT / "source-shared/src/main/java"
TARGETS = ("1.19.2-forge", "1.20.1-forge", "1.21.1-neoforge")
JAVA = "src/main/java/buildcraft/energy/create"


class CreateMotorHeatTests(unittest.TestCase):
    def test_paid_heating_cooling_safe_ceiling_and_read_only_port(self):
        fixture = """
package buildcraft.energy.create;

import buildcraft.api.v2.OperationMode;
import buildcraft.lib.internal.enums.EnumPowerStage;

public final class MotorHeatFixture implements CreateMotorTelemetry {
    private int heat = MotorHeat.COLD;
    private float rpm;
    public long storedMj() { return 1000000; }
    public int signedRpm() { return 32; }
    public float generatedRpm() { return rpm; }
    public double heatCelsius() { return MotorHeat.toCelsius(heat); }

    private void tick(boolean producing, long tick) {
        rpm = producing ? 32 : 0;
        heat = MotorHeat.tick(heat, producing, tick);
    }

    private static void check(boolean condition, String reason) {
        if (!condition) throw new AssertionError(reason);
    }
    public static void main(String[] args) {
        var motor = new MotorHeatFixture();
        var port = new MotorHeatPort(motor);
        for (int tick = 0; tick < 16; tick++) motor.tick(false, tick);
        check(port.heatState().temperature() == 20.0, "redstone alone or idle must not heat the motor");
        motor.tick(true, 16);
        check(port.heatState().temperature() == 24.0, "first paid heat pulse is +4 degrees");
        motor.tick(true, 17);
        check(port.heatState().temperature() == 23.8, "running retains the native cooling step");
        motor.tick(false, 32);
        check(port.heatState().temperature() == 23.6, "unpaid tick cools, even at the heat pulse time");
        for (int tick = 33; tick < 16000; tick++) {
            motor.tick(true, tick);
            check(!port.heatState().critical(), "redstone-style motor must not overheat");
        }
        check(motor.heatCelsius() >= 201 && motor.heatCelsius() <= 204, "settles at the redstone heat limit");
        check(motor.heatStage() == EnumPowerStage.RED, "hot renderer stage is red");
        check(MotorHeat.fromCelsius(motor.heatCelsius()) == motor.heat, "heat must round-trip through NBT doubles");
        check(MotorHeat.fromCelsius(0) == MotorHeat.COLD, "legacy world data starts at ambient");
        check(MotorHeat.fromCelsius(Double.NaN) == MotorHeat.COLD, "invalid saved heat starts at ambient");
        check(MotorHeat.fromCelsius(300) == MotorHeat.REDSTONE_LIMIT, "high saved heat clamps to safe range");
        check(port.profile().minimum() == 20 && port.profile().ideal() == 100
            && port.profile().maximum() == 250 && !port.canSetTemperature(), "matches native read-only heat profile");
        for (OperationMode mode : OperationMode.values()) {
            try {
                port.setTemperature(125, mode);
                throw new AssertionError("thermal API must not mutate passive heat");
            } catch (UnsupportedOperationException expected) {}
        }
        for (int tick = 16000; tick < 17500; tick++) motor.tick(false, tick);
        check(motor.heatCelsius() == 20 && motor.heatStage() == EnumPowerStage.BLUE, "cool exactly to ambient");
    }
}
"""
        with tempfile.TemporaryDirectory() as td:
            fixture_path = pathlib.Path(td) / "MotorHeatFixture.java"
            interface_path = pathlib.Path(td) / "StringRepresentable.java"
            fixture_path.write_text(fixture)
            interface_path.write_text("package net.minecraft.util; public interface StringRepresentable { String getSerializedName(); }")
            paths = [fixture_path, interface_path, *(COMMON / relative for relative in (
                "buildcraft/energy/create/MotorHeat.java",
                "buildcraft/energy/create/MotorHeatPort.java",
                "buildcraft/energy/create/CreateMotorTelemetry.java",
                "buildcraft/lib/internal/enums/EnumPowerStage.java",
                "buildcraft/api/v2/OperationMode.java",
                "buildcraft/api/v2/machine/HeatPort.java",
                "buildcraft/api/v2/machine/HeatProfile.java",
                "buildcraft/api/v2/machine/HeatState.java",
            ))]
            subprocess.run(["javac", "--release", "17", "-d", td, *map(str, paths)], check=True)
            subprocess.run(["java", "-cp", td, "buildcraft.energy.create.MotorHeatFixture"], check=True)

    def test_live_heat_hooks_follow_committed_mj_and_sync_while_cooling(self):
        props = load_properties()
        for target in TARGETS:
            with self.subTest(target=target):
                paths = effective_source_files(target_layout(target, props), props)
                tile = paths[f"{JAVA}/TileCreateMotor.java"].read_text()
                self.assertIn("implements MjPortProvider, HeatPortProvider, CreateMotorTelemetry", tile)
                self.assertRegex(tile, r"battery\.extractPower\(MotorBalance\.cost\(targetRpm\)\)\)\s*\{\s*next = desired;")
                self.assertIn("MotorHeat.tick(heat, next != 0, level.getGameTime())", tile)
                self.assertIn("lastSyncedHeat != heat", tile)
                self.assertIn('tag.putDouble("MotorHeat", heatCelsius())', tile)
                self.assertIn('MotorHeat.fromCelsius(tag.getDouble("MotorHeat"))', tile)
                self.assertIn("Optional.of(nativeHeatPort)", tile)


if __name__ == "__main__":
    unittest.main()
