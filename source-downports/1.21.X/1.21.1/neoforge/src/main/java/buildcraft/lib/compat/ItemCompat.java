package buildcraft.lib.compat;

import net.minecraft.world.item.ItemStack;

/**
 * 1.21.1 NeoForge still has ItemStack.getCraftingRemainingItem().
 * The family-platform ItemCompat is compiled only for 1.21.11+.
 */
public final class ItemCompat {
    private ItemCompat() {}

    public static ItemStack getCraftingRemainingItem(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return ItemStack.EMPTY;
        return stack.getCraftingRemainingItem();
    }
}
