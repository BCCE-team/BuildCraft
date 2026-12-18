package buildcraft.energy.create;

import com.simibubi.create.content.kinetics.base.DirectionalKineticBlock;
import com.simibubi.create.foundation.block.IBE;
import com.simibubi.create.foundation.block.ProperWaterloggedBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import com.simibubi.create.content.equipment.wrench.IWrenchable;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.item.ItemStack;
import buildcraft.lib.misc.WrenchUtil;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

public final class BlockCreateMotor extends DirectionalKineticBlock implements IBE<TileCreateMotor>, ProperWaterloggedBlock {
    public BlockCreateMotor(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.UP).setValue(WATERLOGGED, false));
    }

    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(WATERLOGGED);
    }

    @Override public BlockState getStateForPlacement(BlockPlaceContext context) {
        Direction preferred = getPreferredFacing(context);
        BlockState state = preferred != null && (context.getPlayer() == null || !context.getPlayer().isShiftKeyDown())
            ? defaultBlockState().setValue(FACING, preferred)
            : super.getStateForPlacement(context);
        return state == null ? null : withWater(state, context);
    }

    @Override protected FluidState getFluidState(BlockState state) {
        return fluidState(state);
    }

    @Override protected BlockState updateShape(BlockState state, Direction direction, BlockState neighbor,
                                                LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        updateWater(level, state, pos);
        return super.updateShape(state, direction, neighbor, level, pos, neighborPos);
    }
    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return CreateMotorRegistration.shape(state.getValue(FACING));
    }
    @Override public Direction.Axis getRotationAxis(BlockState state) { return state.getValue(FACING).getAxis(); }
    @Override public boolean hasShaftTowards(LevelReader world, BlockPos pos, BlockState state, Direction side) {
        return side == state.getValue(FACING);
    }
    @Override protected boolean areStatesKineticallyEquivalent(BlockState a, BlockState b) {
        return a.getValue(FACING) == b.getValue(FACING);
    }
    @Override public boolean hideStressImpact() { return true; }
    @Override public Class<TileCreateMotor> getBlockEntityClass() { return TileCreateMotor.class; }
    @Override @SuppressWarnings("unchecked")
    public BlockEntityType<? extends TileCreateMotor> getBlockEntityType() {
        return (BlockEntityType<? extends TileCreateMotor>) (BlockEntityType<?>) CreateMotorRegistration.CREATE_MOTOR_TILE.get();
    }

    @Override public InteractionResult onWrenched(BlockState state, UseOnContext context) {
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        Direction newFacing = context.getClickedFace();
        if (newFacing == state.getValue(FACING)) newFacing = newFacing.getOpposite();
        if (!level.isClientSide) {
            if (level.getBlockEntity(pos) instanceof TileCreateMotor motor) motor.stopForRotation();
            KineticBlockEntity.switchToBlockState(level, pos, state.setValue(FACING, newFacing));
            IWrenchable.playRotateSound(level, pos);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override protected ItemInteractionResult useItemOn(ItemStack held, BlockState state, Level level,
                                                            BlockPos pos, Player player, InteractionHand hand,
                                                            BlockHitResult hit) {
        if (held.isEmpty()) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (hand != InteractionHand.MAIN_HAND || !WrenchUtil.isWrench(held)) {
            return ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION;
        }
        if (!level.isClientSide) {
            Direction newFacing = hit.getDirection();
            if (newFacing == state.getValue(FACING)) newFacing = newFacing.getOpposite();
            if (level.getBlockEntity(pos) instanceof TileCreateMotor motor) motor.stopForRotation();
            KineticBlockEntity.switchToBlockState(level, pos, state.setValue(FACING, newFacing));
            WrenchUtil.wrenchUsed(player, hand, held, hit);
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                                          Player player, BlockHitResult hit) {
        if (!player.getMainHandItem().isEmpty()) return InteractionResult.PASS;
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof TileCreateMotor motor) {
            motor.changeSetting(player.isShiftKeyDown());
            player.displayClientMessage(Component.translatable("buildcraftenergy.create_motor.setting",
                motor.signedRpm(), MotorBalance.cost(motor.targetRpm()) / MotorBalance.MICRO,
                motor.storedMj() / (double)MotorBalance.MICRO), true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
