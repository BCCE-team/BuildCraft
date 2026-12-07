package buildcraft.lib.balance;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;

/** Pure-Java, server-authoritative balance INI store. No Minecraft or loader classes here. */
public final class BalanceIni {
    public enum FileKind {
        MACHINES("bcce-machine-balance.ini", "buildcraft-machines.ini", "machine"),
        ROBOTS("bcce-robotics-balance.ini", "buildcraft-robots.ini", "robot");
        public final String name;
        private final String legacyName;
        private final String scope;
        FileKind(String name, String legacyName, String scope) { this.name = name; this.legacyName = legacyName; this.scope = scope; }
        public String switchId() { return "buildcraft:balance/" + scope + "/use_config"; }
    }
    public record Parameter(FileKind file, String section, String key, String defaultValue,
                            double minimum, double maximum, boolean integral) {
        public String path() { return section + "." + key; }
        public String id() { return "buildcraft:balance/" + section.replace('.', '/').replace(':', '/') + "/" + key; }
        public double numeric(String raw) { return Double.parseDouble(raw); }
        public String format(double value) { return integral ? Long.toString((long) value) : Double.toString(value); }
        public String validate(String raw) {
            try {
                double value = Double.parseDouble(raw);
                if (!Double.isFinite(value) || value < minimum || value > maximum
                        || (integral && value != Math.rint(value))) {
                    throw new IllegalArgumentException("out of range [" + minimum + ", " + maximum + "]");
                }
                return integral ? Long.toString((long) value) : Double.toString(value);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("not a number: " + raw, e);
            }
        }
    }
    private static final int SCHEMA_VERSION = 1;
    private static final String USE_CONFIG = "meta/use_config";
    private static final String[] MACHINES = {
        "buildcraftfactory:pump", "buildcraftfactory:distiller", "buildcraftfactory:heat_exchanger",
        "buildcraftfactory:mining_well", "buildcraftbuilders:quarry", "buildcraftbuilders:builder",
        "buildcraftbuilders:filler", "buildcraftfactory:flood_gate", "buildcraftsilicon:assembly_table",
        "buildcraftsilicon:integration_table", "buildcraftsilicon:programming_table",
        "buildcraftsilicon:advanced_crafting_table", "buildcraftfactory:auto_workbench"
    };
    private static final String[] ROBOTS = {
        "picker", "carrier", "fluid_carrier", "lumberjack", "harvester", "miner",
        "planter", "farmer", "leave_cutter", "butcher", "shepherd", "fisher", "beekeeper", "shovelman", "pump",
        "delivery", "knight", "bomber", "stripes", "builder"
    };
    private static final List<Parameter> PARAMETERS = buildSchema();
    private static final List<Parameter> RUNTIME_PARAMETERS = PARAMETERS.stream().filter(BalanceIni::hasRuntimeConsumer).toList();
    private static List<Parameter> buildSchema() {
        List<Parameter> p = new ArrayList<>();
        for (String machine : MACHINES) {
            String s = "machine." + machine;
            p.add(decimal(FileKind.MACHINES, s, "energy_cost_multiplier", 1.0, 0.01, 1000));
            p.add(decimal(FileKind.MACHINES, s, "work_speed_multiplier", 1.0, 0.01, 100));
        }
        String pump = "machine.buildcraftfactory:pump";
        p.add(integer(FileKind.MACHINES, pump, "energy_per_bucket_mj", 10, 1, 100000));
        p.add(integer(FileKind.MACHINES, pump, "tank_capacity_mb", 16000, 1000, 1000000));
        p.add(integer(FileKind.MACHINES, pump, "max_distance_blocks", 64, 16, 128));
        p.add(integer(FileKind.MACHINES, pump, "consume_water_sources", 0, 0, 1));
        String quarry = "machine.buildcraftbuilders:quarry";
        p.add(integer(FileKind.MACHINES, quarry, "frame_min_height", 4, 1, 512));
        p.add(integer(FileKind.MACHINES, quarry, "max_tasks_per_tick", 4, 1, 20));
        p.add(integer(FileKind.MACHINES, quarry, "power_divisor", 2, 0, 100));
        p.add(decimal(FileKind.MACHINES, quarry, "max_frame_speed", 0, 0, 5120));
        p.add(decimal(FileKind.MACHINES, quarry, "max_mine_rate", 0, 0, 1000));
        p.add(decimal(FileKind.MACHINES, "machine.mining", "energy_multiplier", 1.0, 1, 200));
        p.add(integer(FileKind.MACHINES, "machine.mining", "max_depth", 256, 32, 4096));
        p.add(integer(FileKind.MACHINES, "machine.markers", "max_distance_blocks", 64, 16, 256));
        p.add(decimal(FileKind.MACHINES, "machine.buildcraftfactory:pump", "battery_capacity_mj", 50, 0.1, 1000000));
        p.add(decimal(FileKind.MACHINES, "machine.buildcraftfactory:mining_well", "battery_capacity_mj", 500, 0.1, 1000000));
        p.add(decimal(FileKind.MACHINES, "machine.buildcraftbuilders:quarry", "battery_capacity_mj", 24000, 0.1, 1000000));
        p.add(decimal(FileKind.MACHINES, "machine.buildcraftfactory:distiller", "battery_capacity_mj", 1024, 0.1, 1000000));
        p.add(decimal(FileKind.MACHINES, "machine.buildcraftbuilders:builder", "battery_capacity_mj", 16000, 0.1, 1000000));
        p.add(decimal(FileKind.MACHINES, "machine.buildcraftbuilders:filler", "battery_capacity_mj", 16000, 0.1, 1000000));
        p.add(decimal(FileKind.MACHINES, "machine.buildcraftfactory:chute", "battery_capacity_mj", 1, 0.1, 1000000));
        p.add(decimal(FileKind.MACHINES, "machine.buildcraftsilicon:laser", "battery_capacity_mj", 1024, 0.1, 1000000));
        p.add(decimal(FileKind.MACHINES, "machine.buildcraftbuilders:quarry", "max_work_mj_per_tick", 512, 0.001, 10000));
        p.add(decimal(FileKind.MACHINES, "machine.buildcraftfactory:distiller", "max_work_mj_per_tick", 6, 0.001, 10000));
        p.add(decimal(FileKind.MACHINES, "machine.buildcraftbuilders:builder", "max_work_mj_per_tick", 512, 0.001, 10000));
        p.add(decimal(FileKind.MACHINES, "machine.buildcraftbuilders:filler", "max_work_mj_per_tick", 512, 0.001, 10000));
        p.add(decimal(FileKind.MACHINES, "machine.buildcraftbuilders:quarry", "frame_block_energy_mj", 24, 0.001, 100000));
        p.add(decimal(FileKind.MACHINES, "machine.buildcraftbuilders:quarry", "movement_energy_mj_per_block", 20, 0.001, 100000));
        p.add(decimal(FileKind.MACHINES, "machine.buildcraftfactory:mining_well", "max_work_mj_per_tick", 0, 0, 100000));
        p.add(decimal(FileKind.MACHINES, "machine.buildcraftfactory:pump", "max_work_mj_per_tick", 0, 0, 100000));
        p.add(integer(FileKind.MACHINES, "machine.buildcraftfactory:distiller", "input_tank_capacity_mb", 4000, 1, 1000000));
        p.add(integer(FileKind.MACHINES, "machine.buildcraftfactory:distiller", "gas_tank_capacity_mb", 4000, 1, 1000000));
        p.add(integer(FileKind.MACHINES, "machine.buildcraftfactory:distiller", "liquid_tank_capacity_mb", 4000, 1, 1000000));
        p.add(integer(FileKind.MACHINES, "machine.buildcraftfactory:heat_exchanger", "tank_capacity_mb", 2000, 1000, 1000000));
        p.add(integer(FileKind.MACHINES, "machine.buildcraftfactory:flood_gate", "tank_capacity_mb", 2000, 1000, 1000000));
        p.add(integer(FileKind.MACHINES, "machine.buildcraftfactory:tank", "tank_capacity_mb", 16000, 1000, 1000000));
        p.add(integer(FileKind.MACHINES, "machine.buildcraftbuilders:builder", "fluid_tank_capacity_mb", 8000, 1000, 1000000));
        p.add(integer(FileKind.MACHINES, "machine.buildcraftfactory:heat_exchanger", "warmup_ticks", 120, 1, 12000));
        p.add(integer(FileKind.MACHINES, "machine.buildcraftfactory:heat_exchanger", "throughput_1_sections_mb_per_tick", 5, 1, 512));
        p.add(integer(FileKind.MACHINES, "machine.buildcraftfactory:heat_exchanger", "throughput_2_sections_mb_per_tick", 10, 1, 512));
        p.add(integer(FileKind.MACHINES, "machine.buildcraftfactory:heat_exchanger", "throughput_3_sections_mb_per_tick", 20, 1, 512));
        p.add(integer(FileKind.MACHINES, "machine.buildcraftfactory:flood_gate", "fill_interval_ticks", 16, 1, 12000));
        p.add(integer(FileKind.MACHINES, "machine.buildcraftfactory:flood_gate", "max_distance_blocks", 64, 1, 128));
        p.add(integer(FileKind.MACHINES, "machine.buildcraftfactory:chute", "pickup_items_per_cycle", 3, 1, 64));
        p.add(decimal(FileKind.MACHINES, "machine.buildcraftfactory:chute", "pickup_energy_mj", 0.1, 1e-06, 100));
        p.add(decimal(FileKind.MACHINES, "machine.buildcraftfactory:chute", "gravity_mj_per_tick", 0.001, 0, 10));
        p.add(decimal(FileKind.MACHINES, "machine.buildcraftfactory:chute", "pickup_range_blocks", 0.25, 0.01, 4));
        p.add(integer(FileKind.MACHINES, "machine.buildcraftfactory:chute", "output_items_per_destination", 1, 1, 64));
        p.add(decimal(FileKind.MACHINES, "machine.buildcraftfactory:auto_workbench", "passive_mj_per_tick", 0.2, 0, 100));
        p.add(decimal(FileKind.MACHINES, "machine.buildcraftfactory:auto_workbench", "craft_energy_mj", 40, 0.001, 100000));
        p.add(decimal(FileKind.MACHINES, "machine.buildcraftfactory:auto_workbench", "idle_loss_mj_per_tick", 2, 0, 1000));
        p.add(integer(FileKind.MACHINES, "machine.buildcraftsilicon:laser", "target_range_blocks", 6, 1, 16));
        p.add(decimal(FileKind.MACHINES, "machine.buildcraftsilicon:laser", "max_output_mj_per_tick", 6.4, 0.001, 10000));
        p.add(decimal(FileKind.MACHINES, "machine.buildcraftsilicon:advanced_crafting_table", "craft_energy_mj", 500, 0.001, 1000000));
        p.add(decimal(FileKind.MACHINES, "machine.buildcraftsilicon:charging_table", "energy_per_fe_mj", 1, 1e-06, 1000));
        p.add(integer(FileKind.MACHINES, "machine.buildcraftsilicon:charging_table", "max_charge_fe_per_tick", 2147483647, 1, 2147483647));
        p.add(integer(FileKind.MACHINES, "machine.buildcraftbuilders:builder", "checks_per_tick", 24, 1, 2048));
        p.add(integer(FileKind.MACHINES, "machine.buildcraftbuilders:builder", "initial_checks_per_tick", 128, 1, 4096));
        p.add(integer(FileKind.MACHINES, "machine.buildcraftbuilders:builder", "max_queued_tasks", 64, 1, 256));
        p.add(integer(FileKind.MACHINES, "machine.buildcraftbuilders:builder", "progress_per_mj", 2, 1, 100));
        p.add(decimal(FileKind.MACHINES, "machine.buildcraftbuilders:builder", "placement_energy_mj_per_block", 10, 0.001, 100000));
        p.add(decimal(FileKind.MACHINES, "machine.buildcraftbuilders:builder", "breaking_energy_multiplier", 1, 0.01, 1000));
        p.add(integer(FileKind.MACHINES, "machine.buildcraftbuilders:filler", "checks_per_tick", 128, 1, 2048));
        p.add(integer(FileKind.MACHINES, "machine.buildcraftbuilders:filler", "initial_checks_per_tick", 256, 1, 4096));
        p.add(integer(FileKind.MACHINES, "machine.buildcraftbuilders:filler", "max_queued_tasks", 64, 1, 256));
        p.add(integer(FileKind.MACHINES, "machine.buildcraftbuilders:filler", "progress_per_mj", 2, 1, 100));
        p.add(decimal(FileKind.MACHINES, "machine.buildcraftbuilders:filler", "placement_energy_mj_per_block", 10, 0.001, 100000));
        p.add(decimal(FileKind.MACHINES, "machine.buildcraftbuilders:filler", "breaking_energy_multiplier", 1, 0.01, 1000));
        p.add(EntityBalanceMode.usesActionEnergy()
            ? decimal(FileKind.MACHINES, "machine.buildcraftbuilders:builder", "entity_action_energy_mj", 4, 0.001, 100000)
            : decimal(FileKind.MACHINES, "machine.buildcraftbuilders:builder", "entity_required_buffer_fraction", 1, 0, 1));
        p.add(decimal(FileKind.MACHINES, "machine.buildcraftrobotics:robot_processor", "battery_capacity_mj", 5000, 0.1, 1000000));
        p.add(decimal(FileKind.MACHINES, "machine.buildcraftrobotics:robot_processor", "base_mj_per_tick", 8, 0.001, 10000));
        p.add(decimal(FileKind.MACHINES, "machine.buildcraftrobotics:robot_processor", "per_robot_mj_per_tick", 2, 0, 10000));
        p.add(decimal(FileKind.MACHINES, "machine.mining", "base_energy_mj_per_hardness", 32, 0.001, 100000));
        p.add(decimal(FileKind.MACHINES, "machine.buildcraftfactory:pump", "stop_fill_fraction", 0.5, 0, 1));
        p.add(decimal(FileKind.MACHINES, "machine.buildcraftfactory:distiller", "full_power_buffer_fraction", 0.5, 0.001, 1));
        p.add(decimal(FileKind.MACHINES, "machine.buildcraftsilicon:laser", "full_power_buffer_fraction", 0.5, 0.001, 1));
        p.add(decimal(FileKind.ROBOTS, "robot.general", "damage_mj_per_hit_point", 26, 0, 10000));
        p.add(decimal(FileKind.ROBOTS, "robot.general", "unarmored_equipment_damage_multiplier", 0.7, 0, 10));
        p.add(decimal(FileKind.ROBOTS, "robot.general", "base_attack_damage", 2, 0, 1000));
        p.add(decimal(FileKind.ROBOTS, "robot.builder", "placement_min_mj", 0.08, 0, 10000));
        p.add(decimal(FileKind.ROBOTS, "robot.builder", "placement_mj_per_block", 0.1, 0, 1000));
        p.add(decimal(FileKind.ROBOTS, "robot.builder", "breaking_min_mj", 0.16, 0, 10000));
        p.add(decimal(FileKind.ROBOTS, "robot.builder", "breaking_energy_multiplier", 1, 0, 100));
        p.add(decimal(FileKind.ROBOTS, "robot.builder", "breaking_max_extra_mj", 100, 0, 100000));
        p.add(integer(FileKind.ROBOTS, "robot.general", "battery_capacity_mj", 1000, 25, 1000000));
        p.add(decimal(FileKind.ROBOTS, "robot.general", "recharge_reserve_fraction", 0.2, 0.01, 0.9));
        p.add(integer(FileKind.ROBOTS, "robot.general", "recharge_completion_margin_mj", 5, 0, 10000));
        p.add(decimal(FileKind.ROBOTS, "robot.general", "max_charge_mj_per_tick", 20.0, 0.01, 10000));
        p.add(decimal(FileKind.ROBOTS, "robot.general", "movement_blocks_per_tick", 0.15, 0.01, 1.0));
        p.add(integer(FileKind.ROBOTS, "robot.general", "return_reserve_mj", 20, 0, 10000));
        p.add(integer(FileKind.ROBOTS, "robot.general", "fluid_capacity_mb", 4000, 1000, 1000000));
        p.add(integer(FileKind.ROBOTS, "robot.general", "cargo_slots", 4, 1, 16));
        p.add(integer(FileKind.ROBOTS, "robot.general", "cargo_stack_limit", 64, 1, 64));
        p.add(integer(FileKind.ROBOTS, "robot.general", "sleep_ticks", 600, 1, 72000));
        p.add(integer(FileKind.ROBOTS, "robot.general", "sleep_energy_interval_ticks", 10, 1, 1200));
        p.add(integer(FileKind.ROBOTS, "robot.general", "recharge_retry_ticks", 120, 1, 72000));
        p.add(decimal(FileKind.ROBOTS, "robot.actions", "movement_mj_per_tick", 0.03, 0, 1000));
        p.add(decimal(FileKind.ROBOTS, "robot.actions", "attack_mj_per_tick", 0.16, 0, 1000));
        p.add(decimal(FileKind.ROBOTS, "robot.actions", "break_block_mj_per_tick", 0.08, 0, 1000));
        p.add(decimal(FileKind.ROBOTS, "robot.actions", "pickup_mj_per_tick", 0.15, 0, 1000));
        p.add(decimal(FileKind.ROBOTS, "robot.actions", "fish_mj_per_tick", 0.02, 0, 1000));
        p.add(decimal(FileKind.ROBOTS, "robot.actions", "station_command_mj_per_tick", 0.01, 0, 1000));
        p.add(decimal(FileKind.ROBOTS, "robot.actions", "station_search_mj_per_tick", 0.01, 0, 1000));
        p.add(decimal(FileKind.ROBOTS, "robot.actions", "block_search_mj_per_tick", 0.02, 0, 1000));
        p.add(decimal(FileKind.ROBOTS, "robot.actions", "entity_search_mj_per_tick", 0.02, 0, 1000));
        p.add(decimal(FileKind.ROBOTS, "robot.actions", "harvest_beehive_mj_per_tick", 0.08, 0, 1000));
        p.add(decimal(FileKind.ROBOTS, "robot.actions", "load_items_mj_per_tick", 0.08, 0, 1000));
        p.add(decimal(FileKind.ROBOTS, "robot.actions", "unload_items_mj_per_tick", 0.1, 0, 1000));
        p.add(decimal(FileKind.ROBOTS, "robot.actions", "load_fluids_mj_per_tick", 0.08, 0, 1000));
        p.add(decimal(FileKind.ROBOTS, "robot.actions", "unload_fluids_mj_per_tick", 0.1, 0, 1000));
        p.add(decimal(FileKind.ROBOTS, "robot.actions", "pump_mj_per_tick", 0.05, 0, 1000));
        p.add(decimal(FileKind.ROBOTS, "robot.actions", "shear_mj_per_tick", 0.12, 0, 1000));
        p.add(decimal(FileKind.ROBOTS, "robot.actions", "sleep_mj_per_tick", 0.01, 0, 1000));
        p.add(decimal(FileKind.ROBOTS, "robot.actions", "stripes_mj_per_tick", 0.15, 0, 1000));
        p.add(decimal(FileKind.ROBOTS, "robot.actions", "use_tool_mj_per_tick", 0.08, 0, 1000));
        p.add(decimal(FileKind.ROBOTS, "robot.actions", "logic_mj_per_tick", 0.01, 0, 1000));
        p.add(decimal(FileKind.ROBOTS, "robot.actions", "api_task_mj_per_tick", 0.01, 0, 1000));
        p.add(decimal(FileKind.ROBOTS, "robot.actions", "harvest_mj_per_tick", 0.01, 0, 1000));
        p.add(decimal(FileKind.ROBOTS, "robot.actions", "plant_mj_per_tick", 0.01, 0, 1000));
        p.add(decimal(FileKind.ROBOTS, "robot.actions", "equip_mj_per_tick", 0.01, 0, 1000));
        p.add(decimal(FileKind.ROBOTS, "robot.actions", "deliver_mj_per_tick", 0.01, 0, 1000));
        p.add(integer(FileKind.ROBOTS, "robot.actions", "attack_delay_ticks", 12, 1, 1200));
        p.add(integer(FileKind.ROBOTS, "robot.actions", "harvest_delay_ticks", 12, 1, 1200));
        p.add(integer(FileKind.ROBOTS, "robot.actions", "plant_delay_ticks", 12, 1, 1200));
        p.add(integer(FileKind.ROBOTS, "robot.actions", "beehive_delay_ticks", 12, 1, 1200));
        p.add(integer(FileKind.ROBOTS, "robot.actions", "shear_delay_ticks", 12, 1, 1200));
        p.add(integer(FileKind.ROBOTS, "robot.actions", "stripes_delay_ticks", 12, 1, 1200));
        p.add(integer(FileKind.ROBOTS, "robot.actions", "tool_delay_ticks", 12, 1, 1200));
        p.add(integer(FileKind.ROBOTS, "robot.actions", "equip_delay_ticks", 10, 1, 1200));
        p.add(integer(FileKind.ROBOTS, "robot.actions", "load_items_delay_ticks", 10, 1, 1200));
        p.add(integer(FileKind.ROBOTS, "robot.actions", "unload_items_delay_ticks", 10, 1, 1200));
        p.add(integer(FileKind.ROBOTS, "robot.actions", "load_fluids_delay_ticks", 10, 1, 1200));
        p.add(integer(FileKind.ROBOTS, "robot.actions", "unload_fluids_initial_delay_ticks", 10, 1, 1200));
        p.add(integer(FileKind.ROBOTS, "robot.actions", "cast_windup_ticks", 12, 1, 1200));
        p.add(decimal(FileKind.ROBOTS, "robot.actions", "breaking_speed_multiplier", 1.0, 0.01, 100));
        p.add(integer(FileKind.ROBOTS, "robot.actions", "pump_delay_ticks", 40, 1, 1200));
        p.add(integer(FileKind.ROBOTS, "robot.actions", "fluid_load_mb_per_cycle", 1000, 1, 1000000));
        p.add(integer(FileKind.ROBOTS, "robot.actions", "fluid_unload_mb_per_tick", 1000, 1, 1000000));
        p.add(integer(FileKind.ROBOTS, "robot.general", "block_search_range", 96, 8, 256));
        p.add(integer(FileKind.ROBOTS, "robot.fisher", "search_range_blocks", 96, 8, 256));
        p.add(decimal(FileKind.ROBOTS, "robot.fisher", "cast_range_blocks", 7.0, 1, 16));
        p.add(decimal(FileKind.ROBOTS, "robot.shepherd", "shear_reach_blocks", 1.5, 0.5, 6));
        p.add(decimal(FileKind.ROBOTS, "robot.knight", "search_range_blocks", 250.0, 8, 256));
        p.add(decimal(FileKind.ROBOTS, "robot.butcher", "search_range_blocks", 250.0, 8, 256));
        p.add(decimal(FileKind.ROBOTS, "robot.shepherd", "search_range_blocks", 250.0, 8, 256));
        p.add(integer(FileKind.ROBOTS, "robot.beekeeper", "bottle_batch_size", 16, 1, 64));
        p.add(integer(FileKind.ROBOTS, "robot.planter", "seed_batch_size", 32, 1, 64));
        p.add(integer(FileKind.ROBOTS, "robot.builder", "max_carried_items", 128, 1, 1024));
        p.add(integer(FileKind.ROBOTS, "robot.builder", "source_range_squared", 12288, 64, 65536));
        p.add(integer(FileKind.ROBOTS, "robot.builder", "retry_delay_ticks", 40, 1, 1200));
        p.add(integer(FileKind.ROBOTS, "robot.bomber", "search_range_blocks", 100, 8, 256));
        p.add(integer(FileKind.ROBOTS, "robot.bomber", "flying_height_blocks", 20, 2, 128));
        p.add(integer(FileKind.ROBOTS, "robot.bomber", "tnt_fuse_ticks", 37, 1, 1200));
        p.add(decimal(FileKind.ROBOTS, "robot.picker", "search_range_blocks", 250.0, 8, 256));
        p.add(decimal(FileKind.ROBOTS, "robot.actions", "attack_reach_blocks", 2.0, 0.5, 6));
        p.add(decimal(FileKind.ROBOTS, "robot.general", "initial_charge_fraction", 0.2, 0, 1));
        for (String name : ROBOTS) {
            String section = "robot." + name;
            p.add(decimal(FileKind.ROBOTS, section, "movement_speed_multiplier", 1, 0.1, 10));
            p.add(decimal(FileKind.ROBOTS, section, "energy_cost_multiplier", 1, 0.01, 100));
        }
        return List.copyOf(p);
    }
    private static Parameter integer(FileKind kind, String section, String key, long d, long min, long max) {
        return new Parameter(kind, section, key, Long.toString(d), min, max, true);
    }
    private static Parameter decimal(FileKind kind, String section, String key, double d, double min, double max) {
        return new Parameter(kind, section, key, Double.toString(d), min, max, false);
    }
    public static List<Parameter> parameters() { return PARAMETERS; }

    /** Active schema. The historical schema is kept for compatibility; only active keys are persisted in the INI. */
    public static List<Parameter> runtimeParameters() {
        return RUNTIME_PARAMETERS;
    }

    private static boolean hasRuntimeConsumer(Parameter p) {
        if (p.file() == FileKind.ROBOTS) return true;
        if (p.key().equals("work_speed_multiplier")) return p.section().equals("machine.buildcraftbuilders:quarry");
        if (p.key().equals("energy_cost_multiplier")) return switch (p.section()) {
            case "machine.buildcraftbuilders:quarry", "machine.buildcraftfactory:distiller", "machine.buildcraftfactory:mining_well", "machine.buildcraftfactory:pump", "machine.buildcraftsilicon:assembly_table", "machine.buildcraftsilicon:integration_table", "machine.buildcraftsilicon:programming_table" -> true;
            default -> false;
        };
        return true;
    }


    private final Path configRoot;
    private final Path directory;
    private record Snapshot(Map<String, Double> values, Map<FileKind, Boolean> enabled, List<String> warnings) {}
    private volatile Snapshot snapshot = new Snapshot(Map.of(), Map.of(), List.of());
    // Only files created by this process are eligible for dedicated-world migration.
    // Keep their exact contents so an explicit edit always wins over a legacy world.
    private final Map<FileKind, String> generatedFiles = new EnumMap<>(FileKind.class);

    /** The argument is the game/server config root, not the BuildCraft subdirectory. */
    public BalanceIni(Path configRoot) {
        this.configRoot = Objects.requireNonNull(configRoot);
        this.directory = configRoot.resolve("buildcraft");
    }
    private static String path(FileKind k, String section, String key) { return k.name + "/" + section + "/" + key; }
    private Path file(FileKind k) { return directory.resolve(k.name); }

    /** Read the retired panel switch before schema synchronization removes it. */
    public synchronized String legacyRobotPanelEnabled() throws IOException {
        FileKind kind = FileKind.ROBOTS;
        for (Path candidate : List.of(file(kind), configRoot.resolve(kind.name),
                directory.resolve(kind.legacyName), configRoot.resolve(kind.legacyName))) {
            if (!Files.isRegularFile(candidate)) continue;
            Map<String, String> raw = parse(kind, candidate);
            validateSchemaVersion(kind, raw);
            return raw.get("robot.panel/enabled");
        }
        return null;
    }

    public synchronized void load() throws IOException {
        Files.createDirectories(directory);
        generatedFiles.clear();
        Set<FileKind> created = new LinkedHashSet<>();
        for (FileKind kind : FileKind.values()) {
            if (Files.exists(file(kind))) continue;
            // The previous release used config/<canonical name>. Relocate it as-is;
            // it is already authoritative and must never be treated as a fresh file.
            Path misplaced = configRoot.resolve(kind.name);
            if (Files.isRegularFile(misplaced)) {
                Files.move(misplaced, file(kind));
                continue;
            }
            Path legacy = directory.resolve(kind.legacyName);
            if (!Files.isRegularFile(legacy)) legacy = configRoot.resolve(kind.legacyName);
            if (Files.isRegularFile(legacy)) {
                // An existing INI is an explicit user configuration, even under
                // its historical name. Do not overwrite it with old properties.
                writeAtomic(file(kind), Files.readString(legacy, StandardCharsets.UTF_8));
                continue;
            }
            writeDefaults(kind);
            if (kind == FileKind.MACHINES) {
                importLegacyMachineValues();
                Map<String, String> raw = parse(kind, file(kind));
                if (hasCustomValues(kind, raw)) updateValues(kind, Map.of(USE_CONFIG, "true"));
            }
            created.add(kind);
        }
        importProperties(directory.resolve("server-defaults.properties"), created);
        Snapshot next = readSnapshot();
        for (FileKind kind : created) generatedFiles.put(kind, Files.readString(file(kind), StandardCharsets.UTF_8));
        snapshot = next;
    }

    /** Import per-world overrides once, without touching an existing or manually edited INI. */
    public synchronized boolean migrateDedicatedWorld(Path legacyProperties) throws IOException {
        Set<FileKind> eligible = new LinkedHashSet<>();
        for (var entry : generatedFiles.entrySet()) {
            if (Files.isRegularFile(file(entry.getKey())) && Files.readString(file(entry.getKey()), StandardCharsets.UTF_8).equals(entry.getValue())) {
                eligible.add(entry.getKey());
            }
        }
        boolean changed = importProperties(legacyProperties, eligible);
        if (changed) snapshot = readSnapshot();
        generatedFiles.clear();
        return changed;
    }

    /** Compare validated numeric values, not formatting, unknown keys or comments. */
    private static boolean hasCustomValues(FileKind kind, Map<String, String> raw) {
        for (Parameter p : RUNTIME_PARAMETERS) {
            if (p.file != kind) continue;
            String value = raw.get(p.section + "/" + p.key);
            if (value == null) continue;
            try {
                if (p.numeric(p.validate(value)) != p.numeric(p.defaultValue)) return true;
            } catch (IllegalArgumentException ignored) {
                // Invalid values never take effect; retain and report them below.
            }
        }
        return false;
    }

    private static boolean parseSwitch(String value) {
        if ("true".equalsIgnoreCase(value)) return true;
        if ("false".equalsIgnoreCase(value)) return false;
        throw new IllegalArgumentException("Expected true or false: " + value);
    }

    private Snapshot readSnapshot() throws IOException {
        Map<FileKind, Map<String, String>> rawFiles = new EnumMap<>(FileKind.class);
        for (FileKind kind : FileKind.values()) {
            Map<String, String> raw = parse(kind, file(kind));
            validateSchemaVersion(kind, raw);
            rawFiles.put(kind, raw);
        }

        Map<String, Double> nextValues = new LinkedHashMap<>();
        List<String> nextWarnings = new ArrayList<>();
        Map<FileKind, Boolean> nextEnabled = new EnumMap<>(FileKind.class);
        for (FileKind kind : FileKind.values()) {
            Map<String, String> raw = rawFiles.get(kind);
            Set<String> known = new LinkedHashSet<>(Set.of("meta/schema_version", USE_CONFIG));
            boolean enabled = false;
            if (!raw.containsKey(USE_CONFIG)) {
                // One-time migration from the always-active format (including fresh defaults).
                enabled = hasCustomValues(kind, raw);
            } else {
                try { enabled = parseSwitch(raw.get(USE_CONFIG)); }
                catch (IllegalArgumentException ex) {
                    nextWarnings.add("Invalid " + kind.name + " [meta] use_config; using false (file unchanged)");
                }
            }
            nextEnabled.put(kind, enabled);
            for (Parameter param : RUNTIME_PARAMETERS) {
                if (param.file != kind) continue;
                String local = param.section + "/" + param.key;
                known.add(local);
                String value = raw.getOrDefault(local, param.defaultValue);
                try { nextValues.put(path(kind, param.section, param.key), param.numeric(param.validate(value))); }
                catch (IllegalArgumentException ex) {
                    // Like the unversioned editor settings, use a safe runtime default;
                    // unlike Properties, leave the original assignment for the user to repair.
                    nextWarnings.add("Invalid " + kind.name + " [" + param.section + "] " + param.key
                        + " = " + value + "; using default " + param.defaultValue + " (file unchanged)");
                    nextValues.put(path(kind, param.section, param.key), param.numeric(param.defaultValue));
                }
            }
            for (String key : raw.keySet()) {
                if (!known.contains(key)) nextWarnings.add("Removed obsolete or unknown setting " + kind.name + ": " + key);
            }
        }
        for (FileKind kind : FileKind.values()) synchronizeSchema(kind, rawFiles.get(kind), nextEnabled.get(kind));
        // All-or-nothing publication of the live gameplay snapshot is done by the caller.
        return new Snapshot(Map.copyOf(nextValues), Map.copyOf(nextEnabled), List.copyOf(nextWarnings));
    }

    /** Only absent canonical files are migrated. Properties were the previous runtime authority. */
    private boolean importProperties(Path source, Set<FileKind> kinds) throws IOException {
        if (kinds.isEmpty() || !Files.isRegularFile(source)) return false;
        Properties properties = new Properties();
        try (var reader = Files.newBufferedReader(source, StandardCharsets.UTF_8)) { properties.load(reader); }
        catch (IllegalArgumentException e) { throw new IOException("Invalid legacy balance properties: " + source, e); }
        boolean changed = false;
        for (FileKind kind : kinds) {
            Map<String, String> overrides = new LinkedHashMap<>();
            for (Parameter p : RUNTIME_PARAMETERS) {
                if (p.file != kind) continue;
                String id = p.id();
                String value = properties.getProperty(id);
                if (value == null) continue;
                try { value = p.validate(value); }
                catch (IllegalArgumentException e) {
                    System.err.println("[BCCE/Balance] Invalid legacy value " + id + " in " + source + "; using default");
                    value = p.defaultValue;
                }
                overrides.put(p.section + "/" + p.key, value);
            }
            if (overrides.isEmpty()) continue;
            // Only untouched, newly generated INIs may import legacy Properties. Re-evaluate
            // the switch after importing, including the first dedicated-world migration.
            Map<String, String> merged = parse(kind, file(kind));
            merged.putAll(overrides);
            overrides.put(USE_CONFIG, Boolean.toString(hasCustomValues(kind, merged)));
            if (updateValues(kind, overrides)) {
                System.out.println("[BCCE/Balance] Migrated " + kind.name + " from " + source);
                changed = true;
            }
        }
        return changed;
    }

    /** Values exposed by the same canonical IDs used by the configuration editor. */
    public Map<String, String> editorValues() {
        Map<String, String> values = new LinkedHashMap<>();
        Snapshot current = snapshot;
        for (FileKind kind : FileKind.values()) values.put(kind.switchId(), Boolean.toString(current.enabled.getOrDefault(kind, false)));
        for (Parameter p : RUNTIME_PARAMETERS) {
            double value = current.values.getOrDefault(path(p.file, p.section, p.key), p.numeric(p.defaultValue));
            values.put(p.id(), p.format(value));
        }
        return Map.copyOf(values);
    }

    /** Prepare only explicitly edited assignments. The registry commits all prepared files together. */
    public synchronized Map<Path, String> stageEditorChanges(Map<String, String> changes) throws IOException {
        Map<Path, String> staged = new LinkedHashMap<>();
        Set<String> remaining = new LinkedHashSet<>(changes.keySet());
        for (FileKind kind : FileKind.values()) {
            Map<String, String> overrides = new LinkedHashMap<>();
            if (changes.containsKey(kind.switchId())) {
                overrides.put(USE_CONFIG, Boolean.toString(parseSwitch(changes.get(kind.switchId()))));
                remaining.remove(kind.switchId());
            }
            for (Parameter p : RUNTIME_PARAMETERS) {
                if (p.file != kind || !changes.containsKey(p.id())) continue;
                overrides.put(p.section + "/" + p.key, p.validate(changes.get(p.id())));
                remaining.remove(p.id());
            }
            if (overrides.isEmpty()) continue;
            Path target = file(kind);
            Map<String, String> raw = parse(kind, target);
            validateSchemaVersion(kind, raw);
            // Avoid changing formatting for numerically identical values.
            overrides.entrySet().removeIf(entry -> {
                if (entry.getKey().equals(USE_CONFIG)) {
                    return entry.getValue().equalsIgnoreCase(raw.get(USE_CONFIG));
                }
                for (Parameter p : RUNTIME_PARAMETERS) if (p.file == kind && entry.getKey().equals(p.section + "/" + p.key)) {
                    try { return raw.containsKey(entry.getKey()) && p.validate(raw.get(entry.getKey())).equals(entry.getValue()); }
                    catch (IllegalArgumentException ex) { return false; }
                }
                return false;
            });
            if (!overrides.isEmpty()) {
                String original = Files.readString(target, StandardCharsets.UTF_8);
                String updated = renderValues(original, overrides);
                if (!updated.equals(original)) staged.put(target, updated);
            }
        }
        if (!remaining.isEmpty()) throw new IllegalArgumentException("Unknown balance settings: " + remaining);
        return staged;
    }

    /** Rewrite only migrated keys, preserving comments and unrelated assignments. */
    private boolean updateValues(FileKind kind, Map<String, String> values) throws IOException {
        Path target = file(kind);
        String original = Files.readString(target, StandardCharsets.UTF_8);
        String updated = renderValues(original, values);
        if (updated.equals(original)) return false;
        writeAtomic(target, updated);
        return true;
    }

    private static String renderValues(String original, Map<String, String> values) {
        String newline = original.contains("\r\n") ? "\r\n" : "\n";
        Map<String, Map<String, String>> remaining = new LinkedHashMap<>();
        values.forEach((key, value) -> {
            int slash = key.lastIndexOf('/');
            remaining.computeIfAbsent(key.substring(0, slash), ignored -> new LinkedHashMap<>()).put(key.substring(slash + 1), value);
        });
        List<String> lines = new ArrayList<>();
        String section = "";
        // Repeated section headers are accepted by the parser. Only insert missing
        // keys after the last occurrence, so later existing keys cannot be duplicated.
        String[] sourceLines = original.split("\\R", -1);
        Map<String, Integer> lastHeader = new LinkedHashMap<>();
        for (int i = 0; i < sourceLines.length; i++) {
            String line = sourceLines[i].trim();
            if (line.startsWith("[") && line.endsWith("]")) {
                lastHeader.put(line.substring(1, line.length() - 1).trim(), i);
            }
        }
        int header = -1;
        for (int i = 0; i < sourceLines.length; i++) {
            String line = sourceLines[i];
            String trimmed = line.trim();
            if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                if (Objects.equals(lastHeader.get(section), header)) appendMissing(lines, remaining.remove(section));
                section = trimmed.substring(1, trimmed.length() - 1).trim();
                header = i;
            } else if (!trimmed.startsWith(";") && !trimmed.startsWith("#")) {
                int equals = trimmed.indexOf('=');
                Map<String, String> entries = remaining.get(section);
                if (equals > 0 && entries != null) {
                    String key = trimmed.substring(0, equals).trim();
                    String value = entries.remove(key);
                    if (value != null && !value.equals(trimmed.substring(equals + 1).trim())) line = key + " = " + value;
                }
            }
            lines.add(line);
        }
        appendMissing(lines, remaining.remove(section));
        for (var entry : remaining.entrySet()) {
            if (entry.getValue().isEmpty()) continue;
            lines.add("");
            lines.add("[" + entry.getKey() + "]");
            appendMissing(lines, entry.getValue());
        }
        return String.join(newline, lines);
    }

    private static void appendMissing(List<String> lines, Map<String, String> entries) {
        if (entries != null) entries.forEach((key, value) -> lines.add(key + " = " + value));
    }

    /** One-time migration of old native config balance keys. Native config is never rewritten. */
    private void importLegacyMachineValues() throws IOException {
        Map<String, String> migrated = new LinkedHashMap<>();
        collectLegacy(configRoot.resolve("buildcraftbuilders-common.toml"), Map.of(
            "quarryFrameMinHeight", "machine.buildcraftbuilders:quarry/frame_min_height",
            "quarryMaxTasksPerTick", "machine.buildcraftbuilders:quarry/max_tasks_per_tick",
            "quarryPowerDivisor", "machine.buildcraftbuilders:quarry/power_divisor",
            "quarryMaxFrameSpeed", "machine.buildcraftbuilders:quarry/max_frame_speed",
            "quarryMaxBlockMineRate", "machine.buildcraftbuilders:quarry/max_mine_rate"
        ), migrated);
        collectLegacy(configRoot.resolve("buildcraftcore-common.toml"), Map.of(
            "pumpsConsumeWater", "machine.buildcraftfactory:pump/consume_water_sources",
            "pumpMaxDistance", "machine.buildcraftfactory:pump/max_distance_blocks",
            "markerMaxDistance", "machine.markers/max_distance_blocks",
            "miningMultiplier", "machine.mining/energy_multiplier",
            "miningMaxDepth", "machine.mining/max_depth"
        ), migrated);
        if (migrated.isEmpty()) return;
        Path target = file(FileKind.MACHINES);
        String text = Files.readString(target, StandardCharsets.UTF_8);
        for (Parameter p : PARAMETERS) {
            if (p.file != FileKind.MACHINES) continue;
            String value = migrated.get(p.section + "/" + p.key);
            if (value == null) continue;
            String normalized;
            try { normalized = p.validate(value); }
            catch (IllegalArgumentException e) {
                System.err.println("[BCCE/Balance] Skipping invalid legacy value " + p.path() + "=" + value);
                continue;
            }
            // Use the complete section to avoid confusing similarly named keys in different machines.
            String sectionHead = "[" + p.section + "]\n";
            int start = text.indexOf(sectionHead);
            if (start < 0) continue;
            int end = text.indexOf("\n[", start + sectionHead.length());
            if (end < 0) end = text.length();
            String part = text.substring(start, end);
            String expected = p.key + " = " + p.defaultValue;
            part = part.replace(expected, p.key + " = " + normalized);
            text = text.substring(0, start) + part + text.substring(end);
            System.err.println("[BCCE/Balance] Migrated legacy setting " + p.path() + " = " + normalized);
        }
        writeAtomic(target, text);
    }
    private static void collectLegacy(Path path, Map<String, String> names, Map<String, String> out) throws IOException {
        if (!Files.isRegularFile(path)) return;
        for (String line : Files.readAllLines(path, StandardCharsets.UTF_8)) {
            String str = line.trim();
            if (str.startsWith("#") || str.startsWith("[") || str.isEmpty()) continue;
            int equals = str.indexOf('=');
            if (equals <= 0) continue;
            String target = names.get(str.substring(0, equals).trim());
            if (target != null) {
                String raw = str.substring(equals + 1).trim();
                if (raw.equalsIgnoreCase("true")) raw = "1";
                if (raw.equalsIgnoreCase("false")) raw = "0";
                out.put(target, raw);
            }
        }
    }

    private static void validateSchemaVersion(FileKind kind, Map<String, String> raw) throws IOException {
        String schema = raw.get("meta/schema_version");
        if (schema != null && !Integer.toString(SCHEMA_VERSION).equals(schema)) {
            throw new IOException("Unsupported schema_version in " + kind.name + ": " + schema);
        }
    }

    private static Map<String, String> parse(FileKind kind, Path file) throws IOException {
        Set<String> recognized = new LinkedHashSet<>(Set.of("meta/schema_version", USE_CONFIG));
        for (Parameter p : RUNTIME_PARAMETERS) if (p.file == kind) recognized.add(p.section + "/" + p.key);
        Map<String, String> values = new LinkedHashMap<>();
        String section = "";
        int lineNum = 0;
        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            lineNum++;
            String s = line.trim();
            if (s.isEmpty() || s.startsWith(";") || s.startsWith("#")) continue;
            if (s.startsWith("[") && s.endsWith("]")) {
                section = s.substring(1, s.length() - 1).trim();
                if (section.isEmpty()) throw new IOException("Empty section in " + file + ":" + lineNum);
                continue;
            }
            int eq = s.indexOf('=');
            if (eq < 1) throw new IOException("Malformed INI " + file + ":" + lineNum);
            String key = section + "/" + s.substring(0, eq).trim();
            String value = s.substring(eq + 1).trim();
            if (values.putIfAbsent(key, value) != null && recognized.contains(key)) {
                throw new IOException("Duplicate INI key " + key + " in " + file + ":" + lineNum);
            }
        }
        return values;
    }

    /** Reconcile the on-disk keys with the active schema, preserving existing assignments verbatim. */
    private void synchronizeSchema(FileKind kind, Map<String, String> raw, boolean enabled) throws IOException {
        Map<String, Map<String, String>> schema = new LinkedHashMap<>();
        Map<String, String> meta = new LinkedHashMap<>();
        meta.put("schema_version", Integer.toString(SCHEMA_VERSION));
        meta.put("use_config", Boolean.toString(enabled));
        schema.put("meta", meta);
        for (Parameter p : RUNTIME_PARAMETERS) {
            if (p.file == kind) schema.computeIfAbsent(p.section, ignored -> new LinkedHashMap<>()).put(p.key, p.defaultValue);
        }
        Map<String, Map<String, String>> missing = new LinkedHashMap<>();
        for (var entry : schema.entrySet()) {
            Map<String, String> entries = new LinkedHashMap<>();
            entry.getValue().forEach((key, value) -> {
                if (!raw.containsKey(entry.getKey() + "/" + key)) entries.put(key, value);
            });
            if (!entries.isEmpty()) missing.put(entry.getKey(), entries);
        }
        boolean added = !missing.isEmpty();
        Path target = file(kind);
        String original = Files.readString(target, StandardCharsets.UTF_8);
        String newline = original.contains("\r\n") ? "\r\n" : "\n";
        String[] source = original.split("\\R", -1);
        Map<String, Integer> lastHeader = new LinkedHashMap<>();
        for (int i = 0; i < source.length; i++) {
            String trimmed = source[i].trim();
            if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                lastHeader.put(trimmed.substring(1, trimmed.length() - 1).trim(), i);
            }
        }
        List<String> updated = new ArrayList<>();
        String section = "";
        int header = -1;
        boolean removed = false;
        // The last empty split element represents the final newline, not a content line.
        int limit = source.length - (source[source.length - 1].isEmpty() ? 1 : 0);
        for (int i = 0; i < limit; i++) {
            String line = source[i];
            String trimmed = line.trim();
            if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                if (Objects.equals(lastHeader.get(section), header)) {
                    appendSchemaMissing(kind, updated, section, missing.remove(section));
                }
                section = trimmed.substring(1, trimmed.length() - 1).trim();
                header = i;
                if (schema.containsKey(section)) updated.add(line);
                else removed = true;
                continue;
            }
            if (!section.isEmpty() && !schema.containsKey(section)) continue;
            if (trimmed.isEmpty() || trimmed.startsWith(";") || trimmed.startsWith("#")) {
                // Remove only obsolete generator comments; user comments in active sections survive.
                if (!isLegacySwitchComment(trimmed)) updated.add(line);
                else removed = true;
                continue;
            }
            int equals = trimmed.indexOf('='); // parse() already checked the syntax.
            String key = trimmed.substring(0, equals).trim();
            if (schema.getOrDefault(section, Map.of()).containsKey(key)) updated.add(line);
            else removed = true;
        }
        appendSchemaMissing(kind, updated, section, missing.remove(section));
        for (var entry : missing.entrySet()) {
            if (!updated.isEmpty() && !updated.get(updated.size() - 1).isEmpty()) updated.add("");
            updated.add("[" + entry.getKey() + "]");
            appendSchemaMissing(kind, updated, entry.getKey(), entry.getValue());
        }
        boolean reordered = kind == FileKind.ROBOTS && generalFirst(updated);
        if (!removed && !added && !reordered) return; // No disk write if nothing changed.
        String result = String.join(newline, updated) + newline;
        if (result.equals(original)) return;
        // Keep the original in a uniquely named backup before synchronizing the schema.
        Path backup = Files.createTempFile(directory, kind.name + ".before-sync-", ".bak");
        Files.copy(target, backup, StandardCopyOption.REPLACE_EXISTING);
        writeAtomic(target, result);
    }

    /** Put general robot parameters first, without changing any assignment or section contents. */
    private static boolean generalFirst(List<String> lines) {
        List<String> reordered = new ArrayList<>();
        List<String> general = new ArrayList<>();
        int firstRobot = -1;
        for (int i = 0; i < lines.size();) {
            String heading = lines.get(i).trim();
            if (!heading.startsWith("[") || !heading.endsWith("]")
                    || !heading.substring(1, heading.length() - 1).trim().startsWith("robot.")) {
                reordered.add(lines.get(i++));
                continue;
            }
            if (firstRobot < 0) firstRobot = reordered.size();
            int end = i + 1;
            while (end < lines.size()) {
                String next = lines.get(end).trim();
                if (next.startsWith("[") && next.endsWith("]")) break;
                end++;
            }
            if (heading.substring(1, heading.length() - 1).trim().equals("robot.general"))
                general.addAll(lines.subList(i, end));
            else reordered.addAll(lines.subList(i, end));
            i = end;
        }
        if (general.isEmpty()) return false;
        reordered.addAll(firstRobot, general);
        if (reordered.equals(lines)) return false;
        lines.clear();
        lines.addAll(reordered);
        return true;
    }

    private static boolean isLegacySwitchComment(String line) {
        return line.equals("; Always active. Edit through the Balance tab (applies on world restart), or edit this file while the game/server is stopped.")
            || line.equals("; With modpack_mode = false BCCE always uses its built-in balance values.")
            || line.equals("; With modpack_mode = true BCCE applies the values in BOTH INI files.")
            || line.equals("; Set modpack_mode in buildcraft-machines.ini only.")
            || line.equals("; false = built-in BCCE defaults (INI balance values ignored)")
            || line.equals("; true = use the machine and robot balance values from these INI files")
            || line.equals("; This file has its own independent use_config switch.")
            || line.equals("; Switching this file does NOT change the other balance file.")
            || line.equals("; false = use built-in BCCE defaults; true = use the values from THIS file only")
            || line.equals("; false = built-in BCCE machine defaults (edits in THIS file ignored)")
            || line.equals("; false = built-in BCCE robot defaults (edits in THIS file ignored)")
            || line.equals("; true = use the machine values from THIS file only")
            || line.equals("; true = use the robot values from THIS file only");
    }

    private static void appendSchemaMissing(FileKind kind, List<String> lines, String section, Map<String, String> entries) {
        if (entries == null) return;
        for (var entry : entries.entrySet()) {
            if (section.equals("meta") && entry.getKey().equals("use_config")) {
                lines.add("; false = built-in balance; true = use custom values from this file. Applies on world restart.");
            }
            for (Parameter p : RUNTIME_PARAMETERS) {
                if (p.file == kind && p.section.equals(section) && p.key.equals(entry.getKey())) {
                    lines.add("; " + parameterHelp(p));
                    lines.add("; Default: " + p.defaultValue + "; range: " + p.minimum + " - " + p.maximum);
                    break;
                }
            }
            lines.add(entry.getKey() + " = " + entry.getValue());
        }
    }

    private void writeDefaults(FileKind kind) throws IOException {
        Path target = file(kind);
        String scope = kind == FileKind.MACHINES ? "machine" : "robot";
        StringBuilder out = new StringBuilder("; BuildCraft Community Edition " + scope + " balance\n"
            + "; Enable custom balance through the Balance tab, or set use_config = true while the game/server is stopped.\n"
            + "; Missing settings are added and obsolete settings removed at startup; existing values are preserved.\n\n"
            + "[meta]\n" + "schema_version = " + SCHEMA_VERSION + "\nuse_config = false\n");
        Map<String, List<Parameter>> bySection = new LinkedHashMap<>();
        for (Parameter p : RUNTIME_PARAMETERS) {
            if (p.file == kind) bySection.computeIfAbsent(p.section, ignored -> new ArrayList<>()).add(p);
        }
        for (var entry : bySection.entrySet()) {
            out.append("\n[").append(entry.getKey()).append("]\n");
            for (Parameter p : entry.getValue()) {
                out.append("; ").append(parameterHelp(p)).append("\n");
                out.append("; Default: ").append(p.defaultValue).append("; range: " + p.minimum + " - " + p.maximum).append("\n");
                out.append(p.key).append(" = ").append(p.defaultValue).append("\n");
            }
        }
        writeAtomic(target, out.toString());
    }

    static String parameterHelp(Parameter p) {
        String specific = additionalParameterHelp(p);
        if (specific != null) return specific;
        return switch (p.key) {
            case "energy_cost_multiplier" -> p.file == FileKind.ROBOTS
                ? "Scales robot work and travel energy costs. 1 = normal; 2 = double."
                : "Scales machine operation energy costs after base/API values. 1 = normal; 2 = double.";
            case "work_speed_multiplier" -> "Scales quarry task and positive drill/mining rate limits; actual speed also depends on power.";
            case "movement_speed_multiplier" -> "Scales robot travel speed and route energy estimates, not all work actions.";
            case "energy_per_bucket_mj" -> "Base pump extraction energy, in MJ per bucket, before the multiplier.";
            case "tank_capacity_mb" -> "Pump internal liquid capacity in mB. Existing excess liquid is retained until drained.";
            case "max_distance_blocks" -> p.section.equals("machine.markers")
                ? "Maximum connection range between aligned markers in blocks."
                : "Maximum distance in blocks from the target fluid during pump scans.";
            case "consume_water_sources" -> "0 = preserve renewable water sources; 1 = drain them normally.";
            case "frame_min_height" -> "Minimum height of a newly planned quarry frame, in blocks.";
            case "max_tasks_per_tick" -> "Base quarry task attempts per tick at full power.";
            case "power_divisor" -> "Additional-task energy penalty: 0 disables it; higher positive values reduce the penalty.";
            case "max_frame_speed" -> "Quarry drill movement limit; 0 = no explicit cap.";
            case "max_mine_rate" -> "Quarry block mining rate limit; 0 = no explicit cap.";
            case "energy_multiplier" -> "Shared block-breaking energy multiplier, before machine-specific costs.";
            case "max_depth" -> "Maximum mining depth in blocks; world build-height limits still apply.";
            default -> p.key;
        };
    }

    private static String additionalParameterHelp(Parameter p) {
        return switch (p.section + "/" + p.key) {
            case "robot.general/damage_mj_per_hit_point" -> "Energy lost per point of incoming damage before equipment modifiers.";
            case "robot.general/unarmored_equipment_damage_multiplier" -> "Multiplier for energy damage when protected by non-armor equipment.";
            case "robot.general/base_attack_damage" -> "Base melee damage before equipped weapon bonuses.";
            case "robot.builder/placement_min_mj" -> "Minimum energy to place a blueprint block using a Builder robot.";
            case "robot.builder/placement_mj_per_block" -> "Placement energy per block of distance from the Builder machine.";
            case "robot.builder/breaking_min_mj" -> "Minimum energy to excavate a blueprint block.";
            case "robot.builder/breaking_energy_multiplier" -> "Multiplier for the additional hardness-based excavation cost.";
            case "robot.builder/breaking_max_extra_mj" -> "Maximum additional excavation energy per blueprint block.";
            case "robot.general/battery_capacity_mj" -> "Maximum robot battery capacity in MJ. Reducing it may discard excess stored energy.";
            case "robot.general/recharge_reserve_fraction" -> "Fraction of battery reserved for returning to a charger. Actual return estimates may require more.";
            case "robot.general/recharge_completion_margin_mj" -> "Stop the recharge AI this many MJ below full capacity, limited to 5% of the battery.";
            case "robot.general/max_charge_mj_per_tick" -> "Maximum MJ requested and accepted from a docking station per power transfer.";
            case "robot.general/movement_blocks_per_tick" -> "Base flight speed before the individual board movement speed multiplier.";
            case "robot.general/return_reserve_mj" -> "Additional fixed energy reserve in MJ for the return trip.";
            case "robot.general/fluid_capacity_mb" -> "Maximum liquid cargo per robot in millibuckets. Excess fluid already stored may be drained but no more can be inserted.";
            case "robot.general/cargo_slots" -> "Number of transfer inventory slots. Empty robot inventories before decreasing this value.";
            case "robot.general/cargo_stack_limit" -> "Maximum items per robot cargo slot, also limited by the item stack size.";
            case "robot.general/sleep_ticks" -> "Duration of an ordinary sleep cycle in ticks.";
            case "robot.general/sleep_energy_interval_ticks" -> "Ticks between energy charges while sleeping above the recharge reserve.";
            case "robot.general/recharge_retry_ticks" -> "Delay before retrying an unsuccessful recharge attempt.";
            case "robot.actions/movement_mj_per_tick" -> "Base energy cost of movement in MJ per active AI tick, before the board energy multiplier. Free waiting/recovery phases remain free.";
            case "robot.actions/attack_mj_per_tick" -> "Base energy cost of attack in MJ per active AI tick, before the board energy multiplier. Free waiting/recovery phases remain free.";
            case "robot.actions/break_block_mj_per_tick" -> "Base energy cost of break block in MJ per active AI tick, before the board energy multiplier. Free waiting/recovery phases remain free.";
            case "robot.actions/pickup_mj_per_tick" -> "Base energy cost of pickup in MJ per active AI tick, before the board energy multiplier. Free waiting/recovery phases remain free.";
            case "robot.actions/fish_mj_per_tick" -> "Base energy cost of fish in MJ per active AI tick, before the board energy multiplier. Free waiting/recovery phases remain free.";
            case "robot.actions/station_command_mj_per_tick" -> "Base energy cost of station command in MJ per active AI tick, before the board energy multiplier. Free waiting/recovery phases remain free.";
            case "robot.actions/station_search_mj_per_tick" -> "Base energy cost of station search in MJ per active AI tick, before the board energy multiplier. Free waiting/recovery phases remain free.";
            case "robot.actions/block_search_mj_per_tick" -> "Base energy cost of block search in MJ per active AI tick, before the board energy multiplier. Free waiting/recovery phases remain free.";
            case "robot.actions/entity_search_mj_per_tick" -> "Base energy cost of entity search in MJ per active AI tick, before the board energy multiplier. Free waiting/recovery phases remain free.";
            case "robot.actions/harvest_beehive_mj_per_tick" -> "Base energy cost of harvest beehive in MJ per active AI tick, before the board energy multiplier. Free waiting/recovery phases remain free.";
            case "robot.actions/load_items_mj_per_tick" -> "Base energy cost of load items in MJ per active AI tick, before the board energy multiplier. Free waiting/recovery phases remain free.";
            case "robot.actions/unload_items_mj_per_tick" -> "Base energy cost of unload items in MJ per active AI tick, before the board energy multiplier. Free waiting/recovery phases remain free.";
            case "robot.actions/load_fluids_mj_per_tick" -> "Base energy cost of load fluids in MJ per active AI tick, before the board energy multiplier. Free waiting/recovery phases remain free.";
            case "robot.actions/unload_fluids_mj_per_tick" -> "Base energy cost of unload fluids in MJ per active AI tick, before the board energy multiplier. Free waiting/recovery phases remain free.";
            case "robot.actions/pump_mj_per_tick" -> "Base energy cost of pump in MJ per active AI tick, before the board energy multiplier. Free waiting/recovery phases remain free.";
            case "robot.actions/shear_mj_per_tick" -> "Base energy cost of shear in MJ per active AI tick, before the board energy multiplier. Free waiting/recovery phases remain free.";
            case "robot.actions/sleep_mj_per_tick" -> "Base energy cost of sleep in MJ per active AI tick, before the board energy multiplier. Free waiting/recovery phases remain free.";
            case "robot.actions/stripes_mj_per_tick" -> "Base energy cost of stripes in MJ per active AI tick, before the board energy multiplier. Free waiting/recovery phases remain free.";
            case "robot.actions/use_tool_mj_per_tick" -> "Base energy cost of use tool in MJ per active AI tick, before the board energy multiplier. Free waiting/recovery phases remain free.";
            case "robot.actions/logic_mj_per_tick" -> "Base energy cost of logic in MJ per active AI tick, before the board energy multiplier. Free waiting/recovery phases remain free.";
            case "robot.actions/api_task_mj_per_tick" -> "Base energy cost of api task in MJ per active AI tick, before the board energy multiplier. Free waiting/recovery phases remain free.";
            case "robot.actions/harvest_mj_per_tick" -> "Base energy cost of harvest in MJ per active AI tick, before the board energy multiplier. Free waiting/recovery phases remain free.";
            case "robot.actions/plant_mj_per_tick" -> "Base energy cost of plant in MJ per active AI tick, before the board energy multiplier. Free waiting/recovery phases remain free.";
            case "robot.actions/equip_mj_per_tick" -> "Base energy cost of equip in MJ per active AI tick, before the board energy multiplier. Free waiting/recovery phases remain free.";
            case "robot.actions/deliver_mj_per_tick" -> "Base energy cost of deliver in MJ per active AI tick, before the board energy multiplier. Free waiting/recovery phases remain free.";
            case "robot.actions/attack_delay_ticks" -> "Ticks between melee attacks.";
            case "robot.actions/harvest_delay_ticks" -> "Ticks of crop harvesting work before the action.";
            case "robot.actions/plant_delay_ticks" -> "Ticks of planting work before the action.";
            case "robot.actions/beehive_delay_ticks" -> "Ticks before harvesting a beehive.";
            case "robot.actions/shear_delay_ticks" -> "Ticks before shearing a sheep.";
            case "robot.actions/stripes_delay_ticks" -> "Ticks before using an item with the Stripes robot.";
            case "robot.actions/tool_delay_ticks" -> "Ticks before using a tool on a block.";
            case "robot.actions/equip_delay_ticks" -> "Ticks between item equipment transfers.";
            case "robot.actions/load_items_delay_ticks" -> "Ticks between item loading operations.";
            case "robot.actions/unload_items_delay_ticks" -> "Ticks between item unloading operations.";
            case "robot.actions/load_fluids_delay_ticks" -> "Ticks between fluid loading operations.";
            case "robot.actions/unload_fluids_initial_delay_ticks" -> "Initial wait before fluid unloading; after this the robot tries every tick.";
            case "robot.actions/cast_windup_ticks" -> "Ticks the fisher waits before casting its fishing rod.";
            case "robot.actions/breaking_speed_multiplier" -> "Scales block-breaking progress per tick after tool speed and block hardness.";
            case "robot.actions/pump_delay_ticks" -> "Ticks required before extracting a fluid source block.";
            case "robot.actions/fluid_load_mb_per_cycle" -> "Maximum liquid volume in millibuckets transferred per load cycle.";
            case "robot.actions/fluid_unload_mb_per_tick" -> "Maximum liquid volume in millibuckets transferred per unload tick after the initial delay.";
            case "robot.general/block_search_range" -> "Default search radius in blocks for unmarked block targets.";
            case "robot.fisher/search_range_blocks" -> "Maximum radius for searching for fishable water.";
            case "robot.fisher/cast_range_blocks" -> "Maximum cast distance from the fishing target, in blocks.";
            case "robot.shepherd/shear_reach_blocks" -> "Maximum distance to shear a sheep in blocks.";
            case "robot.knight/search_range_blocks" -> "Maximum search radius for this board's entity targets, in blocks.";
            case "robot.butcher/search_range_blocks" -> "Maximum search radius for this board's entity targets, in blocks.";
            case "robot.shepherd/search_range_blocks" -> "Maximum search radius for this board's entity targets, in blocks.";
            case "robot.beekeeper/bottle_batch_size" -> "Maximum glass bottles fetched and equipped as a batch.";
            case "robot.planter/seed_batch_size" -> "Maximum seeds fetched and equipped as a batch.";
            case "robot.builder/max_carried_items" -> "Maximum number of material items requested for one native construction batch.";
            case "robot.builder/source_range_squared" -> "Maximum squared distance to a Builder machine supplying construction jobs (blocks squared).";
            case "robot.builder/retry_delay_ticks" -> "Delay before retrying a failed or unavailable construction job.";
            case "robot.bomber/search_range_blocks" -> "Maximum search radius for valid bombing targets.";
            case "robot.bomber/flying_height_blocks" -> "Height above the selected target used by the bomber.";
            case "robot.bomber/tnt_fuse_ticks" -> "Fuse duration of TNT placed by the bomber, in ticks.";
            case "robot.picker/search_range_blocks" -> "Maximum item pickup search radius in blocks.";
            case "robot.actions/attack_reach_blocks" -> "Maximum melee attack distance, in blocks.";
            case "robot.general/initial_charge_fraction" -> "Fraction of battery charge given to a previously empty robot when its board is integrated.";
            case "machine.buildcraftfactory:pump/battery_capacity_mj" -> "Maximum stored energy in MJ. Empty the buffer before reducing capacity.";
            case "machine.buildcraftfactory:mining_well/battery_capacity_mj" -> "Maximum stored energy in MJ. Empty the buffer before reducing capacity.";
            case "machine.buildcraftbuilders:quarry/battery_capacity_mj" -> "Maximum stored energy in MJ. Empty the buffer before reducing capacity.";
            case "machine.buildcraftfactory:distiller/battery_capacity_mj" -> "Maximum stored energy in MJ. Empty the buffer before reducing capacity.";
            case "machine.buildcraftbuilders:builder/battery_capacity_mj" -> "Maximum stored energy in MJ. Empty the buffer before reducing capacity.";
            case "machine.buildcraftbuilders:filler/battery_capacity_mj" -> "Maximum stored energy in MJ. Empty the buffer before reducing capacity.";
            case "machine.buildcraftfactory:chute/battery_capacity_mj" -> "Maximum stored energy in MJ. Empty the buffer before reducing capacity.";
            case "machine.buildcraftsilicon:laser/battery_capacity_mj" -> "Maximum stored energy in MJ. Empty the buffer before reducing capacity.";
            case "machine.buildcraftbuilders:quarry/max_work_mj_per_tick" -> "Maximum energy spent on work each tick, in MJ/t. Actual consumption depends on available work and energy.";
            case "machine.buildcraftfactory:distiller/max_work_mj_per_tick" -> "Maximum energy spent on work each tick, in MJ/t. Actual consumption depends on available work and energy.";
            case "machine.buildcraftbuilders:builder/max_work_mj_per_tick" -> "Maximum energy spent on work each tick, in MJ/t. Actual consumption depends on available work and energy.";
            case "machine.buildcraftbuilders:filler/max_work_mj_per_tick" -> "Maximum energy spent on work each tick, in MJ/t. Actual consumption depends on available work and energy.";
            case "machine.buildcraftbuilders:quarry/frame_block_energy_mj" -> "Energy required to place one quarry frame block, before the machine energy multiplier.";
            case "machine.buildcraftbuilders:quarry/movement_energy_mj_per_block" -> "Energy required to move the quarry drill one block, before the machine energy multiplier.";
            case "machine.buildcraftfactory:mining_well/max_work_mj_per_tick" -> "Maximum energy spent breaking blocks per tick. 0 = no explicit cap (limited by stored MJ).";
            case "machine.buildcraftfactory:pump/max_work_mj_per_tick" -> "Maximum energy drawn for pumping per tick. 0 = no explicit cap; the pump may also borrow energy from its quarry host.";
            case "machine.buildcraftfactory:distiller/input_tank_capacity_mb" -> "Capacity of the distiller input tank in millibuckets.";
            case "machine.buildcraftfactory:distiller/gas_tank_capacity_mb" -> "Capacity of the gas output tank in millibuckets.";
            case "machine.buildcraftfactory:distiller/liquid_tank_capacity_mb" -> "Capacity of the liquid output tank in millibuckets.";
            case "machine.buildcraftfactory:heat_exchanger/tank_capacity_mb" -> "Capacity of each heat exchanger input/output tank in millibuckets.";
            case "machine.buildcraftfactory:flood_gate/tank_capacity_mb" -> "Capacity of the flood gate internal tank in millibuckets.";
            case "machine.buildcraftfactory:tank/tank_capacity_mb" -> "Capacity of one standard tank block in millibuckets. Addon tanks with explicit capacities are unaffected.";
            case "machine.buildcraftbuilders:builder/fluid_tank_capacity_mb" -> "Capacity of each of the four builder fluid tanks in millibuckets.";
            case "machine.buildcraftfactory:heat_exchanger/warmup_ticks" -> "Ticks required to reach operating temperature, and to cool down from full progress.";
            case "machine.buildcraftfactory:heat_exchanger/throughput_1_sections_mb_per_tick" -> "Maximum input volume per side per tick with 1 middle section(s). Heat and recipe ratios are still conserved.";
            case "machine.buildcraftfactory:heat_exchanger/throughput_2_sections_mb_per_tick" -> "Maximum input volume per side per tick with 2 middle section(s). Heat and recipe ratios are still conserved.";
            case "machine.buildcraftfactory:heat_exchanger/throughput_3_sections_mb_per_tick" -> "Maximum input volume per side per tick with 3 middle section(s). Heat and recipe ratios are still conserved.";
            case "machine.buildcraftfactory:flood_gate/fill_interval_ticks" -> "Ticks between attempts to place a fluid source.";
            case "machine.buildcraftfactory:flood_gate/max_distance_blocks" -> "Maximum distance from the flood gate to a fill target.";
            case "machine.buildcraftfactory:chute/pickup_items_per_cycle" -> "Maximum number of dropped items picked up in one extraction cycle.";
            case "machine.buildcraftfactory:chute/pickup_energy_mj" -> "Energy required for one item pickup cycle.";
            case "machine.buildcraftfactory:chute/gravity_mj_per_tick" -> "Passive extraction progress per tick when the chute faces up, in MJ/t.";
            case "machine.buildcraftfactory:chute/pickup_range_blocks" -> "Distance beyond the chute intake face searched for dropped items.";
            case "machine.buildcraftfactory:chute/output_items_per_destination" -> "Maximum items sent to each adjacent inventory per tick.";
            case "machine.buildcraftfactory:auto_workbench/passive_mj_per_tick" -> "Passive crafting progress gained each tick without external power.";
            case "machine.buildcraftfactory:auto_workbench/craft_energy_mj" -> "Total progress energy required for one automatic crafting operation.";
            case "machine.buildcraftfactory:auto_workbench/idle_loss_mj_per_tick" -> "Energy progress lost per tick while no recipe can be crafted.";
            case "machine.buildcraftsilicon:laser/target_range_blocks" -> "Maximum distance the laser scans for valid tables in its facing cone.";
            case "machine.buildcraftsilicon:laser/max_output_mj_per_tick" -> "Maximum energy transmitted by one laser per tick.";
            case "machine.buildcraftsilicon:advanced_crafting_table/craft_energy_mj" -> "Energy required to craft one recipe in the advanced crafting table.";
            case "machine.buildcraftsilicon:charging_table/energy_per_fe_mj" -> "MJ required to charge one FE into an item.";
            case "machine.buildcraftsilicon:charging_table/max_charge_fe_per_tick" -> "Maximum FE inserted into a chargeable item per tick; default permits the item to set its own limit.";
            case "machine.buildcraftbuilders:builder/checks_per_tick" -> "Number of normal block checks per tick during construction.";
            case "machine.buildcraftbuilders:builder/initial_checks_per_tick" -> "Number of block checks per tick while discovering unknown work.";
            case "machine.buildcraftbuilders:builder/max_queued_tasks" -> "Maximum simultaneous queued placement or removal tasks. Existing tasks finish if this limit is lowered.";
            case "machine.buildcraftbuilders:builder/progress_per_mj" -> "Construction progress per MJ spent. Higher values reduce actual energy consumption; already reserved energy is tracked separately.";
            case "machine.buildcraftbuilders:builder/placement_energy_mj_per_block" -> "Base placement energy per block of distance from the machine. Work at zero distance remains free.";
            case "machine.buildcraftbuilders:builder/breaking_energy_multiplier" -> "Multiplier for the shared block-breaking cost before construction efficiency.";
            case "machine.buildcraftbuilders:filler/checks_per_tick" -> "Number of normal block checks per tick during construction.";
            case "machine.buildcraftbuilders:filler/initial_checks_per_tick" -> "Number of block checks per tick while discovering unknown work.";
            case "machine.buildcraftbuilders:filler/max_queued_tasks" -> "Maximum simultaneous queued placement or removal tasks. Existing tasks finish if this limit is lowered.";
            case "machine.buildcraftbuilders:filler/progress_per_mj" -> "Construction progress per MJ spent. Higher values reduce actual energy consumption; already reserved energy is tracked separately.";
            case "machine.buildcraftbuilders:filler/placement_energy_mj_per_block" -> "Base placement energy per block of distance from the machine. Work at zero distance remains free.";
            case "machine.buildcraftbuilders:filler/breaking_energy_multiplier" -> "Multiplier for the shared block-breaking cost before construction efficiency.";
            case "machine.buildcraftbuilders:builder/entity_required_buffer_fraction" -> "Minimum fraction of the Builder battery required before legacy entity placement or removal (no additional charge).";
            case "machine.buildcraftbuilders:builder/entity_action_energy_mj" -> "Energy required for one blueprint entity placement/removal action.";
            case "machine.buildcraftrobotics:robot_processor/battery_capacity_mj" -> "Energy buffer of the robot control panel in MJ.";
            case "machine.buildcraftrobotics:robot_processor/base_mj_per_tick" -> "Base panel consumption when at least one linked robot is loaded.";
            case "machine.buildcraftrobotics:robot_processor/per_robot_mj_per_tick" -> "Extra panel consumption per loaded linked robot each tick.";
            case "machine.mining/base_energy_mj_per_hardness" -> "MJ charged per (block hardness + 1), before mining and machine multipliers.";
            case "machine.buildcraftfactory:pump/stop_fill_fraction" -> "Pause extraction when the tank is above this fraction of its capacity. 0.5 = half full; 1 = full.";
            case "machine.buildcraftfactory:distiller/full_power_buffer_fraction", "machine.buildcraftsilicon:laser/full_power_buffer_fraction" -> "Fraction of the battery at which the work-rate ramp reaches full output. 0.5 = half capacity.";
            default -> null;
        };
    }

    private void writeAtomic(Path target, String text) throws IOException {
        Path temp = Files.createTempFile(directory, target.getFileName().toString(), ".tmp");
        try {
            Files.writeString(temp, text, StandardCharsets.UTF_8);
            try { Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
            catch (AtomicMoveNotSupportedException ignored) {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally { Files.deleteIfExists(temp); }
    }

    public List<String> warnings() { return snapshot.warnings; }
    public boolean enabled(FileKind kind) { return snapshot.enabled.getOrDefault(kind, false); }
    public double decimal(FileKind kind, String section, String key, double fallback) {
        Snapshot current = snapshot;
        return current.values.getOrDefault(path(kind, section, key), fallback);
    }
    public int integer(FileKind kind, String section, String key, int fallback) {
        return (int) decimal(kind, section, key, fallback);
    }
}
