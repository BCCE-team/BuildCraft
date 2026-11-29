/* BuildCraft Transport client bootstrap for Fabric 26.3. MPL-2.0. */
package buildcraft.transport.client;

import buildcraft.lib.net.BCNetworkSide;
import buildcraft.lib.net.MessageManager;
import buildcraft.lib.platform.client.PlatformClientRegistration;
import buildcraft.transport.BCTransportBlocks;
import buildcraft.transport.BCTransportClientGuis;
import buildcraft.transport.BCTransportModels;
import buildcraft.transport.client.model.ModelPipeItem;
import buildcraft.transport.client.model.ModelPipe;
import buildcraft.transport.internal.pipe.IItemPipe;
import buildcraft.transport.internal.pipe.PipeApiClient;
import buildcraft.transport.net.MessageMultiPipeItem;
import buildcraft.transport.net.MessageMultiPipeItemClientHandler;
import buildcraft.transport.wire.MessageWireSystems;
import buildcraft.transport.wire.MessageWireSystemsPowered;
import buildcraft.transport.wire.MessageWireSystemsPoweredClientHandler;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;

/**
 * Install model modifiers before first resource reload, and use the same
 * payload routing on client and server as Core/Energy.
 */
public final class FabricTransportClient {
    private static boolean bootstrapped;
    private FabricTransportClient() { }

    public static synchronized void bootstrap() {
        if (bootstrapped) return;
        bootstrapped = true;
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(ClientPipeVisualClock::onClientTick);
        PipeApiClient.registry = PipeRegistryClient.INSTANCE;
        BCTransportModels.init();
        BCTransportClientGuis.clientInit(PlatformClientRegistration.screens());
        BCTransportModels.onBlockEntityRender(PlatformClientRegistration.renderers());
        BCTransportModels.onBlockColor(PlatformClientRegistration.blockColours());

        MessageManager.setHandler(MessageWireSystems.class,
            MessageWireSystems.HANDLER, BCNetworkSide.CLIENT);
        MessageManager.setHandler(MessageWireSystemsPowered.class,
            MessageWireSystemsPoweredClientHandler::handle, BCNetworkSide.CLIENT);
        MessageManager.setHandler(MessageMultiPipeItem.class,
            MessageMultiPipeItemClientHandler::handle, BCNetworkSide.CLIENT);

        ModelLoadingPlugin.register(context -> context.modifyModelAfterBake().register((model, info) -> {
            if (!(info.id() instanceof net.minecraft.client.resources.model.ModelResourceLocation id)) return model;
            var location = new net.minecraft.resources.ResourceLocation(id.getNamespace(), id.getPath());
            if ("inventory".equals(id.getVariant())) {
                Item item = BuiltInRegistries.ITEM.get(location);
                return item instanceof IItemPipe ? ModelPipeItem.INSTANCE : model;
            }
            return location.equals(BuiltInRegistries.BLOCK.getKey(BCTransportBlocks.pipeHolder.get()))
                ? ModelPipe.INSTANCE : model;
        }));
        // Block model cache is intentionally rebuilt on each chunk meshing
        // request; no NeoForge ModelData listener is required here.
    }
}
