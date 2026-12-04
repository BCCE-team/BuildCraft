/*
 * Copyright (c) 2017 SpaceToad and the BuildCraft team
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not
 * distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/
 */

package buildcraft.transport.tile;

import java.util.Optional;

import buildcraft.lib.platform.permission.BCPermissions;

import buildcraft.api.v2.event.WorldEventKind;

import buildcraft.api.v2.event.WorldEventContext;

import buildcraft.api.v2.OperationMode;

import buildcraft.api.v2.BuildCraftServices;

import buildcraft.api.v2.BuildCraftApi;

import buildcraft.lib.compat.minecraft.persistence.BCValueOutput;
import buildcraft.lib.compat.minecraft.persistence.BCValueInput;
import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.jetbrains.annotations.NotNull;

import buildcraft.lib.internal.module.BCModules;
import buildcraft.lib.internal.core.EnumPipePart;
import buildcraft.lib.internal.core.InvalidInputDataException;
import buildcraft.lib.internal.tiles.IDebuggable;
import buildcraft.transport.internal.pipe.IFlowItems;
import buildcraft.transport.internal.pipe.IItemPipe;
import buildcraft.transport.internal.pipe.IPipe;
import buildcraft.transport.internal.pipe.IPipeHolder;
import buildcraft.transport.internal.pipe.PipeApi;
import buildcraft.transport.internal.pipe.PipeDefinition;
import buildcraft.transport.internal.pipe.PipeEvent;
import buildcraft.transport.internal.pipe.PipeEventTileState;
import buildcraft.transport.internal.pipe.PipeFlow;
import buildcraft.transport.internal.pluggable.PipePluggable;
import buildcraft.compat.CompatCapTransfromer;
import buildcraft.lib.misc.CapUtil;
import buildcraft.lib.platform.storage.PlatformStorage;
import buildcraft.lib.misc.AdvancementUtil;
import buildcraft.lib.misc.data.IdAllocator;
import buildcraft.lib.tile.TileBC_Neptune;
import buildcraft.silicon.plug.FilterEventHandler;
import buildcraft.transport.item.ItemPipeHolder;
import buildcraft.transport.BCTransportBlocks;
import buildcraft.transport.pipe.Pipe;
import buildcraft.transport.api2.ApiPipePluggable;
import buildcraft.transport.api2.ApiPortCapabilities;
import buildcraft.transport.api2.PipeEndpointRuntime;
import buildcraft.api.v2.pipe.PipeExternalEndpoint;
import buildcraft.transport.pipe.PipeEventBus;
import buildcraft.transport.pipe.PluggableHolder;
import buildcraft.transport.wire.WireManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import buildcraft.lib.platform.capability.BlockCapability;
import buildcraft.lib.net.BCNetworkSide;
import buildcraft.lib.net.BCPacketContext;
import buildcraft.lib.compat.GameProfileCompat;
import buildcraft.lib.compat.NbtCompat;

public class TilePipeHolder extends TileBC_Neptune implements IPipeHolder, IDebuggable{
    private static final Direction[] CACHED_DIRECTIONS = Direction.values();

    protected static final IdAllocator IDS = TileBC_Neptune.IDS.makeChild("pipe");

    public static final int NET_UPDATE_MULTI = IDS.allocId("UPDATE_MULTI");
    public static final int NET_UPDATE_PIPE_BEHAVIOUR = getReceiverId(PipeMessageReceiver.BEHAVIOUR);
    public static final int NET_UPDATE_PIPE_FLOW = getReceiverId(PipeMessageReceiver.FLOW);
    public static final int NET_UPDATE_PLUG_DOWN = getReceiverId(PipeMessageReceiver.PLUGGABLE_DOWN);
    public static final int NET_UPDATE_PLUG_UP = getReceiverId(PipeMessageReceiver.PLUGGABLE_UP);
    public static final int NET_UPDATE_PLUG_NORTH = getReceiverId(PipeMessageReceiver.PLUGGABLE_NORTH);
    public static final int NET_UPDATE_PLUG_SOUTH = getReceiverId(PipeMessageReceiver.PLUGGABLE_SOUTH);
    public static final int NET_UPDATE_PLUG_WEST = getReceiverId(PipeMessageReceiver.PLUGGABLE_WEST);
    public static final int NET_UPDATE_PLUG_EAST = getReceiverId(PipeMessageReceiver.PLUGGABLE_EAST);
    public static final int NET_UPDATE_WIRES = getReceiverId(PipeMessageReceiver.WIRES);
    public static final int NET_UPDATE_API_COMPONENTS = getReceiverId(PipeMessageReceiver.API_COMPONENTS);

    private static final ResourceLocation ADVANCEMENT_PLACE_PIPE = new ResourceLocation(
        "buildcrafttransport:pipe_dream"
    );

    public IdAllocator getIdAllocator() {
        return IDS;
    }

    private final int[] redstoneValues = new int[6];
    private final int[] oldRedstoneValues = new int[] { -1, -1, -1, -1, -1, -1 };

    static {
        for (PipeMessageReceiver rec : PipeMessageReceiver.values()) {
            IDS.allocId("UPDATE_" + rec);
        }
    }

    public static final int[] NET_UPDATE_PLUGS = { //
        NET_UPDATE_PLUG_DOWN, NET_UPDATE_PLUG_UP, //
        NET_UPDATE_PLUG_NORTH, NET_UPDATE_PLUG_SOUTH, //
        NET_UPDATE_PLUG_WEST, NET_UPDATE_PLUG_EAST,//
    };

    private static int getReceiverId(PipeMessageReceiver type) {
        return NET_UPDATE_MULTI + 1 + type.ordinal();
    }

    public final WireManager wireManager = new WireManager(this);
    public final PipeEventBus eventBus = new PipeEventBus();
    private PlatformStorage.NeighbourLookup[] neighbourCapabilities;

    private final Map<Direction, PluggableHolder> pluggables = new EnumMap<>(Direction.class);
    private Pipe pipe = Pipe.EMPTY;
    private boolean scheduleRenderUpdate = true;
    private boolean externalShapeRefreshPending;
    /** Send one complete pipe creation payload after placement, before incremental behaviour/flow updates. */
    private boolean scheduleFullRenderSync;
    private long lastPeriodicSaveTick = Long.MIN_VALUE;
    private boolean wasFlowPersistentlyActive;
    private final Set<PipeMessageReceiver> networkUpdates = EnumSet.noneOf(PipeMessageReceiver.class);
    private final Set<PipeMessageReceiver> networkGuiUpdates = EnumSet.noneOf(PipeMessageReceiver.class);
    /** Payload source while a synchronous NET_UPDATE_MULTI packet is being encoded. */
    private Set<PipeMessageReceiver> activeNetworkBatch = Collections.emptySet();
    
    private CompoundTag unknownData;
    private HolderLookup.Provider serializationRegistries;
    public int hitPart = 0;

    public TilePipeHolder(BlockPos pos, BlockState bs) {
    	super(BCTransportBlocks.PIPE_HOLDER_BE.get(), pos, bs);
        for (Direction side : CACHED_DIRECTIONS) {
            pluggables.put(side, new PluggableHolder(this, side));
        }
        caps.addCapabilityInstance(PipeApi.CAP_PIPE_HOLDER, this, EnumPipePart.values());
        caps.addCapability(PipeApi.CAP_PIPE, this::getPipe, EnumPipePart.values());
        caps.addCapability(PipeApi.CAP_PLUG, this::getPluggable, EnumPipePart.FACES);
    }

    
    
    protected boolean storesMachineDataAtRoot() { return true; }
    protected boolean requiresPersistenceRegistries() { return false; }

    // Read + write
    protected void writeData(BCValueOutput output) {
        super.writeData(output);
        HolderLookup.Provider previousRegistries = serializationRegistries;
        serializationRegistries = output.hasRegistries() ? output.registries() : previousRegistries;
        try {
            if (pipe != Pipe.EMPTY) {
                output.put("pipe", pipe.writeToNbt());
            } else if (unknownData != null) {
                // Never erase a pipe merely because this version cannot decode it yet.
                output.put("pipe", unknownData.copy());
            }
            CompoundTag plugs = new CompoundTag();
            for (Direction face : CACHED_DIRECTIONS) {
                CompoundTag plugTag = pluggables.get(face).writeToNbt();
                if (!plugTag.isEmpty()) {
                    plugs.put(face.getName(), plugTag);
                }
            }
            if (!plugs.isEmpty()) {
                output.put("plugs", plugs);
            }
            output.put("wireManager", wireManager.writeToNbt());
            output.writeIntArray("redstone", redstoneValues.clone());
        } finally {
            serializationRegistries = previousRegistries;
        }
    }

    protected void readData(BCValueInput input) {
        super.readData(input);
        HolderLookup.Provider previousRegistries = serializationRegistries;
        serializationRegistries = input.registries();
        try {
            unknownData = null;
            pipe = Pipe.EMPTY;
            CompoundTag pipeData = input.findCompound("pipe").orElse(null);
            if (pipeData != null) {
                try {
                    pipe = new Pipe(this, pipeData);
                    eventBus.registerHandler(pipe.behaviour);
                    eventBus.registerHandler(pipe.flow);
                    if (pipe.flow instanceof IFlowItems && BCModules.SILICON.isLoaded()) {
                        eventBus.registerHandler(FilterEventHandler.class);
                    }
                } catch (InvalidInputDataException | RuntimeException e) {
                    // Preserve unknown/broken pipe payloads instead of turning a saved holder into air.
                    buildcraft.lib.internal.debug.BCLog.logger.warn(
                        "Failed to migrate pipe at {}; preserving its original NBT", worldPosition, e
                    );
                    pipe = Pipe.EMPTY;
                    unknownData = pipeData.copy();
                }
            }
            CompoundTag plugs = input.findCompound("plugs").orElseGet(CompoundTag::new);
            for (Direction face : CACHED_DIRECTIONS) {
                pluggables.get(face).readFromNbt(NbtCompat.getCompound(plugs, face.getName()));
            }
            wireManager.readFromNbt(
                input.findCompound("wireManager").orElseGet(CompoundTag::new)
            );
            int[] temp = input.readIntArray("redstone");
            if (temp.length == 6) System.arraycopy(temp, 0, redstoneValues, 0, redstoneValues.length);
        } finally {
            serializationRegistries = previousRegistries;
        }
    }


    public static HolderLookup.Provider getRegistryAccess(IPipe pipe) {
        if (pipe.getHolder().getPipeTile() instanceof TilePipeHolder holder
            && holder.serializationRegistries != null) {
            return holder.serializationRegistries;
        }
        Level world = pipe.getHolder().getPipeWorld();
        if (world != null) {
            return world.registryAccess();
        }
        throw new IllegalStateException("Cannot serialize pipe data without a registry lookup");
    }
    
    

    // Misc

    public void onPlacedBy(LivingEntity placer, ItemStack stack) {
        super.onPlacedBy(placer, stack);
        Item item = stack.getItem();
        if (item instanceof IItemPipe) {
            PipeDefinition definition = ((IItemPipe) item).getDefinition();
            this.unknownData = null;
            this.pipe = new Pipe(this, definition);
            unknownData = null;
            eventBus.registerHandler(pipe.behaviour);
            eventBus.registerHandler(pipe.flow);
            if (pipe.flow instanceof IFlowItems && BCModules.SILICON.isLoaded()) {
                eventBus.registerHandler(FilterEventHandler.class);
            }
            int meta = ItemPipeHolder.getPipeColorId(stack);
            if (meta > 0 && meta <= 16) {
                pipe.setColour(DyeColor.byId(meta - 1));
            }
            if (level != null && !level.isClientSide()) {
                pipe.onApiPlaced();
                externalShapeRefreshPending = true;
                // BC8 PipePlacedEvent: notification only, never a post-placement veto.
                // A pipe placement is also a block placement, but these are post-commit notifications.
                var placementActor = BCPermissions.actor(getOwner(), ResourceLocation.tryParse("buildcraft:pipe_placement"));
                var worldEvents = BuildCraftApi.service(BuildCraftServices.WORLD_EVENTS);
                worldEvents.dispatch(new WorldEventContext(WorldEventKind.BLOCK_PLACED, level, worldPosition,
                    placementActor, Optional.of(getBlockState()), Optional.empty(), OperationMode.EXECUTE));
                worldEvents.dispatch(new WorldEventContext(WorldEventKind.PIPE_PLACED, level, worldPosition,
                    placementActor, Optional.of(getBlockState()), Optional.of(pipe.typeId()), OperationMode.EXECUTE));
            }
        }
        if (level != null && !level.isClientSide()) {
            markChunkDirty();
            // The capability provider exists as soon as the holder BE is created, but the actual pipe is installed
            // only here. Any cached EMPTY capability must therefore be invalidated immediately. Also notify every
            // neighbour so machines/engines and already-placed pipes can refresh their side topology.
            // Fabric sided lookup resolves the current handler dynamically; notify adjacent tiles.
            notifyLoadedNeighbours();
            markAdjacentPipesForUpdate();
            pipe.markForUpdate();
            // The holder block is created before setPlacedBy fills in the actual pipe. Incremental connection updates
            // may otherwise reach a client whose holder still contains Pipe.EMPTY. Defer one full state packet until
            // the next tile tick so the block entity is present client-side and the pipe has its initial connections.
            scheduleFullRenderSync = true;
        }
        scheduleRenderUpdate();

        if (level != null && !level.isClientSide() && hasOwner()) {
            AdvancementUtil.unlockAdvancement(GameProfileCompat.id(getOwner()), ADVANCEMENT_PLACE_PIPE);
        }
    }

    public void onRemove(boolean dropSelf) {
        if (level != null && !level.isClientSide()) {
            for (Direction face : CACHED_DIRECTIONS) {
                PipePluggable pluggable = getPluggable(face);
                if (pluggable != PipePluggable.EMPTY) {
                    pluggable.onRemove();
                }
            }
        }
        if (pipe != Pipe.EMPTY) {
            pipe.onApiRemoved();
            pipe.invalidateApiComponents();
        }
        markAdjacentPipesForUpdate();
    }

	public void setRemoved() {
        neighbourCapabilities = null;
        // Base class now calls onChunkUnloaded at the Fabric removal boundary.
		super.setRemoved();
		if (eventBus.hasHandlers(PipeEventTileState.Invalidate.class)) {
            eventBus.fireEvent(new PipeEventTileState.Invalidate(this));
        }
		wireManager.invalidate();
	}

    public void clearRemoved() {
        super.clearRemoved();
        if (eventBus.hasHandlers(PipeEventTileState.Validate.class)) {
            eventBus.fireEvent(new PipeEventTileState.Validate(this));
        }
        wireManager.validate();
        // onLoad is delayed until after NBT decoding, once per activation.
    }

    public void onChunkUnloaded() {
        neighbourCapabilities = null;
        super.onChunkUnloaded();
        if (pipe != Pipe.EMPTY) pipe.onChunkUnloaded();
        markAdjacentPipesForUpdate();
        if (eventBus.hasHandlers(PipeEventTileState.ChunkUnload.class)) {
            eventBus.fireEvent(new PipeEventTileState.ChunkUnload(this));
        }
    }

    public void onLoad() {
        super.onLoad();
        if (pipe != Pipe.EMPTY) {
            pipe.onLoad();
            if (level != null && !level.isClientSide()) externalShapeRefreshPending = true;
            if (level != null && !level.isClientSide()) {
                // Includes builders/stripes and holders restored from NBT, not just BlockItem placement.
                markAdjacentPipesForUpdate();
                notifyLoadedNeighbours();
                scheduleFullRenderSync = true;
            }
        }
        wireManager.validate();
    }

    /** Re-announce available storage to adjacent machines after Fabric activates this holder. */
    private void notifyLoadedNeighbours() {
        if (level == null || level.isClientSide()) return;
        Block source = getBlockState().getBlock();
        for (Direction side : CACHED_DIRECTIONS) {
            BlockPos target = worldPosition.relative(side);
            if (level.hasChunkAt(target)) level.neighborChanged(target, source, worldPosition);
        }
    }

    /** Invalidate physical peers even when a plug hides their sided CAP_PIPE. Never load a chunk. */
    public void markAdjacentPipesForUpdate() {
        if (level == null || level.isClientSide()) return;
        for (Direction side : CACHED_DIRECTIONS) {
            BlockPos target = worldPosition.relative(side);
            if (!level.hasChunkAt(target)) continue;
            if (level.getBlockEntity(target) instanceof TilePipeHolder other && !other.isRemoved()) {
                other.markPipeTopologyDirty();
            }
        }
    }

	public void neighbourBlockChanged(BlockState state, BlockPos neighbor, boolean harvest) {
        // 1.21.11 can report ordinary block changes through either neighbour callback. Always invalidate the
        // inherited neighbour tile cache and drive the same pipe-topology update path for both callbacks.
        super.onNeighbourBlockChanged(state, neighbor);
        markPipeTopologyDirty();
	}

    public void onNeighbourBlockChanged(BlockState state, BlockPos neighbour) {
        super.onNeighbourBlockChanged(state, neighbour);
        markPipeTopologyDirty();
    }

    private void markPipeTopologyDirty() {
        if (level == null || level.isClientSide() || pipe == Pipe.EMPTY) {
            return;
        }
        pipe.markForUpdate();
    }
    
    // ITickable

    /** Re-announce sided storage after the holder is populated. Foreign pipes such as Classic Pipes
     * discover connections in updateShape, not in neighborChanged. Run once before the next flow tick,
     * when the server-side block entity and its capabilities are fully initialized.
     */
    private void refreshExternalNeighbourShapes() {
        if (!externalShapeRefreshPending || level == null || level.isClientSide()
            || isRemoved() || pipe == Pipe.EMPTY) return;
        externalShapeRefreshPending = false;
        BlockState state = getBlockState();
        for (Direction side : CACHED_DIRECTIONS) {
            BlockPos target = worldPosition.relative(side);
            if (!level.hasChunkAt(target)) continue;
            BlockEntity neighbour = level.getBlockEntity(target);
            if (neighbour == null || neighbour.isRemoved()) continue;
            if (neighbour instanceof TilePipeHolder holder) {
                // Recheck both ends after placement/load. A neighbour can have
                // scanned before this holder had its real pipe or capabilities.
                // Mark only; the normal connection rules still decide compatibility.
                Pipe neighbourPipe = holder.getPipe();
                if (neighbourPipe != Pipe.EMPTY) neighbourPipe.markForUpdate();
                continue;
            }
            // Use the vanilla shape-update queue so the other block owns its connection state and sync.
            level.neighborShapeChanged(side.getOpposite(), state, target, worldPosition, Block.UPDATE_ALL, 512);
        }
        // Fabric endpoints may only support insertion once their own side has been connected.
        neighbourCapabilities = null;
        pipe.markForUpdate();
    }

    public void update() {
        refreshExternalNeighbourShapes();
        Arrays.fill(redstoneValues, 0);
        // Tick objects
        if (pipe != Pipe.EMPTY) {
            pipe.onTick();
        }
        for (Direction face : CACHED_DIRECTIONS) {
            pluggables.get(face).onTick();
        }
        if (pipe != Pipe.EMPTY) pipe.onApiPostAttachmentTick();

        if (scheduleFullRenderSync && !level.isClientSide()) {
            scheduleFullRenderSync = false;
            sendNetworkUpdate(NET_RENDER_DATA);
        }

        // Coalesce all pipe-part changes scheduled in the same tick into one packet.
        if (!networkUpdates.isEmpty()) {
            sendNetworkBatch(EnumSet.copyOf(networkUpdates), false);
        }
        // No need to send GUI updates to specific players if the same parts were just broadcast to watchers.
        networkGuiUpdates.removeAll(networkUpdates);
        networkUpdates.clear();

        if (!networkGuiUpdates.isEmpty()) {
            sendNetworkBatch(EnumSet.copyOf(networkGuiUpdates), true);
        }
        networkGuiUpdates.clear();

        if (scheduleRenderUpdate) {
            scheduleRenderUpdate = false;
            redrawBlock();
        }

        wireManager.tick();

        if (!Arrays.equals(redstoneValues, oldRedstoneValues)) {
            Block block = level.getBlockState(worldPosition).getBlock();
            level.updateNeighborsAt(worldPosition, block);
            for (int i = 0; i < 6; i++) {
                Direction face = CACHED_DIRECTIONS[i];
                if (oldRedstoneValues[i] != redstoneValues[i]) {
                    level.updateNeighborsAt(worldPosition.offset(face.getNormal()), block);
                }
            }
            System.arraycopy(redstoneValues, 0, oldRedstoneValues, 0, redstoneValues.length);
        }

        if (!level.isClientSide() && pipe != Pipe.EMPTY) {
            boolean flowActive = pipe.flow.requiresPeriodicSave() || pipe.behaviour.requiresPeriodicSave();
            long now = level.getGameTime();
            if (flowActive && (lastPeriodicSaveTick == Long.MIN_VALUE || now - lastPeriodicSaveTick >= 20)) {
                markChunkDirty();
                lastPeriodicSaveTick = now;
            } else if (!flowActive && wasFlowPersistentlyActive) {
                // Persist the transition to empty as well, otherwise the last saved travelling item/fluid could
                // reappear after a reload.
                markChunkDirty();
                lastPeriodicSaveTick = now;
            }
            wasFlowPersistentlyActive = flowActive;
        }
    }

    private void sendNetworkBatch(Set<PipeMessageReceiver> parts, boolean guiOnly) {
        if (parts.isEmpty()) return;
        if (parts.size() == 1) {
            int id = getReceiverId(parts.iterator().next());
            if (guiOnly) sendNetworkGuiUpdate(id);
            else sendNetworkUpdate(id);
            return;
        }
        activeNetworkBatch = EnumSet.copyOf(parts);
        try {
            if (guiOnly) sendNetworkGuiUpdate(NET_UPDATE_MULTI);
            else sendNetworkUpdate(NET_UPDATE_MULTI);
        } finally {
            activeNetworkBatch = Collections.emptySet();
        }
    }

    // Network

    public void writePayload(int id, FriendlyByteBuf buffer, BCNetworkSide side) {
        super.writePayload(id, buffer, side);
        if (id == NET_UPDATE_MULTI) {
            int mask = 0;
            for (PipeMessageReceiver type : activeNetworkBatch) {
                mask |= 1 << type.ordinal();
            }
            buffer.writeShort(mask);
            for (PipeMessageReceiver type : PipeMessageReceiver.values()) {
                if ((mask & (1 << type.ordinal())) != 0) {
                    writePayload(getReceiverId(type), buffer, side);
                }
            }
            return;
        }
        if (side == BCNetworkSide.SERVER) {
            if (id == NET_RENDER_DATA) {
                if (pipe == Pipe.EMPTY) {
                    buffer.writeBoolean(false);
                } else {
                    buffer.writeBoolean(true);
                    pipe.writeCreationPayload(buffer);
                }
                for (Direction face : CACHED_DIRECTIONS) {
                    pluggables.get(face).writeCreationPayload(buffer);
                }
                wireManager.writePayload(buffer, side);
            } else if (id == NET_UPDATE_PIPE_BEHAVIOUR) {
                if (pipe == Pipe.EMPTY) {
                    buffer.writeBoolean(false);
                } else {
                    buffer.writeBoolean(true);
                    pipe.writePayload(buffer, side);
                }
            } else if (id == NET_UPDATE_WIRES) {
                wireManager.writePayload(buffer, side);
            } else if (id == NET_UPDATE_API_COMPONENTS) {
                buffer.writeBoolean(pipe != Pipe.EMPTY);
                if (pipe != Pipe.EMPTY) pipe.writeApiComponentSync(buffer);
            }
        }
        if (id == NET_UPDATE_PIPE_FLOW) {
            if (pipe == Pipe.EMPTY || pipe.flow == null) {
                buffer.writeBoolean(false);
            } else {
                buffer.writeBoolean(true);
                pipe.flow.writePayload(PipeFlow.NET_ID_UPDATE, buffer, side);
            }
        } else if (id == NET_UPDATE_PLUG_DOWN) pluggables.get(Direction.DOWN).writePayload(buffer, side);
        else if (id == NET_UPDATE_PLUG_UP) pluggables.get(Direction.UP).writePayload(buffer, side);
        else if (id == NET_UPDATE_PLUG_NORTH) pluggables.get(Direction.NORTH).writePayload(buffer, side);
        else if (id == NET_UPDATE_PLUG_SOUTH) pluggables.get(Direction.SOUTH).writePayload(buffer, side);
        else if (id == NET_UPDATE_PLUG_WEST) pluggables.get(Direction.WEST).writePayload(buffer, side);
        else if (id == NET_UPDATE_PLUG_EAST) pluggables.get(Direction.EAST).writePayload(buffer, side);
    }

    public void readPayload(int id, FriendlyByteBuf buffer, BCNetworkSide side, BCPacketContext ctx) throws IOException {
        super.readPayload(id, buffer, side, ctx);
        if (side == BCNetworkSide.CLIENT) {
            // A holder can exist before its full creation payload, or be replaced while an
            // incremental packet is queued. A batch has no per-part lengths: discard the
            // complete incremental payload rather than attempt to decode it against Pipe.EMPTY.
            if (pipe == Pipe.EMPTY && (id == NET_UPDATE_MULTI || id == NET_UPDATE_PIPE_BEHAVIOUR
                    || id == NET_UPDATE_PIPE_FLOW || id == NET_UPDATE_API_COMPONENTS)) {
                buffer.skipBytes(buffer.readableBytes());
                return;
            }
            if (id == NET_RENDER_DATA) {
            	if (buffer.readBoolean()) {
                    if (pipe != Pipe.EMPTY) {
                        pipe.invalidateApiComponents();
                        eventBus.unregisterHandler(pipe.behaviour);
                        eventBus.unregisterHandler(pipe.flow);
                        eventBus.unregisterHandler(FilterEventHandler.class);
                    }
                    pipe = new Pipe(this, buffer, ctx);
                    eventBus.registerHandler(pipe.behaviour);
                    eventBus.registerHandler(pipe.flow);
                    if (pipe.flow instanceof IFlowItems && BCModules.SILICON.isLoaded()) {
                        eventBus.registerHandler(FilterEventHandler.class);
                    }
                } else if (pipe != Pipe.EMPTY) {
                    pipe.invalidateApiComponents();
                    eventBus.unregisterHandler(pipe.behaviour);
                    eventBus.unregisterHandler(pipe.flow);
                    eventBus.unregisterHandler(FilterEventHandler.class);
                    pipe = Pipe.EMPTY;
                }
                for (Direction face : CACHED_DIRECTIONS) {
                    pluggables.get(face).readCreationPayload(buffer);
                }
                wireManager.readPayload(buffer, side, ctx);
                refreshClientPipeModel();
            } else if (id == NET_UPDATE_MULTI) {
                int total = buffer.readUnsignedShort();
                for (PipeMessageReceiver type : PipeMessageReceiver.values()) {
                    if (((total >> type.ordinal()) & 1) == 1) {
                        readPayload(getReceiverId(type), buffer, side, ctx);
                    }
                }
            } else if (id == NET_UPDATE_PIPE_BEHAVIOUR) {
                // Apply the authoritative connection map before refreshing ModelData so the rebuilt chunk
                // always uses the connection lengths decoded by this payload.
                if (buffer.readBoolean()) {
                    if (pipe == Pipe.EMPTY) {
                        throw new IllegalStateException("Pipe was null when it shouldn't have been!");
                    } else {
                        pipe.readPayload(buffer, side, ctx);
                    }
                }
                refreshClientPipeModel();
            } else if (id == NET_UPDATE_API_COMPONENTS) {
                if (buffer.readBoolean()) {
                    if (pipe == Pipe.EMPTY) throw new IOException("Pipe missing for component update");
                    pipe.readApiComponentSync(buffer);
                }
                refreshClientPipeModel();
            } else if (id == NET_UPDATE_WIRES) {
                wireManager.readPayload(buffer, side, ctx);
                refreshClientPipeModel();
            }
        }
        if (id == NET_UPDATE_PIPE_FLOW) {
            if (buffer.readBoolean()) {
                if (pipe == Pipe.EMPTY) {
                    throw new IllegalStateException("Pipe was null when it shouldn't have been!");
                } else {
                    int fId = buffer.readShort();
                    pipe.flow.readPayload(fId, buffer, side);
                }
            }
        } else if (id == NET_UPDATE_PLUG_DOWN) pluggables.get(Direction.DOWN).readPayload(buffer, side, ctx);
        else if (id == NET_UPDATE_PLUG_UP) pluggables.get(Direction.UP).readPayload(buffer, side, ctx);
        else if (id == NET_UPDATE_PLUG_NORTH) pluggables.get(Direction.NORTH).readPayload(buffer, side, ctx);
        else if (id == NET_UPDATE_PLUG_SOUTH) pluggables.get(Direction.SOUTH).readPayload(buffer, side, ctx);
        else if (id == NET_UPDATE_PLUG_WEST) pluggables.get(Direction.WEST).readPayload(buffer, side, ctx);
        else if (id == NET_UPDATE_PLUG_EAST) pluggables.get(Direction.EAST).readPayload(buffer, side, ctx);

        if (side == BCNetworkSide.CLIENT && id >= NET_UPDATE_PLUG_DOWN && id <= NET_UPDATE_PLUG_EAST) {
            refreshClientPipeModel();
        }
    }

    private void refreshClientPipeModel() {
        if (level == null || !level.isClientSide()) {
            return;
        }
        requestModelDataUpdate();
        BlockState state = getBlockState();
        level.sendBlockUpdated(worldPosition, state, state, Block.UPDATE_CLIENTS);
    }

    // IPipeHolder

	public Level getPipeWorld() {
		return getLevel();
	}

    public BlockPos getPipePos() {
        return getBlockPos();
    }


    public BlockEntity getPipeTile() {
        return this;
    }

    public Pipe getPipe() {
        return pipe;
    }

    public boolean canPlayerInteract(Player player) {
        return canInteractWith(player);
    }

    public PipePluggable getPluggable(Direction side) {
        if (side == null) return PipePluggable.EMPTY;
        return pluggables.get(side).pluggable;
    }

    public PipePluggable replacePluggable(Direction side, PipePluggable with) {
        Arrays.fill(redstoneValues, 0);
        PluggableHolder holder = pluggables.get(side);
        PipePluggable old = holder.pluggable;
        holder.setPluggable(with);

        eventBus.unregisterHandler(old);
        eventBus.registerHandler(with);

        if (pipe != Pipe.EMPTY) {
            pipe.markForUpdate();
        }
        if (!level.isClientSide()) {
            if (old != with) {
                externalShapeRefreshPending = true;
                wireManager.getWireSystems().rebuildWireSystemsAround(this);
                markChunkDirty();
            }
            holder.sendNewPluggableData();
        }
        scheduleRenderUpdate();
        if (!level.isClientSide()) {
            // Pluggables can add/remove/block side capabilities, so both local capability caches and neighbouring
            // connection graphs must be invalidated, not just the single visual side.
            // Fabric sided lookup resolves the current handler dynamically; notify adjacent tiles.
            notifyLoadedNeighbours();
            markAdjacentPipesForUpdate();
        }
        return old;
    }

    public IPipe getNeighbourPipe(Direction side) {
        if (level == null || side == null || isRemoved()) {
            return Pipe.EMPTY;
        }
        BlockPos neighbourPos = worldPosition.relative(side);
        if (!level.hasChunkAt(neighbourPos)) return Pipe.EMPTY;
        IPipe neighbourPipe = CapUtil.getCapability(level, neighbourPos, PipeApi.CAP_PIPE, side.getOpposite());
        return neighbourPipe == null ? Pipe.EMPTY : neighbourPipe;
    }

    
    
    @Nullable
    public <T> T getCapabilityFromPipe(
        Direction side, @Nonnull BlockCapability<T, Direction> capability
    ) {
        PipePluggable plug = getPluggable(side);
        if (plug != PipePluggable.EMPTY) {
            T value = plug.getInternalCapability(capability);
            if (value != null) {
                return value;
            }
            if (plug.isBlocking()) {
                return null;
            }
        }
        if (pipe.isConnected(side) && level != null && level.hasChunkAt(worldPosition.relative(side))) {
            PipeExternalEndpoint endpoint = PipeEndpointRuntime.find(level, pipe, side).orElse(null);
            if (endpoint != null && PipeEndpointRuntime.canConnect(endpoint, pipe, side)) {
                T custom = ApiPortCapabilities.external(endpoint, capability);
                if (custom != null) return custom;
            }
            Direction targetSide = side.getOpposite();
            BlockPos neighbourPos = worldPosition.relative(side);
            PlatformStorage.NeighbourLookup lookup;
            if (level instanceof net.minecraft.server.level.ServerLevel serverLevel
                    && serverLevel.getServer().isSameThread() && !isRemoved()) {
                if (neighbourCapabilities == null) neighbourCapabilities = new PlatformStorage.NeighbourLookup[6];
                lookup = neighbourCapabilities[side.ordinal()];
                if (lookup == null || !lookup.matches(level)) {
                    lookup = new PlatformStorage.NeighbourLookup(level, neighbourPos);
                    neighbourCapabilities[side.ordinal()] = lookup;
                }
            } else {
                lookup = new PlatformStorage.NeighbourLookup(level, neighbourPos);
            }
            // Compatibility adapters still get first chance, but are never retained in the cache.
            if (capability == CapUtil.CAP_FLUIDS && CompatCapTransfromer.INSTANCE.hasFluidAdapters()) {
                BlockEntity neighbour = lookup.blockEntity();
                if (neighbour != null) {
                    T transformed = CompatCapTransfromer.INSTANCE.getCap(neighbour, capability, targetSide).orElse(null);
                    if (transformed != null) return transformed;
                }
            }
            return CapUtil.getNeighbourCapability(lookup, capability, targetSide);
        }
        return null;
    }

    public void scheduleRenderUpdate() {
        scheduleRenderUpdate = true;
    }

    public void scheduleNetworkUpdate(PipeMessageReceiver... parts) {
        Collections.addAll(networkUpdates, parts);
        if (level != null && !level.isClientSide()) {
            markChunkDirty();
        }
    }

    public void scheduleNetworkGuiUpdate(PipeMessageReceiver... parts) {
        Collections.addAll(networkGuiUpdates, parts);
    }

    public void sendMessage(PipeMessageReceiver to, IWriter writer) {
        createAndSendMessage(getReceiverId(to), writer::write);
    }

    public void sendGuiMessage(PipeMessageReceiver to, IWriter writer) {
        createAndSendGuiMessage(getReceiverId(to), writer::write);
    }

    public WireManager getWireManager() {
        return wireManager;
    }

    public boolean fireEvent(PipeEvent event) {
        return eventBus.fireEvent(event);
    }

    @Override
    public boolean hasEventHandlers(Class<? extends PipeEvent> eventClass) {
        return eventBus.hasHandlers(eventClass);
    }


    public int getRedstoneInput(Direction side) {
        if (side == null) {
            return level.getBestNeighborSignal(worldPosition);
        } else {
            return level.getSignal(worldPosition.offset(side.getNormal()), side);
        }
    }

    public boolean setRedstoneOutput(Direction side, int value) {
        if (side == null) {
            for (Direction facing : CACHED_DIRECTIONS) {
                redstoneValues[facing.ordinal()] = value;
            }
        } else {
            redstoneValues[side.ordinal()] = value;
        }
        return true;
    }

    public int getRedstoneOutput(Direction side) {
        return redstoneValues[side.ordinal()];
    }
    
	public void rotate(Rotation axis) {
    	if(axis == Rotation.NONE)
    		return;
    	Map<Direction, PluggableHolder> copyPluggables = Map.copyOf(pluggables);
    	pluggables.clear();
        for (Map.Entry<Direction, PluggableHolder> e : copyPluggables.entrySet()) {
            PluggableHolder plug = e.getValue();
			plug.rotate(axis);
            pluggables.put(axis.rotate(e.getKey()), plug);
        }

        wireManager.rotate(axis);
        int[] newRedstione = new int[6];
        for(Direction face : CACHED_DIRECTIONS)
        	newRedstione[axis.rotate(face).ordinal()] = redstoneValues[face.ordinal()];
        System.arraycopy(newRedstione, 0, redstoneValues, 0, redstoneValues.length);
        if (pipe != Pipe.EMPTY) pipe.rotate(axis);
        if (level != null && !level.isClientSide()) {
            wireManager.getWireSystems().rebuildWireSystemsAround(this);
            markAdjacentPipesForUpdate();
            scheduleFullRenderSync = true;
            markChunkDirty();
        }
        scheduleRenderUpdate();
	}

    /** Allow external transport networks to insert through Fabric's native sided lookup. */
    @Override
    public net.fabricmc.fabric.api.transfer.v1.storage.Storage<
        net.fabricmc.fabric.api.transfer.v1.item.ItemVariant> buildcraftItemStorage(@Nullable Direction side) {
        var handler = getCapability(CapUtil.CAP_ITEMS, side);
        if (handler != null) return buildcraft.lib.platform.storage.FabricOwnedStorageAdapters.items(
            handler, this::markChunkDirty);
        var input = buildcraft.transport.pipe.flow.PipeItemInput.find(this, side);
        return input == null ? null : new buildcraft.lib.platform.storage.FabricPipeItemStorage(input);
    }

    @Override
    public net.fabricmc.fabric.api.transfer.v1.storage.Storage<
        net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant> buildcraftFluidStorage(@Nullable Direction side) {
        var handler = getCapability(CapUtil.CAP_FLUIDS, side);
        return handler == null ? null : buildcraft.lib.platform.storage.FabricOwnedStorageAdapters.fluids(
            handler, this::markChunkDirty);
    }

    // Caps

    
    @Nullable
    public <T> T getCapability(
        BlockCapability<T, Direction> capability, @Nullable Direction facing
    ) {
        if (facing != null) {
            PipePluggable plug = getPluggable(facing);
            if (plug != PipePluggable.EMPTY) {
                if (plug instanceof ApiPipePluggable api) {
                    T exposed = ApiPortCapabilities.attachment(api.attachment(), capability);
                    if (exposed != null) return exposed;
                }
                T value = plug.getCapability(capability);
                if (value != null) {
                    return value;
                }
                if (plug.isBlocking()) {
                    return null;
                }
            }
        }
        if (pipe != Pipe.EMPTY) {
            // Fabric storage lookups delegate to this stable sided capability view.
            if (capability == CapUtil.CAP_FLUIDS && pipe.getFlow() instanceof buildcraft.transport.pipe.flow.PipeFlowFluids fluids) {
                @SuppressWarnings("unchecked") T result = (T) fluids.resourceHandler(facing);
                if (result != null) return result;
            }
            if (capability == CapUtil.CAP_FE && pipe.getFlow() instanceof buildcraft.transport.pipe.flow.PipeFlowForgeEnergy energy) {
                @SuppressWarnings("unchecked") T result = (T) energy.resourceHandler(facing);
                if (result != null) return result;
            }
            T value = pipe.getCapability(capability, facing);
            if (value != null) {
                return value;
            }
        }
        return super.getCapability(capability, facing);
    }

    
    public void requestModelDataUpdate() {
        // World-facing Fabric block-model data is acquired from this tile when
        // a chunk rebuild occurs. No NeoForge model-data cache exists here.
        scheduleRenderUpdate();
    }

    // Client side stuffs

    public void getDebugInfo(List<String> left, List<String> right, Direction side) {
        if (pipe == Pipe.EMPTY) {
            left.add("Pipe = null");
        } else {
            left.add("Pipe:");
            pipe.getDebugInfo(left, right, side);
        }
        left.add("Parts:");
        wireManager.parts
            .forEach((part, color) -> left.add(" - " + part + " = " + color + " = " + wireManager.isPowered(part)));
        left.add("All wire systems in world count = "
            + (level.isClientSide() ? 0 : wireManager.getWireSystems().wireSystems.size()));
        if (unknownData != null) {
            left.add(unknownData.toString());
        }
    }

}
