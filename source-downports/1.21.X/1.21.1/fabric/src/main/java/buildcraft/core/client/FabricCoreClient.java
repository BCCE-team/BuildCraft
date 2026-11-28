/*
 * Copyright (c) 2026 the BuildCraft Community Edition contributors.
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0.
 */
package buildcraft.core.client;

import buildcraft.core.BCCore;
import buildcraft.core.BCCoreClientRenderers;
import buildcraft.core.BCCoreItems;
import buildcraft.core.BCCoreSprites;
import buildcraft.core.client.render.RenderVolumeBoxes;
import buildcraft.core.list.GuiList;
import buildcraft.core.marker.volume.MessageVolumeBoxes;
import buildcraft.core.marker.volume.MessageVolumeBoxesClientHandler;
import buildcraft.lib.client.render.DetachedRenderer;
import buildcraft.lib.net.BCNetworkSide;
import buildcraft.lib.net.MessageManager;
import buildcraft.lib.platform.client.PlatformClientRegistration;

/**
 * Fabric counterpart to NeoForge 26.3's BCCoreClientModEvents.
 * Kept out of the common entrypoint to preserve dedicated-server class safety.
 */
public final class FabricCoreClient {
    private static boolean bootstrapped;

    private FabricCoreClient() {}

    public static synchronized void bootstrap() {
        if (bootstrapped) return;
        bootstrapped = true;

        PlatformClientRegistration.screens().register(BCCore.LIST_MENU.get(), GuiList::new);
        BCCoreItems.registerItemProperties();
        // 1.21.1's generated item renderer does not reliably honor tint alpha.
        // Choose a model without the liquid mask when the shard is empty.
        net.minecraft.client.renderer.item.ItemProperties.register(BCCoreItems.FRAGILE_FLUID_SHARD.get(),
            net.minecraft.resources.ResourceLocation.parse("buildcraftcore:has_fluid"),
            (stack, level, entity, seed) -> buildcraft.core.item.ItemFragileFluidContainer.getFluid(stack).isEmpty() ? 0F : 1F);
        PlatformClientRegistration.itemColours().register(FluidShardLegacyColour::colour, BCCoreItems.FRAGILE_FLUID_SHARD.get());
        BCCoreClientRenderers.register(PlatformClientRegistration.renderers());
        BCCoreSprites.init();
        DetachedRenderer.INSTANCE.addRenderer(
            DetachedRenderer.RenderMatrixType.FROM_WORLD_ORIGIN,
            RenderVolumeBoxes.INSTANCE);
        MessageManager.setHandler(MessageVolumeBoxes.class,
            MessageVolumeBoxesClientHandler::handle, BCNetworkSide.CLIENT);
        CoreWorldGeometry.register();
    }
}
