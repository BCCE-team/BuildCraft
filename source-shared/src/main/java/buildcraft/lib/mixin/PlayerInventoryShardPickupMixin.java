package buildcraft.lib.mixin;

import buildcraft.lib.misc.GroundShardDrops;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Keep vanilla pickup events and owner checks; only constrain inventory insertion. */
@Mixin(Inventory.class)
abstract class PlayerInventoryShardPickupMixin {
    @Inject(method = "add(Lnet/minecraft/world/item/ItemStack;)Z", at = @At("HEAD"), cancellable = true)
    private void bcce$insertGroundShards(ItemStack stack, CallbackInfoReturnable<Boolean> cir) {
        if (!GroundShardDrops.isPacked(stack)) return;
        Inventory inventory = (Inventory) (Object) this;
        int initial = stack.getCount();
        while (!stack.isEmpty() && inventory.getFreeSlot() >= 0) {
            ItemStack one = GroundShardDrops.withCount(stack, 1);
            if (!inventory.add(one) || !one.isEmpty()) break;
            stack.shrink(1);
        }
        cir.setReturnValue(stack.getCount() < initial);
    }
}
