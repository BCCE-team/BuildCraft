package buildcraft.lib.compat.minecraft.render;

import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;

/** The render-type factory/package cliff belongs here, never in machine geometry. */
public final class BCRenderTypes {
    private BCRenderTypes() {}
    public static RenderType solid() { return RenderType.solid(); }
    public static RenderType cutout() { return RenderType.cutout(); }
    public static RenderType cutoutMipped() { return RenderType.cutoutMipped(); }
    public static RenderType translucent() { return RenderType.translucent(); }
    public static RenderType entityCutout(ResourceLocation texture) { return RenderType.entityCutout(texture); }
    public static RenderType entityCutoutNoCull(ResourceLocation texture) { return RenderType.entityCutoutNoCull(texture); }
    public static RenderType entityTranslucent(ResourceLocation texture) { return RenderType.entityTranslucent(texture); }
}
