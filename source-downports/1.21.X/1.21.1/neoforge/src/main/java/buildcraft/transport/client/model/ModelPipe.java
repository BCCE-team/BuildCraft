/*
 * Copyright (c) 2017 SpaceToad and the BuildCraft team
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not
 * distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/
 */
package buildcraft.transport.client.model;

import java.util.List;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import buildcraft.lib.client.render.material.LegacyMaterialAlpha;
import buildcraft.transport.client.model.PipeModelCacheAll.PipeAllCutoutKey;
import buildcraft.transport.client.model.PipeModelCacheAll.PipeAllTranslucentKey;
import buildcraft.transport.client.model.PipeModelCacheBase.PipeBaseCutoutKey;
import buildcraft.transport.client.model.key.PipeModelKey;
import buildcraft.transport.pipe.Pipe;
import buildcraft.transport.tile.TilePipeHolder;
import com.google.common.collect.ImmutableList;

import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.ItemOverrides;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.ChunkRenderTypeSet;
import net.neoforged.neoforge.client.model.IDynamicBakedModel;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.client.model.data.ModelProperty;

/**
 * 1.21.1 downport: retain the native terrain passes and their sorting, AO and culling.
 * The only change from the platform owner is rewriting alpha-dependent translucent
 * quads to atlas material variants before handing them to NeoForge/Sodium/Iris.
 */
public enum ModelPipe implements IDynamicBakedModel {
    INSTANCE;

    public static final ModelProperty<TilePipeHolder> PipeTypeModelKey = new ModelProperty<>();

    public static void clearTextureCache() {

        LegacyMaterialAlpha.clearRewriteCache();
    }

    @Override
    public @NotNull List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side,
            @NotNull RandomSource rand, @NotNull ModelData data, @Nullable RenderType renderType) {
        TilePipeHolder tile = data.get(PipeTypeModelKey);
        if (tile == null || tile.getPipe() == Pipe.EMPTY) {
            if (renderType == RenderType.translucent()) {
                return ImmutableList.of();
            }
            return PipeModelCacheBase.cacheCutout.bake(new PipeBaseCutoutKey(PipeModelKey.DEFAULT_KEY));
        }

        var apiModel = buildcraft.lib.client.render.ApiPresentationModels.pipeBaseModel(tile.getPipe());
        if (apiModel != null && apiModel.hasBakedQuads()) {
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
            return translucent ? LegacyMaterialAlpha.rewriteAll(quads) : List.copyOf(quads);
        }

        if (renderType == RenderType.translucent()) {
            PipeAllTranslucentKey realKey = new PipeAllTranslucentKey(tile);
            return LegacyMaterialAlpha.rewriteAll(PipeModelCacheAll.cacheTranslucent.bake(realKey));
        } else {
            PipeAllCutoutKey realKey = new PipeAllCutoutKey(tile);
            return PipeModelCacheAll.cacheCutout.bake(realKey);
        }
    }

    @Override
    public ChunkRenderTypeSet getRenderTypes(@NotNull BlockState state, @NotNull RandomSource rand,
            @NotNull ModelData data) {
        return ChunkRenderTypeSet.of(List.of(RenderType.cutout(), RenderType.translucent()));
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
        return PipeParticleSprites.fallback();
    }

    @Override
    public TextureAtlasSprite getParticleIcon(ModelData data) {
        return PipeParticleSprites.body(data == null ? null : data.get(PipeTypeModelKey));
    }

    @Override
    public ItemOverrides getOverrides() {
        return ItemOverrides.EMPTY;
    }
}
