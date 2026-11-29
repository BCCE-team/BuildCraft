package buildcraft.lib.logic.energy;

/** Material resistance and integer FE loss arithmetic (parts per million). */
public final class PipeEnergyLoss {
    public static final int SCALE = 1_000_000;

    private PipeEnergyLoss() { }

    /** Built-in MJ/FE definitions share the same resistance table. -1 denotes a non-built-in material. */
    public static int resistancePpm(String path) {
        return switch (path) {
            case "cobblestone_power", "cobblestone_fe" -> 20_000;
            case "stone_power", "stone_fe", "sandstone_power", "sandstone_fe" -> 10_000;
            case "wood_power", "wood_fe", "iron_power", "iron_fe", "quartz_power", "quartz_fe" -> 5_000;
            case "gold_power", "gold_fe" -> 2_500;
            case "diamond_power", "diamond_fe", "diamond_wood_power", "diamond_wood_fe" -> 1_000;
            default -> -1;
        };
    }

    /** Worst-case gross demand, rounded up, including the sending pipe's own resistance. */
    public static int grossDemand(int delivered, int maximum, int resistance) {
        if (delivered <= 0 || maximum <= 0) return 0;
        if (resistance <= 0) return Math.min(delivered, maximum);
        if (resistance >= SCALE) return maximum;
        long retained = SCALE - resistance;
        return (int) Math.min(maximum, ((long) delivered * SCALE + retained - 1) / retained);
    }

    /** FE is integral: keep fractional losses across successful sends instead of rounding up every packet. */
    public static int delivered(int input, int resistance, int remainder) {
        if (input <= 0) return 0;
        if (resistance <= 0) return input;
        return input - (int) (((long) input * resistance + remainder) / SCALE);
    }

    /** Smallest gross input which delivers the requested whole FE for the current fractional remainder. */
    public static int inputForDelivered(int delivered, int maximum, int resistance, int remainder) {
        if (delivered <= 0 || maximum <= 0) return 0;
        if (resistance <= 0) return Math.min(delivered, maximum);
        if (resistance >= SCALE) return maximum;
        long required = (((long) delivered - 1) * SCALE + remainder) / (SCALE - resistance) + 1;
        return (int) Math.min(maximum, required);
    }

    /** Update only when gross input has actually been debited. A disabled loss policy leaves the fraction alone. */
    public static int remainderAfter(int input, int resistance, int remainder) {
        if (input <= 0 || resistance <= 0) return remainder;
        return (int) (((long) input * resistance + remainder) % SCALE);
    }

    public static int sanitizeRemainder(int remainder) {
        return Math.max(0, Math.min(SCALE - 1, remainder));
    }
}
