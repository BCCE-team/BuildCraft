/* This Source Code Form is subject to the Mozilla Public License, v. 2.0. */
package buildcraft.transport.tile;

import java.util.IdentityHashMap;
import java.util.Map;
import buildcraft.compat.CompatCapTransfromer;
import buildcraft.lib.misc.CapUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.capabilities.BlockCapability;
import net.neoforged.neoforge.capabilities.BlockCapabilityCache;
//? if >=1.21.11 {
import net.neoforged.neoforge.capabilities.Capabilities;
import buildcraft.lib.compat.transfer.TransferInterop;
import buildcraft.lib.compat.transfer.TransferJournal;
//?}

/** A lookup bound to one adjacent position and face, never shared across levels. */
final class NeighbourCapabilityLookup {
    private final Level level;
    private final BlockPos pos;
    private final Direction side;
    private final Map<BlockCapability<?, Direction>, BlockCapabilityCache<?, Direction>> caches = new IdentityHashMap<>();

    NeighbourCapabilityLookup(Level level, BlockPos pos, Direction side) {
        this.level = level;
        this.pos = pos;
        this.side = side;
    }

    boolean matches(Level level) { return this.level == level; }

    @SuppressWarnings("unchecked")
    private <T> T nativeCapability(BlockCapability<T, Direction> capability) {
        if (!(level instanceof ServerLevel serverLevel) || !serverLevel.getServer().isSameThread()) {
            return level.getCapability(capability, pos, side);
        }
        BlockCapabilityCache<T, Direction> cache = (BlockCapabilityCache<T, Direction>) caches.get(capability);
        if (cache == null) {
            cache = BlockCapabilityCache.create(capability, serverLevel, pos, side);
            caches.put(capability, cache);
        }
        return cache.getCapability();
    }

    @SuppressWarnings("unchecked")
    <T> T get(BlockCapability<T, Direction> capability) {
        if (!level.hasChunkAt(pos)) return null;
        // Optional-mod fluid adapters can be dynamic. Resolve them before the native fallback.
        if (CompatCapTransfromer.INSTANCE.hasFluidAdapters() && (capability == CapUtil.CAP_FLUIDS
//? if >=26.3 {
            || capability == Capabilities.Fluid.BLOCK
//?}
            )) {
            BlockEntity neighbour = level.getBlockEntity(pos);
            if (neighbour != null) {
                T transformed = CompatCapTransfromer.INSTANCE.getCap(neighbour, capability, side).orElse(null);
                if (transformed != null) return transformed;
            }
        }
//? if >=1.21.11 {
        // Cache the native handler, not a transaction-specific adapter. Keep the legacy fallback
        // disabled while a transfer journal is active, just as in CapUtil.
        if (capability == CapUtil.CAP_ITEMS) {
            var modern = nativeCapability(Capabilities.Item.BLOCK);
            if (modern != null) return (T) TransferInterop.importItems(modern);
            if (TransferJournal.active()) return null;
        } else if (capability == CapUtil.CAP_FLUIDS) {
            var modern = nativeCapability(Capabilities.Fluid.BLOCK);
            if (modern != null) return (T) TransferInterop.importFluids(modern);
            if (TransferJournal.active()) return null;
        } else if (capability == CapUtil.CAP_FE) {
            var modern = nativeCapability(Capabilities.Energy.BLOCK);
            if (modern != null) return (T) TransferInterop.importEnergy(modern);
            if (TransferJournal.active()) return null;
        }
//?}
        return nativeCapability(capability);
    }
}
