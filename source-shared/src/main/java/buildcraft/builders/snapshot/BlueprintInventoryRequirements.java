/*
 * Copyright (c) 2017 SpaceToad and the BuildCraft team
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not
 * distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/
 */
package buildcraft.builders.snapshot;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import net.minecraft.world.item.ItemStack;

/** Shared accounting for deferred blueprint material requirements. */
final class BlueprintInventoryRequirements {
    private BlueprintInventoryRequirements() {}

    static List<ItemStack> copyStacks(List<ItemStack> stacks) {
        if (stacks == null || stacks.isEmpty()) {
            return new ArrayList<>();
        }
        return stacks.stream()
            .filter(Objects::nonNull)
            .filter(stack -> !stack.isEmpty())
            .map(ItemStack::copy)
            .collect(Collectors.toCollection(ArrayList::new));
    }

    static List<ItemStack> retainStillMissing(List<ItemStack> remaining, List<ItemStack> missing) {
        List<ItemStack> availableMissing = copyStacks(missing);
        List<ItemStack> reconciled = new ArrayList<>();
        for (ItemStack pending : remaining) {
            int count = pending.getCount();
            int stillMissing = 0;
            for (ItemStack candidate : availableMissing) {
                if (count <= 0) {
                    break;
                }
                //? if <1.20.5 {
                if (ItemStack.isSameItemSameTags(pending, candidate)) {
                //?} else {
                /*?
                if (ItemStack.isSameItemSameComponents(pending, candidate)) {
                ?*/
                //?}
                    int used = Math.min(count, candidate.getCount());
                    count -= used;
                    stillMissing += used;
                    candidate.shrink(used);
                }
            }
            if (stillMissing > 0) {
                ItemStack copy = pending.copy();
                copy.setCount(stillMissing);
                reconciled.add(copy);
            }
        }
        return reconciled;
    }

    static boolean sameStackCounts(List<ItemStack> first, List<ItemStack> second) {
        if (first.size() != second.size()) {
            return false;
        }
        for (int i = 0; i < first.size(); i++) {
            ItemStack a = first.get(i);
            ItemStack b = second.get(i);
            //? if <1.20.5 {
            if (a.getCount() != b.getCount() || !ItemStack.isSameItemSameTags(a, b)) {
            //?} else {
            /*?
            if (a.getCount() != b.getCount() || !ItemStack.isSameItemSameComponents(a, b)) {
            ?*/
            //?}
                return false;
            }
        }
        return true;
    }

    static void removeInserted(List<ItemStack> remaining, ItemStack insertedStack, int inserted) {
        for (java.util.Iterator<ItemStack> iterator = remaining.iterator(); iterator.hasNext() && inserted > 0; ) {
            ItemStack pending = iterator.next();
            //? if <1.20.5 {
            if (!ItemStack.isSameItemSameTags(pending, insertedStack)) {
            //?} else {
            /*?
            if (!ItemStack.isSameItemSameComponents(pending, insertedStack)) {
            ?*/
            //?}
                continue;
            }
            int used = Math.min(inserted, pending.getCount());
            pending.shrink(used);
            inserted -= used;
            if (pending.isEmpty()) {
                iterator.remove();
            }
        }
    }

    static boolean containsAllStacks(List<ItemStack> available, List<ItemStack> required) {
        List<ItemStack> remainingAvailable = available.stream()
            .filter(stack -> stack != null && !stack.isEmpty())
            .map(ItemStack::copy)
            .collect(Collectors.toCollection(ArrayList::new));
        for (ItemStack wanted : required) {
            int remaining = wanted.getCount();
            for (ItemStack candidate : remainingAvailable) {
                if (remaining <= 0) {
                    break;
                }
                //? if <1.20.5 {
                if (ItemStack.isSameItemSameTags(wanted, candidate)) {
                //?} else {
                /*?
                if (ItemStack.isSameItemSameComponents(wanted, candidate)) {
                ?*/
                //?}
                    int used = Math.min(remaining, candidate.getCount());
                    remaining -= used;
                    candidate.shrink(used);
                }
            }
            if (remaining > 0) {
                return false;
            }
        }
        return true;
    }
}
