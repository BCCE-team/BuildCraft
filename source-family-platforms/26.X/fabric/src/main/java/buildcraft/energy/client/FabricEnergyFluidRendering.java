package buildcraft.energy.client;

import buildcraft.energy.BCEnergyFluids;
import buildcraft.lib.fluid.BCFluid;
import buildcraft.lib.fluid.FabricFluidProperties;
import buildcraft.lib.client.render.fluid.RisingGasRenderer;
import net.fabricmc.fabric.api.client.render.fluid.v1.FluidRenderHandler;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.FluidRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.fabricmc.fabric.api.client.render.fluid.v1.FluidRenderingRegistry;
import net.minecraft.client.renderer.block.FluidModel;
import net.minecraft.client.resources.model.sprite.Material;
import net.minecraft.resources.Identifier;

/** Uses 26.3's native FluidModel.Unbaked instead of NeoForge FluidType sprites. */
public final class FabricEnergyFluidRendering {
    private FabricEnergyFluidRendering() {}

    public static void bootstrap() {
        for (int family = 0; family < BCEnergyFluids.NAME.length; family++) {
            String name = BCEnergyFluids.NAME[family];
            for (int heat = 0; heat < BCEnergyFluids.HEAT_NAMES.length; heat++) {
                String path = ChristmasFluidSprites.path("blocks/fluids/" + name + "/" + BCEnergyFluids.HEAT_NAMES[heat]);
                BCFluid still = BCEnergyFluids.OIL_SOURCE.get(family * 3 + heat).get();
                BCFluid flowing = (BCFluid) still.getFlowing();
                FluidModel.Unbaked model = new FluidModel.Unbaked(
                    new Material(Identifier.fromNamespaceAndPath("buildcraftenergy", path + "_still")),
                    new Material(Identifier.fromNamespaceAndPath("buildcraftenergy", path + "_flow")),
                    null, null);
                if (FabricFluidProperties.isLighterThanAir(still)) {
                    FluidRenderingRegistry.register(still, flowing, model, new FluidRenderHandler() {
                        @Override
                        public void renderFluid(FluidRenderer renderer, BlockPos pos, BlockAndTintGetter level,
                                FluidRenderer.Output output, BlockState blockState, FluidState state) {
                            RisingGasRenderer.renderModern(level, pos, output, state, 0xffffffff);
                        }
                    });
                } else {
                    FluidRenderingRegistry.register(still, flowing, model);
                }
            }
        }
        BCFluid spout = BCEnergyFluids.SPOUT_OIL_SOURCE.get();
        FluidRenderingRegistry.register(spout, BCEnergyFluids.SPOUT_OIL_FLOWING.get(),
            new FluidModel.Unbaked(
                new Material(Identifier.fromNamespaceAndPath("buildcraftenergy", ChristmasFluidSprites.path("blocks/fluids/oil/cool_still"))),
                new Material(Identifier.fromNamespaceAndPath("buildcraftenergy", ChristmasFluidSprites.path("blocks/fluids/oil/cool_flow"))),
                null, null));
    }
}
