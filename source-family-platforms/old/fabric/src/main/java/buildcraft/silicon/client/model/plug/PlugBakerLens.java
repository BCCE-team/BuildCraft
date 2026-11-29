/*
 * Copyright (c) 2017 SpaceToad and the BuildCraft team
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not
 * distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/
 */

package buildcraft.silicon.client.model.plug;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import buildcraft.transport.internal.pluggable.IPluggableStaticBaker;
import buildcraft.lib.client.model.MutableQuad;
import buildcraft.silicon.BCSiliconModels;
import buildcraft.silicon.client.model.key.KeyPlugLens;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.core.Direction;
import net.minecraft.world.item.DyeColor;

/**
 * 1.20.1 Fabric lens baker. Opaque lens/filter framing belongs in terrain cutout;
 * the glass layer retains the original model and texture alpha.
 * Never change the shared source quads when baking a layer: models are cached and
 * reused across lens colours, filters, and block-model reloads.
 */
public enum PlugBakerLens implements IPluggableStaticBaker<KeyPlugLens> {
    INSTANCE;

    private static final Map<KeyPlugLens, List<BakedQuad>> cached = new HashMap<>();

    private static final IQuadGetter lensCutout = BCSiliconModels::getLensCutoutQuads;
    private static final IQuadGetter lensTranslucent = BCSiliconModels::getLensTranslucentQuads;
    private static final IQuadGetter filterCutout = BCSiliconModels::getFilterCutoutQuads;
    private static final IQuadGetter filterTranslucent = BCSiliconModels::getFilterTranslucentQuads;

    public static void onModelBake() {
        cached.clear();
    }

    private static IQuadGetter getGetter(KeyPlugLens key) {
        if (key.layer == RenderType.cutout())
            return key.isFilter ? filterCutout : lensCutout;
        if (key.layer == RenderType.translucent())
            return key.isFilter ? filterTranslucent : lensTranslucent;
        throw new IllegalArgumentException("Unknown layer " + key.layer);
    }

    @Override
    public List<BakedQuad> bake(KeyPlugLens key) {
        List<BakedQuad> existing = cached.get(key);
        if (existing != null) return existing;

        MutableQuad[] source = getGetter(key).get(key.side, key.colour);
        List<BakedQuad> result = new ArrayList<>(source.length);
        for (MutableQuad quad : source) {
            // Work on a copy: shared models are also used by inventory items.
            // Texture alpha is sufficient for the glass. Fabric's terrain
            // renderer preserves vertex alpha, so an extra factor of 64/255
            // would make the lens nearly invisible. Shade RGB only.
            MutableQuad baked = new MutableQuad(quad);
            baked.multShade();
            // Do not let a lighting operation change the material opacity.
            for (int i = 0; i < 4; i++) {
                baked.vertexs[i].colour_a = quad.vertexs[i].colour_a;
            }
            result.add(baked.toBakedBlock());
        }
        List<BakedQuad> immutable = List.copyOf(result);
        cached.put(key, immutable);
        return immutable;
    }

    interface IQuadGetter {
        MutableQuad[] get(Direction side, DyeColor colour);
    }
}
