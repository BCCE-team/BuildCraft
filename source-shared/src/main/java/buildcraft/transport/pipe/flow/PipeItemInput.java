/* Copyright (c) 2026 BCCE contributors. MPL-2.0. */
package buildcraft.transport.pipe.flow;

import java.util.Objects;
import javax.annotation.Nullable;
import buildcraft.lib.platform.storage.ItemStorage;
import buildcraft.transport.pipe.Pipe;
import buildcraft.transport.tile.TilePipeHolder;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;

/** A sided insertion-only native storage endpoint for transport mods (e.g. Classic Pipes).
 * Transit contents are not an inventory and must never be exposed for extraction.
 */
public final class PipeItemInput implements ItemStorage {
    private final TilePipeHolder holder;
    private final Direction side;

    private PipeItemInput(TilePipeHolder holder, Direction side) {
        this.holder = holder;
        this.side = side;
    }

    @Nullable
    public static PipeItemInput find(TilePipeHolder holder, @Nullable Direction side) {
        if (side == null) return null;
        PipeItemInput input = new PipeItemInput(holder, side);
        // Discovery cannot depend on the connection already being established:
        // both ends may be probing each other while forming the connection.
        return input.isAvailable() ? input : null;
    }

    @Nullable
    private PipeFlowItems flow() {
        Pipe pipe = holder.getPipe();
        if (holder.isRemoved() || pipe == null || pipe == Pipe.EMPTY || holder.getPluggable(side).isBlocking()) {
            return null;
        }
        return pipe.getFlow() instanceof PipeFlowItems items ? items : null;
    }

    public boolean isAvailable() { return flow() != null; }
    @Override public int getSlots() { return 1; }
    @Override public ItemStack getStackInSlot(int slot) {
        Objects.checkIndex(slot, 1);
        return ItemStack.EMPTY;
    }
    @Override public ItemStack extractItem(int slot, int amount, boolean simulate) {
        Objects.checkIndex(slot, 1);
        return ItemStack.EMPTY;
    }
    @Override public int getSlotLimit(int slot) {
        Objects.checkIndex(slot, 1);
        return 64;
    }
    @Override public boolean isItemValid(int slot, ItemStack stack) {
        Objects.checkIndex(slot, 1);
        return !stack.isEmpty() && isAvailable();
    }
    @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
        Objects.checkIndex(slot, 1);
        PipeFlowItems items = flow();
        var level = holder.getLevel();
        if (stack.isEmpty() || items == null || level == null || level.isClientSide()
            || !items.canInjectItems(side)) return stack;
        int offered = Math.min(stack.getCount(), Math.min(stack.getMaxStackSize(), getSlotLimit(slot)));
        if (offered <= 0) return stack;
        ItemStack offeredStack = stack.copy();
        offeredStack.setCount(offered);
        ItemStack remainder = items.injectItem(offeredStack, !simulate, side, null, 0.08);
        int accepted = Math.max(0, Math.min(offered, offered - remainder.getCount()));
        if (accepted == 0) return stack;
        if (accepted == stack.getCount()) return ItemStack.EMPTY;
        ItemStack left = stack.copy();
        left.shrink(accepted);
        return left;
    }
}
