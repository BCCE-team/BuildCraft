package buildcraft.energy.create;

import buildcraft.api.v2.OperationMode;
import buildcraft.api.v2.machine.HeatPort;
import buildcraft.api.v2.machine.HeatProfile;
import buildcraft.api.v2.machine.HeatState;

/** A native-style read-only heat endpoint: external machines cannot drive the motor's thermal cycle. */
final class MotorHeatPort implements HeatPort {
    private static final HeatProfile PROFILE = new HeatProfile(MotorHeat.toCelsius(MotorHeat.COLD),
        MotorHeat.toCelsius(MotorHeat.IDEAL), MotorHeat.toCelsius(MotorHeat.MAX_ENGINE));

    private final CreateMotorTelemetry motor;

    MotorHeatPort(CreateMotorTelemetry motor) {
        this.motor = motor;
    }

    @Override public HeatState heatState() {
        return new HeatState(motor.heatCelsius(), MotorHeat.CRITICAL_CELSIUS);
    }

    @Override public HeatProfile profile() { return PROFILE; }
    @Override public boolean canSetTemperature() { return false; }
    @Override public HeatState setTemperature(double temperature, OperationMode mode) {
        throw new UnsupportedOperationException("Create motor temperature is controlled by its power cycle");
    }
}
