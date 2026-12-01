package buildcraft.lib.mixin;

import buildcraft.lib.misc.GroundShardDrops;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.world.Containers;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Creative machine destruction bypasses the block loot pipeline. */
@Mixin(Containers.class)
abstract class ContainersShardDropsMixin {
    @Inject(method = "dropContents(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/NonNullList;)V",
        at = @At("HEAD"), cancellable = true)
    private static void bcce$packGroundShards(Level level, BlockPos pos, NonNullList<ItemStack> contents,
                                              CallbackInfo ci) {
        if (GroundShardDrops.dropContents(level, pos, contents)) ci.cancel();
    }
}
