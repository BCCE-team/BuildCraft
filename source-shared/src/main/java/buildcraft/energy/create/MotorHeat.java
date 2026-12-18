package buildcraft.energy.create;

/** Passive thermal behavior matching the safe temperature range and cadence of the BC8 redstone engine. */
final class MotorHeat {
    static final int COLD = 200;
    static final int IDEAL = 1000;
    static final int MAX_ENGINE = 2500;
    static final int REDSTONE_LIMIT = COLD + (MAX_ENGINE - COLD) * 80 / 100;
    static final double CRITICAL_CELSIUS = 215.5;

    private MotorHeat() {}

    // Fixed tenths of a degree keep idle cooling and the temperature ceiling exact on every target.
    static int tick(int previous, boolean produced, long gameTime) {
        int cooled = Math.max(COLD, previous - 2);
        return produced && gameTime % 16 == 0 ? Math.min(REDSTONE_LIMIT, cooled + 40) : cooled;
    }

    static int fromCelsius(double celsius) {
        if (!Double.isFinite(celsius)) return COLD;
        return (int) Math.round(Math.max(toCelsius(COLD), Math.min(toCelsius(REDSTONE_LIMIT), celsius)) * 10);
    }

    static double toCelsius(int heat) {
        return heat / 10.0;
    }
}
