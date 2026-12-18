package buildcraft.energy.create;

/** Common motor tuning, independent of Create and Minecraft. */
public final class MotorBalance {
    private MotorBalance() {}
    public static final long MICRO = 1_000_000L;
    public static final long BUFFER = 160 * MICRO;
    public static final float STRESS_PER_RPM = 16;
    public static final int STARTUP_TICKS = 10;
    public static final int DEFAULT_RPM = 32;

    public static int nextRpm(int rpm) {
        return switch (rpm) { case 16 -> 32; case 32 -> 64; case 64 -> 128; default -> 16; };
    }
    public static int validRpm(int rpm) {
        return rpm == 16 || rpm == 32 || rpm == 64 || rpm == 128 ? rpm : DEFAULT_RPM;
    }
    public static long cost(int rpm) { return validRpm(rpm) * MICRO / 8; }
    public static boolean canRun(long stored, int rpm, boolean running, boolean enabled) {
        return enabled && stored >= cost(rpm) * (running ? 1 : STARTUP_TICKS);
    }
    public static float shaftStep(float rpm) { return rpm * 0.3f; }
    // One stroke per revolution at low speed. Mechanical reduction above 75 RPM.
    public static float pistonStep(float rpm) { return Math.min(Math.abs(rpm), 75f) / 1200f; }
    public static float wrap(float value, float period) {
        return value - (float)Math.floor(value / period) * period;
    }
}
