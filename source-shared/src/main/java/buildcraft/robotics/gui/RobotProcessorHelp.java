package buildcraft.robotics.gui;

import java.util.function.IntSupplier;

import buildcraft.lib.expression.api.IExpressionNode.INodeBoolean;
import buildcraft.lib.gui.BuildCraftGui;
import buildcraft.lib.gui.help.DummyHelpElement;
import buildcraft.lib.gui.help.ElementHelpInfo;
import buildcraft.lib.gui.pos.GuiRectangle;
import buildcraft.lib.gui.pos.IGuiArea;
import buildcraft.robotics.container.ContainerRobotProcessor;

/** Help-ledger regions for the shared 331x272 control-panel layout, independent of renderer/loader. */
final class RobotProcessorHelp {
    private static final String PREFIX = "gui.buildcraftrobotics.robot_processor.help.";
    private static final int CONTROLS = 0xFF_88_BB_CC;
    private static final int ROBOTS = 0xFF_70_A8_70;
    private static final int STORAGE = 0xFF_CC_BB_88;
    private static final int POWER = 0xFF_D0_70_70;

    private RobotProcessorHelp() { }

    /** Register once, after the superclass has created its map and editor help regions. */
    static void register(BuildCraftGui gui, ContainerRobotProcessor menu, INodeBoolean stationMode,
            INodeBoolean renaming, IntSupplier titleWidth) {
        INodeBoolean always = () -> true;
        INodeBoolean online = menu::processorOnline;
        INodeBoolean robots = () -> online.evaluate() && !stationMode.evaluate();
        INodeBoolean stations = () -> online.evaluate() && stationMode.evaluate();
        INodeBoolean robotSelected = () -> robots.evaluate() && menu.hasLinkedRobots();
        INodeBoolean stationSelected = () -> stations.evaluate() && menu.hasLinkedStations();
        INodeBoolean robotDetails = () -> robotSelected.evaluate() && !renaming.evaluate();
        INodeBoolean stationDetails = () -> stationSelected.evaluate() && !renaming.evaluate();

        // The disk slot and power gauge remain usable when the panel is offline.
        // Match the localized title actually drawn at x=157 - width/2, y=6.
        add(gui, IGuiArea.create(() -> 157 - titleWidth.getAsInt() / 2 - 2,
                () -> 4, () -> titleWidth.getAsInt() + 4, () -> 12), "setup", CONTROLS, always);
        add(gui, ContainerRobotProcessor.HDD_X - 1, ContainerRobotProcessor.HDD_Y - 1, 18, 18,
                "disk", STORAGE, always);
        add(gui, RobotProcessorPowerGauge.X - 1, RobotProcessorPowerGauge.Y - 1,
                RobotProcessorPowerGauge.WIDTH + 2, RobotProcessorPowerGauge.HEIGHT + 2,
                "power_buffer", POWER, always);
        add(gui, 213, 42, 106, 12, "power_rate", POWER, online);
        add(gui, 213, 42, 112, 12, "offline", POWER, () -> !online.evaluate());

        // Mutually exclusive entries keep the same hitbox but explain the current mode.
        add(gui, 8, 4, 16, 16, "mode_stations", CONTROLS, robots);
        add(gui, 8, 4, 16, 16, "mode_robots", CONTROLS, stations);
        add(gui, 26, 4, 16, 16, "rename_robot", CONTROLS, robots);
        add(gui, 26, 4, 16, 16, "rename_station", CONTROLS, stations);
        add(gui, 7, 21, 80, 108, "robot_list", ROBOTS, robots);
        add(gui, 7, 21, 80, 108, "station_list", ROBOTS, stations);
        add(gui, 87, 22, 6, 105, "status_colors", ROBOTS, online);
        add(gui, 93, 21, 7, 107, "list_scroll", CONTROLS, online);

        // Separate the two text rows from the adjustment buttons. The ledger
        // paints every active rectangle, so a parent rectangle would tint the buttons twice.
        add(gui, 213, 54, 105, 13, "queue_limit", CONTROLS, online);
        add(gui, 213, 92, 105, 13, "queue_limit", CONTROLS, online);
        add(gui, 218, 74, 16, 16, "queue_minus", CONTROLS, online);
        add(gui, 238, 74, 16, 16, "queue_plus", CONTROLS, online);
        add(gui, 213, 106, 105, 29, "scan", CONTROLS, online);
        add(gui, 214, 136, 16, 16, "recall", ROBOTS, robotSelected);
        add(gui, 214, 154, 16, 16, "unlink_robot", ROBOTS, robotSelected);
        add(gui, 214, 154, 16, 16, "unlink_station", ROBOTS, stationSelected);

        add(gui, 7, 132, 204, 54, "robot_list", ROBOTS,
                () -> robots.evaluate() && !robotSelected.evaluate() && !renaming.evaluate());
        add(gui, 7, 132, 204, 54, "station_list", ROBOTS,
                () -> stations.evaluate() && !stationSelected.evaluate() && !renaming.evaluate());
        // The inset detail frame is x=7..210, y=132..185. Keep the
        // preview, four text rows (y=134/144/154/164), and queue (y=176)
        // independent: no outline through a label or stacked translucent fills.
        add(gui, 7, 132, 36, 54, "robot_info", ROBOTS, robotDetails);
        add(gui, 44, 132, 167, 42, "robot_state", ROBOTS, robotDetails);
        add(gui, 44, 175, 167, 11, "queue", CONTROLS, robotDetails);
        add(gui, 7, 132, 204, 54, "station_info", ROBOTS, stationDetails);
        add(gui, 16, 153, 182, 16, "rename_editor", CONTROLS,
                () -> online.evaluate() && renaming.evaluate());

        add(gui, 173, 190, 61, 77, "cargo", STORAGE, robots);
        add(gui, 234, 190, 7, 76, "cargo_scroll", STORAGE, robots);
    }

    private static String descriptionSuffix(String key) {
        return switch (key) {
            case "cargo", "cargo_scroll", "queue", "queue_limit", "robot_list",
                    "station_list", "station_info", "status_colors", "unlink_robot", "unlink_station" -> ".ledger";
            default -> ".desc";
        };
    }

    private static void add(BuildCraftGui gui, int x, int y, int width, int height,
            String key, int colour, INodeBoolean visible) {
        add(gui, new GuiRectangle(x, y, width, height), key, colour, visible);
    }

    private static void add(BuildCraftGui gui, IGuiArea area, String key, int colour, INodeBoolean visible) {
        String base = PREFIX + key;
        gui.shownElements.add(new DummyHelpElement(area.offset(gui.rootElement),
                new ElementHelpInfo(base + ".title", colour, base + descriptionSuffix(key)), visible));
    }
}
