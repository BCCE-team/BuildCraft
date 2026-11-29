//? source if >=1.21.11
/*
 * Copyright (c) 2017 SpaceToad and the BuildCraft team
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not
 * distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/
 */

package buildcraft.lib.inventory;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import buildcraft.lib.internal.core.IStackFilter;
import buildcraft.lib.internal.inventory.IItemTransactor;
import buildcraft.lib.internal.inventory.IItemTransactor.IItemInsertable;
import buildcraft.transport.internal.IInjectable;
import buildcraft.transport.internal.pipe.PipeApi;
import buildcraft.lib.misc.BlockUtil;
import buildcraft.lib.misc.CapUtil;
import buildcraft.lib.misc.InventoryUtil;
import buildcraft.lib.misc.StackUtil;
import buildcraft.lib.platform.storage.ItemStorage;
import buildcraft.lib.platform.storage.PlatformStorage;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.NonNullList;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;

public class ItemTransactorHelper {
    @Nonnull
    public static IItemTransactor getTransactor(BlockEntity provider, Direction face) {
        if (provider == null || provider.getLevel() == null) {
            return NoSpaceTransactor.INSTANCE;
        }
        return getTransactor(provider.getLevel(), provider.getBlockPos(), face, provider);
    }

    /**
     * Position-based item lookup for 1.21.11 block capabilities. The provider is optional because a
     * NeoForge block capability may exist at a position that has no BlockEntity at all.
     */
    @Nonnull
    public static IItemTransactor getTransactor(Level level, BlockPos pos, Direction face, @Nullable BlockEntity provider) {
        if (level == null || pos == null) {
            return NoSpaceTransactor.INSTANCE;
        }

        IItemTransactor trans = level.getCapability(CapUtil.CAP_ITEM_TRANSACTOR, pos, face);
        if (trans != null && !buildcraft.lib.compat.transfer.TransferJournal.active()) {
            return trans;
        }

        if (provider != null && !buildcraft.lib.compat.transfer.TransferJournal.active()) {
            Container doubleChest = BlockUtil.getCombinedDoubleChestContainer(provider);
            if (doubleChest != null) {
                return new InventoryWrapper(doubleChest);
            }
        }

        ItemStorage storage = PlatformStorage.items(level, pos, face);
        if (storage != null) {
            return new ItemStorageTransactor(storage);
        }

        if (buildcraft.lib.compat.transfer.TransferJournal.active()) return NoSpaceTransactor.INSTANCE;
        if (provider instanceof ISidedInventory sidedInventory) {
            return new SidedInventoryWrapper(sidedInventory, face);
        }
        if (provider instanceof Container container) {
            return new InventoryWrapper(container);
        }
        return NoSpaceTransactor.INSTANCE;
    }

    @Nonnull
    public static IItemTransactor getTransactor(Inventory inventory) {
        if (inventory == null) {
            return NoSpaceTransactor.INSTANCE;
        }
        return new InventoryWrapper(inventory);
    }

    @Nonnull
    public static IItemTransactor getTransactorForEntity(Entity entity, Direction face) {
        if (entity == null) {
            return NoSpaceTransactor.INSTANCE;
        }

        IItemTransactor transactor = entity.getCapability(CapUtil.CAP_ITEM_TRANSACTOR_ENTITY, face);
        if (transactor != null && !buildcraft.lib.compat.transfer.TransferJournal.active()) {
            return transactor;
        }

        ItemStorage storage = PlatformStorage.items(entity, face);
        if (storage != null) {
            return new ItemStorageTransactor(storage);
        }
        if (entity instanceof ItemEntity itemEntity) {
            return new TransactorEntityItem(itemEntity);
        }
        if (entity instanceof AbstractArrow arrow) {
            return new TransactorEntityArrow(arrow);
        }
        return NoSpaceTransactor.INSTANCE;
    }

    @Nonnull
    public static IInjectable getInjectable(BlockEntity provider, Direction face) {
        if (provider == null || provider.getLevel() == null) {
            return NoSpaceInjectable.INSTANCE;
        }
        return getInjectable(provider.getLevel(), provider.getBlockPos(), face);
    }

    @Nonnull
    public static IInjectable getInjectable(Level level, BlockPos pos, Direction face) {
        if (level == null || pos == null) {
            return NoSpaceInjectable.INSTANCE;
        }
        IInjectable injectable = level.getCapability(PipeApi.CAP_INJECTABLE, pos, face);
        return injectable == null ? NoSpaceInjectable.INSTANCE : injectable;
    }

    public static IItemTransactor wrapInjectable(IInjectable injectable, Direction facing) {
        return new InjectableWrapper(injectable, facing);
    }

    /** Provides an implementation of {@link IItemTransactor#insert(NonNullList, boolean)} that relies on
     * {@link IItemTransactor#insert(ItemStack, boolean, boolean)}. This is the least efficient, default
     * implementation. */
    public static NonNullList<ItemStack> insertAllBypass(IItemTransactor transactor, NonNullList<ItemStack> stacks, boolean simulate) {
        return ItemTransferOperations.insertAllBypass(transactor, stacks, simulate);
    }

    /** Attempts to move as many items as possible from the source {@link IItemTransactor} to the destination.
     *
     * @return The number of items moved. */
    public static int move(IItemTransactor src, IItemTransactor dst) {
        return move(src, dst, Integer.MAX_VALUE);
    }

    /** Attempts to move up to maxItems from the source {@link IItemTransactor} to the destination.
     *
     * @param maxItems The maximum number of items to move.
     * @return The number of items moved. */
    public static int move(IItemTransactor src, IItemTransactor dst, int maxItems) {
        return move(src, dst, null, maxItems);
    }

    /** Attempts to move up to maxItems from the source {@link IItemTransactor} to the destination.
     *
     * @return The number of items moved. */
    public static int move(IItemTransactor src, IItemTransactor dst, IStackFilter filter) {
        return move(src, dst, filter, Integer.MAX_VALUE);
    }

    /** Attempts to move up to maxItems from the source {@link IItemTransactor} to the destination.
     *
     * @param filter The stack filter to use - only items that match this filter will be moved.
     * @param maxItems The maximum number of items to move.
     * @return The number of items moved. */
    public static int move(IItemTransactor src, IItemTransactor dst, IStackFilter filter, int maxItems) {
        return ItemTransferOperations.move(src, dst, filter, maxItems);
    }

    public static int moveSingle(IItemTransactor src, IItemTransactor dst, IStackFilter filter, boolean simulateSrc, boolean simulateDst) {
        return moveSingle(src, dst, filter, Integer.MAX_VALUE, simulateSrc, simulateDst);
    }

    /** Similar to {@link #move(IItemTransactor, IItemTransactor, IStackFilter, int)}, but will only attempt to extract
     * and insert once, which means that you can simulate the move safely. */
    public static int moveSingle(IItemTransactor src, IItemTransactor dst, IStackFilter filter, int maxItems, boolean simulateSrc, boolean simulateDst) {
        return ItemTransferOperations.moveSingle(src, dst, filter, maxItems, simulateSrc, simulateDst);
    }

    public static IItemInsertable createDroppingTransactor(Level world, Vec3 vec) {
        return (stack, allorNone, simulate) -> {
            if (!simulate) {
                InventoryUtil.drop(world, vec, stack);
            }
            return StackUtil.EMPTY;
        };
    }
}
