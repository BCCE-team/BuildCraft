package buildcraft.energy.client;

import buildcraft.energy.event.ChristmasMode;

/** Keeps regular and seasonal texture IDs independently overridable by resource packs. */
public final class ChristmasFluidSprites {
    private static final String FLUIDS = "blocks/fluids/";
    private static final String CHRISTMAS = FLUIDS + "christmas/";

    private ChristmasFluidSprites() {}

    public static String path(String normalPath) {
        return ChristmasMode.isActive() && normalPath.startsWith(FLUIDS) && !normalPath.startsWith(CHRISTMAS)
            ? CHRISTMAS + normalPath.substring(FLUIDS.length()) : normalPath;
    }
}
