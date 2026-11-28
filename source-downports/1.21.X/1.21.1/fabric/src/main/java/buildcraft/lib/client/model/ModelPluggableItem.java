/*
 * Copyright (c) 2017 SpaceToad and the BuildCraft team
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not
 * distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/
 */

package buildcraft.lib.client.model;

import java.util.List;
import java.util.function.Supplier;

import com.google.common.collect.ImmutableList;

import buildcraft.lib.misc.SpriteUtil;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.ItemOverrides;
import net.minecraft.client.renderer.block.model.ItemTransforms;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;

public class ModelPluggableItem implements BakedModel, net.fabricmc.fabric.api.renderer.v1.model.FabricBakedModel {

    private volatile List<BakedQuad> quads;
    private volatile long bakedGeneration = -1;
    private final Supplier<MutableQuad[]>[] quadSuppliers;

    public ModelPluggableItem(MutableQuad[]... quads) {
        this.quads = bake(quads);
        this.quadSuppliers = null;
    }

    @SafeVarargs
    public ModelPluggableItem(Supplier<MutableQuad[]>... quadSuppliers) {
        this.quadSuppliers = quadSuppliers;
    }

    private List<BakedQuad> getBakedQuads() {
        if (quadSuppliers == null) return quads;
        long generation = buildcraft.fabric.FabricModelLifecycle263.atlasGeneration();
        List<BakedQuad> current = quads;
        if (current == null || bakedGeneration != generation) {
            synchronized (this) {
                generation = buildcraft.fabric.FabricModelLifecycle263.atlasGeneration();
                current = quads;
                if (current == null || bakedGeneration != generation) {
                    MutableQuad[][] supplied = new MutableQuad[quadSuppliers.length][];
                    for (int i = 0; i < quadSuppliers.length; i++) {
                        supplied[i] = quadSuppliers[i].get();
                    }
                    current = bake(supplied);
                    quads = current;
                    bakedGeneration = generation;
                }
            }
        }
        return current;
    }

    private static List<BakedQuad> bake(MutableQuad[][] quads) {
        ImmutableList.Builder<BakedQuad> list = ImmutableList.builder();
        for (MutableQuad[] qa : quads) {
            for (MutableQuad q : qa) {
                MutableQuad itemQuad = new MutableQuad(q);
                itemQuad.setShade(false);
                itemQuad.lighti(15, 15);
                list.add(itemQuad.toBakedItem());
            }
        }
        return list.build();
    }
    
    @Override
    public List<BakedQuad> getQuads(BlockState state, Direction side, RandomSource rand) {
        return side == null ? getBakedQuads() : ImmutableList.of();
    }

    @Override public boolean isVanillaAdapter() { return false; }

    @Override public void emitItemQuads(net.minecraft.world.item.ItemStack stack,
        Supplier<RandomSource> random, net.fabricmc.fabric.api.renderer.v1.render.RenderContext context) {
        ModelItemSimple.emitQuads(getBakedQuads(), context);
    }

    @Override
    public boolean useAmbientOcclusion() {
        return false;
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
    public TextureAtlasSprite getParticleIcon() {
        List<BakedQuad> baked = getBakedQuads();
        return baked.isEmpty() ? SpriteUtil.missingSprite() : baked.get(0).getSprite();
    }

    @Override
    public ItemTransforms getTransforms() {
        return ModelItemSimple.TRANSFORM_PLUG_AS_ITEM;
    }

    @Override
    public ItemOverrides getOverrides() {
        return ItemOverrides.EMPTY;
    }

	@Override
	public boolean usesBlockLight() {
		return false;
	}


}
