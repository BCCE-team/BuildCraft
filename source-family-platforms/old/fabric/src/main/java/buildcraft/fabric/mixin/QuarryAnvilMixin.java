package buildcraft.fabric.mixin;

import buildcraft.builders.item.ItemQuarry;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(AnvilMenu.class)
abstract class QuarryAnvilMixin {
    @Redirect(method = "createResult", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/enchantment/Enchantment;canEnchant(Lnet/minecraft/world/item/ItemStack;)Z"))
    private boolean bcce$canEnchantQuarry(Enchantment enchantment, ItemStack stack) {
        if (stack.getItem() instanceof ItemQuarry quarry) return quarry.canApplyAtEnchantingTable(stack, enchantment);
        return enchantment.canEnchant(stack);
    }
}
