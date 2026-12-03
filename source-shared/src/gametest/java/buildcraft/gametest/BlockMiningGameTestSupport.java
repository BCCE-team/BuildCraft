package buildcraft.gametest;

import buildcraft.builders.BCBuildersBlocks;
import buildcraft.core.BCCoreBlocks;
import buildcraft.energy.BCEnergyBlocks;
import buildcraft.factory.BCFactoryBlocks;
import buildcraft.factory.block.BlockWaterGel;
import buildcraft.robotics.BCRoboticsBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/** Exercise the real registered block states after registry and tag initialization. */
public final class BlockMiningGameTestSupport {
    private BlockMiningGameTestSupport() {}

    public static void verify(GameTestHelper helper) {
        ItemStack pickaxe = new ItemStack(Items.WOODEN_PICKAXE);
        for (Block block : new Block[] {BCCoreBlocks.ENGINE_BC8.get(), BCRoboticsBlocks.ROBOT_PROCESSOR.get(),
                BCEnergyBlocks.DYNAMO_MJ.get(), BCBuildersBlocks.CONSTRUCTION_MARKER.get()}) {
            BlockState state = block.defaultBlockState();
            if (!state.is(BlockTags.MINEABLE_WITH_PICKAXE) || !pickaxe.isCorrectToolForDrops(state)) {
                helper.fail("Wooden pickaxe must be effective and correct for " + block);
                return;
            }
        }
        for (BlockState state : BCCoreBlocks.ENGINE_BC8.get().getStateDefinition().getPossibleStates()) {
            if (state.getDestroySpeed(helper.getLevel(), BlockPos.ZERO) != 5.0F) {
                helper.fail("Engine hardness must be 5 for every variant and facing");
                return;
            }
        }
        BlockState gel = BCFactoryBlocks.WATER_GEL.get().defaultBlockState();
        for (BlockWaterGel.GelStage stage : BlockWaterGel.GelStage.values()) {
            float expected = switch (stage) {
                case SPREAD_0, SPREAD_1, SPREAD_2, SPREAD_3 -> 3.0F;
                case GELLING_0, GELLING_1 -> 0.6F;
                case GEL -> 0.1F;
            };
            float actual = gel.setValue(BlockWaterGel.PROP_STAGE, stage).getDestroySpeed(helper.getLevel(), BlockPos.ZERO);
            if (actual != expected) {
                helper.fail("Water Gel hardness for " + stage + ": expected " + expected + ", got " + actual);
                return;
            }
        }
        helper.succeed();
    }
}
