package buildcraft.fabric;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import buildcraft.energy.event.ChristmasMode;
import java.util.function.Supplier;
import buildcraft.lib.client.model.MutableQuad;
import buildcraft.lib.engine.TileEngineBase_BC8;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.fabricmc.fabric.api.renderer.v1.RendererAccess;
import net.fabricmc.fabric.api.renderer.v1.material.BlendMode;
import net.fabricmc.fabric.api.renderer.v1.model.FabricBakedModel;
import net.fabricmc.fabric.api.renderer.v1.render.RenderContext;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.ItemOverrides;
import net.minecraft.client.renderer.block.model.ItemTransforms;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;

/** Version-specific Fabric Renderer API bridge; native JSON baking stays authoritative. */
public final class FabricLegacyBakedModels {
    private static final ResourceLocation ENGINE = new ResourceLocation("buildcraftcore:engine");
    private static final ResourceLocation DYNAMO = new ResourceLocation("buildcraftenergy:mj_dynamo");
    private static final ResourceLocation HEAT = new ResourceLocation("buildcraftfactory:heat_exchange");
    private static final ResourceLocation TABLE = new ResourceLocation("buildcraftsilicon:programming_table");
    private static final ResourceLocation HEAT_GLASS = new ResourceLocation("buildcraftfactory:block/heat_exchange/glass");
    private static final ResourceLocation TABLE_GLASS = new ResourceLocation("minecraft:block/white_stained_glass");

    private static final Map<ResourceLocation, ResourceLocation> CHOCOLATE_SPRITES = Map.of(
        new ResourceLocation("buildcraftenergy:blocks/engine/iron/back"),
        new ResourceLocation("buildcraftenergy:blocks/engine/chocolate/back"),
        new ResourceLocation("buildcraftenergy:blocks/engine/iron/side"),
        new ResourceLocation("buildcraftenergy:blocks/engine/chocolate/side"),
        new ResourceLocation("buildcraftcore:blocks/engine/trunk"),
        new ResourceLocation("buildcraftenergy:blocks/engine/chocolate/trunk"));

    private FabricLegacyBakedModels() { }

    public static void register() {
        ModelLoadingPlugin.register(context -> context.modifyModelAfterBake().register((model, info) -> {
            if (!(info.id() instanceof net.minecraft.client.resources.model.ModelResourceLocation top)) return model;
            ResourceLocation id = new ResourceLocation(top.getNamespace(), top.getPath());
            if (!"inventory".equals(top.getVariant()) && (ENGINE.equals(id) || DYNAMO.equals(id))) {
                return new OrientedEngineModel(model, ENGINE.equals(id)
                    && List.of(top.getVariant().split(",")).contains("type=iron"));
            }
            if (HEAT.equals(id)) return new LayeredMachineModel(model, HEAT_GLASS, BlendMode.SOLID);
            if (TABLE.equals(id)) return new LayeredMachineModel(model, TABLE_GLASS, BlendMode.CUTOUT);
            return model;
        }));
    }

    /** Keep native transforms, lighting and override behavior. */
    private abstract static class Wrapper implements BakedModel, FabricBakedModel {
        final BakedModel delegate;
        Wrapper(BakedModel delegate) { this.delegate = delegate; }
        @Override public boolean isVanillaAdapter() { return false; }
        @Override public boolean useAmbientOcclusion() { return delegate.useAmbientOcclusion(); }
        @Override public boolean isGui3d() { return delegate.isGui3d(); }
        @Override public boolean usesBlockLight() { return delegate.usesBlockLight(); }
        @Override public boolean isCustomRenderer() { return delegate.isCustomRenderer(); }
        @Override public TextureAtlasSprite getParticleIcon() { return delegate.getParticleIcon(); }
        @Override public ItemTransforms getTransforms() { return delegate.getTransforms(); }
        @Override public ItemOverrides getOverrides() { return delegate.getOverrides(); }
        @Override public List<BakedQuad> getQuads(BlockState state, Direction side, RandomSource random) {
            return delegate.getQuads(state, side, random);
        }
    }

    private static final class OrientedEngineModel extends Wrapper {
        private final EnumMap<Direction, List<BakedQuad>> oriented = new EnumMap<>(Direction.class);
        private final Map<Direction, List<BakedQuad>> seasonal = new ConcurrentHashMap<>();
        private final boolean combustion;

        OrientedEngineModel(BakedModel delegate, boolean combustion) {
            super(delegate);
            this.combustion = combustion;
            List<BakedQuad> base = new ArrayList<>(delegate.getQuads(null, null, RandomSource.create(42L)));
            for (Direction side : Direction.values()) base.addAll(delegate.getQuads(null, side, RandomSource.create(42L)));
            for (Direction facing : Direction.values()) {
                oriented.put(facing, base.stream().map(quad -> new MutableQuad(quad)
                    .rotate(Direction.UP, facing, 0.5F, 0.5F, 0.5F).toBakedBlock()).toList());
            }
        }
        @Override public List<BakedQuad> getQuads(BlockState state, Direction side, RandomSource random) {
            return side == null ? quadsFor(Direction.UP) : List.of();
        }
        @Override public void emitBlockQuads(BlockAndTintGetter world, BlockState state, BlockPos pos,
            Supplier<RandomSource> random, RenderContext context) {
            Direction facing = world.getBlockEntity(pos) instanceof TileEngineBase_BC8 engine
                ? engine.getCurrentFacing() : Direction.UP;
            var renderer = RendererAccess.INSTANCE.getRenderer();
            if (renderer == null) return;
            var material = renderer.materialFinder().blendMode(BlendMode.CUTOUT).find();
            var emitter = context.getEmitter();
            for (BakedQuad quad : quadsFor(facing == null ? Direction.UP : facing)) {
                emitter.fromVanilla(quad, material, null).emit();
            }
        }
        private List<BakedQuad> quadsFor(Direction facing) {
            if (!combustion || !ChristmasMode.isActive()) return oriented.get(facing);
            return seasonal.computeIfAbsent(facing, direction -> {
                var atlas = net.minecraft.client.Minecraft.getInstance().getModelManager()
                    .getAtlas(net.minecraft.world.inventory.InventoryMenu.BLOCK_ATLAS);
                return oriented.get(direction).stream().map(quad -> {
                    ResourceLocation replacement = CHOCOLATE_SPRITES.get(quad.getSprite().contents().name());
                    if (replacement == null) return quad;
                    TextureAtlasSprite sprite = atlas.getSprite(replacement);
                    if (!replacement.equals(sprite.contents().name())) return quad;
                    MutableQuad copy = new MutableQuad(quad);
                    copy.setSpriteAndUVs(sprite);
                    return copy.toBakedBlock();
                }).toList();
            });
        }
    }

    private static final class LayeredMachineModel extends Wrapper {
        private final ResourceLocation glass;
        private final BlendMode body;
        LayeredMachineModel(BakedModel delegate, ResourceLocation glass, BlendMode body) {
            super(delegate);
            this.glass = glass;
            this.body = body;
        }
        @Override public void emitBlockQuads(BlockAndTintGetter world, BlockState state, BlockPos pos,
            Supplier<RandomSource> random, RenderContext context) {
            emit(state, random, context);
        }
        @Override public void emitItemQuads(ItemStack stack, Supplier<RandomSource> random, RenderContext context) {
            emit(null, random, context);
        }
        private void emit(BlockState state, Supplier<RandomSource> random, RenderContext context) {
            var renderer = RendererAccess.INSTANCE.getRenderer();
            if (renderer == null) return;
            var opaque = renderer.materialFinder().blendMode(body).find();
            var transparent = renderer.materialFinder().blendMode(BlendMode.TRANSLUCENT).find();
            var emitter = context.getEmitter();
            for (Direction side : Direction.values()) {
                for (BakedQuad quad : delegate.getQuads(state, side, random.get())) {
                    emitter.fromVanilla(quad, glass.equals(quad.getSprite().contents().name()) ? transparent : opaque, side).emit();
                }
            }
            for (BakedQuad quad : delegate.getQuads(state, null, random.get())) {
                emitter.fromVanilla(quad, glass.equals(quad.getSprite().contents().name()) ? transparent : opaque, null).emit();
            }
        }
    }
}
