package buildcraft.lib.mixin;

import buildcraft.factory.block.BlockWaterGel;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Restore the original BC8 hardness of each gel stage at state-cache initialization. */
@Mixin(BlockBehaviour.BlockStateBase.class)
abstract class WaterGelHardnessMixin {
    @Shadow @Final @Mutable private float destroySpeed;

    @Inject(method = "initCache", at = @At("HEAD"))
    private void bcce$initWaterGelHardness(CallbackInfo ci) {
        BlockState state = (BlockState) (Object) this;
        if (state.getBlock() instanceof BlockWaterGel) {
            destroySpeed = state.getValue(BlockWaterGel.PROP_STAGE).hardness;
        }
    }
}
