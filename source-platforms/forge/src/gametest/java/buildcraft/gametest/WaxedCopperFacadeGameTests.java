package buildcraft.gametest;

import buildcraft.silicon.plug.FacadeBlockStateInfo;
import buildcraft.silicon.plug.FacadeStateManager;
import buildcraft.lib.BCLib;
import net.minecraft.gametest.framework.GameTest;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/** The legacy vanilla copper variants must retain the same facade material contract. */
@GameTestHolder(BCLib.MODID)
@PrefixGameTestTemplate(false)
public final class WaxedCopperFacadeGameTests {
    private static final Block[] ALLOWED = {
        Blocks.WAXED_COPPER_BLOCK,
        Blocks.WAXED_EXPOSED_COPPER,
        Blocks.WAXED_WEATHERED_COPPER,
        Blocks.WAXED_OXIDIZED_COPPER,
        Blocks.WAXED_CUT_COPPER,
        Blocks.WAXED_EXPOSED_CUT_COPPER,
        Blocks.WAXED_WEATHERED_CUT_COPPER,
        Blocks.WAXED_OXIDIZED_CUT_COPPER,
        Blocks.COPPER_BLOCK
    };

    private static final Block[] REJECTED = {
        Blocks.WAXED_CUT_COPPER_STAIRS,
        Blocks.WAXED_CUT_COPPER_SLAB
    };

    private WaxedCopperFacadeGameTests() {}

    @GameTest(templateNamespace = BCLib.MODID, template = "empty3x3x3", timeoutTicks = 20)
    public static void waxedCopperBlocksAreValidFacades(GameTestHelper helper) {
        if (FacadeStateManager.getIndexedStates().isEmpty()) {
            FacadeStateManager.init();
        }
        if (FacadeStateManager.getIndexedStates().isEmpty()) {
            helper.fail("facade index was not initialized");
            return;
        }

        for (Block block : ALLOWED) {
            FacadeBlockStateInfo info = FacadeStateManager.getInfoForBlock(block);
            if (info == null) {
                helper.fail("expected a facade for " + block + " but it was not indexed");
                return;
            }
            if (!info.isVisible) {
                helper.fail("facade for " + block + " was indexed but not visible");
                return;
            }
            ItemStack required = info.requiredStack;
            if (required == null || required.isEmpty() || required.getItem() != block.asItem()) {
                helper.fail("facade for " + block + " did not require that block's item");
                return;
            }
        }

        for (Block block : REJECTED) {
            if (FacadeStateManager.getInfoForBlock(block) != null) {
                helper.fail("did not expect a facade for " + block);
                return;
            }
        }

        helper.succeed();
    }
}
