package buildcraft.fabric;

import buildcraft.lib.client.model.ModelHolderRegistry;
import buildcraft.lib.client.render.laser.LaserRenderer_BC8;
import buildcraft.lib.client.model.json.VariablePartLed;
import buildcraft.lib.client.sprite.SpriteHolderRegistry;
import buildcraft.lib.platform.client.ClientAtlas;
import buildcraft.silicon.BCSiliconModels;
import buildcraft.transport.BCTransportModels;
import buildcraft.transport.client.model.PipeBaseModelGenStandard;
import buildcraft.transport.client.model.PipeModelCacheAll;
import buildcraft.transport.client.model.PipeModelCacheBase;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;

/**
 * 1.21.1 atlas generation bridge. ModelLoadingPlugin installs model modifiers before the reload;
 * vanilla publishes its new atlas only once all reload work completes. At that point we may
 * safely resolve its sprites and BCCE variable geometry. F3+T replaces the TextureAtlas instance.
 */
public final class FabricModelLifecycle263 {
    private static TextureAtlas currentAtlas;
    private static TextureAtlasSprite currentMissingSprite;
    private static volatile long atlasGeneration;

    public static long atlasGeneration() { return atlasGeneration; }

    private FabricModelLifecycle263() { }

    public static void register() {
        FabricLegacyBakedModels.register();
        net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin.register(context ->
            ModelHolderRegistry.preModelBake(id -> context.addModels(new net.minecraft.resources.ResourceLocation(id.getNamespace(), id.getPath()))));
    }

    public static void refreshIfAtlasChanged(Minecraft client) {
        if (client == null || client.getModelManager() == null) return;
        final TextureAtlas atlas;
        try {
            atlas = client.getModelManager().getAtlas(net.minecraft.world.inventory.InventoryMenu.BLOCK_ATLAS);
        } catch (IllegalArgumentException | IllegalStateException notReady) {
            return;
        }
        final TextureAtlasSprite missingSprite;

        // AtlasManager can publish the atlas object before its sprites are initialized.
        // CLIENT_STARTED (and ticks during F3+T) can run in that window. Do not start
        // resolving any BCCE sprites or mark this atlas as processed until the lookup
        // succeeds. END_CLIENT_TICK retries automatically once loading completes.
        try {
            missingSprite = atlas.getSprite(MissingTextureAtlasSprite.getLocation());
            if (missingSprite == null) return;
        } catch (IllegalStateException notYetInitialized) {
            return;
        }

        if (atlas == currentAtlas && missingSprite == currentMissingSprite) return;

        // When a resource pack is swapped, no cached quad may keep UVs from the old atlas.
        buildcraft.core.client.FluidShardLegacyColour.clear();
        buildcraft.lib.misc.SpriteUtil.clearAtlasCache();
        buildcraft.lib.debug.DebugRenderHelper.clearTextureCache();
        buildcraft.lib.misc.data.ModelVariableData.onModelBake();
        buildcraft.core.client.render.RenderEngine_BC8.reloadAtlas(atlas);
        ClientAtlas.After stitched = new ClientAtlas.After(atlas);
        SpriteHolderRegistry.onTextureStitchPost(stitched);
        LaserRenderer_BC8.clearModels();
        // LED parts use their own shared sprite rather than SpriteHolderRegistry.
        // The pulsar item model bakes them on the first inventory render.
        VariablePartLed.onTextureStitchPost(stitched);
        PipeBaseModelGenStandard.loadSpritesCache(atlas);
        buildcraft.lib.client.render.fluid.FluidRenderer.onTextureStitchPost(stitched);
        ModelHolderRegistry.reloadVariableModels();
        // Additional standalone models are keyed by plain ResourceLocation.
        java.util.Map<net.minecraft.resources.ResourceLocation,
            net.minecraft.client.resources.model.BakedModel> models = new java.util.HashMap<>();
        var manager = (net.fabricmc.fabric.api.client.model.loading.v1.FabricBakedModelManager) client.getModelManager();
        ModelHolderRegistry.preModelBake(id -> models.put(id, manager.getModel(new net.minecraft.resources.ResourceLocation(id.getNamespace(), id.getPath()))));
        ModelHolderRegistry.onModelBake(new buildcraft.lib.platform.client.ClientModelBaking.Completed(models));
        buildcraft.transport.client.model.ModelPipe.clearTextureCache();
        buildcraft.lib.client.render.material.LegacyMaterialAlpha.clearRewriteCache();
        PipeModelCacheBase.clearCaches();
        PipeModelCacheAll.clearModels();
        BCTransportModels.onModelBakeComplete();
        BCSiliconModels.clearAtlasDependentCaches();
        currentAtlas = atlas;
        currentMissingSprite = missingSprite;
        atlasGeneration++;
        // Chunk meshes built before the atlas publication contained fallback geometry/UVs.
        if (client.level != null) client.levelRenderer.allChanged();
    }
}
