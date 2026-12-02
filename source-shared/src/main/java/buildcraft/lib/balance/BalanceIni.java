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
        MACHINES("bcce-machine-balance.ini", "buildcraft-machines.ini"),
        ROBOTS("bcce-robotics-balance.ini", "buildcraft-robots.ini");
        public final String name;
        private final String legacyName;
        FileKind(String name, String legacyName) { this.name = name; this.legacyName = legacyName; }
    }
    public record Parameter(FileKind file, String section, String key, String defaultValue,
                            double minimum, double maximum, boolean integral) {
        public String path() { return section + "." + key; }
        public String id() { return "buildcraft:balance/" + section.replace('.', '/').replace(':', '/') + "/" + key; }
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
            case "machine.buildcraftbuilders:quarry", "machine.buildcraftfactory:pump", "machine.buildcraftfactory:mining_well" -> true;
            default -> false;
        };
        return true;
    }


    private final Path configRoot;
    private final Path directory;
    private record Snapshot(Map<String, Double> values, List<String> warnings) {}
    private volatile Snapshot snapshot = new Snapshot(Map.of(), List.of());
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
            if (kind == FileKind.MACHINES) importLegacyMachineValues();
            created.add(kind);
        }
        Snapshot next = readSnapshot();
        if (importProperties(directory.resolve("server-defaults.properties"), created)) {
            next = readSnapshot();
        }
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

    private Snapshot readSnapshot() throws IOException {
        Map<FileKind, Map<String, String>> rawFiles = new EnumMap<>(FileKind.class);
        for (FileKind kind : FileKind.values()) {
            Map<String, String> raw = parse(kind, file(kind));
            validateSchemaVersion(kind, raw);
            rawFiles.put(kind, raw);
        }

        Map<String, Double> nextValues = new LinkedHashMap<>();
        List<String> nextWarnings = new ArrayList<>();
        for (FileKind kind : FileKind.values()) {
            Map<String, String> raw = rawFiles.get(kind);
            Set<String> known = new LinkedHashSet<>(Set.of("meta/schema_version"));
            for (Parameter param : RUNTIME_PARAMETERS) {
                if (param.file != kind) continue;
                String local = param.section + "/" + param.key;
                known.add(local);
                String value = raw.getOrDefault(local, param.defaultValue);
                try { nextValues.put(path(kind, param.section, param.key), Double.parseDouble(param.validate(value))); }
                catch (IllegalArgumentException ex) {
                    // Like the unversioned editor settings, use a safe runtime default;
                    // unlike Properties, leave the original assignment for the user to repair.
                    nextWarnings.add("Invalid " + kind.name + " [" + param.section + "] " + param.key
                        + " = " + value + "; using default " + param.defaultValue + " (file unchanged)");
                    nextValues.put(path(kind, param.section, param.key), Double.parseDouble(param.defaultValue));
                }
            }
            for (String key : raw.keySet()) {
                if (!known.contains(key)) nextWarnings.add("Removed obsolete or unknown setting " + kind.name + ": " + key);
            }
        }
        for (FileKind kind : FileKind.values()) synchronizeSchema(kind, rawFiles.get(kind));
        // All-or-nothing publication of the live gameplay snapshot is done by the caller.
        return new Snapshot(Map.copyOf(nextValues), List.copyOf(nextWarnings));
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
        for (Parameter p : RUNTIME_PARAMETERS) {
            double value = current.values.getOrDefault(path(p.file, p.section, p.key), Double.parseDouble(p.defaultValue));
            values.put(p.id(), p.integral ? Long.toString((long) value) : Double.toString(value));
        }
        return Map.copyOf(values);
    }

    /** Prepare only explicitly edited assignments. The registry commits all prepared files together. */
    public synchronized Map<Path, String> stageEditorChanges(Map<String, String> changes) throws IOException {
        Map<Path, String> staged = new LinkedHashMap<>();
        Set<String> remaining = new LinkedHashSet<>(changes.keySet());
        for (FileKind kind : FileKind.values()) {
            Map<String, String> overrides = new LinkedHashMap<>();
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
        Set<String> recognized = new LinkedHashSet<>(Set.of("meta/schema_version"));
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
    private void synchronizeSchema(FileKind kind, Map<String, String> raw) throws IOException {
        Map<String, Map<String, String>> schema = new LinkedHashMap<>();
        Map<String, String> meta = new LinkedHashMap<>();
        meta.put("schema_version", Integer.toString(SCHEMA_VERSION));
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
        if (!removed && !added) return; // No disk write, even if formatting differs from our generator.
        String result = String.join(newline, updated) + newline;
        if (result.equals(original)) return;
        // Keep the original in a uniquely named backup before removing any keys.
        Path backup = Files.createTempFile(directory, kind.name + ".before-sync-", ".bak");
        Files.copy(target, backup, StandardCopyOption.REPLACE_EXISTING);
        writeAtomic(target, result);
    }

    private static boolean isLegacySwitchComment(String line) {
        return line.equals("; With modpack_mode = false BCCE always uses its built-in balance values.")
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
            for (Parameter p : RUNTIME_PARAMETERS) {
                if (p.file == kind && p.section.equals(section) && p.key.equals(entry.getKey())) {
                    lines.add("; " + parameterHelp(p));
                    lines.add("; Default: " + p.defaultValue + "; range: " + p.minimum + " .. " + p.maximum);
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
            + "; Always active. Edit through the Balance tab (applies on world restart), or edit this file while the game/server is stopped.\n"
            + "; Missing settings are added and obsolete settings removed at startup; existing values are preserved.\n\n"
            + "[meta]\n" + "schema_version = " + SCHEMA_VERSION + "\n");
        Map<String, List<Parameter>> bySection = new LinkedHashMap<>();
        for (Parameter p : RUNTIME_PARAMETERS) {
            if (p.file == kind) bySection.computeIfAbsent(p.section, ignored -> new ArrayList<>()).add(p);
        }
        for (var entry : bySection.entrySet()) {
            out.append("\n[").append(entry.getKey()).append("]\n");
            for (Parameter p : entry.getValue()) {
                out.append("; ").append(parameterHelp(p)).append("\n");
                out.append("; Default: ").append(p.defaultValue).append("; range: ")
                    .append(p.minimum).append(" .. ").append(p.maximum).append("\n");
                out.append(p.key).append(" = ").append(p.defaultValue).append("\n");
            }
        }
        writeAtomic(target, out.toString());
    }

    private static String parameterHelp(Parameter p) {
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
    public double decimal(FileKind kind, String section, String key, double fallback) {
        Snapshot current = snapshot;
        return current.values.getOrDefault(path(kind, section, key), fallback);
    }
    public int integer(FileKind kind, String section, String key, int fallback) {
        return (int) decimal(kind, section, key, fallback);
    }
}
