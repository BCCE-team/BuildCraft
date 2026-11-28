/* Copyright (c) 2026 BCCE contributors. MPL-2.0. */
package buildcraft.silicon.client;

import buildcraft.lib.platform.client.PlatformClientRegistration;
import buildcraft.silicon.BCSilicon;
import buildcraft.silicon.BCSiliconClientGuis;
import buildcraft.silicon.BCSiliconClientRenderers;
import buildcraft.silicon.BCSiliconItems;
import buildcraft.silicon.BCSiliconModels;
import buildcraft.silicon.BCSiliconSprites;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;

/** Client-only Silicon registration. No client types are loaded by the common bootstrap. */
public final class FabricSiliconClient {
    private static boolean bootstrapped;
    private FabricSiliconClient() {}

    public static synchronized void bootstrap() {
        if (bootstrapped) return;
        bootstrapped = true;

        BCSiliconSprites.fmlPreInit();
        BCSiliconModels.fmlPreInit();
        BCSiliconModels.init();
        BCSiliconItems.registerItemProperties();
        BCSiliconModels.registerItemColor(PlatformClientRegistration.itemColours());
        BCSiliconClientGuis.clientInit(PlatformClientRegistration.screens());
        BCSiliconClientRenderers.register(PlatformClientRegistration.renderers());
        net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin.register(context -> {
            java.util.Map<net.minecraft.client.resources.model.ModelResourceLocation,
                net.minecraft.client.resources.model.BakedModel> replacements = new java.util.HashMap<>();
            BCSiliconModels.onModelBake(new buildcraft.lib.platform.client.ClientModelBaking.Models(replacements));
            context.modifyModelAfterBake().register((model, info) ->
                replacements.getOrDefault(info.topLevelId(), model));
        });
        // Scan facade materials on JOIN, after the client registries and API
        // extensions are ready; early packet reads preserve saved BlockStates.
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> BCSilicon.initializeFacadeStates());
    }
}
