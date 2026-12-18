package buildcraft.energy.create;

import buildcraft.energy.BCEnergyBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Only invoked when the supported Create version is installed. */
final class CreateMotorFactory {
    private CreateMotorFactory() {}
    static Block block(Block.Properties properties) { return new BlockCreateMotor(properties); }
    static BlockEntity tile(BlockPos pos, BlockState state) {
        return new TileCreateMotor(BCEnergyBlocks.CREATE_MOTOR_TILE.get(), pos, state);
    }
}
