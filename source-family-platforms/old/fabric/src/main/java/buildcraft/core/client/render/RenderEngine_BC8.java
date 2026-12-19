package buildcraft.core.client.render;

import buildcraft.energy.event.ChristmasMode;
import buildcraft.lib.engine.TileEngineBase_BC8;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;

import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.util.RandomSource;

public class RenderEngine_BC8 implements BlockEntityRenderer<TileEngineBase_BC8>{
	

	
	public RenderEngine_BC8(BlockEntityRendererProvider.Context bpc) {
	}
	
    private static final ResourceLocation CHOCOLATE_BACK_LOCATION =
        new ResourceLocation("buildcraftenergy:blocks/engine/chocolate/back");
    private static final ResourceLocation CHOCOLATE_SIDE_LOCATION =
        new ResourceLocation("buildcraftenergy:blocks/engine/chocolate/side");

    private static final ResourceLocation CHOCOLATE_CHAMBER_LOCATION =
        new ResourceLocation("buildcraftenergy:blocks/engine/chocolate/chamber");

    private static TextureAtlasSprite seasonalSprite(ResourceLocation festive, TextureAtlasSprite normal) {
        if (!ChristmasMode.isActive()) return normal;
        return Minecraft.getInstance().getModelManager().getAtlas(InventoryMenu.BLOCK_ATLAS).getSprite(festive);
    }

	private static TextureAtlasSprite LIGHT;
	private static TextureAtlasSprite TRUNK;
	private static TextureAtlasSprite CHAMBER;

	public static TextureAtlasSprite getTrunkLightSprite() {
		
		return LIGHT;
	}

	public static TextureAtlasSprite getChamberSprite() {
		
		return CHAMBER;
	}
	public static TextureAtlasSprite REDSTONE_BACK;
	public static TextureAtlasSprite REDSTONE_SIDE;
	public static TextureAtlasSprite CREATIVE_BACK;
	public static TextureAtlasSprite CREATIVE_SIDE;
	public static TextureAtlasSprite IRON_BACK;
	public static TextureAtlasSprite IRON_SIDE;
	public static TextureAtlasSprite STONE_BACK;
	public static TextureAtlasSprite STONE_SIDE;
	public static TextureAtlasSprite FE_BACK;
	public static TextureAtlasSprite FE_SIDE;
	public static TextureAtlasSprite DYNAMO_BACK;
	public static TextureAtlasSprite DYNAMO_FRONT;
	public static TextureAtlasSprite DYNAMO_SIDE;

    /** Bind the animated assembly to the current Minecraft 1.20.1 block atlas. */
    public static void reloadAtlas(net.minecraft.client.renderer.texture.TextureAtlas atlas) {
        LIGHT = atlas.getSprite(new ResourceLocation("buildcraftcore:blocks/engine/trunk_light"));
        CHAMBER = atlas.getSprite(new ResourceLocation("buildcraftlib:blocks/engine/chamber_base"));
        REDSTONE_BACK = atlas.getSprite(new ResourceLocation("buildcraftcore:blocks/engine/wood/back"));
        REDSTONE_SIDE = atlas.getSprite(new ResourceLocation("buildcraftcore:blocks/engine/wood/side"));
        CREATIVE_BACK = atlas.getSprite(new ResourceLocation("buildcraftcore:blocks/engine/creative/back"));
        CREATIVE_SIDE = atlas.getSprite(new ResourceLocation("buildcraftcore:blocks/engine/creative/side"));
        STONE_BACK = atlas.getSprite(new ResourceLocation("buildcraftenergy:blocks/engine/stone/back"));
        STONE_SIDE = atlas.getSprite(new ResourceLocation("buildcraftenergy:blocks/engine/stone/side"));
        IRON_BACK = atlas.getSprite(new ResourceLocation("buildcraftenergy:blocks/engine/iron/back"));
        IRON_SIDE = atlas.getSprite(new ResourceLocation("buildcraftenergy:blocks/engine/iron/side"));
        FE_BACK = atlas.getSprite(new ResourceLocation("buildcraftenergy:blocks/engine/fe/back"));
        FE_SIDE = atlas.getSprite(new ResourceLocation("buildcraftenergy:blocks/engine/fe/side"));
        DYNAMO_BACK = atlas.getSprite(new ResourceLocation("buildcraftenergy:blocks/mj_dynamo/back"));
        DYNAMO_SIDE = atlas.getSprite(new ResourceLocation("buildcraftenergy:blocks/mj_dynamo/side"));
        DYNAMO_FRONT = atlas.getSprite(new ResourceLocation("buildcraftenergy:blocks/mj_dynamo/front"));
    }

	public static void reloadSprites(
		BakedModel lightModel,
		BakedModel chamberModel,
		BakedModel redstoneModel,
		BakedModel creativeModel,
		BakedModel stoneModel,
		BakedModel ironModel,
		BakedModel feModel
	) {
		LIGHT = getParticleSprite(lightModel, "engine trunk light");
		CHAMBER = getParticleSprite(chamberModel, "engine chamber");

		REDSTONE_BACK = findSprite(redstoneModel, new ResourceLocation("buildcraftcore:blocks/engine/wood/back"));
		REDSTONE_SIDE = findSprite(redstoneModel, new ResourceLocation("buildcraftcore:blocks/engine/wood/side"));
		CREATIVE_BACK = findSprite(creativeModel, new ResourceLocation("buildcraftcore:blocks/engine/creative/back"));
		CREATIVE_SIDE = findSprite(creativeModel, new ResourceLocation("buildcraftcore:blocks/engine/creative/side"));
		STONE_BACK = findSprite(stoneModel, new ResourceLocation("buildcraftenergy:blocks/engine/stone/back"));
		STONE_SIDE = findSprite(stoneModel, new ResourceLocation("buildcraftenergy:blocks/engine/stone/side"));
		IRON_BACK = findSprite(ironModel, new ResourceLocation("buildcraftenergy:blocks/engine/iron/back"));
		IRON_SIDE = findSprite(ironModel, new ResourceLocation("buildcraftenergy:blocks/engine/iron/side"));
		FE_BACK = findSprite(feModel, new ResourceLocation("buildcraftenergy:blocks/engine/fe/back"));
		FE_SIDE = findSprite(feModel, new ResourceLocation("buildcraftenergy:blocks/engine/fe/side"));
	}

	public static void reloadDynamoSprites(BakedModel dynamoModel) {
		DYNAMO_BACK = findSprite(dynamoModel, new ResourceLocation("buildcraftenergy:blocks/mj_dynamo/back"));
		DYNAMO_FRONT = findSprite(dynamoModel, new ResourceLocation("buildcraftenergy:blocks/mj_dynamo/front"));
		DYNAMO_SIDE = findSprite(dynamoModel, new ResourceLocation("buildcraftenergy:blocks/mj_dynamo/side"));
	}

	private static TextureAtlasSprite getParticleSprite(BakedModel model, String description) {
		if (model == null) {
			throw new IllegalStateException("Missing baked model for " + description);
		}
		TextureAtlasSprite sprite = model.getParticleIcon();
		if (sprite == null) {
			throw new IllegalStateException("Baked model has no particle sprite for " + description);
		}
		return sprite;
	}

	private static TextureAtlasSprite findSprite(BakedModel model, ResourceLocation location) {
		if (model == null) {
			throw new IllegalStateException("Missing baked texture model for " + location);
		}

		TextureAtlasSprite particle = model.getParticleIcon();
		if (matches(particle, location)) {
			return particle;
		}

		RandomSource random = RandomSource.create(0L);
		TextureAtlasSprite sprite = findSprite(model.getQuads(null, null, random), location);
		if (sprite != null) {
			return sprite;
		}

		for (Direction direction : Direction.values()) {
			sprite = findSprite(model.getQuads(null, direction, random), location);
			if (sprite != null) {
				return sprite;
			}
		}

		// A malformed model should not crash the whole client. Its particle texture is
		// still a valid stitched sprite and is a safe visual fallback.
		if (particle != null) {
			return particle;
		}
		throw new IllegalStateException("Unable to find stitched sprite " + location);
	}

	private static TextureAtlasSprite findSprite(Iterable<BakedQuad> quads, ResourceLocation location) {
		for (BakedQuad quad : quads) {
			TextureAtlasSprite sprite = quad.getSprite();
			if (matches(sprite, location)) {
				return sprite;
			}
		}
		return null;
	}

	private static boolean matches(TextureAtlasSprite sprite, ResourceLocation location) {
		return sprite != null && sprite.contents().name().equals(location);
	}

	

	
    private static TextureAtlasSprite getBackSprite(TileEngineBase_BC8.EngineVisualType type) {
        return switch (type) {
            case REDSTONE -> REDSTONE_BACK;
            case STONE -> STONE_BACK;
            case IRON -> seasonalSprite(CHOCOLATE_BACK_LOCATION, IRON_BACK);
            case CREATIVE -> CREATIVE_BACK;
            case FE -> FE_BACK;
            case MJ_DYNAMO -> DYNAMO_BACK;
        };
    }

    private static TextureAtlasSprite getFrontSprite(TileEngineBase_BC8.EngineVisualType type) {
        return type == TileEngineBase_BC8.EngineVisualType.MJ_DYNAMO ? DYNAMO_FRONT : getBackSprite(type);
    }

    private static TextureAtlasSprite getSideSprite(TileEngineBase_BC8.EngineVisualType type) {
        return switch (type) {
            case REDSTONE -> REDSTONE_SIDE;
            case STONE -> STONE_SIDE;
            case IRON -> seasonalSprite(CHOCOLATE_SIDE_LOCATION, IRON_SIDE);
            case CREATIVE -> CREATIVE_SIDE;
            case FE -> FE_SIDE;
            case MJ_DYNAMO -> DYNAMO_SIDE;
        };
    }

    @Override
    public void render(TileEngineBase_BC8 tile, float partialTicks, PoseStack matrix,
        MultiBufferSource buffer, int light, int overlay) {
        if (tile.isRemoved() || tile.getLevel() == null) return;
        var frame = buildcraft.lib.client.render.ApiPresentationModels.hostFrame(tile, partialTicks);
        if (frame.isPresent() && buildcraft.lib.client.render.ApiPresentationModels.render(frame.orElseThrow(), matrix, buffer, light, overlay)) {
            return;
        }
        renderAssembly(tile, partialTicks, matrix, buffer, light, overlay);
    }

    /** The baked model supplies the fixed base and trunk; the BER supplies only moving geometry. */
    public static void renderAssembly(TileEngineBase_BC8 tile, float partialTicks, PoseStack matrix,
        MultiBufferSource buffer, int light, int overlay) {
        if (tile.isRemoved() || tile.getLevel() == null) return;
        var type = tile.getVisualType();
        boolean dynamo = type == TileEngineBase_BC8.EngineVisualType.MJ_DYNAMO;
        TextureAtlasSprite front = getFrontSprite(type);
        TextureAtlasSprite side = dynamo ? front : getSideSprite(type);
        boolean combustion = type == TileEngineBase_BC8.EngineVisualType.IRON;
        TextureAtlasSprite chamber = combustion ? seasonalSprite(CHOCOLATE_CHAMBER_LOCATION, CHAMBER) : CHAMBER;
        if (front == null || side == null || CHAMBER == null || LIGHT == null) return;

        // The entire stroke is eight model pixels. Keep corrupt/interpolated values inside the block.
        float stroke = strokePixels(tile.getRenderProgress(partialTicks));
        int stage = switch (tile.getPowerStage()) {
            case GREEN -> 2;
            case YELLOW -> 4;
            case RED -> 6;
            case OVERHEAT -> 8;
            default -> 0;
        };
        matrix.pushPose();
        try {
            matrix.translate(0.5F, 0.5F, 0.5F);
            rotateToFacing(matrix, tile.getCurrentFacing());
            // ENTITY format expects position, RGBA, UV, overlay, light and normal.
            VertexConsumer builder = buffer.getBuffer(RenderType.entityCutout(net.minecraft.world.inventory.InventoryMenu.BLOCK_ATLAS));
            float inset = dynamo ? 2F : 0F;
            float size = 16F - 2F * inset;
            float bottom = 4F + stroke, top = 8F + stroke;
            renderHeadCaps(front, matrix.last(), builder, light, overlay, inset, size, bottom, top, stroke > 0.0001F);
            for (int i = 0; i < 4; i++) {
                // The MJ Dynamo has a 12x12 head with its side strip at V=12..16.
                renderSide(side, matrix.last(), builder, light, overlay, inset, 16F - inset,
                    bottom, top, inset, 0F, size, dynamo ? 12F : 0F, dynamo ? 16F : 4F);
                if (stroke > 0.0001F) {
                    // Match the item's chamber model: crop rather than stretch the eight-pixel texture.
                    renderSide(chamber, matrix.last(), builder, light, overlay, 3F, 13F,
                        4F, bottom, 3F, 3F, 13F, stroke, 0F);
                }
                renderLights(matrix.last(), builder, overlay, stage, top);
                matrix.mulPose(Axis.YP.rotationDegrees(90));
            }
        } finally {
            matrix.popPose();
        }
    }

    static float strokePixels(float progress) {
        // A tiny clearance at full extension prevents the moving cap fighting the fixed trunk cap.
        return Float.isFinite(progress) ? Math.min(7.995F, Math.max(0F, progress * 8F)) : 0F;
    }

    /** Exactly the same UP-to-facing rotation as FabricLegacyBakedModels / MutableQuad.rotate. */
    static void rotateToFacing(PoseStack matrix, Direction facing) {
        if (facing == null) return;
        switch (facing) {
            case DOWN -> matrix.mulPose(Axis.ZP.rotationDegrees(180));
            case EAST -> matrix.mulPose(Axis.ZN.rotationDegrees(90));
            case WEST -> matrix.mulPose(Axis.ZP.rotationDegrees(90));
            case NORTH -> matrix.mulPose(Axis.XN.rotationDegrees(90));
            case SOUTH -> matrix.mulPose(Axis.XP.rotationDegrees(90));
            case UP -> { }
        }
    }

    private static void renderHeadCaps(TextureAtlasSprite sprite, PoseStack.Pose pose, VertexConsumer builder,
        int light, int overlay, float inset, float size, float bottom, float top, boolean drawBottom) {
        float lo = inset, hi = 16F - inset;
        float u0 = sprite.getU(0), u1 = sprite.getU(size);
        float v0 = sprite.getV(0), v1 = sprite.getV(size);
        // At rest the underside is entirely hidden by the fixed base: do not draw coplanar faces.
        if (drawBottom) {
            vertex(builder, pose, lo, bottom, lo, u0, v1, light, overlay, 0, -1, 0);
            vertex(builder, pose, hi, bottom, lo, u1, v1, light, overlay, 0, -1, 0);
            vertex(builder, pose, hi, bottom, hi, u1, v0, light, overlay, 0, -1, 0);
            vertex(builder, pose, lo, bottom, hi, u0, v0, light, overlay, 0, -1, 0);
        }
        vertex(builder, pose, lo, top, lo, u0, v0, light, overlay, 0, 1, 0);
        vertex(builder, pose, lo, top, hi, u0, v1, light, overlay, 0, 1, 0);
        vertex(builder, pose, hi, top, hi, u1, v1, light, overlay, 0, 1, 0);
        vertex(builder, pose, hi, top, lo, u1, v0, light, overlay, 0, 1, 0);
    }

    /** North-facing quad in 0..16 model units, rotated around Y by the caller for the other sides. */
    private static void renderSide(TextureAtlasSprite sprite, PoseStack.Pose pose, VertexConsumer builder,
        int light, int overlay, float x0, float x1, float bottom, float top, float z,
        float uMin, float uMax, float vTop, float vBottom) {
        float u0 = sprite.getU(uMin), u1 = sprite.getU(uMax);
        float v0 = sprite.getV(vTop), v1 = sprite.getV(vBottom);
        // North in vanilla JSON models maps larger X to smaller U. Winding and normals face outwards.
        vertex(builder, pose, x0, top, z, u1, v0, light, overlay, 0, 0, -1);
        vertex(builder, pose, x1, top, z, u0, v0, light, overlay, 0, 0, -1);
        vertex(builder, pose, x1, bottom, z, u0, v1, light, overlay, 0, 0, -1);
        vertex(builder, pose, x0, bottom, z, u1, v1, light, overlay, 0, 0, -1);
    }

    private static void renderLights(PoseStack.Pose pose, VertexConsumer builder, int overlay,
        int stage, float headTop) {
        // The trunk texture has two transparent 2px-wide strips from model Y=4..14.
        // Only the part above the moving head is visible. Sample the stage's first ten rows,
        // not an unrelated 4..10 window; the UV length must match the visible geometry.
        float bottom = Math.max(4F, headTop);
        if (bottom >= 14F) return;
        float visible = 14F - bottom;
        renderSide(LIGHT, pose, builder, 15728880, overlay, 4F, 6F, bottom, 14F, 3.984F,
            stage, stage + 2F, 0F, visible);
        renderSide(LIGHT, pose, builder, 15728880, overlay, 10F, 12F, bottom, 14F, 3.984F,
            stage, stage + 2F, 0F, visible);
    }

    private static void vertex(VertexConsumer builder, PoseStack.Pose pose, float x, float y, float z,
        float u, float v, int light, int overlay, float nx, float ny, float nz) {
        builder.vertex(pose.pose(), (x - 8F) / 16F, (y - 8F) / 16F, (z - 8F) / 16F)
            .color(255, 255, 255, 255).uv(u, v).overlayCoords(overlay).uv2(light)
            .normal(pose.normal(), nx, ny, nz).endVertex();
    }
}
