package buildcraft.lib.balance;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import buildcraft.api.v2.config.ConfigDefinition;
import buildcraft.api.v2.config.ConfigDefinition.*;
import buildcraft.lib.internal.config.ConfigurationRegistry;
import buildcraft.lib.platform.config.ConfigBinding;
import java.nio.file.Path;

/** Machine/robot balance uses the ordinary registry for editing and effective values,
 * with the separate INI files as its only persistent storage. */
public final class BalanceConfig {
    private static volatile boolean attempted;

    private BalanceConfig() {}

    public static void initialize() {
        if (attempted) return;
        synchronized (BalanceConfig.class) {
            if (attempted) return;
            BalanceIni ini = new BalanceIni(Path.of("config"));
            try {
                ConfigurationRegistry.INSTANCE.migrateRobotPanelDefault(ini.legacyRobotPanelEnabled());
                ini.load();
                report(ini);
                ConfigurationRegistry.INSTANCE.installBalanceStorage(new ConfigurationRegistry.BalanceStorage() {
                    @Override public Map<String, String> editorValues() { return ini.editorValues(); }
                    @Override public Optional<Map<String, String>> migrateWorld(Path legacyProperties) throws IOException {
                        if (!ini.migrateDedicatedWorld(legacyProperties)) return Optional.empty();
                        report(ini);
                        return Optional.of(ini.editorValues());
                    }
                    @Override public Map<Path, String> stageEditorChanges(Map<String, String> changes) throws IOException {
                        return ini.stageEditorChanges(changes);
                    }
                });
            } catch (IOException e) {
                throw new IllegalStateException("Unable to load BuildCraft balance INI files; repair the configuration before starting", e);
            }
            for (BalanceIni.FileKind kind : BalanceIni.FileKind.values()) {
                boolean machines = kind == BalanceIni.FileKind.MACHINES;
                String group = machines ? "Machines" : "Robots";
                String key = "config.buildcraft.balance." + (machines ? "machines" : "robots") + ".use_config";
                ConfigurationRegistry.INSTANCE.register(new ConfigDefinition(kind.switchId(), Section.BALANCE,
                    List.of(group, "General"), Scope.SERVER, Kind.BOOLEAN, "false", 0, 1, List.of(),
                    key + ".name", key + ".description", key + ".tooltip", "Use Custom Balance",
                    "Use the custom " + group.toLowerCase(java.util.Locale.ROOT) + " balance instead of built-in values.",
                    "Disabled: use built-in balance. Enabled: use the saved INI values. Existing values are retained when disabled.",
                    ApplyPolicy.WORLD_RESTART), null);
            }
            for (BalanceIni.Parameter p : BalanceIni.runtimeParameters()) {
                String id = id(p.section(), p.key());
                String object = p.section().substring(p.section().indexOf('.') + 1);
                String name = ConfigBinding.human(object.substring(object.lastIndexOf(':') + 1));
                List<String> category = List.of(p.file() == BalanceIni.FileKind.MACHINES ? "Machines" : "Robots", name);
                String label = label(p);
                String description = description(p);
                String key = "config.buildcraft.balance." + p.section().replace(':', '.') + "." + p.key();
                ConfigurationRegistry.INSTANCE.register(new ConfigDefinition(id, Section.BALANCE, category, Scope.SERVER,
                    p.integral() ? Kind.INTEGER : Kind.DECIMAL, p.defaultValue(), p.minimum(), p.maximum(), List.of(),
                    key + ".name", key + ".description", key + ".tooltip", label, description,
                    tooltip(p),
                    ApplyPolicy.WORLD_RESTART), null);
            }
            // Availability is a world rule, not a balance parameter. It uses standard Properties storage.
            String panelKey = "config.buildcraftrobotics.general.robotPanelEnabled";
            ConfigurationRegistry.INSTANCE.register(new ConfigDefinition(ConfigurationRegistry.ROBOT_PANEL_ENABLED,
                Section.WORLD, List.of("Operating Modes", "Robotics"), Scope.SERVER, Kind.BOOLEAN, "true", 0, 1, List.of(),
                panelKey + ".name", panelKey + ".description", panelKey + ".tooltip", "Robot Control Panel Enabled",
                "Allow Robot Control Panels to operate.",
                "When disabled, panels enter their ordinary non-operational state, as with missing power or disk. Stored data, disks and links are retained.",
                ApplyPolicy.WORLD_RESTART), null);
            ConfigurationRegistry.INSTANCE.refreshMachineBalance();
            attempted = true;
        }
    }

    private static void report(BalanceIni ini) {
        for (String warning : ini.warnings()) System.err.println("[BCCE/Balance] WARN " + warning);
    }

    private static String id(String section, String key) {
        return "buildcraft:balance/" + section.replace('.', '/').replace(':', '/') + "/" + key;
    }

    private static String label(BalanceIni.Parameter p) {
        return switch (p.key()) {
            case "energy_cost_multiplier" -> "Energy Cost Multiplier";
            case "energy_multiplier" -> "Block Breaking Energy Multiplier";
            case "work_speed_multiplier" -> "Work Speed Multiplier";
            case "movement_speed_multiplier" -> "Movement Speed Multiplier";
            case "energy_per_bucket_mj" -> "Base Pumping Energy Cost";
            case "tank_capacity_mb" -> "Internal Tank Capacity";
            case "max_distance_blocks" -> p.section().equals("machine.markers") ? "Marker Connection Range" : p.section().endsWith(":flood_gate") ? "Maximum Fill Range" : "Fluid Scan Range";
            case "consume_water_sources" -> "Consume Water Sources";
            case "frame_min_height" -> "Minimum Frame Height";
            case "max_tasks_per_tick" -> "Base Task Rate";
            case "power_divisor" -> "Extra Task Energy Divisor";
            case "max_frame_speed" -> "Drill Movement Speed Limit";
            case "max_mine_rate" -> "Block Mining Rate Limit";
            case "max_depth" -> "Maximum Mining Depth";
            default -> ConfigBinding.human(p.key());
        };
    }

    private static String description(BalanceIni.Parameter p) {
        return switch (p.key()) {
            case "energy_cost_multiplier" -> p.file() == BalanceIni.FileKind.ROBOTS ? "Scale energy spent by robot AI actions." : "Scale the energy required by this machine's operations.";
            case "energy_multiplier" -> "Scale base block-breaking energy costs.";
            case "work_speed_multiplier" -> "Scale quarry task and configured speed limits.";
            case "movement_speed_multiplier" -> "Scale robot travel speed.";
            case "energy_per_bucket_mj" -> "Set the pump's base energy cost per displayed volume.";
            case "tank_capacity_mb" -> "Set the maximum liquid volume stored in this machine.";
            case "max_distance_blocks" -> BalanceIni.parameterHelp(p);
            case "consume_water_sources" -> "0: preserve renewable water. 1: drain water normally.";
            case "frame_min_height" -> "Set the minimum height of a newly planned quarry frame.";
            case "max_tasks_per_tick" -> "Set the quarry's base task rate at full power.";
            case "power_divisor" -> "Control the extra energy penalty for successive tasks.";
            case "max_frame_speed" -> "Limit drill movement speed; 0 disables this cap.";
            case "max_mine_rate" -> "Limit block mining speed; 0 disables this cap.";
            case "max_depth" -> "Limit the vertical reach of mining machines.";
            default -> BalanceIni.parameterHelp(p);
        };
    }

    private static String tooltip(BalanceIni.Parameter p) {
        return switch (p.key()) {
            case "energy_cost_multiplier" -> p.file() == BalanceIni.FileKind.ROBOTS
                ? "Scales energy charged by the robot AI during work and travel.\n\n1 = normal cost; 2 = twice the cost; 0.5 = half. Does not change battery capacity or the laser recipe cost of the board."
                : "Scales this machine's applicable operation costs after base/API values.\n\n1 = normal cost; 2 = twice the cost; 0.5 = half. Available power can limit throughput. Mining costs may also include the global block breaking multiplier.";
            case "energy_multiplier" -> "Scales the shared block-breaking energy calculation used by mining machines. Applies before machine-specific cost modifiers.\n\n1 = normal cost; 2 = twice the base cost. The minimum is 1; this setting cannot make mining cheaper than the base calculation.";
            case "work_speed_multiplier" -> "Scales the quarry's base tasks per tick and positive drill/mining rate limits.\n\n1 = normal; 2 = twice the base limits. Actual throughput depends on power, tasks, and energy costs. The task loop always permits at least one attempt.";
            case "movement_speed_multiplier" -> "Scales the robot's configured travel speed and corresponding route energy estimates.\n\n1 = normal speed; 2 = twice the base speed; 0.5 = half. Does not directly speed up every work action.";
            case "energy_per_bucket_mj" -> "Base MJ cost of a pump extraction cycle (normally one bucket), before its energy cost multiplier. The editor converts the displayed unit; stored costs use MJ per bucket.";
            case "tank_capacity_mb" -> BalanceIni.parameterHelp(p);
            case "max_distance_blocks" -> p.section().equals("machine.markers")
                ? "Maximum connection distance between aligned markers along an axis. Existing structures are not resized by this setting."
                : BalanceIni.parameterHelp(p);
            case "consume_water_sources" -> "0: Preserve recognized renewable water sources while pumping.\n1: Drain water normally, including renewable sources.\n\nOther liquids are drained normally in either mode.";
            case "frame_min_height" -> "Minimum height of a newly planned quarry frame, measured in blocks. Does not resize frames already built.";
            case "max_tasks_per_tick" -> "Base task-processing limit at full power. Actual tasks per tick also depend on available energy and the work speed multiplier; the loop permits at least one attempt. Display units do not change tick scheduling.";
            case "power_divisor" -> "Controls extra energy charged for successive quarry tasks within the same tick.\n\n0: No extra-task energy penalty.\nHigher positive values reduce the additional penalty; smaller positive values increase it.";
            case "max_frame_speed" -> "Limits the quarry drill's travel distance per unit of time. A positive limit is scaled by the work speed multiplier.\n\n0: No explicit movement-rate cap. Available power and other limits still apply.";
            case "max_mine_rate" -> "Limits block-breaking progress per unit of time. A positive limit is scaled by the work speed multiplier.\n\n0: No explicit mining-rate cap. Available power and other limits still apply.";
            case "max_depth" -> "Maximum vertical mining depth below the starting area or machine, in blocks. The world's build-height limits still apply.";
            default -> p.key().endsWith("_capacity_mb") || p.key().endsWith("_capacity_mj")
                ? description(p) + "\n\nEmpty the storage before reducing capacity; excess contents may be lost." : description(p);
        };
    }

    public static double machine(String id, String key, double builtInValue) {
        initialize();
        return ConfigurationRegistry.INSTANCE.machineBalance(id, key, builtInValue);
    }

    public static int machineInt(String id, String key, int builtInValue) {
        return (int) machine(id, key, builtInValue);
    }

    /** Balance files use human-scale MJ; machine code works in integer micro-MJ. */
    public static long machineMj(String id, String key, double builtInMj) {
        return Math.round(machine(id, key, builtInMj) * 1_000_000.0);
    }

    /** Keep a zero-cost / no-recipe sentinel unchanged, and never round a paid operation to zero. */
    public static long scaleEnergy(String id, String key, long baseMicroMj) {
        if (baseMicroMj <= 0) return baseMicroMj;
        double multiplier = machine(id, key, 1.0);
        return multiplier == 1.0 ? baseMicroMj : Math.max(1L, Math.round(baseMicroMj * multiplier));
    }

    /** Historical linear output ramp, with configurable saturation threshold and overflow protection. */
    public static long rampedPower(long max, long stored, long capacity, double fullFraction) {
        if (max <= 0) return 0;
        long denominator = Math.max(1L, (long) (capacity * fullFraction));
        if (stored >= denominator || max >= denominator - stored) return max;
        long numerator = stored + max;
        return max <= Long.MAX_VALUE / numerator ? max * numerator / denominator
            : (long) (max * (numerator / (double) denominator));
    }

    /** Optional per-tick limit; zero preserves the historical uncapped behaviour. */
    public static long limitWorkPower(String id, long requested) {
        long limit = machineMj(id, "max_work_mj_per_tick", 0);
        return Math.max(0L, limit == 0 ? requested : Math.min(requested, limit));
    }

    /** Convert original BCCE board ids without a per-tick registry lookup. */
    private static final java.util.concurrent.ConcurrentMap<String, String> BOARD_KEYS = new java.util.concurrent.ConcurrentHashMap<>();
    public static String boardKey(String legacyId) {
        return legacyId == null ? "empty" : BOARD_KEYS.computeIfAbsent(legacyId, BalanceConfig::normalizeBoardKey);
    }
    private static String normalizeBoardKey(String legacyId) {
        if (legacyId == null) return "empty";
        int colon = legacyId.lastIndexOf(':');
        // Do not accidentally apply a built-in robot's balance to another addon's board.
        if (colon >= 0 && !legacyId.substring(0, colon).equals("buildcraft")) return legacyId;
        String raw = legacyId.substring(colon + 1);
        if (raw.startsWith("boardRobot")) raw = raw.substring("boardRobot".length());
        StringBuilder key = new StringBuilder();
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (Character.isUpperCase(c) && i > 0 && Character.isLowerCase(raw.charAt(i - 1))) key.append('_');
            key.append(Character.toLowerCase(c));
        }
        return key.toString();
    }

    public static double robot(String boardId, String key, double builtInValue) {
        initialize();
        return ConfigurationRegistry.INSTANCE.robotBalance(boardKey(boardId), key, builtInValue);
    }
    public static int robotInt(String section, String key, int fallback) {
        return (int) Math.round(robot(section, key, fallback));
    }

    /** Internal robotics charge unit is one hundredth of an MJ. Never change the save format. */
    public static int robotCost(String key, int defaultUnits) {
        return (int) Math.round(robot("actions", key, defaultUnits / 100.0) * 100.0);
    }

    public static int scaledRobotCost(String board, int cost) {
        if (cost <= 0) return 0;
        return (int) Math.max(1L, Math.min(Integer.MAX_VALUE, Math.round(cost * robot(board, "energy_cost_multiplier", 1.0))));
    }

    public static int robotCapacity() { return robotInt("general", "battery_capacity_mj", 1000) * 100; }
    public static int robotSafetyEnergy() { return (int) Math.round(robotCapacity() * robot("general", "recharge_reserve_fraction", 0.2)); }
    public static int robotRechargeMargin(int capacity) { return Math.min(capacity / 20, robotInt("general", "recharge_completion_margin_mj", 5) * 100); }
    public static long robotChargeRate() { return Math.round(robot("general", "max_charge_mj_per_tick", 20.0) * 1_000_000.0); }
    public static double robotRangeSquared(String section, String key, double fallback) { double range = robot(section, key, fallback); return range * range; }
    public static int robotPlacementCost(double distance) {
        return (int) Math.min(Integer.MAX_VALUE, Math.max(Math.round(robot("builder", "placement_min_mj", .08) * 100),
            Math.ceil(distance * (robot("builder", "placement_mj_per_block", .1) * 100))));
    }
    public static int robotExcavationCost(double distance, long breakMj) {
        long extra = Math.min(Math.round(robot("builder", "breaking_max_extra_mj", 100) * 100),
            Math.round(breakMj * robot("builder", "breaking_energy_multiplier", 1)));
        return (int) Math.min(Integer.MAX_VALUE, Math.max(Math.round(robot("builder", "breaking_min_mj", .16) * 100),
            robotPlacementCost(distance) + extra));
    }
    public static double robotMovementSpeed(String board) {
        return robot("general", "movement_blocks_per_tick", .15) * robot(board, "movement_speed_multiplier", 1);
    }
    public static int robotMovementCost(String board) { return scaledRobotCost(board, robotCost("movement_mj_per_tick", 3)); }
    public static int robotBreakCost(String board) { return scaledRobotCost(board, robotCost("break_block_mj_per_tick", 8)); }
    public static int robotReturnReserve() { return robotInt("general", "return_reserve_mj", 20) * 100; }
    public static boolean robotPanelEnabled() { return ConfigurationRegistry.INSTANCE.robotPanelEnabled(); }
}
