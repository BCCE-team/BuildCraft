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
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
//? if <1.21.11 {
import net.minecraft.client.particle.TextureSheetParticle;
//?} else {
/*?
import net.minecraft.client.particle.SingleQuadParticle;
?*/
//?}
//? if >=26.1 {
/*?
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
?*/
//?}
//? if forge || neoforge {
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
//?}

/** Covers vanilla breaking, hit, running, falling and other terrain-particle producers on the client. */
@Mixin(TerrainParticle.class)
//? if <1.21.11 {
abstract class PipeTerrainParticleMixin extends TextureSheetParticle implements PipeParticleSpriteAccess {
    protected PipeTerrainParticleMixin(ClientLevel level, double x, double y, double z) {
        super(level, x, y, z);
    }
//?} else {
/*?
abstract class PipeTerrainParticleMixin extends SingleQuadParticle implements PipeParticleSpriteAccess {
    protected PipeTerrainParticleMixin(ClientLevel level, double x, double y, double z, TextureAtlasSprite sprite) {
        super(level, x, y, z, sprite);
    }
?*/
//?}
    //? if >=26.1 {
    /*?
    @Shadow @Final @Mutable private SingleQuadParticle.Layer layer;
    ?*/
    //?}

    @Inject(method = "<init>(Lnet/minecraft/client/multiplayer/ClientLevel;DDDDDDLnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;)V", at = @At("RETURN"))
    private void bcce$selectPipeSprite(ClientLevel level, double x, double y, double z, double vx, double vy, double vz,
            BlockState state, BlockPos pos, CallbackInfo ci) {
        if (state.getBlock() instanceof BlockPipeHolder) {
            bcce$setPipeSprite(PipeParticleSprites.at(level, pos == null ? BlockPos.containing(x, y, z) : pos, x, y, z));
        }
    }

    //? if forge || neoforge {
    // Forge's provider can replace the sprite again after construction. Retain the contextual selection.
    @Inject(method = "updateSprite", at = @At("RETURN"), require = 0, remap = false)
    private void bcce$afterLoaderSpriteUpdate(BlockState state, BlockPos pos, CallbackInfoReturnable<?> ci) {
        if (state.getBlock() instanceof BlockPipeHolder) {
            bcce$setPipeSprite(PipeParticleSprites.at(level, pos == null ? BlockPos.containing(x, y, z) : pos, x, y, z));
        }
    }
    //?}

    @Override
    public void bcce$setPipeSprite(TextureAtlasSprite texture) {
        if (texture == null) return;
        setSprite(texture);
        //? if >=26.1 {
        /*?
        // Modern particles derive their render layer from the sprite's transparency and atlas.
        layer = SingleQuadParticle.Layer.bySprite(texture);
        ?*/
        //?}
    }
}
