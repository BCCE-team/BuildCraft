package buildcraft.transport.client.model;

import buildcraft.lib.misc.SpriteUtil;
import buildcraft.silicon.plug.PluggableFacade;
import buildcraft.transport.block.BlockPipeHolder;
import buildcraft.transport.internal.pipe.PipeDefinition;
import buildcraft.transport.internal.pipe.PipeFaceTex;
import buildcraft.transport.pipe.Pipe;
import buildcraft.transport.tile.TilePipeHolder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;
//? if <1.21.11 {
import net.minecraft.world.inventory.InventoryMenu;
//?} else {
/*?
import buildcraft.lib.compat.RenderCompat;
?*/
//?}

/** Resolves terrain-particle sprites without baking pipe geometry or retaining atlas sprites across reloads. */
public final class PipeParticleSprites {
    private static final Direction[] HORIZONTAL = {Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST};
    private PipeParticleSprites() {}

    private static TextureAtlasSprite atlasSprite(ResourceLocation id) {
        //? if <1.21.11 {
        return Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS).apply(id);
        //?} else {
        /*?
        return RenderCompat.blockSprites().apply(id);
        ?*/
        //?}
    }

    /** Dedicated opaque material swatches; third-party pipe textures keep their original sprite. */
    public static ResourceLocation dustId(ResourceLocation id) {
        if (id == null || !id.getNamespace().equals("buildcrafttransport") || !id.getPath().startsWith("pipes/")) return null;
        String path = "pipe_particles/" + id.getPath().substring("pipes/".length());
        //? if <1.21 {
        return new ResourceLocation(id.getNamespace(), path);
        //?} else {
        /*?
        return ResourceLocation.fromNamespaceAndPath(id.getNamespace(), path);
        ?*/
        //?}
    }

    private static TextureAtlasSprite sprite(ResourceLocation id) {
        ResourceLocation dust = dustId(id);
        if (dust != null) {
            TextureAtlasSprite sprite = atlasSprite(dust);
            if (usable(sprite)) return sprite;
        }
        return atlasSprite(id);
    }

    public static boolean usable(TextureAtlasSprite sprite) {
        return sprite != null && sprite != SpriteUtil.missingSprite();
    }

    public static TextureAtlasSprite fallback() {
        //? if <1.21 {
        TextureAtlasSprite sprite = sprite(new ResourceLocation("buildcrafttransport", "pipes/cobblestone_item"));
        //?} else {
        /*?
        TextureAtlasSprite sprite = sprite(ResourceLocation.fromNamespaceAndPath("buildcrafttransport", "pipes/cobblestone_item"));
        ?*/
        //?}
        return usable(sprite) ? sprite : SpriteUtil.missingSprite();
    }

    private static TextureAtlasSprite fromFace(PipeDefinition definition, PipeFaceTex face) {
        if (definition == null || face == null) return null;
        for (int i = 0; i < face.getCount(); i++) {
            int index = face.getTexture(i);
            if (index >= 0 && index < definition.textures.length && definition.textures[index] != null) {
                TextureAtlasSprite sprite = sprite(definition.textures[index]);
                if (usable(sprite)) return sprite;
            }
        }
        return null;
    }

    public static TextureAtlasSprite body(TilePipeHolder tile) {
        Pipe pipe = tile == null ? null : tile.getPipe();
        if (pipe == null || pipe == Pipe.EMPTY || pipe.definition == null) return fallback();
        PipeDefinition definition = pipe.definition;
        TextureAtlasSprite sprite = fromFace(definition, pipe.behaviour.getTextureData(null));
        if (usable(sprite)) return sprite;
        sprite = fromFace(definition, definition.itemModelCenter);
        if (usable(sprite)) return sprite;
        for (ResourceLocation id : definition.textures) {
            if (id == null) continue;
            sprite = sprite(id);
            if (usable(sprite)) return sprite;
        }
        return fallback();
    }

    private static TilePipeHolder holder(ClientLevel level, BlockPos pos) {
        if (!level.hasChunkAt(pos)) return null;
        return level.getBlockEntity(pos) instanceof TilePipeHolder tile && !tile.isRemoved()
            && tile.getPipe() != null && tile.getPipe() != Pipe.EMPTY ? tile : null;
    }

    private static BlockPos floorPos(double x, double y, double z) {
        return new BlockPos(Mth.floor(x), Mth.floor(y), Mth.floor(z));
    }

    /** The vanilla landing packet contains a block state, not the actual supporting block position. */
    public static TextureAtlasSprite at(ClientLevel level, BlockPos pos, double x, double y, double z) {
        if (pos == null) pos = floorPos(x, y, z);
        TilePipeHolder tile = holder(level, pos);
        if (tile == null) tile = holder(level, pos.below());
        if (tile == null) {
            // Running particles can spawn just beyond the supporting pipe's horizontal boundary.
            BlockPos foot = floorPos(x, y - 0.05, z);
            if (!foot.equals(pos) && !foot.equals(pos.below())) tile = holder(level, foot);
            if (tile == null) {
                for (Direction side : HORIZONTAL) {
                    BlockPos candidate = foot.relative(side);
                    // Do not sample unrelated pipes a whole block away from the effect.
                    if (Math.abs(x - (candidate.getX() + 0.5)) > 0.8 || Math.abs(z - (candidate.getZ() + 0.5)) > 0.8) continue;
                    tile = holder(level, candidate);
                    if (tile == null) tile = holder(level, candidate.below());
                    if (tile != null) break;
                }
            }
        }
        if (tile == null) return fallback();
        BlockPos source = tile.getBlockPos();
        double localX = x - source.getX(), localY = y - source.getY(), localZ = z - source.getZ();
        // Prefer the facade actually touched, including landing on the full-height upper facade.
        Direction side = localY >= 0.875 ? Direction.UP : localY <= 0.125 ? Direction.DOWN
            : localX >= 0.875 ? Direction.EAST : localX <= 0.125 ? Direction.WEST
            : localZ >= 0.875 ? Direction.SOUTH : localZ <= 0.125 ? Direction.NORTH : null;
        if (side != null && tile.getPluggable(side) instanceof PluggableFacade facade && facade.states != null
                && facade.activeState >= 0 && facade.activeState < facade.states.phasedStates.length) {
            BlockState state = facade.states.phasedStates[facade.activeState].stateInfo.state;
            if (state != null && !(state.getBlock() instanceof BlockPipeHolder)) {
                //? if <1.21.11 {
                TextureAtlasSprite sprite = Minecraft.getInstance().getBlockRenderer().getBlockModel(state).getParticleIcon();
                //?} else {
                //? if <26.1 {
                /*?
                TextureAtlasSprite sprite = Minecraft.getInstance().getBlockRenderer().getBlockModel(state).particleIcon();
                ?*/
                //?} else {
                /*?
                TextureAtlasSprite sprite = Minecraft.getInstance().getModelManager().getBlockStateModelSet().getParticleMaterial(state).sprite();
                ?*/
                //?}
                //?}
                if (usable(sprite)) return sprite;
            }
        }
        return body(tile);
    }
}
