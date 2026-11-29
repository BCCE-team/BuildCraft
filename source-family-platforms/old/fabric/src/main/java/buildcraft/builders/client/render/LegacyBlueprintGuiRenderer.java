package buildcraft.builders.client.render;
import buildcraft.builders.snapshot.Snapshot;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
/** Legacy GUI caller adapter. */
public final class LegacyBlueprintGuiRenderer {
    private LegacyBlueprintGuiRenderer() {}
    public static void render(Snapshot snapshot, PoseStack pose, int x, int y, int width, int height) {
        var mc = Minecraft.getInstance();
        var graphics = new GuiGraphics(mc, mc.renderBuffers().bufferSource());
        graphics.pose().mulPoseMatrix(pose.last().pose());
        BlueprintGuiRenderer.render(graphics, snapshot, x, y, width, height);
    }
}
