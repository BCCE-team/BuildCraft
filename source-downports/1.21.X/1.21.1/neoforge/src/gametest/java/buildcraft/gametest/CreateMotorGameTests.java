package buildcraft.gametest;

import buildcraft.energy.create.CreateMotorRegistration;
import buildcraft.energy.create.MotorBalance;
import buildcraft.energy.create.TileCreateMotor;
import buildcraft.lib.BCLib;
import buildcraft.lib.internal.mj.MjCapabilities;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Live 1.21.1 Create shaft network; the ordinary no-Create configuration remains valid. */
@GameTestHolder(BCLib.MODID)
@PrefixGameTestTemplate(false)
public final class CreateMotorGameTests {
    private CreateMotorGameTests() {}

    @GameTest(templateNamespace = BCLib.MODID, template = PipeGameTestSupport.LARGE_EMPTY_TEMPLATE, timeoutTicks = 80)
    public static void mjMotorPowersRealShaftThenStopsWithoutRedstone(GameTestHelper helper) {
        BlockPos motorPos = new BlockPos(2, 2, 2);
        var state = CreateMotorRegistration.CREATE_MOTOR.get().defaultBlockState()
            .setValue(BlockStateProperties.FACING, Direction.EAST);
        require(helper, !state.getValue(BlockStateProperties.WATERLOGGED) && state.getFluidState().isEmpty(),
            "motor must be dry by default");
        require(helper, state.setValue(BlockStateProperties.WATERLOGGED, true).getFluidState().is(Fluids.WATER),
            "waterlogged motor must retain water");
        helper.setBlock(motorPos, state);
        var level = helper.getLevel();
        var worldPos = helper.absolutePos(motorPos);
        require(helper, level.getBlockEntity(worldPos) != null, "motor block entity was not registered");
        if (!CreateMotorRegistration.available()) {
            require(helper, !Boolean.getBoolean("bcce.gametest.require_create"),
                "supported Create is required by this runtime profile");
            require(helper, level.getCapability(MjCapabilities.CAP_RECEIVER, worldPos, Direction.WEST) == null,
                "dormant motor unexpectedly exposes live MJ");
            helper.succeed();
            return;
        }
        WithCreate.run(helper, motorPos);
    }

    private static void require(GameTestHelper helper, boolean condition, String reason) {
        if (!condition) helper.fail(reason);
    }

    private static final class WithCreate {
        private static void run(GameTestHelper helper, BlockPos motorPos) {
            var level = helper.getLevel();
            var worldPos = helper.absolutePos(motorPos);
            var motor = (TileCreateMotor) level.getBlockEntity(worldPos);
            var input = level.getCapability(MjCapabilities.CAP_RECEIVER, worldPos, Direction.WEST);
            require(helper, input != null, "non-output side did not expose MJ");
            require(helper, level.getCapability(MjCapabilities.CAP_RECEIVER, worldPos, Direction.EAST) == null,
                "shaft side incorrectly accepts MJ");
            require(helper, level.getCapability(Capabilities.EnergyStorage.BLOCK, worldPos, Direction.WEST) == null,
                "MJ motor incorrectly exposes an FE bridge");

            require(helper, motor.heatCelsius() == 20, "new motor must start at ambient temperature");
            long charge = 120 * MotorBalance.MICRO;
            require(helper, input.receivePower(charge, FluidAction.SIMULATE) == 0 && motor.storedMj() == 0,
                "simulation mutated the buffer or misreported acceptance");
            require(helper, input.receivePower(charge, FluidAction.EXECUTE) == 0 && motor.storedMj() == charge,
                "execution did not fill buffer through the live capability");
            var shaftPos = motorPos.east();
            var shaftBlock = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("create", "shaft"));
            require(helper, shaftBlock != Blocks.AIR, "the native Create shaft is not registered");
            helper.setBlock(shaftPos, shaftBlock.defaultBlockState()
                .setValue(BlockStateProperties.AXIS, Direction.Axis.X));
            helper.setBlock(motorPos.below(), Blocks.REDSTONE_BLOCK);

            var afterStart = new long[1];
            helper.runAfterDelay(8, () -> {
                var shaft = (KineticBlockEntity) level.getBlockEntity(helper.absolutePos(shaftPos));
                require(helper, shaft != null && shaft.getSpeed() == 32, "actual Create shaft did not reach 32 RPM");
                require(helper, motor.getOrCreateNetwork().calculateCapacity() == 512,
                    "actual network capacity at 32 RPM was not 512 SU");
                afterStart[0] = motor.storedMj();
                require(helper, afterStart[0] < charge, "motor did not consume MJ");
            });
            helper.runAfterDelay(13, () -> {
                require(helper, afterStart[0] - motor.storedMj() == 20 * MotorBalance.MICRO,
                    "running at 32 RPM must consume exactly 4 MJ each tick");
            });
            helper.runAfterDelay(25, () -> {
                // Cover at least one absolute-game-time heat pulse irrespective of test start time.
                double warm = motor.heatCelsius();
                require(helper, warm > 20 && warm == motor.heatPort(null).orElseThrow().heatState().temperature(),
                    "paid motor ticks did not warm the native heat port");
                helper.setBlock(motorPos.below(), Blocks.AIR);
                helper.runAfterDelay(5, () -> {
                    var shaft = (KineticBlockEntity) level.getBlockEntity(helper.absolutePos(shaftPos));
                    require(helper, motor.getGeneratedSpeed() == 0 && shaft != null && shaft.getSpeed() == 0,
                        "motor and real shaft kept turning after disabling redstone");
                    require(helper, motor.heatCelsius() < warm, "unpaid motor did not cool");
                    helper.succeed();
                });
            });
        }
    }
}
