package buildcraft.lib.internal.debug;

import java.util.function.Predicate;

/** Checks requested development fixtures against the loader's actual mod list. */
public final class DevRuntimeChecks {
    private DevRuntimeChecks() {}

    public static void verifyClassicPipes(Predicate<String> isLoaded) {
        if (!Boolean.getBoolean("buildcraft.dev.requireClassicPipes")) return;
        if (!isLoaded.test("classicpipes")) {
            throw new IllegalStateException("Classic Pipes was requested for this development run, but classicpipes is missing from the loader's mod list. Check the Gradle runtime classpath and refresh the IDE project.");
        }
        BCLog.logger.info("Classic Pipes dev runtime: classicpipes loaded");
    }
}
