package buildcraft.api.v2.pipe;

/**
 * Effective transport configuration after applying the built-in pipe definition and behaviour hooks.
 * For both energy media, lossPerTick and resistancePpm may be -1 to request the native derived default.
 * Loss is expressed in the medium's units (micro-MJ or whole FE); resistance is parts per million.
 */
public record PowerFlowSettings(PipeMedium medium, long maxPerTick, long lossPerTick,
                                long resistancePpm, boolean receiver, boolean disabled) {
    public PowerFlowSettings {
        if (medium != PipeMedium.MJ && medium != PipeMedium.EXTERNAL_ENERGY)
            throw new IllegalArgumentException("Not a power medium: " + medium);
        if (maxPerTick <= 0 || (medium == PipeMedium.EXTERNAL_ENERGY && maxPerTick > Integer.MAX_VALUE)
            || (medium == PipeMedium.MJ && maxPerTick > Long.MAX_VALUE / 1_000_000L))
            throw new IllegalArgumentException("invalid transfer rate");
        if (lossPerTick < -1 || resistancePpm < -1 || resistancePpm > 1_000_000L)
            throw new IllegalArgumentException("invalid loss/resistance");
    }
}
