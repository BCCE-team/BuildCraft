package buildcraft.gametest;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;
public final class FabricLegacySmokeTests implements FabricGameTest {
    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    public void tankRegistrationAndPlacement(GameTestHelper helper) {
        var tank = BuiltInRegistries.BLOCK.get(new ResourceLocation("buildcraftfactory", "tank"));
        if (tank == Blocks.AIR) throw new AssertionError("BuildCraft tank not registered");
        helper.setBlock(new BlockPos(0, 1, 0), tank);
        helper.succeed();
    }
}
