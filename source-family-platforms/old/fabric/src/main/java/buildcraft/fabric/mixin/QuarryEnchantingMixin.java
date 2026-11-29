package buildcraft.fabric.mixin;

import buildcraft.builders.item.ItemQuarry;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(EnchantmentHelper.class)
abstract class QuarryEnchantingMixin {
    @ModifyVariable(method = "getAvailableEnchantmentResults", at = @At("HEAD"), argsOnly = true)
    private static ItemStack bcce$selectQuarryEnchantments(ItemStack stack) {
        return stack.getItem() instanceof ItemQuarry ? new ItemStack(Items.DIAMOND_PICKAXE) : stack;
    }
}
