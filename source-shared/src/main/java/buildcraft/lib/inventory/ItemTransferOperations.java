package buildcraft.lib.inventory;

import buildcraft.lib.internal.core.IStackFilter;
import buildcraft.lib.internal.inventory.IItemTransactor;
import buildcraft.lib.misc.StackUtil;
import net.minecraft.core.NonNullList;
import net.minecraft.world.item.ItemStack;

/** Shared inventory transfer and rollback logic across supported targets. */
final class ItemTransferOperations {
    private ItemTransferOperations() {}

    static NonNullList<ItemStack> insertAllBypass(IItemTransactor transactor, NonNullList<ItemStack> stacks, boolean simulate) {
        NonNullList<ItemStack> leftOver = NonNullList.create();
        for (ItemStack stack : stacks) {
            ItemStack leftOverStack = transactor.insert(stack, false, simulate);
            if (!leftOverStack.isEmpty()) {
                leftOver.add(leftOverStack);
            }
        }
        return leftOver;
    }

    static int move(IItemTransactor src, IItemTransactor dst, IStackFilter filter, int maxItems) {
        if (src == null || dst == null || src.backingIdentity() == dst.backingIdentity() || maxItems <= 0) return 0;
        int moved = 0;
        IStackFilter rFilter = dst::canPartiallyAccept;
        if (filter != null) {
            rFilter = rFilter.and(filter);
        }
        int rounds = 0;
        while (moved < maxItems && rounds++ < 4096) {
            int m = moveSingle0(src, dst, rFilter, maxItems - moved, false, false);
            if (m == 0) {
                break;
            } else {
                moved += m;
            }
        }
        return moved;
    }

    static int moveSingle(IItemTransactor src, IItemTransactor dst, IStackFilter filter, int maxItems, boolean simulateSrc, boolean simulateDst) {
        if (src == null || dst == null || src.backingIdentity() == dst.backingIdentity() || maxItems <= 0) return 0;
        IStackFilter rFilter = dst::canPartiallyAccept;
        if (filter != null) {
            rFilter = rFilter.and(filter);
        }
        return moveSingle0(src, dst, rFilter, maxItems, simulateSrc, simulateDst);
    }

    private static int moveSingle0(IItemTransactor src, IItemTransactor dst, IStackFilter filter, int maxItems, boolean simulateSrc, boolean simulateDst) {
        if (maxItems <= 0) return 0;

        ItemStack potential = src.extract(filter, 1, maxItems, true);
        if (potential.isEmpty()) return 0;

        ItemStack simulatedLeftOver = dst.insert(potential.copy(), false, true);
        int toTake = potential.getCount() - simulatedLeftOver.getCount();
        if (toTake <= 0) return 0;

        IStackFilter exactFilter = stack -> StackUtil.canMerge(stack, potential);
        ItemStack stillAvailable = src.extract(exactFilter, toTake, toTake, true);
        if (stillAvailable.getCount() != toTake || !StackUtil.canMerge(stillAvailable, potential)) {
            return 0;
        }

        // A transfer is one transaction. Mixed simulation modes cannot be committed safely: executing only the
        // destination duplicates items, while executing only the source deletes them. Treat either flag as a full
        // dry-run and report how many items the transaction could move.
        if (simulateSrc || simulateDst) {
            return toTake;
        }

        // Execute source-first. If a mutable/modded destination accepts less than it promised during simulation,
        // return the remainder to the source instead of leaving a duplicated destination stack behind.
        ItemStack taken = src.extract(exactFilter, toTake, toTake, false);
        if (taken.isEmpty() || !StackUtil.canMerge(taken, potential)) {
            if (!taken.isEmpty()) {
                rollbackToSource(src, taken, "source returned a different item during extraction");
            }
            return 0;
        }

        ItemStack leftOver;
        try {
            leftOver = dst.insert(taken.copy(), false, false);
        } catch (RuntimeException exception) {
            rollbackToSource(src, taken, "destination threw while accepting items");
            buildcraft.lib.internal.debug.BCLog.logger.warn("A destination item transactor threw while BuildCraft was moving items", exception);
            return 0;
        }

        int accepted = Math.max(0, taken.getCount() - leftOver.getCount());
        if (accepted < taken.getCount()) {
            ItemStack remainder = taken.copy();
            remainder.setCount(taken.getCount() - accepted);
            rollbackToSource(src, remainder, "destination accepted less than it simulated");
        }
        return accepted;
    }

    private static void rollbackToSource(IItemTransactor src, ItemStack stack, String reason) {
        if (stack.isEmpty()) return;
        ItemStack leftOver;
        try {
            leftOver = src.insert(stack.copy(), false, false);
        } catch (RuntimeException exception) {
            buildcraft.lib.internal.debug.BCLog.logger.error("Item transfer rollback failed because the source threw (" + reason + ")", exception);
            return;
        }
        if (!leftOver.isEmpty()) {
            buildcraft.lib.internal.debug.BCLog.logger.error(
                "Item transfer rollback was only partially accepted by " + src.getClass().getName()
                    + " (" + reason + "): " + leftOver
            );
        }
    }
}
