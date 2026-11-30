/* Copyright (c) 2016 SpaceToad and the BuildCraft team
 * 
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not
 * distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package buildcraft.builders.tile;

import java.io.IOException;
import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.annotation.Nonnull;

import org.apache.commons.lang3.tuple.Pair;
import com.google.common.primitives.Bytes;

import io.netty.handler.codec.DecoderException;

import buildcraft.lib.internal.core.EnumPipePart;
import buildcraft.lib.internal.data.NbtSquishConstants;
import buildcraft.builders.BCBuildersBlocks;
import buildcraft.builders.item.ItemSnapshot;
import buildcraft.builders.menu.ContainerElectronicLibrary;
import buildcraft.builders.snapshot.GlobalSavedDataSnapshots;
import buildcraft.builders.snapshot.Snapshot;
import buildcraft.builders.snapshot.SnapshotFetchAccess;
import buildcraft.builders.snapshot.SnapshotFileOperations;
import buildcraft.lib.misc.StackUtil;
import buildcraft.lib.misc.data.IdAllocator;
import buildcraft.lib.nbt.NbtSquisher;
import buildcraft.lib.net.MessageManager;
import buildcraft.lib.net.NetworkSecurity;
import buildcraft.lib.tile.TileBC_Neptune;
import buildcraft.lib.tile.item.ItemHandlerManager.EnumAccess;
import buildcraft.lib.tile.item.ItemHandlerSimple;
import buildcraft.lib.tile.item.StackInsertionFunction;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.item.ItemStack;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;
import buildcraft.lib.net.BCNetworkSide;
import buildcraft.lib.compat.neoforge263.items.IItemHandlerModifiable;
import buildcraft.lib.net.BCPacketContext;

public class TileElectronicLibrary extends TileBC_Neptune implements MenuProvider{

	public static final IdAllocator IDS = TileBC_Neptune.IDS.makeChild("library");
    public static final int NET_DOWN = IDS.allocId("DOWN");
    public static final int NET_UP = IDS.allocId("UP");

    public final ItemHandlerSimple invDownIn = itemManager.addInvHandler(
        "downIn",
        1,
        (slot, stack) -> isUsedSnapshot(stack),
        StackInsertionFunction.getInsertionFunction(1),
        EnumAccess.INSERT,
        EnumPipePart.VALUES
    );
    public final ItemHandlerSimple invDownOut = itemManager.addInvHandler(
        "downOut",
        1,
        StackInsertionFunction.getInsertionFunction(1),
        EnumAccess.EXTRACT,
        EnumPipePart.VALUES
    );
    public final ItemHandlerSimple invUpIn = itemManager.addInvHandler(
        "upIn",
        1,
        (slot, stack) -> isCleanSnapshot(stack),
        StackInsertionFunction.getInsertionFunction(1),
        EnumAccess.INSERT,
        EnumPipePart.VALUES
    );
    public final ItemHandlerSimple invUpOut = itemManager.addInvHandler(
        "upOut",
        1,
        StackInsertionFunction.getInsertionFunction(1),
        EnumAccess.EXTRACT,
        EnumPipePart.VALUES
    );
    public static final int TRANSFER_TIME = 50;

    private static final int MAX_DOWNLOAD_PART_BYTES = 4 * 1024;
    private static final int MAX_DOWNLOAD_TOTAL_BYTES = 8 * 1024 * 1024;
    private static final int MAX_DOWNLOAD_PARTS = 2049;
    private byte[][] downloadParts;
    private int downloadNextPart;
    private int downloadTransferId;
    private int downloadTotalBytes;
    private int downloadSequence;
    private static final int MAX_UPLOAD_PART_BYTES = 4 * 1024;
    private static final int MAX_UPLOAD_TOTAL_BYTES = 8 * 1024 * 1024;
    private static final int MAX_UPLOAD_PARTS = MAX_UPLOAD_TOTAL_BYTES / MAX_UPLOAD_PART_BYTES + 1;
    private static final int MAX_CONCURRENT_UPLOADS = 64;
    private static final long UPLOAD_IDLE_TIMEOUT_TICKS = 20L * 60L;
    private static final long MAX_UPLOAD_EXPANDED_BYTES = 64L * 1024 * 1024;
    private static final long MAX_UPLOAD_NBT_DECODE_BUDGET = 20_000_000L;

    public Snapshot.Key selected = null;
    private UUID selectedBy;

    /** Only the selecting player may restore the shared upload selection on reopening the menu. */
    public Snapshot.Key getSelectionFor(UUID playerId) {
        return playerId != null && playerId.equals(selectedBy) ? selected : null;
    }

    /** Server-side selection is bound to the player who sent it. */
    public void selectForUpload(ServerPlayer player, Snapshot.Key key) {
        if (player == null || !(player.containerMenu instanceof ContainerElectronicLibrary menu)
            || menu.tile != this || !menu.stillValid(player)) return;
        UUID playerId = player.getUUID();
        if (key == null && !playerId.equals(selectedBy)) return;
        if (!playerId.equals(selectedBy) || !java.util.Objects.equals(selected, key)) {
            upSnapshotsParts.clear();
            progressUp = -1;
        }
        selected = key;
        selectedBy = key == null ? null : playerId;
        sendNetworkUpdate(NET_RENDER_DATA);
    }

    private ServerPlayer getUploadRequester() {
        if (selectedBy == null || level == null || level.getServer() == null) return null;
        ServerPlayer player = level.getServer().getPlayerList().getPlayer(selectedBy);
        if (player == null || !(player.containerMenu instanceof ContainerElectronicLibrary menu)
            || menu.tile != this || !menu.stillValid(player)) return null;
        return player;
    }
    private int progressDown = -1;
    private int progressUp = -1;
    private int progressDownLast = -1;
    private int progressUpLast = -1;
    private final Map<Pair<UUID, Snapshot.Key>, UploadAccumulator> upSnapshotsParts = new HashMap<>();

    public TileElectronicLibrary(BlockPos pos, BlockState state) {
		super(BCBuildersBlocks.LIBRARY_TILE_BC8.get(), pos, state);
	}

    public static boolean isUsedSnapshot(ItemStack stack) {
        return ItemSnapshot.getHeader(stack) != null;
    }

    public static boolean isCleanSnapshot(ItemStack stack) {
        return stack.getItem() instanceof ItemSnapshot && !ItemSnapshot.EnumItemSnapshotType.getFromStack(stack).used;
    }

    private Snapshot getSnapshotForDownload() {
        Snapshot.Header header = ItemSnapshot.getHeader(invDownIn.getStackInSlot(0));
        return header == null || level == null ? null
            : GlobalSavedDataSnapshots.getSnapshotForConstruction(level, header.key);
    }

    private Snapshot.Header getSelectedHeader() {
        if (selected == null || selected.header == null || !sameContentKey(selected, selected.header.key)) {
            return null;
        }
        return selected.header;
    }

    private static boolean sameContentKey(Snapshot.Key left, Snapshot.Key right) {
        return left != null && right != null && Arrays.equals(left.hash, right.hash);
    }

    private void finishUpload(Snapshot snapshot, Snapshot.Header header) {
        invUpOut.setStackInSlot(0, ItemSnapshot.getUsed(snapshot.getType(), header));
        invUpIn.setStackInSlot(0, StackUtil.EMPTY);
    }
    
    @Override
    protected void onSlotChange(IItemHandlerModifiable handler, int slot, @Nonnull ItemStack before, @Nonnull ItemStack after) {
        super.onSlotChange(handler, slot, before, after);
        if (handler == invDownIn && progressDown > 0) {
            progressDown = -1;
        }
        if (handler == invUpIn && progressUp > 0) {
            progressUp = -1;
        }
    }

    @Override
    public void update() {
        if (level.isClientSide()) {
            progressDownLast = progressDown;
            progressUpLast = progressUp;
            return;
        }

        progressDownLast = progressDown;
        progressUpLast = progressUp;
        // Partial uploads have bounded memory but must not live indefinitely.
        if (level.getGameTime() % 20 == 0) {
            long now = level.getGameTime();
            upSnapshotsParts.values().removeIf(upload -> now - upload.lastPartTick > UPLOAD_IDLE_TIMEOUT_TICKS);
        }

        boolean canDownload = getSnapshotForDownload() != null && invDownOut.getStackInSlot(0).isEmpty();
        if (canDownload) {
            if (progressDown == -1) {
                progressDown = 0;
            }
            if (progressDown >= TRANSFER_TIME) {
                if (!sendSnapshotDownload()) {
                    // Retain the input and retry; an oversized/corrupt blueprint must not be consumed.
                    return;
                }
                ItemStack downloaded = invDownIn.getStackInSlot(0).copy();
                downloaded.setCount(1);
                invDownOut.setStackInSlot(0, downloaded);
                invDownIn.setStackInSlot(0, StackUtil.EMPTY);
                progressDown = -1;
            } else {
                progressDown++;
            }
        } else if (progressDown != -1) {
            progressDown = -1;
        }

        Snapshot.Header selectedHeader = getSelectedHeader();
        ServerPlayer requester = getUploadRequester();
        boolean canUpload = requester != null && selectedHeader != null && isCleanSnapshot(invUpIn.getStackInSlot(0))
            && invUpOut.getStackInSlot(0).isEmpty();
        if (canUpload) {
            if (progressUp == -1) {
                progressUp = 0;
            }
            if (progressUp >= TRANSFER_TIME) {
                Snapshot cached = GlobalSavedDataSnapshots.getSnapshotForConstruction(level, selected);
                if (cached != null && sameContentKey(cached.key, selected)
                    && SnapshotFetchAccess.canFetch(requester, cached)) {
                    finishUpload(cached, selectedHeader);
                } else {
                    // A client that owns a portable local file must upload its actual contents.
                    // A hash alone may not mint a written blueprint from the server cache.
                    sendNetworkUpdate(NET_UP, requester);
                }
                progressUp = -1;
            } else {
                progressUp++;
            }
        } else if (progressUp != -1) {
            progressUp = -1;
        }
    }

    public double getDownloadProgress(float partialTicks) {
        return interpolateProgress(progressDownLast, progressDown, partialTicks);
    }

    public double getUploadProgress(float partialTicks) {
        return interpolateProgress(progressUpLast, progressUp, partialTicks);
    }

    private static double interpolateProgress(int last, int current, float partialTicks) {
        if (current < 0) {
            return 0;
        }
        if (last < 0) {
            last = current;
        }
        double value = last * (1.0D - partialTicks) + current * partialTicks;
        if (value <= 0) {
            return 0;
        }
        if (value >= TRANSFER_TIME) {
            return 1;
        }
        return value / TRANSFER_TIME;
    }

    // Downloading writes only to the player's local blueprint library.
    // Uploading first reuses content already available to the construction side; if it is missing, the server
    // requests the selected local blueprint and caches the content before producing the used blueprint item.

    @Override
    public IdAllocator getIdAllocator() {
        return IDS;
    }

    /** Download with the same bounded streaming approach as library uploads. */
    private boolean sendSnapshotDownload() {
        Snapshot.Header header = ItemSnapshot.getHeader(invDownIn.getStackInSlot(0));
        Snapshot snapshot = getSnapshotForDownload();
        if (header == null || snapshot == null) return false;
        snapshot = snapshot.copy();
        snapshot.key = new Snapshot.Key(snapshot.key, header);
        byte[] encoded;
        try {
            encoded = NbtSquisher.squish(Snapshot.writeToNBT(snapshot),
                NbtSquishConstants.BUILDCRAFT_V1_COMPRESSED);
        } catch (RuntimeException ex) {
            return false;
        }
        if (encoded.length > MAX_DOWNLOAD_TOTAL_BYTES) return false;
        int parts = Math.max(1, (encoded.length + MAX_DOWNLOAD_PART_BYTES - 1) / MAX_DOWNLOAD_PART_BYTES);
        int transfer = ++downloadSequence;
        for (int index = 0; index < parts; index++) {
            int offset = index * MAX_DOWNLOAD_PART_BYTES;
            int amount = Math.min(MAX_DOWNLOAD_PART_BYTES, encoded.length - offset);
            int partIndex = index;
            createAndSendGuiMessage(NET_DOWN, local -> {
                local.writeBoolean(true);
                local.writeInt(transfer);
                local.writeVarInt(partIndex);
                local.writeVarInt(parts);
                local.writeVarInt(amount);
                local.writeBytes(encoded, offset, amount);
            });
        }
        return true;
    }

    @Override
    public void writePayload(int id, FriendlyByteBuf buffer, BCNetworkSide side) {
        super.writePayload(id, buffer, side);
        if (side == BCNetworkSide.SERVER) {
            if (id == NET_RENDER_DATA) {
                buffer.writeBoolean(selected != null);
                if (selected != null) {
                    selected.writeToByteBuf(buffer);
                    buffer.writeBoolean(selectedBy != null);
                    if (selectedBy != null) buffer.writeUUID(selectedBy);
                }
            }
            if (id == NET_DOWN) {
                // NET_DOWN is sent by sendSnapshotDownload as bounded parts.
                buffer.writeBoolean(false);
            }
            // noinspection StatementWithEmptyBody
            if (id == NET_UP) {
                // Capture the requested blueprint in the targeted packet. A later selection
                // broadcast must not change which key the client serializes.
                buffer.writeBoolean(selected != null);
                if (selected != null) selected.writeToByteBuf(buffer);
            }
            if (id == NET_GUI_DATA || (id == NET_GUI_TICK && (progressDown != progressDownLast || progressUp != progressUpLast))) {
                buffer.writeVarInt(progressDown);
                buffer.writeVarInt(progressUp);
            }
        }
    }

    @Override
    public void readPayload(int id, FriendlyByteBuf buffer, BCNetworkSide side, BCPacketContext ctx) throws IOException {
        super.readPayload(id, buffer, side, ctx);
        if (side == BCNetworkSide.CLIENT) {
            if (id == NET_RENDER_DATA) {
                if (buffer.readBoolean()) {
                    selected = new Snapshot.Key(buffer);
                    selectedBy = buffer.readBoolean() ? buffer.readUUID() : null;
                } else {
                    selected = null;
                    selectedBy = null;
                }
            }
            if (id == NET_DOWN) {
                if (buffer.readBoolean()) {
                    int transferId = buffer.readInt();
                    int part = buffer.readVarInt();
                    int partCount = buffer.readVarInt();
                    int partLength = NetworkSecurity.requireCount(buffer.readVarInt(),
                        MAX_DOWNLOAD_PART_BYTES, "electronic-library download part");
                    if (partCount < 1 || partCount > MAX_DOWNLOAD_PARTS || part < 0 || part >= partCount
                        || partLength > buffer.readableBytes()) {
                        throw new DecoderException("Invalid electronic library download chunk");
                    }
                    byte[] partBytes = new byte[partLength];
                    buffer.readBytes(partBytes);
                    if (part == 0) {
                        downloadParts = new byte[partCount][];
                        downloadTransferId = transferId;
                        downloadNextPart = 0;
                        downloadTotalBytes = 0;
                    }
                    if (downloadParts == null || downloadTransferId != transferId
                        || part != downloadNextPart || partCount != downloadParts.length
                        || downloadTotalBytes + partLength > MAX_DOWNLOAD_TOTAL_BYTES) {
                        downloadParts = null;
                        return;
                    }
                    downloadParts[part] = partBytes;
                    downloadTotalBytes += partLength;
                    downloadNextPart++;
                    if (downloadNextPart == partCount) {
                        byte[] all = new byte[downloadTotalBytes];
                        int offset = 0;
                        for (byte[] partData : downloadParts) {
                            System.arraycopy(partData, 0, all, offset, partData.length);
                            offset += partData.length;
                        }
                        downloadParts = null;
                        Snapshot snapshot = Snapshot.readFromNBT(NbtSquisher.expandBuildCraftV1Limited(
                            all, MAX_UPLOAD_EXPANDED_BYTES, MAX_UPLOAD_NBT_DECODE_BUDGET));
                        // Keep the received key intact until the storage validator checks it.
                        GlobalSavedDataSnapshots.saveClientSnapshot(snapshot);
                    }
                }
            }
            if (id == NET_GUI_TICK || id == NET_GUI_DATA) {
                progressDownLast = progressDown;
                progressUpLast = progressUp;
                progressDown = buffer.readVarInt();
                progressUp = buffer.readVarInt();
            }
            if (id == NET_UP) {
                if (buffer.readBoolean()) {
                    Snapshot.Key requested = new Snapshot.Key(buffer);
                    Snapshot snapshot = GlobalSavedDataSnapshots.getClientSnapshot(requested);
                    if (snapshot != null) {
                        try (OutputStream outputStream = new OutputStream() {
                            private byte[] buf = new byte[4 * 1024];
                            private int pos = 0;
                            private boolean closed = false;
                            
                            private void write(boolean last) throws IOException {
                                MessageManager.sendToServer(createMessage(NET_UP, localBuffer -> {
                                    requested.writeToByteBuf(localBuffer);
                                    localBuffer.writeBoolean(last);
                                    localBuffer.writeByteArray(buf);
                                }));
                            }

                            @Override
                            public void write(int b) throws IOException {
                                buf[pos++] = (byte) b;
                                if (pos >= buf.length) {
                                    write(false);
                                    buf = new byte[buf.length];
                                    pos = 0;
                                }
                            }

                            @Override
                            public void close() throws IOException {
                                if (closed) {
                                    return;
                                }
                                closed = true;
                                buf = Arrays.copyOf(buf, pos);
                                pos = 0;
                                write(true);
                            }
                        }) {
                            NbtSquisher.squish(
                                Snapshot.writeToNBT(snapshot),
                                NbtSquishConstants.BUILDCRAFT_V1_COMPRESSED,
                                outputStream
                            );
                        }
                    }
                }
            }
        }
        if (side == BCNetworkSide.SERVER) {
            if (id == NET_UP) {
                ServerPlayer sender = ctx != null && ctx.player() instanceof ServerPlayer player ? player : null;
                if (sender == null) {
                    throw new DecoderException("Electronic-library upload has no server sender");
                }
                if (!(sender.containerMenu instanceof ContainerElectronicLibrary menu)
                    || menu.tile != this || !menu.stillValid(sender)) {
                    throw new DecoderException("Electronic-library upload does not match the sender's open library menu");
                }

                UUID playerId = sender.getUUID();
                Snapshot.Key key = new Snapshot.Key(buffer);
                Pair<UUID, Snapshot.Key> pair = Pair.of(playerId, key);
                boolean last = buffer.readBoolean();

                try {
                    // The client must be the selecting player and supply the actual snapshot contents.
                    if (!playerId.equals(selectedBy) || selected == null || !selected.equals(key)
                        || !isCleanSnapshot(invUpIn.getStackInSlot(0))
                        || !invUpOut.getStackInSlot(0).isEmpty()) {
                        throw new DecoderException("Electronic-library upload no longer matches the active transfer");
                    }

                    int partLength = NetworkSecurity.requireCount(
                        buffer.readVarInt(), MAX_UPLOAD_PART_BYTES, "electronic-library upload part bytes"
                    );
                    if (!last && partLength == 0) {
                        throw new DecoderException("Electronic-library upload contains an empty non-final part");
                    }
                    NetworkSecurity.requireReadable(buffer, partLength, "electronic-library upload part");
                    byte[] part = new byte[partLength];
                    buffer.readBytes(part);

                    // A client may have only one in-flight upload for this library. Changing selection
                    // abandons the partial transfer state rather than retaining attacker-controlled buffers.
                    upSnapshotsParts.entrySet().removeIf(entry ->
                        entry.getKey().getLeft().equals(playerId) && !entry.getKey().equals(pair)
                    );
                    if (!upSnapshotsParts.containsKey(pair) && upSnapshotsParts.size() >= MAX_CONCURRENT_UPLOADS) {
                        throw new DecoderException("Too many concurrent electronic-library uploads");
                    }

                    UploadAccumulator upload = upSnapshotsParts.computeIfAbsent(pair, ignored -> new UploadAccumulator(level.getGameTime()));
                    upload.add(part, level.getGameTime());
                    if (!last) {
                        return;
                    }

                    Snapshot snapshot = Snapshot.readFromNBT(NbtSquisher.expandBuildCraftV1Limited(
                        upload.join(), MAX_UPLOAD_EXPANDED_BYTES, MAX_UPLOAD_NBT_DECODE_BUDGET
                    ));
                    Snapshot.Header header = snapshot.key.header;
                    Snapshot.Header selectedHeader = getSelectedHeader();
                    if (header == null || selectedHeader == null) {
                        throw new DecoderException("Electronic-library upload has no valid snapshot header");
                    }
                    if (!header.equals(selectedHeader)) {
                        throw new DecoderException("Electronic-library upload header does not match the selected blueprint");
                    }
                    snapshot = SnapshotFileOperations.validatedCopy(snapshot);
                    if (snapshot == null || !sameContentKey(snapshot.key, selected)
                        || !sameContentKey(snapshot.key, header.key)) {
                        throw new DecoderException("Electronic-library upload content does not match the selected blueprint");
                    }
                    GlobalSavedDataSnapshots.cacheServerSnapshot(level, snapshot);
                    finishUpload(snapshot, selectedHeader);
                } catch (IOException | RuntimeException e) {
                    upSnapshotsParts.remove(pair);
                    throw e;
                } finally {
                    if (last) {
                        upSnapshotsParts.remove(pair);
                    }
                }
            }
        }
    }

    private static final class UploadAccumulator {
        private final List<byte[]> parts = new ArrayList<>();
        private int totalBytes;
        private long lastPartTick;

        private UploadAccumulator(long now) {
            this.lastPartTick = now;
        }

        private void add(byte[] part, long now) {
            if (parts.size() >= MAX_UPLOAD_PARTS) {
                throw new DecoderException("Electronic-library upload has too many parts");
            }
            if (part.length > MAX_UPLOAD_TOTAL_BYTES - totalBytes) {
                throw new DecoderException("Electronic-library upload exceeds compressed size limit");
            }
            parts.add(part);
            totalBytes += part.length;
            lastPartTick = now;
        }

        private byte[] join() {
            return Bytes.concat(parts.toArray(new byte[0][]));
        }
    }

	@Override
	public AbstractContainerMenu createMenu(int id, Inventory inv, Player player) {
		return new ContainerElectronicLibrary(id, inv, invDownOut, invDownIn, invUpIn, invUpOut, ContainerLevelAccess.create(level, worldPosition));
	}

	@Override
	public Component getDisplayName() {
		return getBlockState().getBlock().getName();
	}
}
