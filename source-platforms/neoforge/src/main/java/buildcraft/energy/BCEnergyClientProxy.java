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
//? if <26.1 {
import net.minecraft.client.renderer.ItemBlockRenderTypes;
//? if <1.21.11 {
import net.minecraft.client.renderer.RenderType;
//? } else {
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
//? }
//? }
import buildcraft.energy.fluid.BCFluidFog;
import buildcraft.energy.fluid.BCFluidType;
//? if mc_26_x {
import buildcraft.lib.fluid.BCFluid;
//? } else {
//?}
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
//? if mc_26_x {
import net.neoforged.neoforge.client.event.RegisterFluidModelsEvent;
//? } else {
//?}
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
//? if >=1.21.9 {
import org.joml.Vector4f;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
//? if mc_26_x {
import net.minecraft.client.renderer.block.FluidModel;
import net.minecraft.client.resources.model.sprite.Material;
//? } else {
//?}
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.extensions.common.IClientFluidTypeExtensions;
//? if mc_26_x {
import net.neoforged.neoforge.client.fluid.FluidTintSources;
//? } else {
//?}
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
//?}

@EventBusSubscriber(modid = BCEnergy.MODID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public abstract class BCEnergyClientProxy {
    @SubscribeEvent
    public static void onClientSetup(FMLClientSetupEvent event) {
        BCEnergySprites.init();
//? if <1.21.9 {
        event.enqueueWork(() -> ChristmasItemModels.register(BCEnergyBlocks.ENGINE_IRON_ITEM.get()));
//?}
//? if <26.1 {
        event.enqueueWork(BCEnergyClientProxy::registerLiquidRenderLayers);
//? }

    }


//? if >=1.21.9 {
    @SubscribeEvent
    public static void registerChristmasItemModels(net.neoforged.neoforge.client.event.RegisterRangeSelectItemModelPropertyEvent event) {
        ChristmasItemModels.register(PlatformClientRegistration.rangeProperties(event));
    }
//?}

    //? if >=1.21.9 {
//? if mc_26_x {
    @SubscribeEvent
    public static void registerFluidModels(RegisterFluidModelsEvent event) {
        int count = Math.min(BCEnergyFluids.OIL_TYPE.size(), BCEnergyFluids.OIL_SOURCE.size());
        for (int i = 0; i < count; i++) {
            BCFluidType type = BCEnergyFluids.OIL_TYPE.get(i).get();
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
            event.register(model, source, source.getFlowing());
        }

        if (BCEnergyFluids.SPOUT_OIL_SOURCE != null && BCEnergyFluids.SPOUT_OIL_FLOWING != null
            && !BCEnergyFluids.OIL_TYPE.isEmpty()) {
            BCFluidType type = BCEnergyFluids.OIL_TYPE.get(0).get();
            FluidModel.Unbaked model = new FluidModel.Unbaked(
                new Material(type.getStillTextureLocation()),
                new Material(type.getFlowTextureLocation()),
                null,
                FluidTintSources.constant(type.getFluidTintColor())
            );
            event.register(model, BCEnergyFluids.SPOUT_OIL_SOURCE.get(), BCEnergyFluids.SPOUT_OIL_FLOWING.get());
        }
    }

//? } else {
//?}
    @SubscribeEvent
    public static void registerFluidClientExtensions(RegisterClientExtensionsEvent event) {
        for (var holder : BCEnergyFluids.OIL_TYPE) {
            BCFluidType type = holder.get();
            event.registerFluidType(new IClientFluidTypeExtensions() {
                private static final ResourceLocation UNDERWATER_LOCATION =
                    ResourceLocation.withDefaultNamespace("textures/misc/underwater.png");

                @Override
                public ResourceLocation getStillTexture() {
                    return type.getStillTextureLocation();
                }

                @Override
                public ResourceLocation getFlowingTexture() {
                    return type.getFlowTextureLocation();
                }

                @Override
                public ResourceLocation getOverlayTexture() {
//? if mc_26_x {
                    // Preserve BuildCraft fluid block rendering: these fluids use their own
//? } else {
                    // Keep block-side rendering identical to 1.21.1: BuildCraft fluids use their own
//?}
                    // still/flow textures instead of borrowing the vanilla water overlay.
                    return null;
                }

                @Override
                public ResourceLocation getRenderOverlayTexture(Minecraft mc) {
                    return UNDERWATER_LOCATION;
                }

//? if <26.1 {
                @Override
                public boolean renderFluid(net.minecraft.world.level.material.FluidState state,
                        net.minecraft.world.level.BlockAndTintGetter level, net.minecraft.core.BlockPos pos,
                        com.mojang.blaze3d.vertex.VertexConsumer consumer,
                        net.minecraft.world.level.block.state.BlockState blockState) {
                    if (!type.isLighterThanAir()) return false;
                    var sprites = buildcraft.lib.compat.RenderCompat.blockSprites();
                    buildcraft.lib.client.render.fluid.RisingGasRenderer.render(level, pos, consumer, state,
                        sprites.apply(type.getStillTextureLocation()), sprites.apply(type.getFlowTextureLocation()),
                        type.getFluidTintColor());
                    return true;
                }
//? }
                @Override
                public int getTintColor() {
                    return type.getFluidTintColor();
                }

                @Override
//? if mc_26_x {
                public void modifyFogColor(Camera camera, float partialTick, ClientLevel level,
//? } else {
                public Vector4f modifyFogColor(Camera camera, float partialTick, ClientLevel level,
//?}
                        int renderDistance, float darkenWorldAmount, Vector4f fluidFogColor) {
                    // Fog colour comes from the source fluid palette, not the white sprite tint.
                    int color = type.getFogColor();
                    float red = BCFluidFog.channel(color, 16);
                    float green = BCFluidFog.channel(color, 8);
                    float blue = BCFluidFog.channel(color, 0);
//? if mc_26_x {
                    fluidFogColor.set(red, green, blue, fluidFogColor.w);
//? } else {
                    return new Vector4f(red, green, blue, fluidFogColor.w);
//?}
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
            }, type);
        }
    }
    //?}

//? if <26.1 {
    /** On pre-26.1 clients, fluid layers are explicit. Match the vanilla water pass
     * so the existing boat depth mask excludes liquid from the hull interior. */
    private static void registerLiquidRenderLayers() {
        int count = Math.min(BCEnergyFluids.OIL_SOURCE.size(), BCEnergyFluids.OIL_TYPE.size());
        for (int i = 0; i < count; i++) {
            if (BCEnergyFluids.OIL_TYPE.get(i).get().getDensity() <= 0) continue;
            var source = BCEnergyFluids.OIL_SOURCE.get(i).get();
//? if <1.21.11 {
            ItemBlockRenderTypes.setRenderLayer(source, RenderType.translucent());
            ItemBlockRenderTypes.setRenderLayer(source.getFlowing(), RenderType.translucent());
//? } else {
            ItemBlockRenderTypes.setRenderLayer(source, ChunkSectionLayer.TRANSLUCENT);
            ItemBlockRenderTypes.setRenderLayer(source.getFlowing(), ChunkSectionLayer.TRANSLUCENT);
//? }
        }
        if (BCEnergyFluids.SPOUT_OIL_SOURCE != null && BCEnergyFluids.SPOUT_OIL_FLOWING != null) {
//? if <1.21.11 {
            ItemBlockRenderTypes.setRenderLayer(BCEnergyFluids.SPOUT_OIL_SOURCE.get(), RenderType.translucent());
            ItemBlockRenderTypes.setRenderLayer(BCEnergyFluids.SPOUT_OIL_FLOWING.get(), RenderType.translucent());
//? } else {
            ItemBlockRenderTypes.setRenderLayer(BCEnergyFluids.SPOUT_OIL_SOURCE.get(), ChunkSectionLayer.TRANSLUCENT);
            ItemBlockRenderTypes.setRenderLayer(BCEnergyFluids.SPOUT_OIL_FLOWING.get(), ChunkSectionLayer.TRANSLUCENT);
//? }
        }
    }
//? }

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
