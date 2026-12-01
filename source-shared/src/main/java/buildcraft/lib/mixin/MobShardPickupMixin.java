package buildcraft.lib.mixin;

import buildcraft.lib.misc.GroundShardDrops;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Equipment pickup must not move an entire ground pile into one equipment slot. */
@Mixin(Mob.class)
abstract class MobShardPickupMixin {
    @Redirect(method = "pickUpItem", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/entity/item/ItemEntity;getItem()Lnet/minecraft/world/item/ItemStack;", ordinal = 0))
    private ItemStack bcce$singleShardView(ItemEntity entity) {
        ItemStack stack = entity.getItem();
        return GroundShardDrops.isPacked(stack) ? GroundShardDrops.withCount(stack, 1) : stack;
    }

    @Redirect(method = "pickUpItem", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/entity/item/ItemEntity;discard()V"))
    private void bcce$consumePickedShard(ItemEntity entity) {
        GroundShardDrops.consumeOne(entity);
    }
}
