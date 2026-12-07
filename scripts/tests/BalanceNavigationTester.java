package buildcraft.lib.client.config;

import buildcraft.api.v2.config.ConfigDefinition;
import buildcraft.api.v2.config.ConfigDefinition.Section;
import buildcraft.api.v2.config.ConfigDefinition.Scope;
import buildcraft.lib.balance.BalanceConfig;
import buildcraft.lib.internal.config.ConfigurationRegistry;

import java.util.*;

/** Test the editor's actual navigation policy using the generated balance schema. */
public final class BalanceNavigationTester {
    private static final String MACHINE = ConfigurationRegistry.MACHINE_BALANCE_SWITCH;
    private static final String ROBOT = ConfigurationRegistry.ROBOT_BALANCE_SWITCH;
    private static final List<String> MACHINES = List.of("Machines"), ROBOTS = List.of("Robots");
    private static final List<String> MACHINE_GENERAL = List.of("Machines", "General"), ROBOT_GENERAL = List.of("Robots", "General");

    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
    private static void eq(Object actual, Object expected) { check(Objects.equals(actual, expected), actual + " != " + expected); }

    private static List<List<String>> paths(Map<String, ConfigDefinition> definitions, Map<String, String> edited) {
        return ConfigurationTree.visible(definitions.values().stream()
            .filter(d -> ConfigurationBalanceNavigation.editable(d, edited)).map(ConfigDefinition::category).toList(),
            Set.of(MACHINES, ROBOTS)).stream().map(ConfigurationTree.Node::path).toList();
    }

    private static String locked(List<String> selected, String query, Map<String, ConfigDefinition> definitions, Map<String, String> edited) {
        return ConfigurationBalanceNavigation.lockedSwitch(false, Section.BALANCE, true, selected, query, definitions, edited);
    }

    public static void main(String[] args) {
        BalanceConfig.initialize();
        var registry = ConfigurationRegistry.INSTANCE;
        Map<String, ConfigDefinition> definitions = new LinkedHashMap<>();
        for (var definition : registry.definitions()) {
            if (definition.editorSection() == Section.BALANCE && !definition.isAddon()) definitions.put(definition.id(), definition);
        }
        var saved = registry.snapshot(Scope.SERVER).values();
        var edited = new HashMap<>(saved);
        eq(definitions.get(MACHINE).category(), MACHINE_GENERAL);
        eq(definitions.get(ROBOT).category(), ROBOT_GENERAL);
        eq(edited.get(MACHINE), "false"); eq(edited.get(ROBOT), "false");
        eq(paths(definitions, edited), List.of(MACHINES, MACHINE_GENERAL, ROBOTS, ROBOT_GENERAL));
        eq(locked(null, "", definitions, edited), null); // The Balance tab itself never shows the button.
        eq(locked(MACHINES, "", definitions, edited), null);
        eq(locked(ROBOTS, "", definitions, edited), null);
        eq(locked(MACHINE_GENERAL, "", definitions, edited), MACHINE);
        eq(locked(ROBOT_GENERAL, "", definitions, edited), ROBOT);
        eq(locked(MACHINE_GENERAL, "fuel", definitions, edited), null);
        eq(ConfigurationBalanceNavigation.lockedSwitch(true, Section.BALANCE, true, MACHINE_GENERAL, "", definitions, edited), null);
        eq(ConfigurationBalanceNavigation.lockedSwitch(false, Section.WORLD, true, MACHINE_GENERAL, "", definitions, edited), null);
        eq(ConfigurationBalanceNavigation.lockedSwitch(false, Section.BALANCE, false, MACHINE_GENERAL, "", definitions, edited), null);
        for (var definition : definitions.values()) {
            check(!ConfigurationBalanceNavigation.shownSetting(definition, edited, true), "Disabled balance leaked into global search");
        }
        edited.put(MACHINE, "true");
        var machinePaths = paths(definitions, edited);
        check(machinePaths.size() > 4, "Machine categories were not revealed");
        eq(machinePaths.get(1), MACHINE_GENERAL);
        eq(machinePaths.subList(machinePaths.indexOf(ROBOTS), machinePaths.size()), List.of(ROBOTS, ROBOT_GENERAL));
        eq(locked(MACHINE_GENERAL, "", definitions, edited), null);
        eq(locked(ROBOT_GENERAL, "", definitions, edited), ROBOT);
        check(ConfigurationBalanceNavigation.shownSetting(definitions.get(MACHINE), edited, false), "Machine toggle disappeared after enabling");
        check(!ConfigurationBalanceNavigation.shownSetting(definitions.get(ROBOT), edited, true), "Robot toggle leaked into search");
        edited.put(ROBOT, "true");
        var both = paths(definitions, edited);
        check(both.size() > machinePaths.size(), "Robot categories were not revealed");
        eq(both.get(both.indexOf(ROBOTS) + 1), ROBOT_GENERAL);
        check(ConfigurationBalanceNavigation.shownSetting(definitions.get(ROBOT), edited, false), "Robot toggle disappeared after enabling");
        edited.put(MACHINE, "false");
        var robotPaths = paths(definitions, edited);
        eq(robotPaths.subList(0, robotPaths.indexOf(ROBOTS)), List.of(MACHINES, MACHINE_GENERAL));
        eq(locked(MACHINE_GENERAL, "", definitions, edited), MACHINE);
        eq(locked(ROBOT_GENERAL, "", definitions, edited), null);
        edited.put(ROBOT, "false");
        eq(paths(definitions, edited), List.of(MACHINES, MACHINE_GENERAL, ROBOTS, ROBOT_GENERAL));
        eq(edited, saved); // UI staging did not discard or rewrite numeric values.
        System.out.println("Independent balance General navigation passed");
    }
}
