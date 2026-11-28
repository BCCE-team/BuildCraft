/*
 * Copyright (c) 2017 SpaceToad and the BuildCraft team
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not
 * distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/
 */
package buildcraft.transport.client.model;

import java.util.concurrent.ConcurrentHashMap;
import java.util.List;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import buildcraft.lib.internal.debug.BCLog;
import buildcraft.lib.misc.SpriteUtil;
import buildcraft.transport.block.BlockPipeHolder;
import buildcraft.transport.internal.pipe.PipeDefinition;
import buildcraft.transport.internal.pipe.PipeFaceTex;
import buildcraft.transport.client.model.PipeModelCacheAll.PipeAllCutoutKey;
import buildcraft.transport.client.model.PipeModelCacheAll.PipeAllTranslucentKey;
import buildcraft.transport.client.model.PipeModelCacheBase.PipeBaseCutoutKey;
import buildcraft.transport.client.model.key.PipeModelKey;
import buildcraft.transport.pipe.Pipe;
import buildcraft.transport.tile.TilePipeHolder;
import com.google.common.collect.ImmutableList;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.ItemOverrides;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 1.21.1 downport: retain the native terrain passes and their sorting, AO and culling.
 * The only change from the platform owner is rewriting alpha-dependent translucent
 * quads to atlas material variants before handing them to NeoForge/Sodium/Iris.
 */
public enum ModelPipe implements net.minecraft.client.resources.model.BakedModel, net.fabricmc.fabric.api.renderer.v1.model.FabricBakedModel {
    INSTANCE;

    protected static final ConcurrentHashMap<ResourceLocation, TextureAtlasSprite> particleIcon = new ConcurrentHashMap<>();

    public static void clearTextureCache() {
        particleIcon.clear();

    }

    private List<BakedQuad> quads(TilePipeHolder tile, RenderType renderType) {
        if (tile == null || tile.getPipe() == Pipe.EMPTY) {
            if (renderType == RenderType.translucent()) {
                return ImmutableList.of();
            }
            return PipeModelCacheBase.cacheCutout.bake(new PipeBaseCutoutKey(PipeModelKey.DEFAULT_KEY));
        }

        var apiModel = buildcraft.lib.client.render.ApiPresentationModels.pipeBaseModel(tile.getPipe());
        if (buildcraft.lib.client.render.ApiPresentationModels.renderable(apiModel)) {
            boolean translucent = renderType == RenderType.translucent();
            java.util.ArrayList<BakedQuad> quads = new java.util.ArrayList<>();
            if (!buildcraft.lib.client.render.ApiPresentationModels.animatedPipe(tile.getPipe())) {
                var source = translucent ? apiModel.getTranslucentQuads() : apiModel.getCutoutQuads();
                for (buildcraft.lib.client.model.MutableQuad quad : source) quads.add(quad.toBakedBlock());
            }
            var plugKey = new PipeModelCachePluggable.PluggableKey(
                translucent ? RenderType.translucent() : RenderType.cutout(), tile);
            quads.addAll(translucent ? PipeModelCachePluggable.cacheTranslucentAll.bake(plugKey)
                : PipeModelCachePluggable.cacheCutoutAll.bake(plugKey));
            // Cutout frames remain untouched, so they cannot become phantom/ghost geometry.
            return List.copyOf(quads);
        }

        if (renderType == RenderType.translucent()) {
            PipeAllTranslucentKey realKey = new PipeAllTranslucentKey(tile);
            return PipeModelCacheAll.cacheTranslucent.bake(realKey);
        } else {
            PipeAllCutoutKey realKey = new PipeAllCutoutKey(tile);
            return PipeModelCacheAll.cacheCutout.bake(realKey);
        }
    }



    @Override
    public boolean useAmbientOcclusion() {
        return true;
    }

    @Override
    public boolean isGui3d() {
        return false;
    }

    @Override
    public boolean isCustomRenderer() {
        return false;
    }

    @Override
    public boolean usesBlockLight() {
        return true;
    }

    @Override
    public TextureAtlasSprite getParticleIcon() {
        return SpriteUtil.missingSprite();
    }

    /**
     * @see BlockPipeHolder#addDestroyEffects(BlockState, Level, BlockPos, ParticleEngine)
     */
    public TextureAtlasSprite getParticleIcon(TilePipeHolder tile) {
        if (tile == null || tile.getPipe() == Pipe.EMPTY || tile.getPipe().definition.textures.length == 0) {
            return SpriteUtil.missingSprite();
        }
        ResourceLocation identifier = getParticleTexture(tile.getPipe().definition);
        if (identifier == null) return SpriteUtil.missingSprite();
        return particleIcon.computeIfAbsent(identifier, a -> {
            TextureAtlasSprite sprite = Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS).apply(a);
            if (sprite == SpriteUtil.missingSprite()) BCLog.logger.error("ModelPipe:empty sprite for " + a);
            return sprite;
        });
    }

    private static ResourceLocation getParticleTexture(PipeDefinition definition) {
        if (definition == null || definition.textures.length == 0) return null;
        PipeFaceTex center = definition.itemModelCenter;
        int index = center == null || center.getCount() == 0 ? 0 : center.getTexture(0);
        if (index < 0 || index >= definition.textures.length) index = 0;
        return definition.textures[index];
    }

    @Override public List<BakedQuad> getQuads(BlockState state, Direction side, RandomSource random) {
        return side == null ? quads(null, RenderType.cutout()) : List.of();
    }
    @Override public boolean isVanillaAdapter() { return false; }
    @Override public void emitBlockQuads(net.minecraft.world.level.BlockAndTintGetter world, BlockState state,
        net.minecraft.core.BlockPos pos, java.util.function.Supplier<RandomSource> random,
        net.fabricmc.fabric.api.renderer.v1.render.RenderContext context) {
        TilePipeHolder tile = world.getBlockEntity(pos) instanceof TilePipeHolder holder ? holder : null;
        var renderer = net.fabricmc.fabric.api.renderer.v1.RendererAccess.INSTANCE.getRenderer();
        if (renderer == null) return;
        var emitter = context.getEmitter();
        for (boolean translucent : new boolean[] {false, true}) {
            var material = renderer.materialFinder().blendMode(translucent
                ? net.fabricmc.fabric.api.renderer.v1.material.BlendMode.TRANSLUCENT
                : net.fabricmc.fabric.api.renderer.v1.material.BlendMode.CUTOUT).find();
            for (BakedQuad quad : quads(tile, translucent ? RenderType.translucent() : RenderType.cutout())) {
                emitter.fromVanilla(quad, material, null).emit();
            }
        }
    }
    @Override public net.minecraft.client.renderer.block.model.ItemTransforms getTransforms() {
        return net.minecraft.client.renderer.block.model.ItemTransforms.NO_TRANSFORMS;
    }
    @Override
    public ItemOverrides getOverrides() {
        return ItemOverrides.EMPTY;
    }
}
