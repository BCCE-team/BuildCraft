/*
 * Copyright (c) 2017 SpaceToad and the BuildCraft team
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not
 * distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/
 */

package buildcraft.builders.snapshot;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import com.mojang.blaze3d.vertex.PoseStack;

import buildcraft.lib.net.MessageManager;

public enum ClientSnapshots {
    INSTANCE;

    private final List<Snapshot> snapshots = new ArrayList<>();
    private static final long REQUEST_RETRY_NANOS = TimeUnit.SECONDS.toNanos(2);
    private static final int MAX_PENDING = 256;
    private final Map<String, Long> pending = new LinkedHashMap<>();

    public Snapshot getSnapshot(Snapshot.Key key) {
        Snapshot found = snapshots.stream()
            .filter(snapshot -> Arrays.equals(snapshot.key.hash, key.hash))
            .findFirst()
            .orElse(null);
        if (found == null) {
            found = GlobalSavedDataSnapshots.getClientSnapshot(key);
            if (found != null) {
                onSnapshotReceived(found);
            }
        }
        if (found == null) {
            String hash = key.toString();
            long now = System.nanoTime();
            Long last = pending.get(hash);
            if (last == null || now - last >= REQUEST_RETRY_NANOS) {
                pending.remove(hash);
                pending.put(hash, now);
                if (pending.size() > MAX_PENDING) {
                    pending.remove(pending.keySet().iterator().next());
                }
                MessageManager.sendToServer(new MessageSnapshotRequest(key));
            }
        }
        return found;
    }

    public void onSnapshotReceived(Snapshot snapshot) {
        pending.remove(snapshot.key.toString());
        snapshots.removeIf(existing -> Arrays.equals(existing.key.hash, snapshot.key.hash));
        snapshots.add(snapshot);
    }

    /**
     * Legacy PoseStack-only API kept for binary compatibility with older consumers.
     * Modern GUI preview rendering is provided by BlueprintRenderer via GuiGraphics/PiP,
     * which supplies the render-state context absent from these old signatures.
     */
    public void renderSnapshot(PoseStack pose, Snapshot.Header header, int offsetX, int offsetY, int sizeX, int sizeY) {
        // Requires GUI-scoped graphics; old callers may still invoke this stub safely.
    }
    public void renderSnapshot(PoseStack pose, Snapshot snapshot, int offsetX, int offsetY, int sizeX, int sizeY) {
        // Requires GUI-scoped graphics; old callers may still invoke this stub safely.
    }
}
