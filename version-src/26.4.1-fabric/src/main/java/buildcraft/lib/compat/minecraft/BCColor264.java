package buildcraft.lib.compat.minecraft;

import net.minecraft.world.item.DyeColor;

/** Legacy BC GUI dye colours, independent of the client-only sign palette. */
public final class BCColor264 {
    private BCColor264() {}
    public static int textColor(DyeColor color) {
        return switch (color) {
            case WHITE -> 0xFFFFFF;
            case ORANGE -> 0xFF681F;
            case MAGENTA -> 0xFF00FF;
            case LIGHT_BLUE -> 0x9AC0CD;
            case YELLOW -> 0xFFFF00;
            case LIME -> 0xBFFF00;
            case PINK -> 0xFF69B4;
            case GRAY -> 0x808080;
            case LIGHT_GRAY -> 0xD3D3D3;
            case CYAN -> 0x00FFFF;
            case PURPLE -> 0xA020F0;
            case BLUE -> 0x0000FF;
            case BROWN -> 0x8B4513;
            case GREEN -> 0x00FF00;
            case RED -> 0xFF0000;
            case BLACK -> 0x000000;
        };
    }
}
