/* Copyright (c) 2016 SpaceToad and the BuildCraft team
 * 
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not
 * distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package buildcraft.builders.item;

import static buildcraft.builders.item.ItemSchematicSingle.DAMAGE_USED;
import static buildcraft.builders.item.ItemSchematicSingle.NBT_KEY;

import java.util.List;
import buildcraft.builders.internal.schematic.legacy.ISchematicBlock;
import buildcraft.builders.snapshot.SchematicBlockManager;
import buildcraft.lib.inventory.InventoryWrapper;
import buildcraft.lib.misc.StackUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
//? if <1.21 {
import buildcraft.lib.misc.NBTUtilBC;
//?} else {
/*?
import buildcraft.lib.misc.ItemStackUtil;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
?*/
//?}

/** Shared single-schematic recording and deferred inventory restoration. */
final class SingleSchematicInventory {
    private SingleSchematicInventory() {}

    static void fillDeferredInventory(
        ISchematicBlock schematicBlock,
        Level world,
        BlockPos blockPos,
        InventoryWrapper playerInventory,
        //? if <1.21 {
        boolean creative
        //?} else {
        /*?
        Player player
        ?*/
        //?}
    ) {
        //? if >=1.21 {
        /*?
        boolean creative = player.isCreative();
        ?*/
        //?}
        List<ItemStack> missingItems = schematicBlock.computeMissingDeferredRequiredItems(world, blockPos);
        for (ItemStack missing : missingItems) {
            ItemStack stillNeeded = missing.copy();
            while (!stillNeeded.isEmpty()) {
                ItemStack wanted = stillNeeded.copy();
                wanted.setCount(Math.min(wanted.getCount(), wanted.getMaxStackSize()));

                ItemStack simulatedRemainder = schematicBlock.insertDeferredItem(world, blockPos, wanted, true);
                int insertCapacity = wanted.getCount() - simulatedRemainder.getCount();
                if (insertCapacity <= 0) {
                    break;
                }

                ItemStack supplied;
                if (creative) {
                    supplied = wanted.copy();
                    supplied.setCount(insertCapacity);
                } else {
                    supplied = playerInventory.extract(
                        extracted -> StackUtil.canMerge(wanted, extracted),
                        1,
                        insertCapacity,
                        false
                    );
                    if (supplied.isEmpty()) {
                        break;
                    }
                }

                ItemStack overflow = schematicBlock.insertDeferredItem(world, blockPos, supplied, false);
                int inserted = supplied.getCount() - overflow.getCount();
                if (!overflow.isEmpty() && !creative) {
                    //? if <1.21 {
                    playerInventory.insert(overflow, false, false);
                    //?} else {
                    /*?
                    ItemStack refundRemainder = playerInventory.insert(overflow, false, false);
                    if (!refundRemainder.isEmpty()) {
                        // A nonstandard handler may accept less than it advertised during simulation. If the
                        // player's inventory filled in the meantime, drop the exact remainder instead of deleting it.
                        player.drop(refundRemainder, false);
                    }
                    ?*/
                    //?}
                }
                if (inserted <= 0) {
                    break;
                }
                stillNeeded.shrink(inserted);
            }
        }
    }

    static InteractionResult recordSingleSchematic(ItemStack stack, Player player, ISchematicBlock schematicBlock) {
        if (stack.getCount() <= 1) {
            writeSchematic(stack, schematicBlock);
            return InteractionResult.SUCCESS;
        }

        ItemStack recorded = stack.copy();
        recorded.setCount(1);
        writeSchematic(recorded, schematicBlock);
        stack.shrink(1);

        if (!player.getInventory().add(recorded)) {
            player.drop(recorded, false);
        }
        return InteractionResult.SUCCESS;
    }

    private static void writeSchematic(ItemStack stack, ISchematicBlock schematicBlock) {
        //? if <1.21 {
        NBTUtilBC.getItemData(stack).put(NBT_KEY, SchematicBlockManager.writeToNBT(schematicBlock));
        stack.setDamageValue(DAMAGE_USED);
        stack.setCount(1);
        //?} else {
        /*?
        CompoundTag itemData = ItemStackUtil.getCustomData(stack);
        itemData.put(NBT_KEY, SchematicBlockManager.writeToNBT(schematicBlock));
        ItemStackUtil.setCustomData(stack, itemData);
        stack.setDamageValue(DAMAGE_USED);
        stack.set(DataComponents.MAX_STACK_SIZE, 1);
        stack.setCount(1);
        ?*/
        //?}
    }
}
