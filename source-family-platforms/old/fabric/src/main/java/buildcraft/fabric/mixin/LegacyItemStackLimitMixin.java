package buildcraft.fabric.mixin;

import buildcraft.builders.item.ItemSnapshot;
import buildcraft.builders.item.ItemSchematicSingle;
import buildcraft.core.item.ItemMapLocation;
import buildcraft.robotics.item.ItemRedstoneBoard;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Retain the old Forge per-stack limits on the NBT-based Fabric item stack. */
@Mixin(ItemStack.class)
abstract class LegacyItemStackLimitMixin {
    @Inject(method = "getMaxStackSize", at = @At("RETURN"), cancellable = true)
    private void bcce$limitWrittenItems(CallbackInfoReturnable<Integer> cir) {
        ItemStack stack = (ItemStack) (Object) this;
        if (stack.getItem() instanceof ItemSnapshot snapshot) {
            cir.setReturnValue(Math.min(cir.getReturnValue(), snapshot.getMaxStackSize(stack)));
        } else if (stack.getItem() instanceof ItemSchematicSingle) {
            cir.setReturnValue(Math.min(cir.getReturnValue(), ItemSchematicSingle.isUsed(stack) ? 1 : 16));
        } else if (stack.getItem() instanceof ItemMapLocation map) {
            cir.setReturnValue(Math.min(cir.getReturnValue(), map.getMaxStackSize(stack)));
        } else if (stack.getItem() instanceof ItemRedstoneBoard board) {
            cir.setReturnValue(Math.min(cir.getReturnValue(), board.getMaxStackSize(stack)));
        }
    }
}
