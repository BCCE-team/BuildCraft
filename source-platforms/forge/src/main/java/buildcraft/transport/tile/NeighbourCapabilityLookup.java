/* This Source Code Form is subject to the Mozilla Public License, v. 2.0. */
package buildcraft.transport.tile;

import java.lang.ref.WeakReference;
import java.util.IdentityHashMap;
import java.util.Map;
import buildcraft.compat.CompatCapTransfromer;
import buildcraft.lib.misc.CapUtil;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.util.LazyOptional;

/** Cache only positive native Forge handles, respecting LazyOptional invalidation.
 * Weak references avoid keeping a neighbouring chunk alive after its unload. */
final class NeighbourCapabilityLookup {
    private final WeakReference<BlockEntity> neighbour;
    private final Direction side;
    private final Map<Capability<?>, WeakReference<LazyOptional<?>>> caches = new IdentityHashMap<>();

    NeighbourCapabilityLookup(BlockEntity neighbour, Direction side) {
        this.neighbour = new WeakReference<>(neighbour);
        this.side = side;
    }

    boolean matches(BlockEntity neighbour) { return this.neighbour.get() == neighbour; }

    @SuppressWarnings("unchecked")
    <T> LazyOptional<T> get(Capability<T> capability) {
        BlockEntity neighbour = this.neighbour.get();
        if (neighbour == null || neighbour.isRemoved()) return LazyOptional.empty();
        if (capability == CapUtil.CAP_FLUIDS && CompatCapTransfromer.INSTANCE.hasFluidAdapters()) {
            return CompatCapTransfromer.INSTANCE.getCap(neighbour, capability, side);
        }
        WeakReference<LazyOptional<?>> reference = caches.get(capability);
        LazyOptional<T> cached = reference == null ? null : (LazyOptional<T>) reference.get();
        if (cached != null && cached.isPresent()) return cached;
        caches.remove(capability);
        LazyOptional<T> fresh = neighbour.getCapability(capability, side);
        if (fresh.isPresent()) caches.put(capability, new WeakReference<>(fresh));
        return fresh;
    }
}
