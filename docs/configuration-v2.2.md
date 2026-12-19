# BCCE Configuration (API v2.2)

Open the BCCE editor from the native **Mods > Config** button of any of the nine BuildCraft modules on Forge/NeoForge, or the optional Mod Menu integration on every supported Fabric target (where the modules appear as one BuildCraft entry). All entrypoints open the same full editor. Neither integration owns BCCE settings or exposes a loader configuration spec. Fabric uses Mod Menu only as a screen entrypoint (compile-only API; not bundled or required). In a world, assign **Options > Controls > Key Binds > BuildCraft > Open BuildCraft settings**; the binding has no default and does not open while typing or using another screen. No custom buttons are added to the title or pause menu.

The editor has Client, World/Server and Balance tabs plus an Addons/BCCE view switch. Both views have the same three tabs. Addon categories are generated entirely from registered addon definitions; an unpopulated tab is empty. In the title screen and in integrated singleplayer, World and Balance refer to the installation's personal gameplay profile. In a multiplayer session they refer only to the connected server, and become available after an authorized response. Search covers all available settings in the current view, and retains its text on tab/view changes. The BCCE and Addons views never include each other's search results or reset targets. Pending edits in both views are saved together with Done. Parent categories only expand/collapse; any settings directly registered on a parent appear under a separate General child. There is no All settings pseudo-category. Indented child rows and branch chevrons show the category hierarchy. Scroll each panel independently with the mouse wheel, or drag its scrollbar when the contents overflow; there are no page buttons. Select a leaf to edit its values; reset a single value, leaf, subtree, entire section, or all accessible settings. Changes and resets are staged until Done; Cancel discards them. Hover over a setting for its detailed description, possible enum modes, default, bounds and application policy. Tooltips wrap at word boundaries and separate explanations from technical details. The currently selected described enum choice is highlighted.

## Storage and migration

- `config/buildcraft/client.properties`: local installation's client settings.
- `config/buildcraft/server-defaults.properties`: shared personal World/Balance profile (except machine/robot balance, stored in the separate INIs) in a client installation, or initial template in a dedicated-server installation.
- `<world>/buildcraft/configuration.properties`: authoritative dedicated server editor settings other than the installation-wide machine/robot balance (created from the server installation's template on first load).
- `config/buildcraft/bcce-machine-balance.ini`: built-in machine, mining and marker balance.
- `config/buildcraft/bcce-robotics-balance.ini`: built-in robot batteries, energy costs, work rates, cargo capacity, profession-specific settings and Robot Control Panel availability.

Personal worlds share the same profile, so title-screen edits also apply when reopening existing personal worlds. Changes made inside a personal world save to that same profile. They never overwrite a remote server's configuration. Legacy per-save configuration files created by the first v2.2 editor in integrated worlds are preserved on disk, but are not automatically merged into the shared profile: different saves can contain conflicting values. Back them up and manually transfer desired settings into the personal profile if needed. Dedicated-server world files continue to store world-specific settings; machine and robot balance is shared across worlds.

The module schemas are registered by BCCE's shared ConfigBinding rather than Forge/NeoForge config specs. Legacy `*-common.toml` values are migration inputs for editor settings. Existing new-format values take precedence. Unknown keys are preserved. For an existing installation, back up the old configuration and world before first launch.

The server authorizes both read and write requests (operator permission level 2 or the integrated-server owner), validates types/ranges and uses revisions to reject stale edits. Each file is replaced atomically where supported. For a server edit spanning Properties and the INIs, all changes are validated before writing and earlier file replacements are rolled back if an I/O failure occurs. This is not a crash-safe cross-file transaction; a mixed client/server edit is not a distributed atomic transaction. Most existing client values apply on game restart; screen modes and display units are live (screen mode applies on the next opening). World and editor balance values apply on world/server restart. This avoids changing cached limits in the middle of a running world. Existing world data is not automatically transformed if a capacity is reduced. Empty energy/fluid storage before reducing capacity; excess resources may be discarded by the existing storage load logic. Recipe-defined costs and quantities, engine fuel definitions, internal scan budgets and rendering/network constants are not machine balance settings.

### Machine and robot balance INI files

Machine and robot balance is installation-wide and appears under **Balance > Machines** and **Balance > Robots** in the regular BCCE editor. All 122 active parameters (82 machine/mining/marker settings and 40 robot settings) use `WORLD_RESTART` policy. Existing active IDs and defaults are retained; additional machine settings cover work rates, energy costs, buffers, fluid storage and operating limits. Builder entity operations use a configurable cost on targets that already charge MJ for these actions, or a required buffer fraction on older implementations that wait for a full battery. The configuration service, saved/effective values, search, resets, validation and authorized remote editing use the ordinary registry and network protocol. Done writes edited machine/robot assignments directly into the corresponding INI, never into Properties. Changes apply when the world is reopened or the server restarts. To edit an INI manually, stop the game/server first and then launch it again. Values use canonical units, regardless of client display preferences. Energy, pipe and addon settings keep their existing storage and behavior.

The two INIs are generated automatically and have independent `[meta] use_config = false/true` switches. When migrating a file without `use_config`, the switch is set to true only if a valid active parameter differs numerically from its built-in schema default (including imported legacy values); new/default-only files remain disabled. An explicit existing switch is respected on every later load. Disabled files retain their saved values but gameplay uses the built-in values instead. In the Balance tab, expand **Machines** or **Robots** and select **General**, which is always the first category. A disabled group shows only General. Inside General, click **Enable Custom Balance** to unlock that group’s other categories and settings. The Use Custom Balance switch stays at the top of General and can be turned off again without affecting the other group or deleting its saved values. Confirm with Done; changes take effect on world restart, or dedicated-server restart. The retired shared `modpack_mode` switch is not used. On startup missing keys and sections are generated with defaults, unknown and retired keys and sections are removed, and existing active assignments are preserved verbatim. Existing comments in active sections are retained, except obsolete generated switch instructions. Files changed by schema reconciliation are backed up; unchanged files are not rewritten. Invalid numeric assignments are retained and logged; the corresponding effective value falls back to its schema default. Unsupported schema versions, duplicate active keys or malformed INIs must be repaired before startup. Editor saves only rewrite explicitly edited values, preserving other assignments.

When a canonical INI is missing, a misplaced `config/bcce-*-balance.ini` is moved into `config/buildcraft/` if present. Otherwise an old `buildcraft-machines.ini` or `buildcraft-robots.ini` counterpart is copied if present, or defaults are generated. Existing canonical INIs take precedence over stale editor properties and duplicate files; explicitly disabled INI assignments remain stored but are ignored by gameplay. Legacy `server-defaults.properties` balance keys are imported only for newly generated files without any existing INI, then removed from the Properties file. The first dedicated world opened during the same process can override migrated defaults in newly generated, unedited files only. When any dedicated world opens, its obsolete machine/robot balance keys are removed after the migration decision. Later world loads do not override existing INIs. All other Properties keys, including settings for absent addons, survive. Original Properties files containing removed balance keys are backed up as `.bak` files. If the upgrade process stops before that first dedicated world opens, transfer any desired world-specific settings manually from the old file or its backup. Different worlds now share machine and robot balance. Back up configurations before upgrading.

### Fragile fluid shard drops

`buildcraftcore:general/enableFragileFluidShards` is a World/Server setting under Gameplay Rules > Fluids (default `true`). Set it to `false` and reopen the world or restart the server to disable newly generated fragile fluid shard drops. Fluid that would have been recovered in shards when breaking a machine or pipe is discarded. Existing shards, their stack limit and fluid capacity, and builder reservation tokens are unchanged. Incompatible oil input is retained instead of ejected as shards while this setting is disabled. Other addon fluid-drop providers remain available.

## Addon API

The production runtime advertises `BuildCraftFeatures.CONFIGURATION` at level 1 only when the configuration service is available. Discover it after registration when it is optional; do not retain an early negative feature snapshot. See [runtime contracts](api-v2-runtime-contracts.md) for threading and lifecycle rules.

`BuildCraftApi.service(BuildCraftServices.CONFIGURATION)` provides `ConfigurationService`. Register a `ConfigDefinition` during initialization using an addon-owned namespace and one of `CLIENT`, `WORLD`, or `BALANCE`. The returned `Supplier<String>` reads the effective value, while the editor shows the saved value. The registry prefixes the category with the addon namespace. Client settings may use `LIVE`; the addon should read the supplier at the point of use instead of caching it indefinitely. Server-side definitions are transmitted only to authorized clients and must use a restart policy. Registration (both client and server) closes at `ApiLifecycle.FROZEN`; register during normal mod initialization. Registering a schema increments its scope revision so an editor with a stale snapshot cannot overwrite it. A frozen schema remains frozen across world unloads and reloads. Legacy `Section.ADDONS` remains binary/wire compatible and maps to Client or World by scope; new definitions should use an explicit section. The existing setting ID and stored values are unchanged.

Example (the addon selects its own categories):

```java
var config = BuildCraftApi.service(BuildCraftServices.CONFIGURATION);
var definition = new ConfigDefinition(
    "example:tank_capacity", ConfigDefinition.Section.BALANCE,
    List.of("Tanks", "Steel"), ConfigDefinition.Scope.SERVER,
    ConfigDefinition.Kind.INTEGER, "64000", 1000, 256000, List.of(),
    "example.config.capacity.name", "example.config.capacity.description",
    "example.config.capacity.tooltip", "Steel Tank Capacity", "Tank volume in mB.",
    "Capacity is applied when the world reloads.", ConfigDefinition.ApplyPolicy.WORLD_RESTART);
var capacity = config.registerAddon(definition);
int milliBuckets = Integer.parseInt(capacity.get());
```

The typed API uses the same `ConfigDefinition`, IDs, validation, storage and authorization. For example, with `definition` constructed as above (without registering it twice):

```java
ConfigKey<Integer> capacityKey = ConfigKey.integer(definition);
ConfigValue<Integer> capacity = config.register(capacityKey);
int milliBuckets = capacity.get();
Optional<Integer> effective = config.read(capacityKey);
```

The supported factories are `bool`, `integer`, `longInteger`, `decimal`, `string` and `enumeration(definition, MyEnum.class)`. The factory checks the schema kind, the `int` range and allowed enum constants before registration; an enum may expose a subset of its constants. Typed handles implement `Supplier<T>` and never mutate configuration. `read(key)` returns empty for an unregistered ID and rejects a registered schema with incompatible kind, scope, policy, numeric bounds or enum choices. A key's local presentation metadata is not part of that check. Prefer a retained handle for frequently read values. Integer validation compares against the exact represented `double` bounds (no rounding of the incoming `long`); the legacy schema and wire format still represent bounds as `double`, so not every arbitrary long bound is representable. The existing `registerAddon(ConfigDefinition)` and `value(String)` remain available without descriptor changes.

### Application policies

| Policy | Client settings | Integrated server | Dedicated server |
| --- | --- | --- | --- |
| `LIVE` | Immediately after successful save | Not supported for addons | Not supported for addons |
| `WORLD_RESTART` | On the next play-session login (not a dimension change) | Next world opening | Next world opening |
| `RESTART` | Next game process | Next game process, not world reopening | First authoritative world load in a new server process |

Server handles should be read after the server's world configuration is initialized, not during registration. The first dedicated world load takes its restart-only values from that world's file; reopening or switching worlds in the same process does not activate later changes to these settings. For integrated servers, restart-only values are initialized from the personal profile at registration. Client session changes are applied through each loader's login event. Read client handles at point of use rather than indefinitely caching them. These policies do not migrate existing machine state or grant write permission.

This setting appears only in **Addons > Balance > example > Tanks > Steel**. Client, World and Balance have no built-in addon categories. Optionally localize enum choices via `<nameKey>.choice.<lowercase-value>`. The optional `<nameKey>.choice.<lowercase-value>.description` translation supplies an explanation for that choice in the tooltip; it needs no extra registration or network fields. Use the main description/tooltip for context common to all choices and use paragraph breaks for longer explanations.

## Screen modes and display units

Client > Interface > Screens contains independent Zone Planner and Electronic Library policies: `SWITCH`, `LEGACY_ONLY`, `MODERN_ONLY`. Forced modes hide both mode buttons and preserve the previous manual choice. The Robot Processor's dedicated planner view is not switched into the legacy Zone Planner.

Client > Interface > Units contains `Rate Unit` (seconds/ticks, default ticks) and `Fluid Volume Unit` (B/mB, default millibuckets). Both static and flowing fluid displays share the same setting. Fresh installations and reset actions use ticks and millibuckets; explicitly saved and migrated choices are preserved. Migration prefers the old static-unit choice if the two old unit settings conflict; the old flow choice is used if the static choice is absent. The old keys are retained in storage but are no longer registered/displayed. One second means 20 game ticks, not measured server TPS. Values stored in files and transmitted over the network retain canonical units.

The public `ConfigurationService.displayUnits()` snapshot provides `formatFluid`, `formatFluidRate`, `formatMjRate`, `formatFeRate` and `formatRate(BigDecimal perTick, String unit)` for addon readouts. `ScreenMode` and `ConfigurationService.screenMode(id)` can be reused with an addon-registered client enum whose choices are the three `ScreenMode` constants. Read these preferences on the client when drawing a screen, not on a dedicated server when simulating gameplay. The BCCE numeric editor reversibly converts known built-in rate, fluid and micro-MJ settings; arbitrary addon schemas keep their canonical units unless the addon formats its own presentation. Native Jade fluid bars and JEI ingredient tooltips remain subject to their respective mods' unit-formatting behavior; fixed prose in guide pages is not dynamically rewritten.

## Calculated numeric explanations

Selected built-in numeric settings show a read-only calculation in their list row, with further results in the tooltip. Calculations use validated, unsaved edits from the current editor session, including related settings; invalid or unavailable values do not fall back to stale results. The displayed results are previews, not newly applied gameplay values. For example, the MJ/FE ratio uses the same four-decimal rounding as the energy conversion implementation: 0.1 means 10 FE per MJ and 0.2 means 5 FE per MJ. Non-terminating ratios are marked as approximate. Actual transfers still use whole FE.

Other previews cover pipe extraction costs, energy equivalents of the base transfer rates, item lifetime and network update intervals. Rates follow the active client display unit. No additional configuration keys are saved. The current built-in preview rules are internal to the editor; arbitrary addon values do not receive automatic calculations. A general declarative extension point for calculated metadata is still planned; the typed value API does not add new editor features.

## Scope and remaining validation

The editor covers existing BCConfigSpec schemas and all 122 active machine/robot balance parameters, whose storage is routed to the separate INIs. It does not yet expose every hardcoded fuel, recipe or gameplay constant, separate internal UI state or profile import/export. Every built-in module setting has an English name, concise description and detailed tooltip; the separate machine/robot files document numeric defaults and bounds. Translations use the registered localization keys. Enum values cycle through allowed choices. No advanced-settings switch or manual world selector is provided.

Run `python -m unittest discover -s scripts/tests -p 'test_configuration_*.py' -v` for the full standalone configuration regression suite used by CI. The installed-server API conformance addon also checks schema registration, typed values, migration and freeze enforcement; see [the installed-server probe](api-v2-test-addon.md). Full loader compilation and in-game QA are required before release, particularly the GUI and lifecycle hooks on 26.X, world-specific changes that affect registration, network payload sizes with many addons, and existing-world capacity changes.

## Additional client and world preferences

Client > Interface > Units adds Large Number Format (plain/grouped/compact) and Temperature Unit (K/C/F). `ConfigurationService.displayFormat()` exposes these presentation preferences without changing the existing `DisplayUnits` record or numeric storage. The format can also combine with `DisplayUnits` via `formatFluid(units, amount)` and `formatRate(units, perTick, unit)`. Editable fields keep exact, unabridged values. Rendering > Pipes contains a fluid texture animation toggle, item display mode (all up to the configured limit / one representative / disabled), camera distance (16–128, default 64 blocks), and a per-pipe rendered payload limit (1–512, default 64). All are client presentation options, not transport limits. Interface > Guide includes the existing per-book page-position memory toggle. Updates > General controls automatic checks and notifications; Updates > Actions performs manual checks and clears ignored versions separately from configuration transactions. These client preferences are live after saving.

World/Server > World Generation > Oil supports Custom alongside Standard, High and Very High. The custom slider ranges from 0 to 1 in steps of 0.01 (default 0.3), with a numeric input for exact values; only Custom uses its stored value. The generator continues to scale datapack rates relative to the stock 0.3 rate. World/Server > Operating Modes > Engines includes a separate explosion block-damage toggle. Disabling block damage does not prevent entity damage or the failed engine's removal. These world settings apply on world restart.

### Christmas Chocolate

World/Server > Gameplay Rules > Fluids > Christmas Chocolate uses
`buildcraftenergy:events/christmas_chocolate`. Its values are:

| Value | Behavior |
| --- | --- |
| `24_dec-7_jan` (default) | 24 December through 7 January, inclusive |
| `disabled` | Always off |
| `always` | Always on |

The mode and local calendar are evaluated for the running game or dedicated
server. Restart to apply a changed setting or calendar. As in the original
mod, clients and dedicated servers use their own configuration.

The event uses the chocolate names, palettes and liquid behavior of
[BuildCraft 7.99.14's ChristmasHandler](https://github.com/BuildCraft/BuildCraft/blob/3f79ce577ba7a3a75ebe3d6733f14841d8bd204a/common/buildcraft/energy/event/ChristmasHandler.java).
It recolors oil and fuel, renames the combustion engine, and makes normally
rising petroleum fractions flow downwards. It does not create new fluid IDs,
change stored tanks, or change refining recipes or fuel yields. The seasonal
sprites adapt the original BuildCraft fluid artwork and animation. BCCE also
uses chocolate side and back textures for the combustion engine in this mode
without changing its model or piston animation.


## Versioned addon schemas

For addons that change setting IDs or encodings, register an optional `ConfigSchema` **before** registering any definitions for its namespace and scope. Unversioned stored data is version 0. The list of migration callbacks contains one step per version increment (index 0 upgrades 0 to 1, index 1 upgrades 1 to 2, and so on). Existing addons can continue to register definitions without a schema; their storage and defaults are unchanged.

```java
config.registerSchema(new ConfigSchema("example", ConfigDefinition.Scope.SERVER, 2, List.of(
    values -> {
        String old = values.remove("old_capacity");
        if (old != null) values.putIfAbsent("tank_capacity", old);
    },
    values -> {
        // Example: convert the stored unit from buckets to millibuckets.
        if (values.containsKey("tank_capacity")) {
            long buckets = Long.parseLong(values.get("tank_capacity"));
            values.put("tank_capacity", Long.toString(Math.multiplyExact(buckets, 1000)));
        }
    }
)));
// Then register the new ConfigDefinition / ConfigKey with the same namespace and scope.
```

Callbacks receive only the addon's relative keys, in a mutable private map. Preserve unknown keys unless the migration deliberately removes them. Do not perform I/O, call the configuration service, or otherwise produce side effects from a callback. Steps must remain deterministic and historically stable across addon releases. Fresh stores begin at the current version without running old transformations. The client profile, global server defaults and each dedicated world store their versions independently as internal `@bcce.schema.<namespace>` properties; those properties are not configuration definitions and cannot be edited through the public value API or network. Integrated worlds use the migrated global server profile. Dedicated world migrations operate on the original world file's values before the overlay of migrated defaults. If an addon is absent, its stored values and version are retained without mixing different schema versions.

A throwing migration or invalid migration output does not publish its staging map. Invalid current values for registered versioned definitions prevent saving rather than being silently replaced by defaults; invalid migrated world files and newer schema versions fail loading without rewriting that world file. A schema that fails definition validation cannot be frozen or persisted. Each file is written with the registry's per-file replacement semantics; there is no crash-safe cross-file transaction. Back up configuration before addon upgrades. Version checks require that the installed addon actually registers its schema; an older addon that never opted in cannot declare its supported version. Neither migration nor registration is allowed after the schema freezes. The migration extension is a default method on `ConfigurationService`, preserving existing implementers' binary linkage; runtimes without migration support explicitly reject it.

## Bounded remote configuration protocol

The server validates access before constructing a snapshot. A snapshot contains one revision and all server definitions, saved values and effective values. It is encoded with bounded field lengths and an **8 MiB aggregate encoded size limit**, and split into frames of at most 24,000 data bytes (plus a small header). A single large definition may span frames. A client accepts only the currently requested token, a bounded total size and strictly contiguous offsets; duplicate, out-of-sequence or inconsistent frames fail closed. No partial schema is exposed. Invalid/trailing data and duplicate IDs are rejected after assembly. Closing the screen, changing connection, cancellation and timeout discard pending data. The editor allows 200 ticks of inactivity and 2,400 ticks overall for a response.

Client writes still use a single optimistic-concurrency transaction; requests exceeding the conservative 24,000-byte bound must be divided into smaller user saves. The server enforces the same limit before processing changes, including malicious direct requests, and sends a small commit acknowledgement with the revision, rather than resending the entire schema. No setting is written while a snapshot is being assembled. A schema exceeding 8 MiB is explicitly rejected; this is bounded fragmentation, not an unbounded streaming protocol. The aggregate size cap applies to the serialized snapshot, not the size of the heap needed to build it.

This is an internal network format change. Client and server must use the same protocol generation. Forge/NeoForge target protocol versions have been incremented; Fabric payload IDs derive from the canonical target protocol version to keep incompatible payload formats separate. This does not change the public Java API major/minor version. Standalone tests exercise the real serializer and receiver; the final production loader build and in-game network verification remain necessary.

### Robot balance and panel availability

The robot balance INI includes shared `[robot.general]` and `[robot.actions]` sections, and profession-specific settings. General is the first robot category in both the editor and INI. Energy values in the INI use MJ, rates are per tick, and fluid quantities use millibuckets. Existing per-board energy and movement multipliers still apply. The normal Balance / Robots editor uses the same INI and world-restart policy as machine balance.

To disable the Robot Control Panel without removing blocks, disks or associations, open **World / Server → Operating Modes → Robotics** and set **Robot Control Panel Enabled** to false. The setting is stored as `buildcraftrobotics:general/robotPanelEnabled` in the ordinary server properties (escaped as `buildcraftrobotics\:general/robotPanelEnabled=false` in the file), not in the balance INI. Existing integrated worlds share the normal installation profile; dedicated worlds have their own configuration properties. The old `[robot.panel] enabled` assignment is migrated to the server defaults before its obsolete section is removed; an explicit new value takes precedence.

The panel enters its existing non-operational state, as with missing power or disk. Its stored data and links are retained; robots remain subject to normal autonomous behavior. Re-enable the setting and restart the world/server to restore panel operation. Before reducing robot battery capacity or cargo slot limits, discharge or unload affected robots to avoid losing excess resources.
