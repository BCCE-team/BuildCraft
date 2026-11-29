package buildcraft.fabric.mixin;
import buildcraft.fabric.PipePartClientInteraction;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Mixin(Minecraft.class)
abstract class PipePartPickMixin {
    @Inject(method = "pickBlock", at = @At("HEAD"), cancellable = true)
    private void bcce$pickPipePart(CallbackInfo ci) {
        var client = (Minecraft)(Object)this;
        if (client.hitResult instanceof BlockHitResult hit && PipePartClientInteraction.pick(hit.getBlockPos(), false)) ci.cancel();
    }
}
