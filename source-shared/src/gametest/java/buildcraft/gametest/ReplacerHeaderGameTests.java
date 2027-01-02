package buildcraft.gametest;

import net.minecraft.gametest.framework.GameTestHelper;

public final class ReplacerHeaderGameTests {
    private ReplacerHeaderGameTests() {}

    public static void replacerEditsNamedPipeBlueprint(GameTestHelper helper) throws Exception {
        ReplacerHeaderScenarios.replacerEditsNamedPipeBlueprint(helper);
    }

    public static void replacerRecoversPreviouslyBrokenPipeBlueprint(GameTestHelper helper) throws Exception {
        ReplacerHeaderScenarios.replacerRecoversPreviouslyBrokenPipeBlueprint(helper);
    }
}
