import buildcraft.lib.balance.BalanceIni;
import buildcraft.lib.balance.BalanceIni.FileKind;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Properties;

public class BalanceIniTester {
    private static final String PUMP = "buildcraft:balance/machine/buildcraftfactory/pump/energy_per_bucket_mj";
    private static final String PICKER = "buildcraft:balance/robot/picker/movement_speed_multiplier";
    private static void expect(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
    private static String read(Path p) throws Exception { return Files.readString(p); }
    private static void edit(Path p, String oldValue, String newValue) throws Exception {
        String source = read(p); expect(source.contains(oldValue), "Missing source string: " + oldValue);
        Files.writeString(p, source.replace(oldValue, newValue));
    }
    private static void properties(Path file, String... pairs) throws Exception {
        Files.createDirectories(file.getParent()); Properties props = new Properties();
        for (int i = 0; i < pairs.length; i += 2) props.setProperty(pairs[i], pairs[i + 1]);
        try (var writer = Files.newBufferedWriter(file)) { props.store(writer, "legacy"); }
    }
    private static void values(BalanceIni ini, int pump, double picker) {
        expect(ini.integer(FileKind.MACHINES, "machine.buildcraftfactory:pump", "energy_per_bucket_mj", 10) == pump, "Wrong pump energy");
        expect(ini.decimal(FileKind.ROBOTS, "robot.picker", "movement_speed_multiplier", 1) == picker, "Wrong robot speed");
        expect(ini.editorValues().get(PUMP).equals(Integer.toString(pump)), "Wrong editor pump value");
        expect(ini.editorValues().get(PICKER).equals(Double.toString(picker)), "Wrong editor robot value");
        expect(ini.editorValues().size() == BalanceIni.runtimeParameters().size(), "Incomplete editor schema");
    }
    private static void migration() throws Exception {
        Path dir = Files.createTempDirectory("bcce-balance-migration-");
        Path oldMachines = dir.resolve("buildcraft-machines.ini"), oldRobots = dir.resolve("buildcraft-robots.ini");
        Path defaults = dir.resolve("buildcraft/server-defaults.properties"), world = dir.resolve("world/buildcraft/configuration.properties");
        String oldMachineText = "[meta]\nschema_version = 1\nmodpack_mode = false\n; user comment\n[machine.buildcraftfactory:pump]\nenergy_per_bucket_mj = 55\n";
        String oldRobotText = "[meta]\nschema_version = 1\nuse_config = false\n[robot.picker]\nmovement_speed_multiplier = 5\n";
        Files.writeString(oldMachines, oldMachineText); Files.writeString(oldRobots, oldRobotText);
        properties(defaults, PUMP, "30", PICKER, "2"); properties(world, PUMP, "44", PICKER, "3");
        BalanceIni ini = new BalanceIni(dir); ini.load(); values(ini, 55, 5);
        expect(!ini.migrateDedicatedWorld(world), "Existing INIs win over old world");
        expect(read(oldMachines).equals(oldMachineText) && read(oldRobots).equals(oldRobotText), "Historical source files preserved");
        expect(!read(dir.resolve("buildcraft").resolve(FileKind.MACHINES.name)).contains("modpack_mode"), "Old shared switch removed");
        expect(!read(dir.resolve("buildcraft").resolve(FileKind.ROBOTS.name)).contains("use_config"), "Old per-file switch removed");
        Path fresh = Files.createTempDirectory("bcce-balance-fresh-");
        BalanceIni generated = new BalanceIni(fresh); generated.load(); values(generated, 10, 1);
        expect(generated.migrateDedicatedWorld(world), "World migration for new INIs"); values(generated, 44, 3);
        expect(!generated.migrateDedicatedWorld(world), "World migration is one-time");
        Path only = Files.createTempDirectory("bcce-balance-properties-");
        properties(only.resolve("buildcraft/server-defaults.properties"), PUMP, "35", PICKER, "2.5");
        BalanceIni imported = new BalanceIni(only); imported.load(); values(imported, 35, 2.5);
        edit(only.resolve("buildcraft").resolve(FileKind.MACHINES.name), "energy_per_bucket_mj = 35", "energy_per_bucket_mj = 99");
        expect(imported.migrateDedicatedWorld(world), "Unedited newly generated robot file may migrate"); values(imported, 99, 3);
        BalanceIni restarted = new BalanceIni(only); restarted.load(); values(restarted, 99, 3);
        expect(!restarted.migrateDedicatedWorld(world), "Restart never imports stale world overrides again");
        Path nativeConfig = Files.createTempDirectory("bcce-balance-native-");
        Files.writeString(nativeConfig.resolve("buildcraftcore-common.toml"), "pumpMaxDistance = 42\npumpsConsumeWater = true\n");
        Files.writeString(nativeConfig.resolve("buildcraftbuilders-common.toml"), "quarryMaxTasksPerTick = 7\n");
        BalanceIni nativeIni = new BalanceIni(nativeConfig); nativeIni.load();
        expect(nativeIni.integer(FileKind.MACHINES, "machine.buildcraftfactory:pump", "max_distance_blocks", 64) == 42, "Native migration active");
        expect(nativeIni.integer(FileKind.MACHINES, "machine.buildcraftfactory:pump", "consume_water_sources", 0) == 1, "Native bool migration active");
        expect(nativeIni.integer(FileKind.MACHINES, "machine.buildcraftbuilders:quarry", "max_tasks_per_tick", 4) == 7, "Native quarry migration active");
    }
    private static void synchronization() throws Exception {
        Path dir = Files.createTempDirectory("bcce-balance-sync-"); Path canonical = dir.resolve("buildcraft");
        Path rootMachines = dir.resolve(FileKind.MACHINES.name), rootRobots = dir.resolve(FileKind.ROBOTS.name);
        String machineText = "abbcbd = 100\r\n[meta]\r\nuse_config = TRUE\r\nbcce_version = 8.0.23\r\n"
            + "[machine.buildcraftfactory:pump]\r\n; user comment\r\n  energy_per_bucket_mj   =   055  \r\n"
            + "abbcbd = 100\r\nabbcbd = 101\r\n[machine.buildcraftfactory:distiller]\r\nwork_speed_multiplier = 9\r\n"
            + "[machine.buildcraftfactory:pump]\r\ntank_capacity_mb = 24000\r\n[obsolete]\r\nunused = 3\r\n";
        String robotText = "[meta]\nuse_config = false\n[robot.picker]\nmovement_speed_multiplier = 3.250\nenergy_cost_multiplier = INVALID\nabbcbd = 100\n[robot.obsolete]\nenergy_cost_multiplier = 100\n";
        Files.writeString(rootMachines, machineText); Files.writeString(rootRobots, robotText);
        properties(canonical.resolve("server-defaults.properties"), PUMP, "23");
        Path world = dir.resolve("world/buildcraft/configuration.properties"); properties(world, PUMP, "44");
        BalanceIni ini = new BalanceIni(dir); ini.load(); values(ini, 55, 3.25);
        Path machines = canonical.resolve(FileKind.MACHINES.name), robots = canonical.resolve(FileKind.ROBOTS.name);
        expect(!Files.exists(rootMachines) && !Files.exists(rootRobots), "Relocate misplaced files");
        expect(!ini.migrateDedicatedWorld(world), "Relocated files win over legacy overrides");
        String machine = read(machines), robot = read(robots);
        expect(machine.contains("  energy_per_bucket_mj   =   055  \r\n"), "Preserve exact assignment and CRLF");
        expect(!machine.contains("use_config") && !robot.contains("use_config") && machine.contains("; user comment") && machine.contains("tank_capacity_mb = 24000"), "Remove switches; preserve assignments");
        expect(robot.contains("movement_speed_multiplier = 3.250") && robot.contains("energy_cost_multiplier = INVALID"), "Retain existing valid and invalid assignments");
        expect(ini.decimal(FileKind.ROBOTS, "robot.picker", "energy_cost_multiplier", 7) == 1, "Invalid individual value uses default");
        expect(!machine.contains("abbcbd") && !robot.contains("abbcbd") && !machine.contains("[obsolete]") && !robot.contains("[robot.obsolete]") && !machine.contains("work_speed_multiplier = 9") && machine.contains("[machine.buildcraftfactory:distiller]"), "Remove unknown and unused keys and sections");
        expect(machine.contains("schema_version = 1") && robot.contains("schema_version = 1"), "Add metadata");
        expect(machine.contains("max_distance_blocks = 64") && machine.contains("[machine.buildcraftbuilders:quarry]") && robot.contains("[robot.carrier]"), "Generate missing keys and sections");
        expect(machine.lines().filter(line -> line.startsWith("max_distance_blocks =")).count() == 3, "Repeated sections cannot duplicate keys");
        for (FileKind kind : FileKind.values()) {
            long active = BalanceIni.runtimeParameters().stream().filter(p -> p.file() == kind).count();
            long assignments = read(canonical.resolve(kind.name)).lines().filter(line -> !line.strip().startsWith(";") && !line.strip().startsWith("#") && line.contains("=")).count();
            expect(assignments == active + 1, "Exactly active settings plus schema version: " + kind);
        }
        try (var files = Files.list(canonical)) {
            var backups = files.filter(p -> p.toString().endsWith(".bak")).toList();
            expect(backups.size() == 2, "Back up each modified INI");
            expect(backups.stream().anyMatch(p -> { try { return read(p).equals(machineText); } catch (Exception e) { throw new RuntimeException(e); } }), "Backup preserves original bytes");
        }
        var time = Files.getLastModifiedTime(machines); ini.load();
        expect(read(machines).equals(machine) && read(robots).equals(robot) && Files.getLastModifiedTime(machines).equals(time), "Do not rewrite clean INIs");
        Files.writeString(rootMachines, machineText.replace("055", "099")); new BalanceIni(dir).load();
        expect(read(machines).equals(machine) && read(rootMachines).contains("099"), "Canonical file wins; preserve duplicate old file");
        expect(ini.stageEditorChanges(Map.of(PUMP, "55")).isEmpty(), "Same numeric value does not change formatting");
        var staged = ini.stageEditorChanges(Map.of(PUMP, "77", PICKER, "2.75"));
        expect(staged.size() == 2 && staged.get(machines).contains("energy_per_bucket_mj = 77") && staged.get(robots).contains("movement_speed_multiplier = 2.75"), "Stage both changed files");
        expect(read(machines).equals(machine) && read(robots).equals(robot), "Staging must not write");
        expect(staged.get(machines).contains("tank_capacity_mb = 24000") && staged.get(robots).contains("energy_cost_multiplier = INVALID"), "Leave unrelated assignments alone");
        edit(robots, "schema_version = 1", "schema_version = 9"); String unsupported = read(robots);
        try { ini.load(); throw new AssertionError("Accepted unsupported schema"); } catch (IOException expected) {}
        expect(read(robots).equals(unsupported) && read(machines).equals(machine), "Unsupported version does not rewrite files"); values(ini, 55, 3.25);
        Files.writeString(robots, ""); ini.load(); values(ini, 55, 1);
        expect(read(robots).contains("[meta]") && read(robots).contains("[robot.builder]") && !read(robots).contains("use_config"), "Recreate missing schema in empty INI");
        Files.writeString(robots, read(robots) + "\n[robot.picker]\nmovement_speed_multiplier = 2\n");
        try { ini.load(); throw new AssertionError("Accepted duplicate active key"); } catch (IOException expected) {}
        values(ini, 55, 1);
    }
    public static void main(String[] args) throws Exception {
        migration(); synchronization(); System.out.println("Balance INI migration, synchronization and staging passed");
    }
}
