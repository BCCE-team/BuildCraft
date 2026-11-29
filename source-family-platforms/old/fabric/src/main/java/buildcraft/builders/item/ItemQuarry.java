package buildcraft.builders.item;

import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;

/** A placeable Quarry with the enchanting rules of a diamond pickaxe, but no durability. */
public class ItemQuarry extends BlockItem {
    public ItemQuarry(Block block, Item.Properties properties) {
        super(block, properties);
    }

    @Override
    public boolean isEnchantable(ItemStack stack) {
        return !stack.isEmpty() && !stack.isEnchanted();
    }

    @Override
    public int getEnchantmentValue() {
        return Items.DIAMOND_PICKAXE.getEnchantmentValue();
    }

    /** Delegate eligibility to the real tool; do not make unrelated enchantments available. */
    public boolean canApplyAtEnchantingTable(ItemStack stack, Enchantment enchantment) {
        return enchantment.canEnchant(new ItemStack(Items.DIAMOND_PICKAXE));
    }
    public boolean isBookEnchantable(ItemStack stack, ItemStack book) {
        // Forge's anvil handles enchantment compatibility, levels and costs per book entry.
        return true;
    }

}
