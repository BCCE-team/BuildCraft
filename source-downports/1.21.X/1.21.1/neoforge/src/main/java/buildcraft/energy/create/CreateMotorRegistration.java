package buildcraft.energy.create;

import buildcraft.compat.create.CreateCompat;
import buildcraft.energy.BCEnergy;
import buildcraft.energy.BCEnergyBlocks;
import buildcraft.lib.internal.mj.MjBatteryReceiver;
import buildcraft.lib.internal.mj.MjCapabilities;
import buildcraft.lib.platform.registry.BCRegistryEntry;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.level.block.DirectionalBlock;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.SimpleWaterloggedBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;

import java.util.List;
import net.neoforged.fml.ModList;
import org.apache.maven.artifact.versioning.DefaultArtifactVersion;

/**
 * No Create types appear in this class's signatures. Registry IDs remain stable
 * even if Create is removed; the fallback preserves the motor's stored MJ.
 */
public final class CreateMotorRegistration {
    private CreateMotorRegistration() {}

    public static final BCRegistryEntry<Block> CREATE_MOTOR = BCEnergyBlocks.BLOCKS.register(
        "engine_create", () -> block(BlockBehaviour.Properties.of().mapColor(MapColor.METAL)
            .strength(5.0F, 10.0F).noOcclusion().pushReaction(PushReaction.BLOCK).requiresCorrectToolForDrops())
    );
    public static final BCRegistryEntry<BlockItem> CREATE_MOTOR_ITEM = BCEnergy.ITEMS.register(
        "engine_create", () -> new CreateMotorItem(CREATE_MOTOR.get(), new Item.Properties())
    );
    public static final BCRegistryEntry<BlockEntityType<BlockEntity>> CREATE_MOTOR_TILE =
        BCEnergyBlocks.BLOCK_ENTITYS.register("entity_engine_create",
            () -> BlockEntityType.Builder.of(CreateMotorRegistration::tile, CREATE_MOTOR.get()).build(null));

    public static void init(IEventBus modEventBus) {
        modEventBus.addListener(CreateMotorRegistration::registerCapabilities);
        if (available()) {
            modEventBus.addListener((FMLCommonSetupEvent event) ->
                event.enqueueWork(() -> CreateCompat.register(modEventBus)));
        }
    }

    public static List<ItemStack> getCreativeTabItems() {
        return available() ? List.of(CREATE_MOTOR_ITEM.get().getDefaultInstance()) : List.of();
    }

    private static void registerCapabilities(RegisterCapabilitiesEvent event) {
        var type = CREATE_MOTOR_TILE.get();
        // Direct NeoForge registration: this motor exposes MJ only, not the normal FE bridge.
        event.registerBlockEntity(MjCapabilities.CAP_CONNECTOR, type, CreateMotorRegistration::resolveInput);
        event.registerBlockEntity(MjCapabilities.CAP_RECEIVER, type, CreateMotorRegistration::resolveInput);
        event.registerBlockEntity(MjCapabilities.CAP_READABLE, type, CreateMotorRegistration::resolveInput);
    }

    private static MjBatteryReceiver resolveInput(BlockEntity tile, Direction side) {
        return tile instanceof InputSource source ? source.resolveInput(side) : null;
    }

    public interface InputSource {
        MjBatteryReceiver resolveInput(Direction side);
    }

    public static boolean available() {
        return ModList.get().getModContainerById("create").map(mod -> {
            var version = mod.getModInfo().getVersion();
            return version.compareTo(new DefaultArtifactVersion("6.0.10")) >= 0
                && version.compareTo(new DefaultArtifactVersion("6.1")) < 0;
        }).orElse(false);
    }

    public static Block block(Block.Properties properties) {
        if (available()) return CreateMotorFactory.block(properties);
        return new DormantBlock(properties);
    }

    public static BlockEntity tile(BlockPos pos, BlockState state) {
        if (available()) return CreateMotorFactory.tile(pos, state);
        return new DormantTile(pos, state);
    }

    /** Renderer-facing interface has no dependency on the optional mod. */
    public interface Visual {
        float pistonOffset(float partialTick);
    }

    /** Fixed collision envelope; the 3-pixel visual stroke stays inside it. */
    // The short redstone trunk ends at 13 pixels; only the 4x4 shaft reaches the coupling face.
    static VoxelShape shape(Direction facing) {
        return switch (facing) {
            case UP -> Shapes.or(Block.box(0, 0, 0, 16, 4, 16), Block.box(4, 4, 4, 12, 13, 12), Block.box(6, 13, 6, 10, 16, 10));
            case DOWN -> Shapes.or(Block.box(0, 12, 0, 16, 16, 16), Block.box(4, 3, 4, 12, 12, 12), Block.box(6, 0, 6, 10, 3, 10));
            case NORTH -> Shapes.or(Block.box(0, 0, 12, 16, 16, 16), Block.box(4, 4, 3, 12, 12, 12), Block.box(6, 6, 0, 10, 10, 3));
            case SOUTH -> Shapes.or(Block.box(0, 0, 0, 16, 16, 4), Block.box(4, 4, 4, 12, 12, 13), Block.box(6, 6, 13, 10, 10, 16));
            case EAST -> Shapes.or(Block.box(0, 0, 0, 4, 16, 16), Block.box(4, 4, 4, 13, 12, 12), Block.box(13, 6, 6, 16, 10, 10));
            case WEST -> Shapes.or(Block.box(12, 0, 0, 16, 16, 16), Block.box(3, 4, 4, 12, 12, 12), Block.box(0, 6, 6, 3, 10, 10));
        };
    }

    private static final class DormantBlock extends DirectionalBlock implements EntityBlock, SimpleWaterloggedBlock {
        private static final BooleanProperty WATERLOGGED = BlockStateProperties.WATERLOGGED;
        private static final MapCodec<DormantBlock> CODEC = simpleCodec(DormantBlock::new);

        @Override protected MapCodec<? extends DirectionalBlock> codec() { return CODEC; }

        DormantBlock(Properties props) {
            super(props);
            registerDefaultState(stateDefinition.any().setValue(FACING, Direction.UP).setValue(WATERLOGGED, false));
        }
        @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(FACING, WATERLOGGED);
        }
        @Override public BlockState getStateForPlacement(BlockPlaceContext context) {
            return defaultBlockState().setValue(FACING, context.getNearestLookingDirection().getOpposite())
                .setValue(WATERLOGGED, context.getLevel().getFluidState(context.getClickedPos()).getType() == Fluids.WATER);
        }
        @Override protected FluidState getFluidState(BlockState state) {
            return state.getValue(WATERLOGGED) ? Fluids.WATER.getSource(false) : super.getFluidState(state);
        }
        @Override protected BlockState updateShape(BlockState state, Direction direction, BlockState neighbor,
                                                    LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
            if (state.getValue(WATERLOGGED)) level.scheduleTick(pos, Fluids.WATER, Fluids.WATER.getTickDelay(level));
            return super.updateShape(state, direction, neighbor, level, pos, neighborPos);
        }
        @Override public BlockState rotate(BlockState state, Rotation rotation) {
            return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
        }
        @Override public BlockState mirror(BlockState state, Mirror mirror) {
            return rotate(state, mirror.getRotation(state.getValue(FACING)));
        }
        @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
            return shape(state.getValue(FACING));
        }
        @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return tile(pos, state); }
    }

    private static final class DormantTile extends BlockEntity {
        private CompoundTag motorData = new CompoundTag();
        DormantTile(BlockPos pos, BlockState state) {
            super(CREATE_MOTOR_TILE.get(), pos, state);
        }
        @Override protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.loadAdditional(tag, registries);
            motorData = new CompoundTag();
            if (tag.contains("MotorMJ")) motorData.putLong("MotorMJ", tag.getLong("MotorMJ"));
            if (tag.contains("MotorHeat")) motorData.putDouble("MotorHeat", tag.getDouble("MotorHeat"));
            if (tag.contains("MotorRPM")) motorData.putInt("MotorRPM", tag.getInt("MotorRPM"));
            motorData.putBoolean("MotorReverse", tag.getBoolean("MotorReverse"));
        }
        @Override protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.saveAdditional(tag, registries);
            tag.merge(motorData);
        }
    }
}
