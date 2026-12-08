package buildcraft.energy.fluid;

/** World-flow timing for BuildCraft petroleum products, shared by all loaders. */
public final class BCFluidFlowTiming {
    private BCFluidFlowTiming() {}

    public static int worldTickDelay(int density, int temperatureAdjustedViscosity, int heat) {
        // BC8 used Forge 1.12 BlockFluidBase's viscosity / 200 tick rate.
        // Restore it for gases only; retain existing liquid balance and clamp
        // to one tick to avoid scheduling zero-delay fluid updates.
        return density < 0 ? Math.max(1, temperatureAdjustedViscosity / 200) : 10 + 10 * (2 - heat);
    }
}
