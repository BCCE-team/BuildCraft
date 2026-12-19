/*
 * Copyright (c) 2017 SpaceToad and the BuildCraft team
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0.
 */
package buildcraft.energy;

import buildcraft.lib.platform.client.PlatformClientRegistration;
import buildcraft.energy.BCEnergyClientRenderers;
import buildcraft.energy.client.ChristmasItemModels;
import buildcraft.core.client.render.RenderEngine_BC8;
import buildcraft.energy.client.gui.GuiDynamoMJ;
import buildcraft.energy.client.gui.GuiEngineFE;
import buildcraft.energy.client.gui.GuiEngineIron_BC8;
import buildcraft.energy.client.gui.GuiEngineStone_BC8;
import buildcraft.energy.client.render.RenderDynamoMJ;
import buildcraft.energy.fluid.BCFluidFog;
import buildcraft.energy.fluid.BCFluidType;
import buildcraft.lib.fluid.BCFluid;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterFluidModelsEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import org.joml.Vector4f;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.block.FluidModel;
import net.minecraft.client.resources.model.sprite.Material;
import net.minecraft.resources.Identifier;
import net.neoforged.neoforge.client.extensions.common.IClientFluidExtensions;
import net.neoforged.neoforge.client.fluid.FluidTintSources;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;

@EventBusSubscriber(modid = BCEnergy.MODID, value = Dist.CLIENT)
public abstract class BCEnergyClientProxy {
    @SubscribeEvent
    public static void onClientSetup(FMLClientSetupEvent event) {
        BCEnergySprites.init();

    }


    @SubscribeEvent
    public static void registerChristmasItemModels(net.neoforged.neoforge.client.event.RegisterRangeSelectItemModelPropertyEvent event) {
        ChristmasItemModels.register(PlatformClientRegistration.rangeProperties(event));
    }

    @SubscribeEvent
    public static void registerFluidModels(RegisterFluidModelsEvent event) {
        int count = Math.min(BCEnergyFluids.OIL_TYPE.size(), BCEnergyFluids.OIL_SOURCE.size());
        for (int i = 0; i < count; i++) {
            BCFluidType type = BCEnergyFluids.OIL_TYPE.get(i);
            BCFluid source = BCEnergyFluids.OIL_SOURCE.get(i).get();
            FluidModel.Unbaked model = new FluidModel.Unbaked(
                new Material(type.getStillTextureLocation()),
                new Material(type.getFlowTextureLocation()),
                null,
                FluidTintSources.constant(type.getFluidTintColor())
            );
            if (type.isLighterThanAir()) {
                model = new FluidModel.Unbaked(
                    new Material(type.getStillTextureLocation()),
                    new Material(type.getFlowTextureLocation()),
                    null, FluidTintSources.constant(type.getFluidTintColor()),
                    (renderer, state, level, pos, output, block) ->
                        buildcraft.lib.client.render.fluid.RisingGasRenderer.renderModern(
                            level, pos, output, state, type.getFluidTintColor()));
            }
            event.register(source, model);
        }

        if (BCEnergyFluids.SPOUT_OIL_SOURCE != null && BCEnergyFluids.SPOUT_OIL_FLOWING != null
            && !BCEnergyFluids.OIL_TYPE.isEmpty()) {
            BCFluidType type = BCEnergyFluids.OIL_TYPE.get(0);
            FluidModel.Unbaked model = new FluidModel.Unbaked(
                new Material(type.getStillTextureLocation()),
                new Material(type.getFlowTextureLocation()),
                null,
                FluidTintSources.constant(type.getFluidTintColor())
            );
            event.register(BCEnergyFluids.SPOUT_OIL_SOURCE.get(), model);
        }
    }

    @SubscribeEvent
    public static void registerFluidClientExtensions(RegisterClientExtensionsEvent event) {
        for (int i = 0; i < BCEnergyFluids.OIL_SOURCE.size(); i++) {
            BCFluidType type = BCEnergyFluids.OIL_TYPE.get(i);
            IClientFluidExtensions extensions = new IClientFluidExtensions() {
                private static final Identifier UNDERWATER_LOCATION =
                    Identifier.withDefaultNamespace("textures/misc/underwater.png");

                @Override
                public Identifier getRenderOverlayTexture(Minecraft mc) {
                    return UNDERWATER_LOCATION;
                }

                @Override
                public void modifyFogColor(Camera camera, float partialTick, ClientLevel level,
                        int renderDistance, float darkenWorldAmount, Vector4f fluidFogColor) {
                    // Fog colour comes from the source fluid palette, not the white sprite tint.
                    int color = type.getFogColor();
                    float red = BCFluidFog.channel(color, 16);
                    float green = BCFluidFog.channel(color, 8);
                    float blue = BCFluidFog.channel(color, 0);
                    fluidFogColor.set(red, green, blue, fluidFogColor.w);
                }

                @Override
                public void modifyFogRender(Camera camera,
                        net.minecraft.client.renderer.fog.environment.FogEnvironment environment,
                        float renderDistance, float partialTick,
                        net.minecraft.client.renderer.fog.FogData fogData) {
                    // NeoForge invokes this hook when the camera is submerged in our fluid.
                    fogData.environmentalStart = 0.0F;
                    fogData.environmentalEnd = type.getFogDistance();
                    fogData.renderDistanceStart = 0.0F;
                    fogData.renderDistanceEnd = type.getFogDistance();
                }
            };
            event.registerFluid(extensions, BCEnergyFluids.OIL_SOURCE.get(i).get());
            if (i == 0 && BCEnergyFluids.SPOUT_OIL_SOURCE != null) {
                event.registerFluid(extensions, BCEnergyFluids.SPOUT_OIL_SOURCE.get());
            }
        }
    }


    @SubscribeEvent
    public static void registerMenuScreens(RegisterMenuScreensEvent event) {
        PlatformClientRegistration.screens(event).register(BCEnergyGuis.MENU_STONE.get(), GuiEngineStone_BC8::new);
        PlatformClientRegistration.screens(event).register(BCEnergyGuis.MENU_IRON.get(), GuiEngineIron_BC8::new);
        PlatformClientRegistration.screens(event).register(BCEnergyGuis.MENU_FE.get(), GuiEngineFE::new);
        PlatformClientRegistration.screens(event).register(BCEnergyGuis.MENU_DYNAMO_MJ.get(), GuiDynamoMJ::new);
    }

    @SubscribeEvent
    public static void registryRender(EntityRenderersEvent.RegisterRenderers event) {
        BCEnergyClientRenderers.register(PlatformClientRegistration.renderers(event));
    }
}
