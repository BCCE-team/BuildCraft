package buildcraft.transport.client.model;

import net.minecraft.client.renderer.texture.TextureAtlasSprite;

/** Client-only bridge implemented by the TerrainParticle mixin. */
public interface PipeParticleSpriteAccess {
    void bcce$setPipeSprite(TextureAtlasSprite sprite);
}
