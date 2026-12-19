package buildcraft.energy.event;

import java.util.Map;

/**
 * Petroleum palettes from BuildCraft 7.99.14's ChristmasHandler, by stable
 * registry family. Heat tiers, saved fluid IDs, and recipes are unchanged.
 */
public final class ChristmasPetroleum {
    public record Palette(int light, int dark) {}

    private static final Map<String, Palette> PALETTES = Map.of(
        "oil", new Palette(0xC07534, 0x5A1D0C),
        "oil_residue", new Palette(0xD48239, 0xD87D33),
        "oil_heavy", new Palette(0xD48239, 0x5A1D0C),
        "oil_dense", new Palette(0xD48239, 0x300E05),
        "oil_distilled", new Palette(0xC07534, 0x8A3D1C),
        "fuel_dense", new Palette(0x4F332F, 0x300E05),
        "fuel_mixed_heavy", new Palette(0x88442D, 0x5A1D0C),
        "fuel_light", new Palette(0x9B6139, 0x945931),
        "fuel_mixed_light", new Palette(0xC07534, 0xB3682C),
        "fuel_gaseous", new Palette(0xD6C990, 0xCFBF8E)
    );

    private ChristmasPetroleum() {}

    public static Palette palette(String family) {
        return PALETTES.get(family);
    }

    /** As in the original event, chocolate does not rise, even when hot. */
    public static boolean active(Palette palette) {
        return palette != null && ChristmasMode.isActive();
    }

    public static int density(Palette palette, int normalDensity) {
        return normalDensity < 0 && active(palette) ? -normalDensity : normalDensity;
    }
}
