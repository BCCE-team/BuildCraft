/*
 * Copyright (c) 2017 SpaceToad and the BuildCraft team
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not
 * distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/
 */

package buildcraft.builders.snapshot;

import java.util.function.BiConsumer;
import java.util.function.Supplier;

import buildcraft.lib.internal.debug.BCLog;
import buildcraft.lib.net.MessageManager;
import net.minecraft.network.FriendlyByteBuf;
import buildcraft.lib.net.BCPacketContext;

public class MessageSnapshotRequest{
    private Snapshot.Key key;

    public MessageSnapshotRequest(Snapshot.Key key) {
        this.key = key;
    }

    public void toBytes(FriendlyByteBuf buf) {
        key.writeToByteBuf((buf));
    }

    public MessageSnapshotRequest(FriendlyByteBuf buf) {
        key = new Snapshot.Key((buf));
    }

    public static final BiConsumer<MessageSnapshotRequest, Supplier<BCPacketContext>> HANDLER = (message, ctx) -> {
        BCPacketContext context = ctx.get();
        context.enqueueWork(() -> {
            try {
                if (context.getSender() == null || !SnapshotRequestLimiter.allow(context.getSender())) {
                    return;
                }
                //? if <1.20 {
                Snapshot snapshot = GlobalSavedDataSnapshots.getSnapshotForConstruction(context.getSender().getLevel(), message.key);
                //?} else {
                Snapshot snapshot = GlobalSavedDataSnapshots.getSnapshotForConstruction(context.getSender().serverLevel(), message.key);
                //?}
                if (snapshot != null) {
                    if (!SnapshotFetchAccess.canFetch(context.getSender(), snapshot)) {
                        BCLog.logger.debug("Refused unauthorized snapshot request from {}", context.getSender().getUUID());
                        return;
                    }
                    Snapshot transientSnapshot = snapshot.copy();
                    transientSnapshot.key = new Snapshot.Key(transientSnapshot.key, (Snapshot.Header) null);
                    MessageManager.sendTo(new MessageSnapshotResponse(transientSnapshot), context.getSender());
                }
            } catch (RuntimeException e) {
                BCLog.logger.debug("Dropped invalid snapshot request packet: {}", e.toString());
            }
        });
        context.setPacketHandled(true);
    };
}
