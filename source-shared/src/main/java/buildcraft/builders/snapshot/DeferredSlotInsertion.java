/*
 * Copyright (c) 2017 SpaceToad and the BuildCraft team
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not
 * distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/
 */
package buildcraft.builders.snapshot;

import buildcraft.lib.platform.storage.ItemStorage;
import buildcraft.lib.platform.storage.MutableItemStorage;
import net.minecraft.world.item.ItemStack;

/** Exact-slot restoration for inventories with verified mutation and rollback semantics. */
final class DeferredSlotInsertion {
    private DeferredSlotInsertion() {}

    static ItemStack insertIntoExactSlot(ItemStorage handler, int slot, ItemStack stack, boolean simulate) {
        if (handler == null || slot < 0 || stack.isEmpty()) {
            return stack;
        }
        ItemStack beforeSlot;
        try {
            if (slot >= handler.getSlots()) {
                return stack;
            }
            ItemStack observed = handler.getStackInSlot(slot);
            beforeSlot = observed == null ? ItemStack.EMPTY : observed.copy();
        } catch (RuntimeException ignored) {
            return stack;
        }

        ItemStack remaining = stack.copy();
        if (handler instanceof MutableItemStorage modifiable) {
            remaining = insertIntoModifiableSlot(modifiable, slot, remaining, simulate);
        }
        if (remaining.isEmpty() || remaining.getCount() != stack.getCount()) {
            return remaining;
        }

        try {
            ItemStack nativeRemainder = handler.insertItem(slot, remaining, simulate);
            if (nativeRemainder != null && (nativeRemainder.isEmpty()
                //? if <1.20.5 {
                || ItemStack.isSameItemSameTags(nativeRemainder, remaining)
                //?} else {
                /*?
                || ItemStack.isSameItemSameComponents(nativeRemainder, remaining)
                ?*/
                //?}
                    && nativeRemainder.getCount() <= remaining.getCount())) {
                return nativeRemainder;
            }
        } catch (RuntimeException ignored) {
            if (simulate) {
                return stack;
            }
        }
        return observedInsertRemainder(handler, slot, stack, beforeSlot, simulate);
    }

    private static ItemStack insertIntoModifiableSlot(
        MutableItemStorage handler, int slot, ItemStack stack, boolean simulate
    ) {
        ItemStack current;
        int limit;
        try {
            ItemStack observed = handler.getStackInSlot(slot);
            current = observed == null ? ItemStack.EMPTY : observed.copy();
            //? if <1.20.5 {
            if (!current.isEmpty() && !ItemStack.isSameItemSameTags(current, stack)) {
            //?} else {
            /*?
            if (!current.isEmpty() && !ItemStack.isSameItemSameComponents(current, stack)) {
            ?*/
            //?}
                return stack;
            }
            limit = Math.min(handler.getSlotLimit(slot), stack.getMaxStackSize());
        } catch (RuntimeException ignored) {
            return stack;
        }

        int currentCount = current.isEmpty() ? 0 : current.getCount();
        int accepted = Math.min(stack.getCount(), Math.max(0, limit - currentCount));
        if (accepted <= 0) {
            return stack;
        }
        if (simulate) {
            ItemStack remaining = stack.copy();
            remaining.shrink(accepted);
            return remaining;
        }

        ItemStack updated = current.isEmpty() ? stack.copy() : current.copy();
        updated.setCount(currentCount + accepted);
        try {
            handler.setStackInSlot(slot, updated);
        } catch (RuntimeException ignored) {
            // Some nonstandard handlers throw after mutating. First try to put the exact previous slot back; if that
            // cannot be proven, observe the slot and account for what was actually inserted instead of refunding
            // the full stack and creating a duplicate.
            try {
                handler.setStackInSlot(slot, current.copy());
                ItemStack restored = handler.getStackInSlot(slot);
                if (sameStackAndCount(current, restored)) {
                    return stack;
                }
            } catch (RuntimeException rollbackFailure) {
                // Fall through to observation.
            }
            return observedInsertRemainder(handler, slot, stack, current, false);
        }

        try {
            ItemStack observed = handler.getStackInSlot(slot);
            ItemStack after = observed == null ? ItemStack.EMPTY : observed;
            //? if <1.20.5 {
            int afterCount = !after.isEmpty() && ItemStack.isSameItemSameTags(after, stack)
            //?} else {
            /*?
            int afterCount = !after.isEmpty() && ItemStack.isSameItemSameComponents(after, stack)
            ?*/
            //?}
                ? after.getCount() : 0;
            int inserted = Math.min(stack.getCount(), Math.max(0, afterCount - currentCount));
            ItemStack remaining = stack.copy();
            remaining.shrink(inserted);
            return remaining;
        } catch (RuntimeException ignored) {
            // Direct mutation returned normally. If the handler refuses a verification read, honour the mutable
            // contract and account for the amount that was set rather than refunding an item that may be present.
            ItemStack expectedRemainder = stack.copy();
            expectedRemainder.shrink(accepted);
            return expectedRemainder;
        }
    }

    private static ItemStack observedInsertRemainder(
        ItemStorage handler, int slot, ItemStack insertedStack, ItemStack beforeSlot, boolean simulate
    ) {
        try {
            ItemStack observed = handler.getStackInSlot(slot);
            ItemStack after = observed == null ? ItemStack.EMPTY : observed;
            int beforeCount = !beforeSlot.isEmpty()
                //? if <1.20.5 {
                && ItemStack.isSameItemSameTags(beforeSlot, insertedStack) ? beforeSlot.getCount() : 0;
                //?} else {
                /*?
                && ItemStack.isSameItemSameComponents(beforeSlot, insertedStack) ? beforeSlot.getCount() : 0;
                ?*/
                //?}
            int afterCount = !after.isEmpty()
                //? if <1.20.5 {
                && ItemStack.isSameItemSameTags(after, insertedStack) ? after.getCount() : 0;
                //?} else {
                /*?
                && ItemStack.isSameItemSameComponents(after, insertedStack) ? after.getCount() : 0;
                ?*/
                //?}
            int inserted = Math.min(insertedStack.getCount(), Math.max(0, afterCount - beforeCount));
            ItemStack remaining = insertedStack.copy();
            remaining.shrink(inserted);
            return remaining;
        } catch (RuntimeException ignored) {
            // Simulation has not reserved anything yet, so reject it. During execution an unobservable mutation
            // cannot safely be refunded: consuming the reservation is preferable to duplicating the item.
            return simulate ? insertedStack : ItemStack.EMPTY;
        }
    }

    private static boolean sameStackAndCount(ItemStack expected, ItemStack actual) {
        if (actual == null || expected.isEmpty() != actual.isEmpty()) {
            return false;
        }
        return expected.isEmpty() || expected.getCount() == actual.getCount()
            //? if <1.20.5 {
            && ItemStack.isSameItemSameTags(expected, actual);
            //?} else {
            /*?
            && ItemStack.isSameItemSameComponents(expected, actual);
            ?*/
            //?}
    }
}
