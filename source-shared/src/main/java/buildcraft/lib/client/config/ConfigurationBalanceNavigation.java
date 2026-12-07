package buildcraft.lib.client.config;

import buildcraft.api.v2.config.ConfigDefinition;
import buildcraft.api.v2.config.ConfigDefinition.Section;
import buildcraft.lib.internal.config.ConfigurationRegistry;

import java.util.List;
import java.util.Map;

/** Navigation follows staged switches, not the effective (restart-bound) gameplay snapshot. */
final class ConfigurationBalanceNavigation {
    private static final List<String> SWITCHES = List.of(ConfigurationRegistry.MACHINE_BALANCE_SWITCH,
        ConfigurationRegistry.ROBOT_BALANCE_SWITCH);

    static boolean isSwitch(String id) { return SWITCHES.contains(id); }

    static boolean enabled(String id, Map<String, String> edited) {
        return Boolean.parseBoolean(edited.get(id));
    }

    static boolean editable(ConfigDefinition definition, Map<String, String> edited) {
        String owner = ConfigurationRegistry.balanceSwitch(definition.id());
        return owner == null || enabled(owner, edited);
    }

    static boolean shownSetting(ConfigDefinition definition, Map<String, String> edited, boolean searching) {
        // A disabled switch can only be enabled by opening its General category.
        return editable(definition, edited) && (!searching || !isSwitch(definition.id()) || enabled(definition.id(), edited));
    }

    static String lockedSwitch(boolean addonsView, Section section, boolean allowed, List<String> category,
                               String query, Map<String, ConfigDefinition> definitions, Map<String, String> edited) {
        if (addonsView || section != Section.BALANCE || !allowed || category == null || !query.isBlank()) return null;
        for (String id : SWITCHES) {
            ConfigDefinition definition = definitions.get(id);
            if (definition != null && definition.editorSection() == section && !definition.isAddon()
                && definition.category().equals(category) && !enabled(id, edited)) return id;
        }
        return null;
    }
}
