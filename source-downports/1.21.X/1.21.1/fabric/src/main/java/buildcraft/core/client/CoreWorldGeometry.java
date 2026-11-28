package buildcraft.core.client;
import buildcraft.lib.client.render.DetachedRenderer;
import buildcraft.lib.client.render.laser.LaserRenderer_BC8;
import com.mojang.blaze3d.vertex.PoseStack;
import org.joml.Matrix4f;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.Minecraft;
public final class CoreWorldGeometry {
    private CoreWorldGeometry() {}
    public static void register() {
        WorldRenderEvents.LAST.register(context -> {
            var client = Minecraft.getInstance();
            if (client.player == null || client.level == null) return;
            PoseStack pose = new PoseStack();
            pose.mulPose(new Matrix4f(context.positionMatrix()));
            Matrix4f projection = new Matrix4f(context.projectionMatrix());
            float partial = context.tickCounter().getGameTimeDeltaPartialTick(false);
            var modelView = com.mojang.blaze3d.systems.RenderSystem.getModelViewStack();
            modelView.pushMatrix().identity();
            com.mojang.blaze3d.systems.RenderSystem.applyModelViewMatrix();
            try {
                client.gameRenderer.lightTexture().turnOnLightLayer();
                LaserRenderer_BC8.setupLaserRenderState();
                RenderTickListener.captureWorld(pose, projection, partial);
                DetachedRenderer.INSTANCE.renderWorldLastEvent(pose, projection, client.player, partial);
                LaserRenderer_BC8.flushStaticLasers();
            } finally {
                modelView.popMatrix();
                com.mojang.blaze3d.systems.RenderSystem.applyModelViewMatrix();
                com.mojang.blaze3d.systems.RenderSystem.enableCull();
                com.mojang.blaze3d.systems.RenderSystem.depthMask(true);
                com.mojang.blaze3d.systems.RenderSystem.disableBlend();
                com.mojang.blaze3d.systems.RenderSystem.setShaderColor(1, 1, 1, 1);
            }
        });
    }
}
