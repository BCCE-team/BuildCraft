package buildcraft.builders.item;

import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.core.Holder;

/** A placeable Quarry with the enchanting rules of a diamond pickaxe, but no durability. */
public class ItemQuarry extends BlockItem {
    public ItemQuarry(Block block, Item.Properties properties) {
        super(block, properties);
    }


    // MC 1.21.1 has no Item.Properties.enchantable(int) / ENCHANTABLE component.
    // Its table still consults Item.isEnchantable and NeoForge's stack-sensitive
    // enchantability hook, even for an unbreakable item like the Quarry.
    @Override
    public boolean isEnchantable(ItemStack stack) {
        return !stack.isEmpty() && !stack.isEnchanted();
    }

    

    @Override
    @SuppressWarnings("deprecation")
    public int getEnchantmentValue() {
        return Items.DIAMOND_PICKAXE.getEnchantmentValue();
    }

    // Both the enchantment table and the anvil use the real diamond pickaxe's
    // eligibility. Their vanilla conflict rules are not replaced or bypassed.



}
