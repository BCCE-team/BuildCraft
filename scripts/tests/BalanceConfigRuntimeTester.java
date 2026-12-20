import buildcraft.api.v2.config.ConfigDefinition;
import buildcraft.api.v2.config.ConfigDefinition.*;
import buildcraft.lib.balance.BalanceConfig;
import buildcraft.lib.balance.BalanceIni;
import buildcraft.lib.internal.config.ConfigurationRegistry;
import buildcraft.lib.net.ConfigurationWire;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Exercise the real editor registry, INI files and effective gameplay values. */
public class BalanceConfigRuntimeTester {
    private static final String PANEL = ConfigurationRegistry.ROBOT_PANEL_ENABLED;
    private static final String LEGACY_PANEL = "buildcraft:balance/robot/panel/enabled";
    private static final String PUMP = "buildcraft:balance/machine/buildcraftfactory/pump/energy_per_bucket_mj";
    private static final String LASER = "buildcraft:balance/machine/buildcraftsilicon/laser/max_output_mj_per_tick";
    private static final String FILLER = "buildcraft:balance/machine/buildcraftbuilders/filler/progress_per_mj";
    private static final String PICKER = "buildcraft:balance/robot/picker/movement_speed_multiplier";
    private static final String RETIRED = "buildcraft:balance/machine/buildcraftfactory/distiller/work_speed_multiplier";
    private static final String ADDON = "example:balance/machine/capacity";
    private static final String OTHER = "buildcrafttransport:general/pipes/baseFeRate";
    private static final Path DIRECTORY = Path.of("config/buildcraft");
    private static final Path MACHINES = DIRECTORY.resolve(BalanceIni.FileKind.MACHINES.name), ROBOTS = DIRECTORY.resolve(BalanceIni.FileKind.ROBOTS.name), DEFAULTS = DIRECTORY.resolve("server-defaults.properties");
    private static void eq(Object actual, Object expected) { if (!Objects.equals(actual, expected)) throw new AssertionError(actual + " != " + expected); }
    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
    private static void props(Path p, Map<String,String> values) throws Exception {
        Files.createDirectories(p.getParent()); Properties properties = new Properties(); properties.putAll(values);
        try (var w = Files.newBufferedWriter(p)) { properties.store(w, "legacy"); }
    }
    private static Properties props(Path p) throws Exception {
        Properties properties = new Properties(); try (var r = Files.newBufferedReader(p)) { properties.load(r); } return properties;
    }
    private static void noBalance(Path p) throws Exception {
        check(props(p).stringPropertyNames().stream().noneMatch(s -> s.startsWith("buildcraft:balance/machine/") || s.startsWith("buildcraft:balance/robot/")), "Old balance survived in " + p);
    }
    private static ConfigDefinition def(String id) { return new ConfigDefinition(id, Section.BALANCE, List.of("Test"), Scope.SERVER, Kind.INTEGER, "8", 1, 1000, List.of(), "n", "d", "t", "N", "D", "T", ApplyPolicy.WORLD_RESTART); }
    private static void values(ConfigurationRegistry reg, String savedPump, String savedPicker, int effectivePump, double effectivePicker) {
        var snapshot = reg.snapshot(Scope.SERVER);
        eq(snapshot.values().get(PUMP), savedPump); eq(snapshot.values().get(PICKER), savedPicker);
        eq(snapshot.effective().get(PUMP), Integer.toString(effectivePump)); eq(snapshot.effective().get(PICKER), Double.toString(effectivePicker));
        eq(BalanceConfig.machineInt("buildcraftfactory:pump", "energy_per_bucket_mj", 10), effectivePump);
        eq(BalanceConfig.robot("buildcraft:boardRobotPicker", "movement_speed_multiplier", 1), effectivePicker);
    }
    private static void commit(ConfigurationRegistry reg, Map<String,String> changes, boolean offline) throws Exception {
        long revision = reg.snapshot(Scope.SERVER).revision();
        if (offline) reg.commitLocalDefaults(revision, changes); else reg.commit(Scope.SERVER, revision, changes);
    }
    public static void main(String[] args) throws Exception {
        String mode = args[0];
        if (mode.equals("switches")) {
            String machineSwitch = ConfigurationRegistry.MACHINE_BALANCE_SWITCH;
            String robotSwitch = ConfigurationRegistry.ROBOT_BALANCE_SWITCH;
            Files.createDirectories(DIRECTORY);
            Files.writeString(MACHINES, "[meta]\nuse_config = false\n[machine.buildcraftfactory:pump]\nenergy_per_bucket_mj = 55\n");
            Files.writeString(ROBOTS, "[robot.picker]\nmovement_speed_multiplier = 3.25\n");
            BalanceConfig.initialize(); var reg = ConfigurationRegistry.INSTANCE;
            values(reg, "55", "3.25", 10, 3.25);
            eq(reg.value(machineSwitch).orElseThrow(), "false"); eq(reg.value(robotSwitch).orElseThrow(), "true");
            eq(reg.value(PUMP).orElseThrow(), "10");
            eq(BalanceConfig.machine("buildcraftfactory:pump", "energy_per_bucket_mj", 999), 999.0);
            eq(reg.definitions().stream().filter(d -> d.id().equals(machineSwitch)).findFirst().orElseThrow().applyPolicy(), ApplyPolicy.WORLD_RESTART);
            reg.persistDefaults(); noBalance(DEFAULTS);
            // Cancel/reject paths cannot activate the switch. Saving takes effect only at a world boundary.
            commit(reg, Map.of(machineSwitch,"true", PUMP,"65", robotSwitch,"false"), true);
            values(reg,"65","3.25",10,3.25);
            eq(reg.snapshot(Scope.SERVER).values().get(machineSwitch),"true");
            eq(reg.snapshot(Scope.SERVER).effective().get(machineSwitch),"false");
            reg.openLocalWorld(); values(reg,"65","3.25",65,1.0);
            eq(reg.value(robotSwitch).orElseThrow(),"false"); eq(reg.value(PICKER).orElseThrow(),"1.0");
            commit(reg,Map.of(machineSwitch,"false",robotSwitch,"true"),false);
            values(reg,"65","3.25",65,1.0); reg.closeWorld(); reg.openLocalWorld();
            values(reg,"65","3.25",10,3.25); reg.closeWorld(); noBalance(DEFAULTS);
            check(Files.readString(MACHINES).contains("use_config = false") && Files.readString(MACHINES).contains("energy_per_bucket_mj = 65"), "Disabled machine values lost");
            check(Files.readString(ROBOTS).contains("use_config = true"), "Robot switch not persisted");
            var ini = new BalanceIni(Path.of("config")); ini.load();
            check(!ini.enabled(BalanceIni.FileKind.MACHINES) && ini.enabled(BalanceIni.FileKind.ROBOTS), "Explicit switch lost on disk reload");
            System.out.println("Independent balance switches, staged edits and world restart passed"); return;
        }
        if (mode.equals("default-off")) {
            BalanceConfig.initialize(); var reg = ConfigurationRegistry.INSTANCE;
            values(reg,"10","1.0",10,1.0);
            eq(reg.value(ConfigurationRegistry.MACHINE_BALANCE_SWITCH).orElseThrow(),"false");
            eq(reg.value(ConfigurationRegistry.ROBOT_BALANCE_SWITCH).orElseThrow(),"false");
            eq(reg.value(PANEL).orElseThrow(), "true");
            check(BalanceConfig.robotPanelEnabled(), "Fresh defaults must enable the robot panel");
            reg.openWorld(Path.of("new-world"));
            check(BalanceConfig.robotPanelEnabled(), "A new world without an override must enable the robot panel");
            reg.closeWorld();
            eq(BalanceConfig.machine("buildcraftfactory:pump", "energy_per_bucket_mj", 123),123.0);
            eq(BalanceConfig.robot("picker", "movement_speed_multiplier", 7),7.0);
            System.out.println("Fresh built-in balance passed"); return;
        }
        if (mode.equals("restart")) {
            BalanceConfig.initialize(); var reg = ConfigurationRegistry.INSTANCE;
            values(reg, "88", "4.0", 88, 4.0); noBalance(DEFAULTS); check(!BalanceConfig.robotPanelEnabled(), "Panel disable lost on restart");
            reg.openWorld(Path.of("world2")); values(reg, "88", "4.0", 88, 4.0); reg.closeWorld();
            System.out.println("Restart persistence passed"); return;
        }
        if (mode.equals("panel-migration") || mode.equals("panel-precedence")) {
            boolean precedence = mode.equals("panel-precedence");
            Files.createDirectories(DIRECTORY);
            Files.writeString(ROBOTS, "[meta]\nschema_version = 1\n[robot.picker]\nmovement_speed_multiplier = 3.250\n[robot.panel]\nenabled = false\n[robot.general]\n; user comment\nbattery_capacity_mj = 02000\n");
            props(DEFAULTS, precedence ? Map.of(PANEL, "true", LEGACY_PANEL, "false", OTHER, "12") : Map.of(OTHER, "12"));
            BalanceConfig.initialize(); var reg = ConfigurationRegistry.INSTANCE;
            check(BalanceConfig.robotPanelEnabled() == precedence, "Legacy toggle migration/precedence failed");
            eq(props(DEFAULTS).getProperty(PANEL), Boolean.toString(precedence));
            eq(props(DEFAULTS).getProperty(OTHER), "12"); noBalance(DEFAULTS);
            String ini = Files.readString(ROBOTS);
            check(!ini.contains("[robot.panel]"), "Obsolete panel section survived");
            check(ini.indexOf("[robot.general]") < ini.indexOf("[robot.picker]"), "General not first in existing INI");
            check(ini.contains("; user comment\nbattery_capacity_mj = 02000") && ini.contains("movement_speed_multiplier = 3.250"), "User values or comments changed");
            new BalanceIni(Path.of("config")).load(); eq(Files.readString(ROBOTS), ini);
            reg.persistDefaults();
            Path world = Path.of("world/buildcraft/configuration.properties");
            props(world, Map.of(LEGACY_PANEL, Boolean.toString(!precedence)));
            reg.openWorld(Path.of("world"));
            check(BalanceConfig.robotPanelEnabled() != precedence, "Legacy world override ignored");
            eq(props(world).getProperty(PANEL), Boolean.toString(!precedence)); noBalance(world);
            String unchangedIni = Files.readString(ROBOTS);
            commit(reg, Map.of(PANEL, Boolean.toString(precedence)), false);
            check(BalanceConfig.robotPanelEnabled() != precedence, "Toggle became effective without restart");
            eq(Files.readString(ROBOTS), unchangedIni);
            reg.closeWorld(); reg.openWorld(Path.of("world"));
            check(BalanceConfig.robotPanelEnabled() == precedence, "World override not saved");
            reg.closeWorld(); reg.openWorld(Path.of("different"));
            check(BalanceConfig.robotPanelEnabled() == precedence, "New world did not inherit defaults"); reg.closeWorld();
            // Make the first world explicitly differ from the default, then switch worlds.
            reg.openWorld(Path.of("world")); commit(reg, Map.of(PANEL, Boolean.toString(!precedence)), false); reg.closeWorld();
            reg.openWorld(Path.of("world")); check(BalanceConfig.robotPanelEnabled() != precedence, "World toggle lost"); reg.closeWorld();
            reg.openWorld(Path.of("different")); check(BalanceConfig.robotPanelEnabled() == precedence, "World toggle leaked to other world"); reg.closeWorld();
            System.out.println("Panel migration, General ordering and world isolation passed"); return;
        }
        if (mode.equals("fresh")) {
            props(DEFAULTS, Map.of(PUMP,"25", PICKER,"2.5", RETIRED,"4", OTHER,"12"));
            props(Path.of("world/buildcraft/configuration.properties"), Map.of(PUMP,"45", PICKER,"3.5", RETIRED,"8", ADDON,"22"));
            BalanceConfig.initialize(); var reg = ConfigurationRegistry.INSTANCE;
            values(reg, "25", "2.5", 25, 2.5); noBalance(DEFAULTS);
            reg.persistDefaults(); reg.openWorld(Path.of("world")); values(reg, "45", "3.5", 45, 3.5);
            noBalance(Path.of("world/buildcraft/configuration.properties")); eq(props(Path.of("world/buildcraft/configuration.properties")).getProperty(ADDON), "22");
            reg.closeWorld(); reg.openWorld(Path.of("other")); values(reg, "45", "3.5", 45, 3.5); reg.closeWorld();
            System.out.println("First-world migration passed"); return;
        }
        Files.createDirectories(DIRECTORY);
        Files.writeString(MACHINES, "[meta]\nuse_config = true\n[machine.buildcraftfactory:pump]\n  energy_per_bucket_mj = 055  \n; user comment\ntank_capacity_mb = 24000\n");
        Files.writeString(ROBOTS, "[meta]\nuse_config = true\n[robot.picker]\nmovement_speed_multiplier = 3.250\nenergy_cost_multiplier = 1.50\n");
        props(DEFAULTS, Map.of(PUMP,"20", PICKER,"2", RETIRED,"3", OTHER,"12", ADDON,"10", "absent:option", "keep"));
        var reg = ConfigurationRegistry.INSTANCE; reg.register(def(OTHER), null); reg.registerAddon(def(ADDON));
        BalanceConfig.initialize(); reg.freezeSchema(); values(reg,"55","3.25",55,3.25); noBalance(DEFAULTS);
        eq(props(DEFAULTS).getProperty("absent:option"),"keep"); eq(props(DEFAULTS).getProperty(OTHER),"12"); eq(props(DEFAULTS).getProperty(ADDON),"10");
        eq(reg.definitions().stream().filter(d -> d.id().startsWith("buildcraft:balance/")).count(), (long) BalanceIni.runtimeParameters().size() + 2);
        for (var p : BalanceIni.runtimeParameters()) {
            var d = reg.definitions().stream().filter(entry -> entry.id().equals(p.id())).findFirst().orElseThrow();
            eq(d.section(),Section.BALANCE); eq(d.scope(),Scope.SERVER); eq(d.applyPolicy(),ApplyPolicy.WORLD_RESTART);
            eq(d.category().get(0), p.file()==BalanceIni.FileKind.MACHINES?"Machines":"Robots");
        }
        check(reg.value(RETIRED).isEmpty(),"Retired setting registered");
        check(Files.readString(MACHINES).contains("use_config = true") && Files.readString(ROBOTS).contains("use_config = true"), "Switches not persisted");
        reg.persistDefaults(); noBalance(DEFAULTS);
        String originalProps=Files.readString(DEFAULTS), robotOriginal=Files.readString(ROBOTS);
        // Exercise all new schema values against the cached effective gameplay path.
        for (var entry : BalanceIni.runtimeParameters()) {
            if (entry.file() != BalanceIni.FileKind.MACHINES) continue;
            String machine = entry.section().substring("machine.".length());
            eq(BalanceConfig.machine(machine, entry.key(), -999), Double.parseDouble(reg.value(entry.id()).orElseThrow()));
        }
        eq(BalanceConfig.machineMj("buildcraftsilicon:laser", "max_output_mj_per_tick", 0), 6_400_000L);
        eq(BalanceConfig.rampedPower(6_400_000L, 0, 1_024_000_000L, .5), 80_000L);
        eq(BalanceConfig.rampedPower(10_000_000_000L, 100_000_000_000L, 1_000_000_000_000L, .5), 2_200_000_000L);
        eq(BalanceConfig.rampedPower(100, 50, 100, .5), 100L);
        eq(BalanceConfig.rampedPower(0, 0, 0, .5), 0L);
        eq(BalanceConfig.scaleEnergy("buildcraftsilicon:assembly_table", "energy_cost_multiplier", Long.MAX_VALUE-1), Long.MAX_VALUE-1);
        commit(reg,Map.of(PUMP,"65", LASER,"12.5", FILLER,"4"),true); values(reg,"65","3.25",55,3.25);
        eq(Files.readString(DEFAULTS),originalProps); eq(Files.readString(ROBOTS),robotOriginal);
        check(Files.readString(MACHINES).contains("tank_capacity_mb = 24000") && Files.readString(MACHINES).contains("; user comment"),"Other INI values lost");
        eq(BalanceConfig.machineMj("buildcraftsilicon:laser", "max_output_mj_per_tick", 0), 6_400_000L);
        check(Files.readString(MACHINES).contains("max_output_mj_per_tick = 12.5"),"New setting not stored in INI");
        reg.openLocalWorld(); values(reg,"65","3.25",65,3.25);
        eq(BalanceConfig.machineMj("buildcraftsilicon:laser", "max_output_mj_per_tick", 0), 12_500_000L);
        eq(BalanceConfig.machineInt("buildcraftbuilders:filler", "progress_per_mj", 0), 4);
        eq(BalanceConfig.machineInt("buildcraftbuilders:builder", "progress_per_mj", 0), 2);
        String panel = PANEL;
        String capacity = "buildcraft:balance/robot/general/battery_capacity_mj";
        String movement = "buildcraft:balance/robot/actions/movement_mj_per_tick";
        var panelDef = reg.definitions().stream().filter(d -> d.id().equals(panel)).findFirst().orElseThrow();
        eq(panelDef.kind(), Kind.BOOLEAN); eq(panelDef.section(), Section.WORLD); eq(panelDef.scope(), Scope.SERVER);
        eq(panelDef.applyPolicy(), ApplyPolicy.WORLD_RESTART); eq(panelDef.category(), List.of("Operating Modes", "Robotics"));
        check(reg.value(LEGACY_PANEL).isEmpty(), "Legacy balance toggle still registered");
        check(BalanceConfig.robotPanelEnabled(), "Panel must default to enabled");
        eq(BalanceConfig.robotCapacity(), 100000);
        eq(BalanceConfig.robotMovementCost("picker"), 5);
        eq(BalanceConfig.robotPlacementCost(2), 20);
        eq(BalanceConfig.robotExcavationCost(2, 15), 35);
        commit(reg, Map.of(panel,"false", capacity,"2000", movement,"0.06"), false);
        check(BalanceConfig.robotPanelEnabled(), "Change applied before world restart");
        eq(props(DEFAULTS).getProperty(PANEL), "false");
        check(!Files.readString(ROBOTS).contains("[robot.panel]"), "Toggle still stored in balance INI");
        noBalance(DEFAULTS);
        reg.closeWorld(); reg.openLocalWorld();
        check(!BalanceConfig.robotPanelEnabled(), "Disabled panel not effective");
        eq(BalanceConfig.robotCapacity(), 200000);
        eq(BalanceConfig.robotMovementCost("picker"), 9);
        long rev=reg.snapshot(Scope.SERVER).revision();
        commit(reg,Map.of(PUMP,"75", PICKER,"2.75", OTHER,"13",ADDON,"11"),false);
        values(reg,"75","2.75",65,3.25); noBalance(DEFAULTS);
        eq(props(DEFAULTS).getProperty(OTHER),"13"); eq(props(DEFAULTS).getProperty(ADDON),"11");
        check(Files.readString(ROBOTS).contains("energy_cost_multiplier = 1.50"),"Untouched robot edit lost");
        try { reg.commit(Scope.SERVER,rev,Map.of(PUMP,"91")); throw new AssertionError("Stale edit accepted"); } catch(IllegalArgumentException expected) {}
        String m=Files.readString(MACHINES), r=Files.readString(ROBOTS), p=Files.readString(DEFAULTS);
        try { commit(reg,Map.of(PUMP,"90",PICKER,"999",OTHER,"14"),false); throw new AssertionError("Invalid edit accepted"); } catch(IllegalArgumentException expected) {}
        eq(Files.readString(MACHINES),m); eq(Files.readString(ROBOTS),r); eq(Files.readString(DEFAULTS),p);
        Files.writeString(ROBOTS,r.replace("schema_version = 1","schema_version = 99"));
        try { commit(reg,Map.of(PUMP,"90",PICKER,"4.0",OTHER,"14"),false); throw new AssertionError("Unsupported INI accepted"); } catch(java.io.IOException expected) {}
        eq(Files.readString(MACHINES),m); eq(Files.readString(DEFAULTS),p); Files.writeString(ROBOTS,r);
        values(reg,"75","2.75",65,3.25);
        reg.closeWorld(); reg.openLocalWorld(); values(reg,"75","2.75",75,2.75); reg.closeWorld();
        Path world = Path.of("world/buildcraft/configuration.properties");
        props(world, Map.of(PUMP,"15",PICKER,"1.5",RETIRED,"4",OTHER,"30",ADDON,"25","missing:keep","true"));
        reg.openWorld(Path.of("world")); values(reg,"75","2.75",75,2.75); noBalance(world);
        eq(props(world).getProperty("missing:keep"),"true");
        var snapshot=reg.snapshot(Scope.SERVER);
        var entries=reg.definitions().stream().filter(d->d.scope()==Scope.SERVER).map(d->new ConfigurationWire.Entry(d,snapshot.values().get(d.id()),snapshot.effective().get(d.id()))).toList();
        var result=new ConfigurationWire.Result(true,snapshot.revision(),"",entries);
        var inbox=new ConfigurationWire.Inbox(); inbox.begin(7); for(var frame:ConfigurationWire.frames(7,result))inbox.accept(frame); eq(inbox.take(7),result);
        commit(reg,Map.of(PUMP,"88",PICKER,"4",OTHER,"31"),false); values(reg,"88","4.0",75,2.75); noBalance(world);
        reg.closeWorld(); reg.openWorld(Path.of("world2")); values(reg,"88","4.0",88,4.0); noBalance(Path.of("world2/buildcraft/configuration.properties"));
        eq(reg.value(OTHER).orElseThrow(),"13"); reg.closeWorld(); eq(props(DEFAULTS).getProperty(OTHER),"13"); noBalance(DEFAULTS);
        Files.writeString(ROBOTS,Files.readString(ROBOTS).replace("energy_cost_multiplier = 1.50","energy_cost_multiplier = 1.75"));
        commit(reg,Map.of(PICKER,"4.0"),true);
        check(Files.readString(ROBOTS).contains("energy_cost_multiplier = 1.75"),"Unrelated manual edit overwritten");
        System.out.println("INI-backed editor, wire and lifecycle passed");
    }
}
