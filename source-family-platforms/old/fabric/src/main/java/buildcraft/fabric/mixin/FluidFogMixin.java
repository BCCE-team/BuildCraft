package buildcraft.fabric.mixin;
import buildcraft.energy.fluid.BCFluidFog;
import buildcraft.lib.fluid.BCFluid;
import buildcraft.lib.fluid.FabricFluidProperties;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.core.BlockPos;
import com.mojang.blaze3d.systems.RenderSystem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Mixin(FogRenderer.class)
public abstract class FluidFogMixin {
    @Inject(method = "setupFog", at = @At("TAIL"))
    private static void bcce$fluidFog(Camera camera, FogRenderer.FogMode mode, float distance, boolean thick, float partialTick, CallbackInfo ci) {
        var level = Minecraft.getInstance().level;
        if (level == null) return;
        var pos = BlockPos.containing(camera.getPosition());
        var state = level.getFluidState(pos);
        if (!(state.getType() instanceof BCFluid fluid) || camera.getPosition().y >= pos.getY() + state.getHeight(level, pos)) return;
        int color = BCFluidFog.color(fluid.getLightColour(), fluid.getDarkColour(), fluid.getHeatValue());
        RenderSystem.setShaderFogColor(BCFluidFog.channel(color,16), BCFluidFog.channel(color,8), BCFluidFog.channel(color,0));
        RenderSystem.setShaderFogStart(0.0F);
        RenderSystem.setShaderFogEnd(BCFluidFog.distance(FabricFluidProperties.density(fluid)));
    }
}
