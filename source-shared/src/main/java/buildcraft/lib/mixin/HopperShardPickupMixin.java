package buildcraft.lib.mixin;

import buildcraft.lib.misc.GroundShardDrops;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A hopper or hopper minecart transfers one shard per successful pickup, as before. */
@Mixin(HopperBlockEntity.class)
abstract class HopperShardPickupMixin {
    @Inject(method = "addItem(Lnet/minecraft/world/Container;Lnet/minecraft/world/entity/item/ItemEntity;)Z",
        at = @At("HEAD"), cancellable = true)
    private static void bcce$takeSingleShard(Container container, ItemEntity entity,
                                             CallbackInfoReturnable<Boolean> cir) {
        ItemStack ground = entity.getItem();
        if (!GroundShardDrops.isPacked(ground)) return;
        ItemStack remainder = GroundShardDrops.insertOne(ground,
            one -> HopperBlockEntity.addItem(null, container, one, null));
        if (remainder.getCount() == ground.getCount()) {
            cir.setReturnValue(false);
            return;
        }
        if (remainder.isEmpty()) entity.discard();
        else entity.setItem(remainder);
        cir.setReturnValue(true);
    }
}
