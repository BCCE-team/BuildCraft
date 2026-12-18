package buildcraft.energy.create;

import buildcraft.lib.internal.enums.EnumPowerStage;

/** Optional-mod-independent motor status for the renderer and overlay integrations. */
public interface CreateMotorTelemetry {
    long storedMj();
    int signedRpm();
    float generatedRpm();
    double heatCelsius();

    default EnumPowerStage heatStage() {
        double ambient = MotorHeat.toCelsius(MotorHeat.COLD);
        double level = (heatCelsius() - ambient) / (MotorHeat.toCelsius(MotorHeat.MAX_ENGINE) - ambient);
        if (level < 0.25) return EnumPowerStage.BLUE;
        if (level < 0.50) return EnumPowerStage.GREEN;
        if (level < 0.75) return EnumPowerStage.YELLOW;
        // A redstone-style source cannot reach the native overheat stage.
        return EnumPowerStage.RED;
    }
}
