package buildcraft.gametest;

import buildcraft.factory.BCFactoryBlocks;
import buildcraft.factory.tile.TileTank;
import buildcraft.lib.BCLib;
import buildcraft.transport.BCTransportConfig;
import buildcraft.transport.BCTransportPipes;
import buildcraft.transport.pipe.behaviour.PipeBehaviourDirectional;
import buildcraft.transport.pipe.behaviour.PipeBehaviourWood;
import buildcraft.transport.tile.TilePipeHolder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.FluidType;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Two wooden fluid extractors at the two ends of one stone fluid pipe run, with a shared sink under the middle pipe.
 * The second extractor starts late. Its pipes must not stay locked out (and back-filled with the first extractor's
 * fluid) while the first one is still pumping.
 */
@GameTestHolder(BCLib.MODID)
@PrefixGameTestTemplate(false)
public final class TwoExtractorFluidGameTests {
    private static final int BUCKET = FluidType.BUCKET_VOLUME;
    private static final int Z = 3;
    private static final int MID = 7;
    private static final int LATE_START = 200;
    private static final int TOTAL = 4000;
    private static final int SINK_FULL_BY = 2100;
    private static final int LATE_TANK_EMPTY_BY = 2600;

    private TwoExtractorFluidGameTests() {}

    @GameTest(templateNamespace = BCLib.MODID, template = PipeGameTestSupport.LARGE_EMPTY_TEMPLATE, timeoutTicks = 4300)
    public static void lateExtractorIsNotBackFilled(GameTestHelper helper) {
        int lateX = 2 + MID;
        TileTank tankA = tank(helper, new BlockPos(0, 1, Z));
        TileTank tankB = tank(helper, new BlockPos(lateX + 1, 1, Z));
        tankA.tank.fill(new FluidStack(Fluids.WATER, 16 * BUCKET), FluidAction.EXECUTE);
        tankB.tank.fill(new FluidStack(Fluids.WATER, 16 * BUCKET), FluidAction.EXECUTE);
        TilePipeHolder woodA = PipeGameTestSupport.placePipe(helper, new BlockPos(1, 1, Z), BCTransportPipes.woodFluid);
        for (int i = 0; i < MID; i++) {
            PipeGameTestSupport.placePipe(helper, new BlockPos(2 + i, 1, Z), BCTransportPipes.stoneFluid);
        }
        TilePipeHolder woodB = PipeGameTestSupport.placePipe(helper, new BlockPos(lateX, 1, Z), BCTransportPipes.woodFluid);
        TileTank sink = tank(helper, new BlockPos(2 + MID / 2, 0, Z));

        // Pipe connections are registered on server ticks, so retry facing a few times.
        for (int t : new int[] {12, 14, 18, 24}) {
            final boolean last = t == 24;
            helper.runAfterDelay(t, () -> {
                face(helper, woodA, Direction.WEST, last);
                face(helper, woodB, Direction.EAST, last);
            });
        }
        // Drive both extractors every tick; the second one starts LATE_START ticks after the first.
        long power = BCTransportConfig.mjPerMillibucket * 100L;
        for (int t = 20; t <= TOTAL; t++) {
            final int tick = t;
            helper.runAfterDelay(t, () -> {
                ((PipeBehaviourWood) woodA.getPipe().getBehaviour()).receivePower(power, FluidAction.EXECUTE);
                if (tick >= 20 + LATE_START) {
                    ((PipeBehaviourWood) woodB.getPipe().getBehaviour()).receivePower(power, FluidAction.EXECUTE);
                }
            });
        }
        final int[] sinkFullAt = {-1};
        final int[] lateEmptyAt = {-1};
        for (int t = 30; t <= TOTAL; t += 10) {
            final int tick = t;
            helper.runAfterDelay(t, () -> {
                if (sinkFullAt[0] < 0 && sink.tank.getFluidAmount() >= 16 * BUCKET) sinkFullAt[0] = tick;
                if (lateEmptyAt[0] < 0 && tankB.tank.getFluidAmount() == 0) lateEmptyAt[0] = tick;
            });
        }
        helper.runAfterDelay(TOTAL + 5, () -> {
            if (sinkFullAt[0] < 0 || sinkFullAt[0] > SINK_FULL_BY) {
                helper.fail("shared sink filled at tick " + sinkFullAt[0] + " (limit " + SINK_FULL_BY
                    + "): the late extractor was locked out and back-filled");
                return;
            }
            if (lateEmptyAt[0] < 0 || lateEmptyAt[0] > LATE_TANK_EMPTY_BY) {
                helper.fail("late extractor's tank emptied at tick " + lateEmptyAt[0] + " (limit " + LATE_TANK_EMPTY_BY + ")");
                return;
            }
            helper.succeed();
        });
    }

    private static void face(GameTestHelper helper, TilePipeHolder wood, Direction dir, boolean last) {
        PipeBehaviourDirectional behaviour = (PipeBehaviourDirectional) wood.getPipe().getBehaviour();
        for (int i = 0; i < 6 && behaviour.getCurrentDir() != dir; i++) behaviour.advanceFacing();
        if (last && behaviour.getCurrentDir() != dir) helper.fail("extractor cannot face " + dir);
    }

    private static TileTank tank(GameTestHelper helper, BlockPos pos) {
        helper.setBlock(pos, BCFactoryBlocks.TANK_BLOCK.get().defaultBlockState());
        if (!(GameTestCompat.getBlockEntity(helper, pos) instanceof TileTank tile)) {
            helper.fail("missing live tank at " + pos);
            throw new IllegalStateException("missing tank");
        }
        return tile;
    }
}
