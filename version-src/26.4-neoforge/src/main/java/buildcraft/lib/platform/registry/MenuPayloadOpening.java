package buildcraft.lib.platform.registry;

import java.util.function.Consumer;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;

/** NeoForge 26.4 sends the extra menu payload through the provider rather than ServerPlayer.openMenu. */
public final class MenuPayloadOpening {
    private MenuPayloadOpening() {}

    public static void open(ServerPlayer player, MenuProvider provider, Consumer<RegistryFriendlyByteBuf> payload) {
        player.openMenu(new MenuProvider() {
            @Override
            public Component getDisplayName() {
                return provider.getDisplayName();
            }

            @Override
            public AbstractContainerMenu createMenu(int windowId, Inventory inventory, Player opener) {
                return provider.createMenu(windowId, inventory, opener);
            }

            @Override
            public boolean shouldTriggerClientSideContainerClosingOnOpen() {
                return provider.shouldTriggerClientSideContainerClosingOnOpen();
            }

            @Override
            public void writeClientSideData(ServerPlayer opener, AbstractContainerMenu menu, RegistryFriendlyByteBuf buffer) {
                provider.writeClientSideData(opener, menu, buffer);
                payload.accept(buffer);
            }
        });
    }
}
