package buildcraft.lib.mixin;

import buildcraft.lib.misc.GroundShardDrops;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Refresh the tracked stack only after a successful partial pickup. */
@Mixin(ItemEntity.class)
abstract class ItemEntityShardPickupMixin {
    @Unique private int bcce$shardsBeforePickup;

    @Inject(method = "playerTouch(Lnet/minecraft/world/entity/player/Player;)V", at = @At("HEAD"))
    private void bcce$rememberShardCount(Player player, CallbackInfo ci) {
        ItemStack stack = ((ItemEntity) (Object) this).getItem();
        bcce$shardsBeforePickup = player instanceof ServerPlayer && GroundShardDrops.isPacked(stack)
            ? stack.getCount() : 0;
    }

    @Inject(method = "playerTouch(Lnet/minecraft/world/entity/player/Player;)V", at = @At("RETURN"))
    private void bcce$refreshShardCount(Player player, CallbackInfo ci) {
        if (bcce$shardsBeforePickup == 0) return;
        ItemEntity entity = (ItemEntity) (Object) this;
        ItemStack stack = entity.getItem();
        if (!entity.isRemoved() && GroundShardDrops.isShard(stack)
            && stack.getCount() < bcce$shardsBeforePickup) entity.setItem(stack.copy());
        bcce$shardsBeforePickup = 0;
    }
}
