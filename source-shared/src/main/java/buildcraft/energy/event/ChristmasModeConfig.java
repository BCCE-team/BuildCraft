package buildcraft.energy.event;

import buildcraft.api.v2.config.ConfigDefinition;
import buildcraft.api.v2.config.ConfigDefinition.ApplyPolicy;
import buildcraft.api.v2.config.ConfigDefinition.Kind;
import buildcraft.api.v2.config.ConfigDefinition.Scope;
import buildcraft.api.v2.config.ConfigDefinition.Section;
import buildcraft.lib.internal.config.ConfigurationRegistry;

import java.util.List;
import java.util.function.Supplier;

/** BCCE's own config uses stable choice IDs, not Java enum names or loader-specific settings. */
public final class ChristmasModeConfig {
    public static final String ID = "buildcraftenergy:events/christmas_chocolate";
    private static final String KEY = "config.buildcraftenergy.events.christmas_chocolate";
    private static Supplier<String> configuredMode;

    private ChristmasModeConfig() { }

    public static void register() {
        configuredMode = ConfigurationRegistry.INSTANCE.register(new ConfigDefinition(
            ID, Section.WORLD, List.of("Gameplay Rules", "Fluids"), Scope.SERVER, Kind.ENUM,
            ChristmasMode.SEASONAL.id(), 0, 0, ChristmasMode.ids(),
            KEY + ".name", KEY + ".description", KEY + ".tooltip",
            "Christmas Chocolate", "Choose when the Christmas chocolate event is active.",
            "24_dec-7_jan: 24 December through 7 January, inclusive. "
                + "Disabled turns the event off; always keeps it active. "
                + "Restart the game or dedicated server after changing this setting.",
            ApplyPolicy.RESTART), null);
        refresh();
    }

    /** The first dedicated world can supply restart-bound values; later edits require a reboot. */
    public static void refresh() {
        ChristmasMode.apply(configuredMode.get());
    }
}
