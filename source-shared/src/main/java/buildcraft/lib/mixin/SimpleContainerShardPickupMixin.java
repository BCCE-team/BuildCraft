package buildcraft.lib.mixin;

import buildcraft.lib.misc.GroundShardDrops;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** SimpleContainer is also used by vanilla item-collecting mobs. */
@Mixin(SimpleContainer.class)
abstract class SimpleContainerShardPickupMixin {
    @Inject(method = "addItem(Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/world/item/ItemStack;",
        at = @At("HEAD"), cancellable = true)
    private void bcce$insertGroundShards(ItemStack stack, CallbackInfoReturnable<ItemStack> cir) {
        if (!GroundShardDrops.isPacked(stack)) return;
        SimpleContainer container = (SimpleContainer) (Object) this;
        cir.setReturnValue(GroundShardDrops.insertSingles(stack, container::addItem));
    }
}
