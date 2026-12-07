package buildcraft.gametest;

import buildcraft.lib.BCLib;
import buildcraft.silicon.plug.FacadeBlockStateInfo;
import buildcraft.silicon.plug.FacadeStateManager;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
//? if >=1.21.11 {
import net.minecraft.resources.Identifier;
//? } else {
import net.minecraft.resources.ResourceLocation;
//? }
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Full-cube waxed copper blocks should be usable as facades. The {@code waxed_}
 * prefix blacklist used to reject them even though the unwaxed copies are valid.
 * Non-cube waxed blocks such as lightning rods and copper grates stay rejected.
 */
@GameTestHolder(BCLib.MODID)
@PrefixGameTestTemplate(false)
public final class WaxedCopperFacadeGameTests {
    private static final String EMPTY_TEMPLATE = "empty3x3x3";

    private static final String[] ALLOWED_IDS = {
        "minecraft:waxed_copper_block",
        "minecraft:waxed_exposed_copper",
        "minecraft:waxed_weathered_copper",
        "minecraft:waxed_oxidized_copper",
        "minecraft:waxed_cut_copper",
        "minecraft:waxed_exposed_cut_copper",
        "minecraft:waxed_weathered_cut_copper",
        "minecraft:waxed_oxidized_cut_copper",
        "minecraft:waxed_chiseled_copper",
        "minecraft:waxed_exposed_chiseled_copper",
        "minecraft:waxed_weathered_chiseled_copper",
        "minecraft:waxed_oxidized_chiseled_copper",
        "minecraft:waxed_copper_bulb",
        "minecraft:waxed_exposed_copper_bulb",
        "minecraft:waxed_weathered_copper_bulb",
        "minecraft:waxed_oxidized_copper_bulb",
        "minecraft:copper_block"
    };

    private static final String[] REJECTED_IDS = {
        "minecraft:waxed_lightning_rod",
        "minecraft:waxed_copper_grate"
    };

    private WaxedCopperFacadeGameTests() {}

    @GameTest(templateNamespace = BCLib.MODID, template = EMPTY_TEMPLATE, timeoutTicks = 20)
    public static void waxedCopperBlocksAreValidFacades(GameTestHelper helper) {
        FacadeStateManager.init();
//? if mc_26_x {
        if (!FacadeStateManager.isInitialized()) {
            helper.fail("facade index was not initialized");
            return;
        }
//? }

        for (String id : ALLOWED_IDS) {
            Block block = block(id);
            if (block == null) {
                helper.fail("missing block " + id);
                return;
            }
            FacadeBlockStateInfo info = FacadeStateManager.getInfoForBlock(block);
            if (info == null) {
                helper.fail("expected a facade for " + id + " but it was not indexed");
                return;
            }
            if (!info.isVisible) {
                helper.fail("facade for " + id + " was indexed but not visible");
                return;
            }
            ItemStack required = info.requiredStack;
            if (required == null || required.isEmpty() || required.getItem() != block.asItem()) {
                helper.fail("facade for " + id + " did not require that block's item");
                return;
            }
        }

        for (String id : REJECTED_IDS) {
            Block block = block(id);
            if (block == null) {
                helper.fail("missing block " + id);
                return;
            }
            if (FacadeStateManager.getInfoForBlock(block) != null) {
                helper.fail("did not expect a facade for " + id);
                return;
            }
        }

        helper.succeed();
    }

    private static Block block(String id) {
//? if >=1.21.11 {
        return BuiltInRegistries.BLOCK.get(Identifier.parse(id))
            .map(net.minecraft.core.Holder.Reference::value).orElse(null);
//? } else {
        ResourceLocation key = ResourceLocation.tryParse(id);
        if (key == null) {
            return null;
        }
        Block block = BuiltInRegistries.BLOCK.get(key);
        return block == Blocks.AIR ? null : block;
//? }
    }
}
