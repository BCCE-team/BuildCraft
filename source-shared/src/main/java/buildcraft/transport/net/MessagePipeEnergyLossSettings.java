/*
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0.
 */
package buildcraft.transport.net;

import java.util.function.BiConsumer;
import java.util.function.Supplier;

import buildcraft.lib.misc.MessageUtil;
import buildcraft.lib.net.BCNetworkSide;
import buildcraft.lib.net.BCPacketContext;
import buildcraft.lib.net.MessageManager;
import buildcraft.lib.net.NetworkSecurity;
import buildcraft.lib.platform.events.PlatformClientEvents;
import buildcraft.lib.platform.events.PlatformEvents;
import buildcraft.transport.BCTransportConfig;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;

/** A single authoritative world setting for item tooltips. Never applies to server-side simulation. */
public record MessagePipeEnergyLossSettings(boolean enabled) {
    private static boolean gameplayEventsRegistered;

    public MessagePipeEnergyLossSettings(FriendlyByteBuf buffer) {
        this(buffer.readBoolean());
        NetworkSecurity.requireFullyRead(buffer, "pipe energy loss settings");
    }

    public static void toBytes(MessagePipeEnergyLossSettings message, FriendlyByteBuf buffer) {
        buffer.writeBoolean(message.enabled());
    }

    public static final BiConsumer<MessagePipeEnergyLossSettings, Supplier<BCPacketContext>> HANDLER = (message, supplier) -> {
        BCPacketContext context = supplier.get();
        if (context.side() != BCNetworkSide.CLIENT) return;
        context.enqueueWork(() -> BCTransportConfig.setClientEnergyLossEnabled(message.enabled()));
        context.setPacketHandled(true);
    };

    public static synchronized void registerGameplayEvents() {
        if (gameplayEventsRegistered) return;
        gameplayEventsRegistered = true;
        PlatformEvents.entityJoin(event -> {
            if (event.getEntity() instanceof ServerPlayer player) {
                // Match the existing delayed join sync: the play connection must be ready.
                MessageUtil.doDelayedServer(7, () -> {
                    if (!player.isRemoved() && player.connection != null) {
                        MessageManager.sendTo(new MessagePipeEnergyLossSettings(BCTransportConfig.energyLossEnabled), player);
                    }
                });
            }
        });
        if (PlatformEvents.isClient()) ClientSession.register();
    }

    private static final class ClientSession {
        static void register() {
            PlatformClientEvents.login(ClientSession::reset);
            PlatformClientEvents.logout(ClientSession::reset);
        }

        private static void reset() {
            BCTransportConfig.setClientEnergyLossEnabled(false);
        }
    }
}
