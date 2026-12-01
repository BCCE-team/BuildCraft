package buildcraft.lib.mixin;

import buildcraft.lib.misc.GroundShardDrops;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** The loot API keeps single shards; only the immediate world-spawn consumer sees piles. */
@Mixin(Block.class)
abstract class BlockShardDropsMixin {
    @Redirect(method = {
        "dropResources(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;)V",
        "dropResources(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/LevelAccessor;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/entity/BlockEntity;)V",
        //? if <1.20 {
        "dropResources(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/entity/BlockEntity;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/item/ItemStack;)V"
        //?}
    }, at = @At(value = "INVOKE", target = "Ljava/util/List;forEach(Ljava/util/function/Consumer;)V", remap = false))
    private static void bcce$packGroundShards(List<ItemStack> drops, Consumer<ItemStack> spawn) {
        GroundShardDrops.pack(drops, false).forEach(spawn);
    }

    //? if >=1.20 {
    /*?
    @Redirect(method = "dropResources(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/entity/BlockEntity;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/item/ItemStack;Z)V",
        at = @At(value = "INVOKE", target = "Ljava/util/List;forEach(Ljava/util/function/Consumer;)V", remap = false),
        require = 1, remap = false)
    private static void bcce$packForgeGroundShards(List<ItemStack> drops, Consumer<ItemStack> spawn) {
        GroundShardDrops.pack(drops, false).forEach(spawn);
    }
    ?*/
    //?}
}
