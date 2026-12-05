//this rendering code comes from ITank mod (1.19.4) by EwyBoy,since there are poor doc for me to look up;
//from https://github.com/EwyBoy/ITank/blob/1.19.4/src/main/java/com/ewyboy/itank/client/TankRenderer.java
package buildcraft.factory.client.render;

import javax.annotation.Nullable;

import buildcraft.factory.tile.TileTank;
import buildcraft.lib.client.render.fluid.FluidRenderer;
import buildcraft.lib.client.render.fluid.FluidSpriteType;
import buildcraft.lib.compat.RenderCompat;
import buildcraft.lib.fluid.FluidCompatRegistry;
import buildcraft.lib.fluid.FluidSmoother.FluidStackInterp;

import com.mojang.blaze3d.vertex.PoseStack;

import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import buildcraft.lib.fluid.FluidStack;

/** Native extracted-state tank-fluid renderer.
 *
 * <p>Block-entity geometry is submitted through extracted render state. This renderer preserves the
 * tank fill/interpolation/stacking rules while submitting the fluid cuboid through the native render queue.</p> */
public class RenderTank implements BlockEntityRenderer<TileTank, RenderTank.TankRenderState> {
    private static final Vec3 MIN = new Vec3(0.13, 0.01, 0.13);
    private static final Vec3 MAX = new Vec3(0.86, 0.99, 0.86);
    private static final Vec3 MIN_CONNECTED = new Vec3(0.13, 0, 0.13);
    private static final Vec3 MAX_CONNECTED = new Vec3(0.86, 1 - 1e-5, 0.86);

    public RenderTank(BlockEntityRendererProvider.Context ctx) {
    }

    public TankRenderState createRenderState() {
        return new TankRenderState();
    }

    public void extractRenderState(TileTank tile, TankRenderState state, float partialTick, Vec3 cameraPosition,
        @Nullable ModelFeatureRenderer.CrumblingOverlay crumblingOverlay) {
        BlockEntityRenderState.extractBase(tile, state, crumblingOverlay);
        // Snapshot visual fields now. A live TileTank on a pooled render state can be
        // drawn at a neighbour tank's pose (stacked tanks then show fluid at the seam).
        state.fluid = null;
        state.amount = 0;
        state.capacity = 0;
        state.connectedUp = false;
        state.connectedDown = false;
        state.combinedLight = 0;
        if (tile == null || tile.getLevel() == null) {
            return;
        }
        FluidStackInterp forRender = tile.getFluidForRender(partialTick);
        if (forRender == null || forRender.fluid == null || forRender.fluid.isEmpty() || forRender.amount <= 0) {
            return;
        }
        state.fluid = forRender.fluid.copy();
        state.amount = forRender.amount;
        state.capacity = tile.tank.getCapacity();
        state.connectedUp = isFullyConnected(tile, Direction.UP, partialTick);
        state.connectedDown = isFullyConnected(tile, Direction.DOWN, partialTick);
        int blockLight = state.lightCoords & 0x0000F0;
        int skyLight = state.lightCoords & 0xF00000;
        int fluidLight = buildcraft.lib.fluid.FabricFluidProperties.lightLevel(forRender.fluid.getFluid()) << 4;
        state.combinedLight = skyLight | Math.max(blockLight, fluidLight);
    }

    public void submit(TankRenderState state, PoseStack poseStack, SubmitNodeCollector collector,
        CameraRenderState cameraState) {
        if (state.fluid == null || state.fluid.isEmpty() || state.amount <= 0 || state.capacity <= 0) {
            return;
        }

        boolean[] sideRender = { true, true, true, true, true, true };
        sideRender[Direction.DOWN.ordinal()] = !state.connectedDown;
        sideRender[Direction.UP.ordinal()] = !state.connectedUp;

        Vec3 min = state.connectedDown ? MIN_CONNECTED : MIN;
        Vec3 max = state.connectedUp ? MAX_CONNECTED : MAX;
        FluidStack fluid = state.fluid;
        int combinedLight = state.combinedLight;

        // Fluid textures may contain real alpha, so custom geometry uses the transparent render phase.
        collector.submitCustomGeometry(poseStack, RenderCompat.translucent(), (pose, consumer) -> {
            FluidRenderer.vertex.overlay(OverlayTexture.NO_OVERLAY);
            FluidRenderer.renderFluid(
                FluidSpriteType.STILL,
                fluid,
                state.amount,
                state.capacity,
                min,
                max,
                consumer,
                pose,
                sideRender,
                combinedLight
            );
        });
    }

    private static boolean isFullyConnected(TileTank thisTank, Direction face, float partialTicks) {
        BlockPos pos = thisTank.getBlockPos().offset(face.getUnitVec3i());
        BlockEntity otherTile = thisTank.getLevel().getBlockEntity(pos);
        if (!(otherTile instanceof TileTank otherTank)) {
            return false;
        }
        if (!TileTank.canTanksConnect(thisTank, otherTank, face)) {
            return false;
        }

        FluidStackInterp otherRender = otherTank.getFluidForRender(partialTicks);
        FluidStackInterp thisRender = thisTank.getFluidForRender(partialTicks);
        if (otherRender == null || thisRender == null || otherRender.fluid == null || thisRender.fluid == null
            || otherRender.fluid.isEmpty() || thisRender.fluid.isEmpty() || otherRender.amount <= 0) {
            return false;
        }
        if (!FluidCompatRegistry.areEquivalent(otherRender.fluid, thisRender.fluid)) {
            return false;
        }
        if (buildcraft.lib.fluid.FabricFluidProperties.isLighterThanAir(otherRender.fluid.getFluid())) {
            face = face.getOpposite();
        }
        return otherRender.amount >= otherTank.tank.getCapacity() || face == Direction.UP;
    }

    public static final class TankRenderState extends BlockEntityRenderState {
        @Nullable
        FluidStack fluid;
        double amount;
        int capacity;
        boolean connectedUp;
        boolean connectedDown;
        int combinedLight;
    }
}
