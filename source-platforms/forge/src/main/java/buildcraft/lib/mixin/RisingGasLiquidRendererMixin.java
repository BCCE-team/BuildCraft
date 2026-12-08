/* Copyright (c) 2026 BCCE contributors. MPL-2.0. */
package buildcraft.lib.mixin;

import buildcraft.lib.client.render.fluid.RisingGasRenderer;
import buildcraft.lib.fluid.BCFluid;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.block.LiquidBlockRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraftforge.client.ForgeHooksClient;
import net.minecraftforge.client.extensions.common.IClientFluidTypeExtensions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LiquidBlockRenderer.class)
public abstract class RisingGasLiquidRendererMixin {
    @Inject(method = "tesselate", at = @At("HEAD"), cancellable = true)
    private void bcce$renderRisingGas(BlockAndTintGetter level, BlockPos pos, VertexConsumer consumer,
            BlockState blockState, FluidState state, CallbackInfo ci) {
        if (!(state.getType() instanceof BCFluid fluid) || !fluid.getFluidType().isLighterThanAir()) return;
        var sprites = ForgeHooksClient.getFluidSprites(level, pos, state);
        int tint = IClientFluidTypeExtensions.of(state).getTintColor(state, level, pos);
        RisingGasRenderer.render(level, pos, consumer, state, sprites[0], sprites[1], tint);
        ci.cancel();
    }
}
