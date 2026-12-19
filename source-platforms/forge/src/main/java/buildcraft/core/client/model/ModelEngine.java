package buildcraft.core.client.model;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import buildcraft.lib.internal.debug.BCLog;
import buildcraft.lib.engine.TileEngineBase_BC8;
import buildcraft.lib.client.model.MutableQuad;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.ItemOverrides;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.client.model.IDynamicBakedModel;
import net.minecraftforge.client.model.data.ModelData;

public class ModelEngine implements IDynamicBakedModel{
	
//	protected static final List<MutableQuad> STATIC = new ArrayList<MutableQuad>();

	protected static List<MutableQuad> back_faces = null;
	protected static List<MutableQuad> side_faces = null;
	protected static List<MutableQuad> trunk_faces = null;
//	protected final TextureAtlasSprite tex;
	protected final EnumMap<Direction,List<BakedQuad>> faces = new EnumMap<>(Direction.class);
	protected final TextureAtlasSprite particleTex ;
	
	public static void init(BakedModel model) {
		List<MutableQuad> faces = model.getQuads(null, null, RandomSource.create(), ModelData.EMPTY, RenderType.cutoutMipped()).stream().map(MutableQuad::creatByBlock).toList();
		//? if <1.20 {
		back_faces = faces.stream().filter((a) -> a.getSprite().getName().getPath().equals("blocks/engine/wood/back")).toList();
		side_faces = faces.stream().filter((a) -> a.getSprite().getName().getPath().equals("blocks/engine/wood/side")).toList();
		trunk_faces = faces.stream().filter((a) -> a.getSprite().getName().getPath().equals("blocks/engine/trunk")).toList();
		//?} else {
		/*?
		back_faces = faces.stream().filter((a) -> a.getSprite().contents().name().getPath().equals("blocks/engine/wood/back")).toList();
		side_faces = faces.stream().filter((a) -> a.getSprite().contents().name().getPath().equals("blocks/engine/wood/side")).toList();
		trunk_faces = faces.stream().filter((a) -> a.getSprite().contents().name().getPath().equals("blocks/engine/trunk")).toList();
		?*/
		//?}
/*		back_faces.forEach((a) -> a.translated(-1, -1, -1));
		side_faces.forEach((a) -> a.translated(-1, -1, -1));
		trunk_faces.forEach((a) -> a.translated(-1, -1, -1));*/
	}
	
	public static void release() {
		back_faces = null;
		side_faces = null;
		trunk_faces = null;
	}
	
	public ModelEngine(TextureAtlasSprite back, TextureAtlasSprite side) {
        this(back, side, null);
    }

    public ModelEngine(TextureAtlasSprite back, TextureAtlasSprite side, @Nullable TextureAtlasSprite trunk) {
		if(back_faces == null) {
			BCLog.logger.error("You should call init method firstly!");
			throw new IllegalStateException("ModelEngine has not benn initalized");
		}
		particleTex = back;
        List<MutableQuad> fs = new ArrayList<>();
        addFaces(fs, back_faces, back);
        addFaces(fs, side_faces, side);
        addFaces(fs, trunk_faces, trunk);
 		for(Direction d : Direction.values()) {
 			faces.put(d, fs.stream().map((a) -> new MutableQuad(a).rotate(Direction.UP, d, 0.5f, 0.5f, 0.5f).toBakedBlock()).toList());
		}
		
	}
	
    private static void addFaces(List<MutableQuad> target, List<MutableQuad> source, @Nullable TextureAtlasSprite texture) {
        for (MutableQuad face : source) {
            MutableQuad copy = new MutableQuad(face);
            if (texture != null) copy.setSpriteAndUVs(texture);
            target.add(copy);
        }
    }

	@Override
	public @NotNull List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side,
			@NotNull RandomSource rand, @NotNull ModelData data, @Nullable RenderType renderType) {
		Direction dir = data.get(TileEngineBase_BC8.ENGINE_MODEL_FACING);
		return faces.get(dir == null ? Direction.UP : dir);
//		return BakedModel.super.getQuads(state, side, rand, data, renderType);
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
	public boolean usesBlockLight() {
		return true;
	}

	@Override
	public boolean isCustomRenderer() {
		return false;
	}

	@Override
	public TextureAtlasSprite getParticleIcon() {
		return particleTex;
	}

	@Override
	public ItemOverrides getOverrides() {
		return ItemOverrides.EMPTY;
	}

}
