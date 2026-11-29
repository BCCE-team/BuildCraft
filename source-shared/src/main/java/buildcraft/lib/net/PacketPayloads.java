/*
 * Copyright (c) 2017 SpaceToad and the BuildCraft team
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not
 * distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/
 */

package buildcraft.lib.net;

import net.minecraft.network.FriendlyByteBuf;

/** Copies a packet's readable payload without advancing its reader index, then releases the input. */
final class PacketPayloads {
    private PacketPayloads() { }

    static byte[] copyAndRelease(FriendlyByteBuf source) {
        if (source == null) {
            return new byte[0];
        }
        try {
            byte[] bytes = new byte[source.readableBytes()];
            source.getBytes(source.readerIndex(), bytes);
            return bytes;
        } finally {
            source.release();
        }
    }
}
