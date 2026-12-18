package buildcraft.gametest;

import buildcraft.api.v2.OperationMode;
import buildcraft.api.v2.energy.MjAmount;
import buildcraft.energy.BCEnergyBlocks;
import buildcraft.energy.create.CreateMotorRegistration;
import buildcraft.energy.create.TileCreateMotor;
import buildcraft.lib.BCLib;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.registries.ForgeRegistries;

@GameTestHolder(BCLib.MODID)
@PrefixGameTestTemplate(false)
public final class CreateMotorForge119GameTests {
    private CreateMotorForge119GameTests() {}

    @GameTest(templateNamespace = BCLib.MODID, template = "empty3x3x3", timeoutTicks = 35)
    public static void createMotorRunsShaftOnlyOnPaidPoweredTicks(GameTestHelper helper) {
        BlockPos motor = new BlockPos(1, 1, 1);
        helper.setBlock(motor, BCEnergyBlocks.CREATE_MOTOR.get().defaultBlockState()
            .setValue(BlockStateProperties.FACING, Direction.EAST));
        boolean available = CreateMotorRegistration.available();
        boolean recipe = helper.getLevel().getRecipeManager()
            .byKey(new ResourceLocation("buildcraftenergy", "engine_create")).isPresent();
        check(helper, recipe == available, "motor recipe visibility doesn't match Create availability");
        if (!available) {
            check(helper, !Boolean.getBoolean("bcce.gametest.require_create"),
                "Create profile did not load Create 0.5.1i");
            check(helper, helper.getBlockEntity(motor) != null, "motor has no dormant block entity without Create");
            helper.succeed();
            return;
        }
        InstalledCreate.verify(helper, motor);
    }

    private static void check(GameTestHelper helper, boolean condition, String reason) {
        if (!condition) helper.fail(reason);
    }

    /** Do not resolve optional Create types when the ordinary no-Create suite runs. */
    private static final class InstalledCreate {
        private static void verify(GameTestHelper helper, BlockPos motorPos) {
            TileCreateMotor motor = (TileCreateMotor) helper.getBlockEntity(motorPos);
            BlockPos shaftPos = motorPos.east();
            BlockPos powerPos = motorPos.south();
            var shaftBlock = ForgeRegistries.BLOCKS.getValue(new ResourceLocation("create", "shaft"));
            check(helper, shaftBlock != null && shaftBlock != Blocks.AIR, "Create shaft is not registered");
            helper.setBlock(shaftPos, shaftBlock.defaultBlockState()
                .setValue(BlockStateProperties.AXIS, Direction.Axis.X));
            check(helper, motor.mjPort(Direction.EAST).isEmpty(), "motor accepted MJ from its output face");
            var input = motor.mjPort(Direction.WEST).orElseThrow();
            var supply = MjAmount.ofMj(160);
            check(helper, input.insert(supply, OperationMode.SIMULATE).completed() && input.stored().isZero(),
                "simulated MJ insertion mutated storage or misreported room");
            check(helper, input.insert(supply, OperationMode.EXECUTE).completed(), "motor did not accept 160 MJ");
            helper.runAfterDelay(3, () -> {
                check(helper, motor.getGeneratedSpeed() == 0 && input.stored().equals(supply),
                    "unpowered motor rotated or consumed MJ");
                check(helper, motor.heatCelsius() == 20,
                    "an unpowered motor must stay at ambient temperature");
                helper.setBlock(powerPos, Blocks.REDSTONE_BLOCK.defaultBlockState());
            });
            helper.runAfterDelay(9, () -> {
                KineticBlockEntity shaft = (KineticBlockEntity) helper.getBlockEntity(shaftPos);
                check(helper, motor.getGeneratedSpeed() == 32 && shaft != null && shaft.getSpeed() == 32,
                    "live Create shaft did not reach 32 RPM");
                check(helper, motor.hasNetwork() && motor.getOrCreateNetwork().calculateCapacity() == 512,
                    "actual Create network capacity is not 512 SU at 32 RPM");
                long before = motor.storedMj();
                helper.runAfterDelay(1, () -> {
                    check(helper, before - motor.storedMj() == MjAmount.ofMj(4).microMj(),
                        "active motor did not spend exactly 4 MJ per tick");
                    // Cover at least one absolute-game-time heat pulse irrespective of test start time.
                    helper.runAfterDelay(15, () -> {
                        double warm = motor.heatCelsius();
                        check(helper, warm > 20 && warm == motor.heatPort(null).orElseThrow().heatState().temperature(),
                            "paid motor ticks did not warm the native heat port");
                        helper.setBlock(powerPos, Blocks.AIR.defaultBlockState());
                        helper.runAfterDelay(4, () -> {
                            check(helper, motor.getGeneratedSpeed() == 0 && shaft.getSpeed() == 0,
                                "motor or shaft did not stop after redstone removal");
                            check(helper, motor.heatCelsius() < warm, "unpaid motor did not cool");
                            helper.succeed();
                        });
                    });
                });
            });
        }
    }
}
