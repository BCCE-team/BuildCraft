package buildcraft.lib.mixin;

import buildcraft.transport.block.BlockPipeHolder;
import buildcraft.transport.client.model.PipeParticleSpriteAccess;
import buildcraft.transport.client.model.PipeParticleSprites;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.TerrainParticle;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
//? if <1.21.11 {
import net.minecraft.client.particle.TextureSheetParticle;
//?} else {
/*?
import net.minecraft.client.particle.SingleQuadParticle;
?*/
//?}

/** Restores the contextual sprite after the Forge/NeoForge provider updates it. */
@Mixin(TerrainParticle.class)
//? if <1.21.11 {
abstract class PipeTerrainParticleLoaderMixin extends TextureSheetParticle {
    protected PipeTerrainParticleLoaderMixin(ClientLevel level, double x, double y, double z) {
        super(level, x, y, z);
    }
//?} else {
/*?
abstract class PipeTerrainParticleLoaderMixin extends SingleQuadParticle {
    protected PipeTerrainParticleLoaderMixin(ClientLevel level, double x, double y, double z, TextureAtlasSprite sprite) {
        super(level, x, y, z, sprite);
    }
?*/
//?}
    // Forge's provider can replace the sprite again after construction. Retain the contextual selection.
    @Inject(method = "updateSprite", at = @At("RETURN"), require = 0, remap = false)
    private void bcce$afterLoaderSpriteUpdate(BlockState state, BlockPos pos, CallbackInfoReturnable<?> ci) {
        if (state.getBlock() instanceof BlockPipeHolder) {
            ((PipeParticleSpriteAccess) (Object) this).bcce$setPipeSprite(PipeParticleSprites.at(level, pos, x, y, z));
        }
    }
}
