package buildcraft.energy.create;

import buildcraft.core.client.render.RenderEngine_BC8;
import buildcraft.lib.internal.enums.EnumPowerStage;

import buildcraft.energy.BCEnergy;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

/** Vanilla baked-model renderer, usable with and without Create/Flywheel. */
@EventBusSubscriber(modid = BCEnergy.MODID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class CreateMotorRenderer implements BlockEntityRenderer<BlockEntity> {
    private static final ModelResourceLocation DORMANT_SHAFT = new ModelResourceLocation(ResourceLocation.fromNamespaceAndPath("buildcraftenergy", "block/engine_create/shaft"), "standalone");
    private static final ModelResourceLocation CREATE_SHAFT = new ModelResourceLocation(ResourceLocation.fromNamespaceAndPath("create", "block/shaft_half"), "standalone");

    public CreateMotorRenderer(BlockEntityRendererProvider.Context context) {}

    @SubscribeEvent public static void registerModels(ModelEvent.RegisterAdditional event) {
        event.register(DORMANT_SHAFT);
        if (CreateMotorRegistration.available()) event.register(CREATE_SHAFT);
    }

    @SubscribeEvent public static void registerRenderer(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(CreateMotorRegistration.CREATE_MOTOR_TILE.get(), CreateMotorRenderer::new);
    }

    @Override public void render(BlockEntity tile, float partialTick, PoseStack pose, MultiBufferSource buffers,
                                 int light, int overlay) {
        Direction facing = tile.getBlockState().getValue(BlockStateProperties.FACING);
        CreateMotorRegistration.Visual visual = tile instanceof CreateMotorRegistration.Visual motor ? motor : null;
        float offset = visual == null ? 0 : visual.pistonOffset(partialTick);
        EnumPowerStage stage = tile instanceof CreateMotorTelemetry motor ? motor.heatStage() : EnumPowerStage.BLUE;
        // The live shaft uses Create's own buffer renderer, not the vanilla baked-block path.
        var models = Minecraft.getInstance().getModelManager();
        var nativeModel = visual != null && CreateMotorRegistration.available() ? models.getModel(CREATE_SHAFT) : null;
        boolean nativeShaft = nativeModel != null && nativeModel != models.getMissingModel()
            && CreateMotorShaftRender.render(tile, facing, nativeModel, pose, buffers, light);
        // All moving models face up in local space, rotated together into the output direction.
        pose.pushPose();
        pose.translate(.5, .5, .5);
        pose.mulPose(facing.getRotation());
        pose.translate(-.5, -.5, -.5);

        if (!nativeShaft) {
            var model = models.getModel(DORMANT_SHAFT);
            renderPart(tile, model, pose, buffers, light, overlay);
        }

        RenderEngine_BC8.renderShortRedstoneHead(pose, buffers, light, overlay, offset, stage);
        pose.popPose();
    }

    private static void renderPart(BlockEntity tile, BakedModel model, PoseStack pose, MultiBufferSource buffers,
                                   int light, int overlay) {
        Minecraft mc = Minecraft.getInstance();
        mc.getBlockRenderer().getModelRenderer().renderModel(pose.last(), buffers.getBuffer(RenderType.solid()),
            tile.getBlockState(), model, 1, 1, 1, light, overlay, ModelData.EMPTY, RenderType.solid());
    }
}
