package buildcraft.energy.client.render;

import buildcraft.core.client.render.RenderEngine_BC8;
import buildcraft.energy.tile.TileDynamoMJ;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;

/** The MJ Dynamo uses the common engine geometry with its own 12x12 moving head. */
public class RenderDynamoMJ implements BlockEntityRenderer<TileDynamoMJ> {
    public RenderDynamoMJ(BlockEntityRendererProvider.Context context) { }

    @Override
    public void render(TileDynamoMJ tile, float partialTicks, PoseStack matrix,
        MultiBufferSource buffer, int light, int overlay) {
        RenderEngine_BC8.renderAssembly(tile, partialTicks, matrix, buffer, light, overlay);
    }
}
