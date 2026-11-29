/*
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0.
 * If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package buildcraft.builders.snapshot;

import buildcraft.builders.item.ItemSnapshot;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/** A snapshot hash identifies content; it is not an authorization token. */
public final class SnapshotFetchAccess {
    private SnapshotFetchAccess() {}

    public static boolean canFetch(ServerPlayer player, Snapshot stored) {
        if (player == null || stored == null || stored.key == null) return false;
        Snapshot.Key key = stored.key;
        if (player.hasPermissions(2)) return true;
        // Only use the header of the stored snapshot, never metadata supplied with a request.
        Snapshot.Header header = key.header;
        if (header != null && SnapshotFileOperations.sameContentKey(header.key, key)
            && player.getUUID().equals(header.owner)) return true;

        var inventory = player.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            if (matches(inventory.getItem(i), key)) return true;
        }
        AbstractContainerMenu menu = player.containerMenu;
        if (menu != null && menu.stillValid(player)) {
            if (matches(menu.getCarried(), key)) return true;
            for (Slot slot : menu.slots) {
                // The server's real menu is authoritative. Do not grant access for ghost/display-only slots.
                if (slot.mayPickup(player) && matches(slot.getItem(), key)) return true;
            }
        }
        return false;
    }

    private static boolean matches(ItemStack stack, Snapshot.Key key) {
        if (stack == null || stack.isEmpty()) return false;
        try {
            Snapshot.Header header = ItemSnapshot.getHeader(stack);
            return header != null && SnapshotFileOperations.sameContentKey(header.key, key);
        } catch (RuntimeException malformedItem) {
            // One invalid item must not prevent finding a legitimate blueprint in another slot.
            return false;
        }
    }
}
