package buildcraft.energy.create;

import com.mojang.blaze3d.vertex.PoseStack;
//? if >=1.20.1 {
import com.mojang.math.Axis;
//? } else {
/*?
import com.mojang.math.Vector3f;
?*/
//? }
import com.simibubi.create.content.kinetics.base.IRotate;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import com.simibubi.create.content.kinetics.base.KineticBlockEntityRenderer;
//? if >=1.20.1 {
import net.createmod.catnip.render.SuperBufferFactory;
import net.createmod.catnip.render.SuperByteBufferCache;
//? } else {
/*?
import com.simibubi.create.CreateClient;
import com.simibubi.create.foundation.render.BakedModelRenderHelper;
import com.simibubi.create.foundation.render.SuperByteBufferCache;
?*/
//? }
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Client-only bridge to the same buffer, lighting and phase as Create's shaft renderer. */
final class CreateMotorShaftRender {
    private record ShaftKey(BakedModel baked, BlockState state, Direction output) {}
    private static final SuperByteBufferCache.Compartment<ShaftKey> SHAFT = new SuperByteBufferCache.Compartment<>();
    //? if >=1.20.1 {
    private static final SuperByteBufferCache CACHE = SuperByteBufferCache.getInstance();
    //? } else {
    /*?
    private static final SuperByteBufferCache CACHE = CreateClient.BUFFER_CACHE;
    ?*/
    //? }
    static { CACHE.registerCompartment(SHAFT, 32); }

    private CreateMotorShaftRender() {}

    static boolean render(BlockEntity tile, Direction output, BakedModel baked, PoseStack pose, MultiBufferSource buffers, int light) {
        if (!(tile instanceof TileCreateMotor motor)) return false;
        Level level = motor.getLevel();
        if (level == null || !level.isClientSide) return false;

        KineticBlockEntity shaft = motor;
        BlockPos neighborPos = motor.getBlockPos().relative(output);
        if (level.hasChunkAt(neighborPos)) {
            BlockState neighbor = level.getBlockState(neighborPos);
            if (neighbor.getBlock() instanceof IRotate rotation
                && rotation.getRotationAxis(neighbor) == output.getAxis()
                && rotation.hasShaftTowards(level, neighborPos, neighbor, output.getOpposite())
                && level.getBlockEntity(neighborPos) instanceof KineticBlockEntity kinetic) {
                shaft = kinetic;
                // Sample the same position as the adjoining Create renderer, including at a light boundary.
                light = LevelRenderer.getLightColor(level, neighborPos);
            }
        }

        // Use the stock +Z half-shaft in our own cache compartment: Create's directional
        // partial cache keys do not include a custom orientation supplier.
        var key = new ShaftKey(baked, motor.getBlockState(), output);
        //? if >=1.20.1 {
        var model = CACHE.get(SHAFT, key, () -> SuperBufferFactory.getInstance()
            .createForBlock(baked, key.state(), orientHalfShaft(output)));
        //? } else {
        /*?
        var model = CACHE.get(SHAFT, key, () -> BakedModelRenderHelper
            .standardModelRender(baked, key.state(), orientHalfShaft(output)));
        ?*/
        //? }
        KineticBlockEntityRenderer.renderRotatingBuffer(shaft, model, pose, buffers.getBuffer(RenderType.solid()), light);
        return true;
    }

    private static PoseStack orientHalfShaft(Direction output) {
        PoseStack orientation = new PoseStack();
        orientation.translate(.5, .5, .5);
        orientation.mulPose(output.getRotation());
        //? if >=1.20.1 {
        orientation.mulPose(Axis.XP.rotationDegrees(-90));
        //? } else {
        /*?
        orientation.mulPose(Vector3f.XP.rotationDegrees(-90));
        ?*/
        //? }
        orientation.translate(-.5, -.5, -.5);
        return orientation;
    }
}
