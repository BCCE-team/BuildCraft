//? source if >=1.21.1
/*
 * Copyright (c) 2017 SpaceToad and the BuildCraft team
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not
 * distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/
 */

package buildcraft.transport.wire;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;


import com.mojang.serialization.Codec;

import buildcraft.lib.compat.SavedDataCompat;
import buildcraft.lib.internal.debug.BCLog;
import buildcraft.api.v2.BuildCraftApi;
import buildcraft.api.v2.BuildCraftRegistries;
import buildcraft.api.v2.OperationMode;
import buildcraft.api.v2.signal.BuildCraftSignalChannels;
import buildcraft.api.v2.signal.SignalChannelType;
import buildcraft.api.v2.signal.SignalPort;
import buildcraft.api.v2.signal.SignalPortProvider;
import buildcraft.api.v2.pipe.PipeView;
import buildcraft.api.v2.pipe.PipeExternalEndpoint;
import buildcraft.transport.api2.PipeEndpointRuntime;
import buildcraft.transport.internal.EnumWirePart;
import buildcraft.transport.internal.pipe.IPipeHolder;
import buildcraft.lib.net.MessageManager;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import buildcraft.lib.compat.NbtCompat;

public class WorldSavedDataWireSystems extends SavedData {
    public static final String DATA_NAME = "buildcraft_wire_systems";
    public static final Codec<WorldSavedDataWireSystems> CODEC = CompoundTag.CODEC.xmap(
        WorldSavedDataWireSystems::new, WorldSavedDataWireSystems::saveToTag
    );
    public static final SavedDataType<WorldSavedDataWireSystems> TYPE =
        new SavedDataType<>(Identifier.withDefaultNamespace(DATA_NAME), WorldSavedDataWireSystems::new, CODEC, null);
    public Level world;
    public final Map<WireSystem, Boolean> wireSystems = new HashMap<>();
    public boolean gatesChanged = true;
    public boolean structureChanged = true;
    public final List<WireSystem> changedSystems = new ArrayList<>();
    public final List<Player> changedPlayers = new ArrayList<>();

    private final Map<WireSystem.WireElement, List<WireSystem>> elementsToWireSystemsIndex = new HashMap<>();
    private final java.util.Set<WireSystem> dirtySystems = new java.util.LinkedHashSet<>();
    /** Stable unique wire ids for the current topology, including 32-bit hash collisions. */
    private final Map<WireSystem, Integer> syncIds = new HashMap<>();

    private void rebuildSyncIds() {
        syncIds.clear();
        java.util.Set<Integer> occupied = new java.util.HashSet<>();
        for (WireSystem system : wireSystems.keySet()) {
            int candidate = system.getWiresHashCode();
            while (!occupied.add(candidate)) {
                candidate++; // probe around collisions; same id is used for graph and power packets
            }
            syncIds.put(system, candidate);
        }
    }

    private int syncId(WireSystem system) {
        if (syncIds.size() != wireSystems.size() || !syncIds.containsKey(system)) rebuildSyncIds();
        return syncIds.get(system);
    }


    public WorldSavedDataWireSystems() {}

    private WorldSavedDataWireSystems(CompoundTag nbt) {
        this();
        readFromTag(nbt);
    }

    public void markStructureChanged() {
        structureChanged = true;
        gatesChanged = true;
    }

    public List<WireSystem> getWireSystemsWithElement(WireSystem.WireElement element) {
        List<WireSystem> wireSystemsWithElement = this.elementsToWireSystemsIndex.get(element);
        return wireSystemsWithElement != null ? new ArrayList<>(wireSystemsWithElement) : Collections.emptyList();
    }

    public List<WireSystem> getWireSystemsWithElementAsReadOnlyList(WireSystem.WireElement element) {
        return this.elementsToWireSystemsIndex.getOrDefault(element, Collections.emptyList());
    }

    /** Mark just the networks reached by this emitter and colour; return whether that endpoint exists. */
    public boolean markEmitterChanged(BlockPos pos, Direction side, DyeColor color) {
        boolean found = false;
        for (WireSystem system : getWireSystemsWithElementAsReadOnlyList(new WireSystem.WireElement(pos, side))) {
            if (system.color == color) {
                dirtySystems.add(system);
                found = true;
            }
        }
        return found;
    }

    public void removeWireSystem(WireSystem wireSystem) {
        dirtySystems.remove(wireSystem);
        wireSystems.remove(wireSystem);
        wireSystem.elements.forEach(elementIn -> {
            elementsToWireSystemsIndex.computeIfPresent(elementIn, (element, wireSystems) -> {
                wireSystems.remove(wireSystem);
                return wireSystems.isEmpty() ? null : wireSystems;
            });
        });
        markStructureChanged();
    }

    public void addWireSystem(WireSystem wireSystem, boolean powered) {
        if (this.wireSystems.put(wireSystem, powered) == null) {
            wireSystem.elements.forEach(systemElement -> {
                List<WireSystem> wireSystemsWithElement = this.elementsToWireSystemsIndex.computeIfAbsent(systemElement, unused -> new ArrayList<>());
                if (wireSystemsWithElement.contains(wireSystem)) {
                    throw new IllegalStateException();
                }
                wireSystemsWithElement.add(wireSystem);
            });
        }
    }

    public void buildAndAddWireSystem(WireSystem.WireElement element) {
        WireSystem wireSystem = new WireSystem(this, element);
        if(!wireSystem.isEmpty()) {
            this.addWireSystem(wireSystem, false);
            wireSystems.put(wireSystem, wireSystem.update(this));
        }
        markStructureChanged();
    }

    public void rebuildWireSystemsAround(IPipeHolder holder) {
        Arrays.stream(EnumWirePart.values())
                .flatMap(part -> WireSystem.getConnectedElementsOfElement(world, new WireSystem.WireElement(holder.getPipePos(), part)).stream())
                .distinct()
                .forEach(this::buildAndAddWireSystem);
    }

    public boolean isEmitterEmitting(WireSystem.WireElement element, DyeColor color) {
        if (!world.isLoaded(element.blockPos)) return false;
        BlockEntity tile = world.getBlockEntity(element.blockPos);
        if (!(tile instanceof IPipeHolder holder)) return false;
        if (holder.getWireManager().isSignalOutputActive(element.emitterSide, color)) return true;
        SignalPort<Boolean> external = getExternalPort(element, color);
        if (external == null) return false;
        try { return Boolean.TRUE.equals(external.publishedValue()); }
        catch (RuntimeException ex) {
            BCLog.logger.warn("External wire signal source failed at {}", element.blockPos, ex);
            return false;
        }
    }

    @SuppressWarnings("unchecked")
    private SignalPort<Boolean> getExternalPort(WireSystem.WireElement element, DyeColor color) {
        if (!world.hasChunkAt(element.blockPos)) return null;
        BlockEntity source = world.getBlockEntity(element.blockPos);
        if (!(source instanceof IPipeHolder holder) || !(holder.getPipe() instanceof PipeView pipe)) return null;
        Identifier channelId = BuildCraftSignalChannels.id(color);
        SignalChannelType<?> expected = BuildCraftApi.registry(BuildCraftRegistries.SIGNAL_CHANNEL_TYPES).get(channelId);
        if (expected == null) return null;
        try {
            SignalPort<?> attachment = PipeEndpointRuntime.attachmentPort(holder.getPluggable(element.emitterSide),
                plug -> plug.signalPort(channelId).map(port -> (SignalPort<?>) port)).orElse(null);
            if (attachment != null && attachment.channel() == expected) return (SignalPort<Boolean>) attachment;

            BlockPos externalPos = element.blockPos.relative(element.emitterSide);
            if (!world.isLoaded(externalPos)) return null;
            BlockEntity blockEntity = world.getBlockEntity(externalPos);
            if (blockEntity instanceof SignalPortProvider provider) {
                SignalPort<?> supplied = provider.signalPort(element.emitterSide.getOpposite(), channelId).orElse(null);
                if (supplied != null && supplied.channel() == expected) return (SignalPort<Boolean>) supplied;
            }
            PipeExternalEndpoint endpoint = PipeEndpointRuntime.find(world, pipe, element.emitterSide).orElse(null);
            if (endpoint == null) return null;
            SignalPort<?> supplied = endpoint.signalPort(channelId).orElse(null);
            return supplied != null && supplied.channel() == expected ? (SignalPort<Boolean>) supplied : null;
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private void publishExternalSignal(WireSystem wireSystem, boolean powered) {
        for (WireSystem.WireElement element : wireSystem.elements) {
            if (element.type != WireSystem.WireElement.Type.EMITTER_SIDE) continue;
            SignalPort<Boolean> external = getExternalPort(element, wireSystem.color);
            if (external != null) {
                try { external.receive(powered, OperationMode.EXECUTE); }
                catch (RuntimeException ex) {
                    BCLog.logger.warn("External wire signal receiver failed at {}", element.blockPos, ex);
                }
            }
        }
    }

    private void updateDirtySystems() {
        // Consume pending work before calling emitters/receivers: callbacks may schedule the next tick.
        boolean updateGates = gatesChanged;
        gatesChanged = false;
        if (updateGates) {
            dirtySystems.clear();
            wireSystems.replaceAll((wireSystem, oldPowered) -> {
                boolean newPowered = wireSystem.update(this);
                if (oldPowered != newPowered) changedSystems.add(wireSystem);
                publishExternalSignal(wireSystem, newPowered);
                return newPowered;
            });
        } else if (!dirtySystems.isEmpty()) {
            List<WireSystem> pending = new ArrayList<>(dirtySystems);
            dirtySystems.clear();
            for (WireSystem system : pending) {
                Boolean oldPowered = wireSystems.get(system);
                if (oldPowered == null) continue;
                boolean newPowered = system.update(this);
                if (oldPowered != newPowered) changedSystems.add(system);
                publishExternalSignal(system, newPowered);
                // A callback may remove the topology. Never resurrect a removed system.
                wireSystems.replace(system, newPowered);
            }
        }
    }

    public void tick() {
        updateDirtySystems();
        if (structureChanged) rebuildSyncIds();
        //to debug
        if(!world.isClientSide() && (structureChanged || !changedSystems.isEmpty() || !changedPlayers.isEmpty()))
        ((ServerLevel)world).players().forEach(player -> {
            boolean fullSnapshot = structureChanged || changedPlayers.contains(player);
            Map<Integer, WireSystem> changedWires = fullSnapshot ? new HashMap<>() : null;
            Map<Integer, Boolean> hashesPowered = new HashMap<>();
            // Ordinary signal changes need neither a topology snapshot nor a scan of unrelated networks.
            Iterable<WireSystem> candidates = fullSnapshot ? wireSystems.keySet() : changedSystems;
            for (WireSystem system : candidates) {
                Boolean powered = wireSystems.get(system);
                if (powered == null || !system.isPlayerWatching(player)) continue;
                int id = syncId(system);
                if (fullSnapshot) changedWires.put(id, system);
                hashesPowered.put(id, powered);
            }
            if (fullSnapshot) MessageWireSystems.sendSnapshot(changedWires, player);
            if(!hashesPowered.isEmpty()) {
                MessageManager.sendTo(new MessageWireSystemsPowered(hashesPowered), player);
            }
        });
        if(structureChanged || !changedSystems.isEmpty()) {
            setDirty();
        }
        structureChanged = false;
        changedSystems.clear();
        changedPlayers.clear();
    }

    public CompoundTag saveToTag() {
        CompoundTag nbt = new CompoundTag();
        ListTag entriesList = new ListTag();
        for (Map.Entry<WireSystem, Boolean> system : wireSystems.entrySet()) {
            CompoundTag entry = new CompoundTag();
            entry.put("wireSystem", system.getKey().writeToNBT());
            entry.putBoolean("powered", system.getValue());
            entriesList.add(entry);
        }
        nbt.put("entries", entriesList);
        return nbt;
    }

    private void readFromTag(CompoundTag nbt) {
        dirtySystems.clear();
        wireSystems.clear();
        syncIds.clear();
        elementsToWireSystemsIndex.clear();
        ListTag entriesList = NbtCompat.getList(nbt, "entries");
        for (int i = 0; i < entriesList.size(); i++) {
            CompoundTag entry = NbtCompat.getCompound(entriesList, i);
            try {
                addWireSystem(new WireSystem(NbtCompat.getCompound(entry, "wireSystem")), NbtCompat.getBoolean(entry, "powered"));
            } catch (RuntimeException invalidNetwork) {
                BCLog.logger.warn("Skipping invalid saved wire network entry {}", i, invalidNetwork);
            }
        }
        // A loaded network is authoritative persisted state, not a newly-built transient graph.
        structureChanged = false;
        gatesChanged = true;
        changedSystems.clear();
        changedPlayers.clear();
    }

    public static WorldSavedDataWireSystems get(Level world) {
        if (world.isClientSide()) {
            throw new UnsupportedOperationException("Attempted to get LevelSavedDataWireSystems on the client!");
        }
        ServerLevel serverLevel = (ServerLevel) world;
        SavedDataCompat.migrateLegacyFlatFile(serverLevel, TYPE, DATA_NAME);
        WorldSavedDataWireSystems instance = serverLevel.getDataStorage().computeIfAbsent(TYPE);
        instance.world = world;
        return instance;
    }
}
