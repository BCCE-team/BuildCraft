package buildcraft.gametest;

import buildcraft.lib.BCLib;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(BCLib.MODID)
@PrefixGameTestTemplate(false)
public final class ReplacerHeaderGameTests {
    private ReplacerHeaderGameTests() {}

    @GameTest(templateNamespace = BCLib.MODID, template = "empty7x3x7", timeoutTicks = 40)
    public static void replacerEditsNamedPipeBlueprint(GameTestHelper helper) throws Exception {
        ReplacerHeaderScenarios.replacerEditsNamedPipeBlueprint(helper);
    }

    @GameTest(templateNamespace = BCLib.MODID, template = "empty7x3x7", timeoutTicks = 40)
    public static void replacerRecoversPreviouslyBrokenPipeBlueprint(GameTestHelper helper) throws Exception {
        ReplacerHeaderScenarios.replacerRecoversPreviouslyBrokenPipeBlueprint(helper);
    }
}
