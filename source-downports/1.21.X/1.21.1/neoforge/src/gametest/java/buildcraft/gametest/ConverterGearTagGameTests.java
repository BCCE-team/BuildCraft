package buildcraft.gametest;

import buildcraft.api.v2.energy.MjAmount;
import buildcraft.core.BCCoreBlocks;
import buildcraft.core.BCCoreItems;
import buildcraft.lib.internal.enums.EnumEngineType;
import buildcraft.energy.BCEnergyBlocks;
import buildcraft.energy.tile.TileDynamoMJ;
import buildcraft.energy.tile.TileEngineFE;
import buildcraft.lib.BCLib;
import buildcraft.lib.internal.properties.BuildCraftProperties;
import java.util.function.LongSupplier;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(BCLib.MODID)
@PrefixGameTestTemplate(false)
public final class ConverterGearTagGameTests {
    private ConverterGearTagGameTests() {}

    @GameTest(templateNamespace = BCLib.MODID, template = PipeGameTestSupport.LARGE_EMPTY_TEMPLATE, timeoutTicks = 100)
    public static void taggedConverterGearsInstallAndProvideRatedOutput(GameTestHelper helper) {
        BlockPos fePos = new BlockPos(2, 1, 2);
        BlockPos mjPos = new BlockPos(4, 1, 2);
        helper.setBlock(fePos, BCCoreBlocks.ENGINE_BC8.get().defaultBlockState()
            .setValue(BuildCraftProperties.ENGINE_TYPE, EnumEngineType.FE));
        helper.setBlock(mjPos, BCEnergyBlocks.DYNAMO_MJ.get().defaultBlockState());
        var engine = (TileEngineFE) GameTestCompat.getBlockEntity(helper, fePos);
        var dynamo = (TileDynamoMJ) GameTestCompat.getBlockEntity(helper, mjPos);
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        checkMenu(helper, player, engine.createMenu(1, player.getInventory(), player), engine::getMjPerTick);
        checkMenu(helper, player, dynamo.createMenu(2, player.getInventory(), player), dynamo::getMjPerTick);
        helper.succeed();
    }

    private static void checkMenu(GameTestHelper helper, Player player, AbstractContainerMenu menu, LongSupplier rate) {
        // Test-only datapack stand-ins, not added to tags in the released mod.
        var commonIron = new ItemStack(Items.IRON_NUGGET, 4);
        var legacyGold = new ItemStack(Items.GOLD_NUGGET, 4);
        var untagged = new ItemStack(Items.IRON_INGOT);
        int slot = menu.slots.size() - 4;
        helper.assertTrue(rate.getAsLong() == 4L * MjAmount.MICRO_MJ_PER_MJ, "wrong base rate");
        helper.assertTrue(!menu.getSlot(slot).mayPlace(untagged), "untagged item was accepted");
        put(helper, player, menu, slot, commonIron);
        helper.assertTrue(rate.getAsLong() == 6L * MjAmount.MICRO_MJ_PER_MJ, "common iron gear lost its +2 bonus");
        put(helper, player, menu, slot + 1, legacyGold);
        helper.assertTrue(rate.getAsLong() == 9L * MjAmount.MICRO_MJ_PER_MJ, "legacy gold gear lost its +3 bonus");
        put(helper, player, menu, slot + 2, new ItemStack(BCCoreItems.GEAR_GOLD.get(), 4));
        helper.assertTrue(rate.getAsLong() == 12L * MjAmount.MICRO_MJ_PER_MJ, "native gold gear lost its +3 bonus");
    }

    private static void put(GameTestHelper helper, Player player, AbstractContainerMenu menu, int slot, ItemStack stack) {
        var item = stack.getItem();
        menu.setCarried(stack);
        menu.clicked(slot, 0, ClickType.PICKUP, player);
        helper.assertTrue(menu.getSlot(slot).getItem().is(item) && menu.getSlot(slot).getItem().getCount() == 1
            && menu.getCarried().getCount() == 3, "menu failed to install exactly one gear");
    }
}
