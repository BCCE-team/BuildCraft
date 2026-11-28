package buildcraft.energy.tile;

import java.util.Map;
import java.util.function.Predicate;
import javax.annotation.Nullable;

import buildcraft.api.v2.energy.MjAmount;
import buildcraft.lib.tile.item.IItemHandlerAdv;
import buildcraft.lib.tile.item.ItemHandlerSimple;
import buildcraft.lib.tile.item.StackChangeCallback;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** Four single-gear slots shared by the converter tile and its client-side menu. */
public final class ConverterUpgradeInventory extends ItemHandlerSimple {
    private static final int UPGRADE_SLOTS = 4;
    private static final long BASE_RATE = 4L * MjAmount.MICRO_MJ_PER_MJ;

    public ConverterUpgradeInventory(Predicate<ItemStack> isUpgrade, @Nullable StackChangeCallback callback) {
        super(UPGRADE_SLOTS, callback);
        setChecker((slot, stack) -> isUpgrade.test(stack));
        setLimitedInsertor(1);
    }

    @Override
    public int getSlotLimit(int slot) {
        // Both GUI placement and shift-click must use the same limit as handler insertion.
        return 1;
    }

    /**
     * Count installed gears, not occupied slots. Older saves can contain stacks because the GUI
     * previously advertised a limit of 64. Credit occupied slots first, then use spare upgrade
     * capacity for legacy stacked gears, without removing any items or exceeding four upgrades.
     */
    public static long maxMicroMjPerTick(@Nullable IItemHandlerAdv upgrades, Map<Item, Long> bonuses) {
        long rate = BASE_RATE;
        if (upgrades == null) return rate;
        int slots = Math.min(UPGRADE_SLOTS, upgrades.getSlots());
        int remaining = UPGRADE_SLOTS;
        for (int slot = 0; slot < slots; slot++) {
            ItemStack stack = upgrades.getStackInSlot(slot);
            Long bonus = stack.isEmpty() ? null : bonuses.get(stack.getItem());
            if (bonus != null) {
                rate += bonus;
                remaining--;
            }
        }
        for (int slot = 0; slot < slots && remaining > 0; slot++) {
            ItemStack stack = upgrades.getStackInSlot(slot);
            Long bonus = stack.isEmpty() ? null : bonuses.get(stack.getItem());
            if (bonus == null) continue;
            int extra = Math.min(remaining, Math.max(0, stack.getCount() - 1));
            rate += bonus * extra;
            remaining -= extra;
        }
        return rate;
    }
}
