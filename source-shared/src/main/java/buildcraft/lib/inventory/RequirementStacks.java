/*
 * Copyright (c) 2017 SpaceToad and the BuildCraft team
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not
 * distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/
 */

package buildcraft.lib.inventory;

import java.util.List;
import net.minecraft.world.item.ItemStack;

/** Merges blueprint and robot material requirements without altering their ordering or stack identity. */
public final class RequirementStacks {
    private RequirementStacks() { }

    public static void mergeRequirement(List<ItemStack> merged, ItemStack requirement) {
        if (requirement == null || requirement.isEmpty()) {
            return;
        }
        for (ItemStack existing : merged) {
            //? if <1.20.5 {
            if (ItemStack.isSameItemSameTags(existing, requirement)) {
            //?} else {
            /*?
            if (ItemStack.isSameItemSameComponents(existing, requirement)) {
            ?*/
            //?}
                existing.grow(requirement.getCount());
                return;
            }
        }
        merged.add(requirement.copy());
    }
}
