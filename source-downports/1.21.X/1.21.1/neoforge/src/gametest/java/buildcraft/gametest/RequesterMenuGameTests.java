package buildcraft.gametest;

import buildcraft.lib.BCLib;
import buildcraft.robotics.BCRoboticsBlocks;
import buildcraft.robotics.container.ContainerRequester;
import buildcraft.robotics.tile.TileRequester;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(BCLib.MODID)
@PrefixGameTestTemplate(false)
public final class RequesterMenuGameTests {
    private RequesterMenuGameTests() {}

    @GameTest(templateNamespace = BCLib.MODID, template = PipeGameTestSupport.LARGE_EMPTY_TEMPLATE, timeoutTicks = 100)
    public static void requesterGhostSlotClickPersistsTemplate(GameTestHelper helper) {
        BlockPos pos = new BlockPos(2, 1, 2);
        helper.setBlock(pos, BCRoboticsBlocks.REQUESTER.get().defaultBlockState());
        TileRequester tile = (TileRequester) GameTestCompat.getBlockEntity(helper, pos);
        var player = helper.makeMockPlayer(GameType.SURVIVAL);
        var access = ContainerLevelAccess.create(helper.getLevel(), helper.absolutePos(pos));
        var menu = new ContainerRequester(1, player.getInventory(), tile, access);

        for (int button : new int[] {0, 1}) {
            var sample = new ItemStack(Items.STONE, 16 + button);
            menu.getSlot(0).getItem(); // Vanilla snapshots every slot before applying a click.
            menu.setCarried(sample);
            menu.clicked(0, button, ClickType.PICKUP, player);
            helper.assertTrue(ItemStack.matches(sample, menu.getSlot(0).getItem()),
                "click did not leave its phantom in the visible slot");
            helper.assertTrue(ItemStack.matches(sample, tile.getRequestTemplate(0)),
                "click did not persist its phantom in the block");
            helper.assertTrue(ItemStack.matches(sample, menu.getCarried()) && tile.inv.getStackInSlot(0).isEmpty(),
                "phantom click consumed or deposited real items");
        }

        menu.setCarried(ItemStack.EMPTY);
        menu.getSlot(0).getItem();
        menu.clicked(0, 0, ClickType.PICKUP, player);
        helper.assertTrue(menu.getSlot(0).getItem().isEmpty() && tile.getRequestTemplate(0).isEmpty(),
            "empty-hand click did not clear the phantom");
        helper.succeed();
    }
}
