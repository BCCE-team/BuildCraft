#!/usr/bin/env python3
"""Integration and contract checks for internal platform boundaries.

Compiles real Java boundaries against native API doubles, not a Minecraft build.
Stable public config keys and loader-neutral registry contracts are checked without source hashes.
"""
from __future__ import annotations
import json
import importlib.util
from dataclasses import replace
from pathlib import Path
import re
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT/'scripts'))
from source_layout import materialize_target, load_properties, target_layout, effective_source_files, resolve_effective_source
from platform_boundary_fixture import run
from platform_source_contract import config_tokens, catalog_entries

TARGETS = ('1.19.2-forge','1.20.1-forge','1.21.1-neoforge','1.21.11-neoforge')

# Fixed-10.1 baseline entries must retain their relative order. These are the
# explicitly approved new robotics registrations, including their exact positions
# among block and block-entity registrations. Other unexpected entries still fail.
ROBOT_PROCESSOR_CATALOG_ADDITIONS = {
    'robotics/BCRoboticsItems.java': (
        (5, 'ITEMS:"controller"'),
        (6, 'ITEMS:"robot_processor"'),
        (7, 'ITEMS:"hard_disk"'),
    ),
    'robotics/BCRoboticsBlocks.java': (
        (2, 'BLOCKS:"robot_processor"'),
        (5, 'BLOCK_ENTITYS:"entity_robot_processor"'),
    ),
    'robotics/BCRoboticsGuis.java': (
        (2, 'MENUS:"menu.robot_processor"'),
    ),
}


def config_schema(source: str) -> tuple[tuple[str, str, str], ...]:
    """Extract public config keys, definition kinds, and default/range expressions.

    Ignore comments, formatting, unrelated Java code, and implementation changes.
    Keep the config value expressions so target parity still covers defaults and bounds.
    """
    tokens = config_tokens(source).splitlines()
    definitions = []
    methods = {'define', 'defineInRange', 'defineEnum'}
    for i in range(1, len(tokens) - 3):
        if tokens[i - 1] != '.' or tokens[i] not in methods or tokens[i + 1] != '(':
            continue
        if not tokens[i + 2].startswith('"'):
            continue
        key = json.loads(tokens[i + 2])
        args = []
        depth = 1
        for token in tokens[i + 3:]:
            if token == '(':
                depth += 1
            elif token == ')':
                depth -= 1
                if depth == 0:
                    break
            args.append(token)
        if depth or not args or args[0] != ',':
            raise ValueError(f'Unbalanced config definition for {key!r}')
        definitions.append((key, tokens[i], ''.join(args[1:])))
    return tuple(sorted(definitions))


class PlatformBoundaries(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.temporary = tempfile.TemporaryDirectory(prefix='bc-platform-boundaries-')
        cls.work = Path(cls.temporary.name)
        cls.props = load_properties()
        cls.java = {}
        for target in TARGETS:
            materialize_target(target, cls.work/target, cls.props)
            cls.java[target] = cls.work/target/'src/main/java'
        cls.baseline = json.loads((ROOT/'scripts/tests/platform_baseline.json').read_text(encoding='utf-8'))['targets']

    @classmethod
    def tearDownClass(cls):
        cls.temporary.cleanup()

    def test_real_boundaries_on_all_supported_api_shapes(self):
        for target, java in self.java.items():
            with self.subTest(target=target):
                print(run(java, self.work/'probes'/target, target), flush=True)

    def test_config_values_defaults_ranges_keys_and_reload_logic_preserved(self):
        # The baseline still defines which module configs must exist, but their
        # full Java implementation is not an ABI and must not be SHA-locked.
        shared_schema_names = {
            'core/BCCoreConfig', 'silicon/BCSiliconConfig', 'transport/BCTransportConfig'
        }
        shared_schemas = {}
        for target, expected in self.baseline.items():
            for name in expected['config']:
                with self.subTest(target=target, config=name):
                    source = (self.java[target]/'buildcraft'/(name+'.java')).read_text(encoding='utf-8')
                    self.assertNotRegex(source, r'\b(?:ForgeConfigSpec|ModConfigSpec|ModConfigEvent)\b')
                    if name == 'builders/BCBuildersConfig':
                        # Quarry balance is read through the BCCE balance registry.
                        self.assertNotIn('BCConfigSpec', source)
                        self.assertIn('import buildcraft.lib.balance.BalanceConfig;', source)
                        self.assertIn('BalanceConfig.machineInt(QUARRY,', source)
                        self.assertIn('BalanceConfig.machine(QUARRY,', source)
                        continue
                    self.assertIn('BCConfigSpec', source)
                    if name not in shared_schema_names:
                        continue  # Energy intentionally has target-specific settings.
                    schema = config_schema(source)
                    self.assertTrue(schema, f'{target}: no declared config entries in {name}')
                    shared_schemas.setdefault(name, {})[target] = schema
                    if name == 'core/BCCoreConfig':
                        # Persisted public keys and their documented defaults/ranges.
                        required = {
                            # The retired miningBreaksPlayerProtectedBlocks key is no longer
                            # part of the schema; current permission decisions use the permission API.
                            ('itemLifespan', 'defineInRange', '60,5,600'),
                            ('useWrenchTag', 'define', 'true'),
                            ('updateFactor', 'defineInRange', '10,1,10'),
                            ('mjPerFe', 'defineInRange', '0.1D,0.0001D,0.2D'),
                            ('powerMode', 'defineEnum', 'BCLibConfig.PowerMode.MJ_ONLY'),
                        }
                        self.assertTrue(required.issubset(set(schema)),
                            f'{target}: persisted core config keys/defaults/ranges changed')
        for name, schemas in shared_schemas.items():
            reference = schemas[TARGETS[0]]
            for target in TARGETS[1:]:
                with self.subTest(config=name, reference=TARGETS[0], target=target):
                    self.assertEqual(reference, schemas[target],
                        f'{name}: public configuration schema differs between targets')

    def test_existing_registration_names_and_order_preserved(self):
        for target, expected in self.baseline.items():
            for name, entries in expected['catalog'].items():
                with self.subTest(target=target, catalog=name):
                    source = (self.java[target]/'buildcraft'/name).read_text(encoding='utf-8')
                    accepted = list(entries)
                    for position, registration in ROBOT_PROCESSOR_CATALOG_ADDITIONS.get(name, ()):
                        accepted.insert(position, registration)
                    if name == 'core/BCCoreItems.java':
                        # The scraper was added after the empty paintbrush; preserve the historical order.
                        accepted.insert(8, 'ITEMS:"scraper"')
                    if target in ('1.19.2-forge', '1.20.1-forge') and name == 'energy/BCEnergyBlocks.java':
                        # The legacy Forge catalogs own the optional Create motor.
                        accepted[5:5] = [
                            'BLOCKS:"engine_create"',
                            'BCEnergy.ITEMS:"engine_create"',
                            'BLOCK_ENTITYS:"entity_engine_create"',
                        ]
                    self.assertEqual(accepted, catalog_entries(source))

    def test_neutral_contracts_have_no_loader_or_api_dependency(self):
        base = ROOT/'source-shared/src/main/java/buildcraft/lib/platform'
        paths = list(base.rglob('*.java'))
        self.assertGreaterEqual(len(paths), 10)
        # Explicit bridges may depend on their public API domain, not on loaders.
        api_bridge = base/'permission/BCPermissions.java'
        config_bridge = base/'config/ConfigBinding.java'
        for path in paths:
            source = path.read_text(encoding='utf-8')
            self.assertNotRegex(source, r'\b(?:net\.minecraftforge|net\.neoforged|net\.fabricmc)\.', str(path))
            if path == config_bridge:
                self.assertIn('import buildcraft.api.v2.config.ConfigDefinition;', source)
                self.assertNotRegex(source, r'\bbuildcraft\.api\.(?!v2\.config\.)', str(path))
            elif path == api_bridge:
                self.assertIn('BuildCraftApi.service(BuildCraftServices.PERMISSIONS).decide(', source)
            else:
                self.assertNotRegex(source, r'\bbuildcraft\.api\.', str(path))

    def test_no_factory_is_evaluated_before_native_registration(self):
        entry = (ROOT/'source-shared/src/main/java/buildcraft/lib/platform/registry/BCRegistryEntry.java').read_text()
        self.assertIn('return registered.get()', entry)
        self.assertNotIn('factory.get()', entry)
        for target, java in self.java.items():
            with self.subTest(target=target):
                fluids = (java/'buildcraft/energy/BCEnergyFluids.java').read_text()
                self.assertNotIn('RegistryObject.create', fluids)
                self.assertIn('refs.source = FLUIDS.register(', fluids)
                self.assertIn('refs.flowing = FLUIDS.register(', fluids)
                self.assertIn('OIL_SOURCE.add(refs.source)', fluids)
                self.assertRegex(fluids, r'Keys\.FLUID_TYPES')
                binding = (java/'buildcraft/lib/platform/registry/RegistryBinding.java').read_text()
                self.assertIn('nativeRegister.register(bus)', binding)
                self.assertNotIn('entry.get()', binding)
                menu = (java/'buildcraft/lib/gui/BCContainerFactory.java').read_text()
                self.assertIn('implements BCMenuFactory<T>', menu)
                self.assertIn('PlatformMenus.create(', menu)

    def test_transfer_lookup_and_transaction_ownership_are_preserved(self):
        for target, java in self.java.items():
            with self.subTest(target=target):
                platform = (java/'buildcraft/lib/platform/storage/PlatformStorage.java').read_text()
                if target.endswith('-forge'):
                    self.assertIn('getCapability(CapUtil.CAP_ITEMS, face)', platform)
                    self.assertIn('CompatCapTransfromer.INSTANCE.getCap(provider, CapUtil.CAP_FLUIDS, face)', platform)
                    self.assertIn('getCapability(CapUtil.CAP_FE, face)', platform)
                else:
                    self.assertIn('CapUtil.getItemHandler(level, pos, face)', platform)
                    self.assertIn('CapUtil.getFluidHandler(level, pos, face)', platform)
                    self.assertIn('CapUtil.getEnergyStorage(level, pos, face)', platform)
                self.assertIn('new ', platform)
                self.assertIn('.items.wrapper.InvWrapper(inventory)', platform)
                schematic = (java/'buildcraft/builders/snapshot/SchematicBlockDefault.java').read_text()
                self.assertIn('PlatformStorage.localInventory(container)', schematic)
                self.assertIn('MutableItemStorage', schematic)
                self.assertNotRegex(schematic, r'\bIItemHandler(?:Modifiable)?\b')
                fluid_util = (java/'buildcraft/lib/misc/FluidUtilBC.java').read_text()
                self.assertIn('moveStorage(StorageAdapters.fromNativeFluids(from), StorageAdapters.fromNativeFluids(to), max)',fluid_util)
                self.assertIn('restoreFluid(StorageAdapters.toNativeFluids(from),',fluid_util)
                if target.startswith('1.21.11-'):
                    interop = (java/'buildcraft/lib/compat/transfer/TransferInterop.java').read_text()
                    self.assertIn('Transaction.open(TransferJournal.current())',interop)
                    self.assertNotIn('Transaction.openRoot()',interop)

    def test_storage_exposure_and_gameplay_lookups_cross_one_internal_boundary(self):
        migrated = (
            'core/statements/TriggerInventory.java',
            'core/statements/TriggerInventoryLevel.java',
            'core/statements/TriggerFluidContainer.java',
            'core/statements/TriggerFluidContainerLevel.java',
            'core/statements/CoreTriggerProvider.java',
            'lib/inventory/ItemTransactorHelper.java',
            'silicon/tile/TileChargingTable.java',
            'transport/pipe/flow/PipeFlowFluids.java',
            'transport/pipe/flow/PipeFlowForgeEnergy.java',
            'transport/pipe/flow/PipeFlowPower.java',
        )
        direct_lookup = re.compile(r'CapUtil\.get(?:ItemHandler|FluidHandler|EnergyStorage)|getCapability\([^\n]*(?:CAP_ITEMS|CAP_FLUIDS|CAP_FE|ForgeCapabilities\.(?:ITEM_HANDLER|FLUID_HANDLER|ENERGY)|Capabilities\.(?:ItemHandler|FluidHandler|Energy))')
        for target, java in self.java.items():
            with self.subTest(target=target):
                helper = (java/'buildcraft/lib/cap/CapabilityHelper.java').read_text()
                self.assertIn('StorageMap storages', helper)
                self.assertIn('addItemStorage(', helper)
                self.assertIn('addFluidStorage(', helper)
                self.assertIn('addEnergyStorage(', helper)
                for logical in migrated:
                    path = java/'buildcraft'/logical
                    if not path.exists():
                        continue
                    source = re.sub(r'/\*.*?\*/|//[^\n]*', '', path.read_text(), flags=re.S)
                    self.assertNotRegex(source, direct_lookup, str(path))
                for logical in ('energy/tile/TileEngineFE.java', 'energy/tile/TileDynamoMJ.java'):
                    source = (java/'buildcraft'/logical).read_text()
                    self.assertRegex(source, r'caps\.addEnergyStorage\(')
                    self.assertNotRegex(source, r'caps\.addCapability(?:Instance)?\([^\n]*(?:CAP_FE|ENERGY)')
                for logical in ('factory/tile/TileTank.java', 'factory/tile/TileFloodGate.java', 'factory/tile/TilePump.java'):
                    source = (java/'buildcraft'/logical).read_text()
                    self.assertRegex(source, r'caps\.addFluidStorage\(')
                    self.assertNotRegex(source, r'caps\.addCapability(?:Instance)?\([^\n]*(?:CAP_FLUIDS|FLUID_HANDLER)')

    def test_storage_boundary_regressions_are_guarded(self):
        forge = self.java['1.20.1-forge']
        modern = self.java['1.21.11-neoforge']

        # Loader-specific BC capabilities must be accessed behind a bridge so the shared provider compiles on Forge.
        provider = (forge/'buildcraft/core/statements/CoreTriggerProvider.java').read_text()
        self.assertIn('PlatformCapabilities.hasWork(tile, null)', provider)
        self.assertNotIn('CapUtil.getCapability(', provider)
        bridge = (forge/'buildcraft/lib/platform/capability/PlatformCapabilities.java').read_text()
        self.assertIn('LazyOptional<IHasWork> capability = CapUtil.getCapability(tile, TilesAPI.CAP_HAS_WORK, face)', bridge)
        modern_bridge = (modern/'buildcraft/lib/platform/capability/PlatformCapabilities.java').read_text()
        self.assertIn('CapUtil.getCapability(tile.getLevel(), tile.getBlockPos(), capability, face)', modern_bridge)

        # Forge fluid lookup must retain optional-mod transformers before the native capability fallback.
        platform = (forge/'buildcraft/lib/platform/storage/PlatformStorage.java').read_text()
        self.assertIn('CompatCapTransfromer.INSTANCE.getCap(provider, CapUtil.CAP_FLUIDS, face)', platform)
        self.assertIn('pipeFluids(IPipeHolder holder, Direction face)', platform)
        self.assertIn('pipeEnergy(IPipeHolder holder, Direction face)', platform)
        transformer = (forge/'buildcraft/compat/CompatCapTransfromer.java').read_text()
        self.assertIn('getCap(ICapabilityProvider provider', transformer)

        # Storage adapters are directional; dual-interface implementations cannot create overload ambiguity.
        for target, java in self.java.items():
            adapters = (java/'buildcraft/lib/platform/storage/StorageAdapters.java').read_text()
            for name in ('fromNativeItems','toNativeItems','fromNativeFluids','toNativeFluids','fromNativeEnergy','toNativeEnergy'):
                self.assertIn(name+'(', adapters, (target, name))
            self.assertNotRegex(adapters, r'public static \S+\s+(?:items|fluids|energy)\(')

        # Forge-owned capability handles are cached and invalidated with their owning block entity.
        helper = (forge/'buildcraft/lib/cap/CapabilityHelper.java').read_text()
        self.assertIn('Map<EnumPipePart, Map<Capability<?>, LazyOptional<?>>> cached', helper)
        self.assertIn('public void invalidate()', helper)
        self.assertIn('optional.invalidate()', helper)
        tile = (forge/'buildcraft/lib/tile/TileBC_Neptune.java').read_text()
        self.assertIn('caps.invalidate();', tile)
        self.assertIn('caps.revive();', tile)


    def test_real_gradle_compile_regressions_are_guarded(self):
        for target, java in self.java.items():
            with self.subTest(target=target):
                # Packet contexts must remain canonical and loader-neutral at shared call sites.
                for relative in ('buildcraft/transport/pipe/PluggableHolder.java', 'buildcraft/lib/tile/TileBC_Neptune.java'):
                    source = (java/relative).read_text()
                    self.assertNotIn('BCPacketBCPacketContext', source)
                    self.assertNotRegex(source, r'import net\.(?:minecraftforge|neoforged).*BCPacketContext')

        forge119 = self.java['1.19.2-forge']
        forge120 = self.java['1.20.1-forge']

        update = (forge119/'buildcraft/lib/net/MessageUpdateTile.java').read_text()
        self.assertNotIn('context.getNetworkManager()', update)
        self.assertIn('MessageUpdateTileClientHandler.getClientLevel()', update)

        forestry = (forge119/'buildcraft/compat/forestry/pipe/ForestryPropolisNetwork.java').read_text()
        self.assertIn('new ForgePacketContext(context.get())', forestry)

        ic2 = (forge119/'buildcraft/compat/ic2/Ic2Compat.java').read_text()
        self.assertIn('List<BCRegistryEntry<? extends Item>> FLUID_CELLS', ic2)
        self.assertNotIn('RegistryObject<Item>', ic2)

        recipes = (forge119/'buildcraft/silicon/BCSiliconRecipes.java').read_text()
        self.assertIn('preInit(BCRegistryBinder modEventBus)', recipes)
        self.assertNotIn('IEventBus', recipes)

        transport = (forge119/'buildcraft/transport/BCTransportEventDist.java').read_text()
        setup_start = transport.index('onClientSetup(FMLClientSetupEvent event)')
        common_start = transport.index('onClientCommonSetup(FMLCommonSetupEvent event)')
        self.assertIn('PlatformClientRegistration.screens(event, BCTransportClientGuis::clientInit)', transport[setup_start:common_start])
        self.assertNotIn('PlatformClientRegistration.screens(', transport[common_start:])

        energy = (forge119/'buildcraft/transport/pipe/flow/PipeFlowForgeEnergy.java').read_text()
        self.assertIn('PlatformStorage.pipeEnergy(pipe.getHolder()', energy)
        self.assertNotIn('getCapabilityFromPipe(side, ForgeCapabilities.ENERGY)', energy)

        schematic = (forge120/'buildcraft/builders/snapshot/SchematicBlockDefault.java').read_text()
        self.assertIn('import net.minecraft.core.registries.BuiltInRegistries;', schematic)
        core_blocks = (forge120/'buildcraft/core/BCCoreBlocks.java').read_text()
        self.assertIn('import net.minecraft.world.level.material.MapColor;', core_blocks)

    def test_migrated_gameplay_events_are_no_longer_native_subscribers(self):
        owners = ('lib/BCLibEventDist','transport/BCTransportEventDist','builders/BCBuildersEventDist','robotics/SimpleRobotRegistryProvider','transport/stripes/PipeExtensionManager','energy/BCEnergy')
        for target, java in self.java.items():
            for name in owners:
                with self.subTest(target=target, owner=name):
                    text = (java/'buildcraft'/(name+'.java')).read_text()
                    self.assertIn('registerGameplayEvents()',text)
                    self.assertIn('gameplayEventsRegistered',text)
                    self.assertNotRegex(text,r'@SubscribeEvent\s+(?:public|private|protected)\s+(?:static\s+)?void\s+\w+\(BCEvents\.')
                    self.assertNotRegex(text,r'import net\.(?:minecraftforge|neoforged).*\.(?:LevelTickEvent|ServerTickEvent|PlayerTickEvent|EntityJoinLevelEvent|ChunkWatchEvent);')
            transport = (java/'buildcraft/transport/BCTransportEventDist.java').read_text()
            # Wire networks must tick once at END; registering START as well causes a duplicate tick.
            self.assertEqual(0,transport.count('PlatformEvents.levelTick(BCEvents.Phase.START'))
            self.assertEqual(1,transport.count('PlatformEvents.levelTick(BCEvents.Phase.END'))
            transport_bootstrap = (java/'buildcraft/transport/BCTransport.java').read_text()
            self.assertNotIn('EVENT_BUS.register(BCTransportEventDist.class)', transport_bootstrap)

    def test_optimized_lookup_matches_full_layer_resolution(self):
        for target in TARGETS:
            layout = target_layout(target, self.props)
            for logical, expected in effective_source_files(layout,self.props).items():
                self.assertEqual(expected,resolve_effective_source(layout,self.props,logical),(target,logical))
            for missing in ('src/main/java/buildcraft/NotExistingSourceProbe.java','../x','/etc/passwd','.bc-source-layer'):
                self.assertIsNone(resolve_effective_source(layout,self.props,missing))

class ArchitectureOwnershipTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        spec = importlib.util.spec_from_file_location(
            "architecture_hardening", ROOT / "scripts/validate-architecture-hardening.py"
        )
        cls.validator = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(cls.validator)
        cls.props = load_properties()

    def test_layer_markers_are_not_source_overrides(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            (root / ".bc-source-layer").write_text("ownership metadata", encoding="utf-8")
            (root / "real.txt").write_text("actual source", encoding="utf-8")
            self.assertEqual({"real.txt": root / "real.txt"}, self.validator.file_map(root))

    def test_cross_loader_canonical_match_is_not_a_redundant_downport(self):
        relative = "src/main/java/buildcraft/builders/tile/IRobotBuilderTarget.java"
        fabric = target_layout("1.21.1-fabric", self.props)
        neo = target_layout("1.21.11-neoforge", self.props)
        downport = resolve_effective_source(fabric, self.props, relative)
        canonical = resolve_effective_source(neo, self.props, relative)
        self.assertTrue(downport.is_relative_to(fabric.family_platform_downport_root))
        self.assertEqual(downport.read_bytes(), canonical.read_bytes())
        fallback = resolve_effective_source(
            fabric, self.props, relative, excluded_sources=frozenset({downport})
        )
        self.assertIsNotNone(fallback)
        self.assertNotEqual(downport.read_bytes(), fallback.read_bytes())
        self.assertIsNone(self.validator.byte_identical_fallback(fabric, self.props, relative, downport))

    def test_duplicate_check_uses_real_native_materialization(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            relative = "src/main/java/buildcraft/ArchitectureProbe.java"
            layout = replace(
                target_layout("1.21.1-fabric", self.props),
                shared_root=root / "shared", family_root=root / "family",
                family_base_root=None, family_base_excludes=(), family_excludes=(),
                family_downport_root=None, platform_root=root / "platform", platform_excludes=(),
                family_platform_base_root=None, family_platform_base_excludes=(),
                family_platform_root=root / "native", family_platform_excludes=(),
                family_platform_downport_root=root / "downport", overlay_root=root / "overlay",
                target_excludes=frozenset(),
            )
            native = layout.family_platform_root / relative
            downport = layout.family_platform_downport_root / relative
            for source in (native, downport):
                source.parent.mkdir(parents=True, exist_ok=True)
                source.write_text("package buildcraft; class ArchitectureProbe {}\n", encoding="utf-8")
            self.assertEqual(native, self.validator.byte_identical_fallback(layout, self.props, relative, downport))
            native.write_text("package buildcraft; class ArchitectureProbe { int n; }\n", encoding="utf-8")
            self.assertIsNone(self.validator.byte_identical_fallback(layout, self.props, relative, downport))
            native.unlink()
            self.assertIsNone(self.validator.byte_identical_fallback(layout, self.props, relative, downport))

    def test_identical_raw_sources_with_different_transform_modes_are_not_duplicates(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            relative = "src/main/java/buildcraft/ArchitectureProbe.java"
            layout = replace(
                target_layout("1.21.11-fabric", self.props),
                shared_root=root / "shared", family_root=root / "family",
                family_base_root=None, family_base_excludes=(), family_excludes=(),
                family_downport_root=None, platform_root=root / "platform", platform_excludes=(),
                family_platform_base_root=None, family_platform_base_excludes=(),
                family_platform_root=root / "native", family_platform_excludes=(),
                family_platform_downport_root=root / "downport", overlay_root=root / "overlay",
                target_excludes=frozenset(),
            )
            shared = layout.shared_root / relative
            downport = layout.family_platform_downport_root / relative
            for source in (shared, downport):
                source.parent.mkdir(parents=True, exist_ok=True)
                source.write_text("package buildcraft;\nimport net.minecraft.resources.ResourceLocation;\nclass ArchitectureProbe { ResourceLocation id; }\n", encoding="utf-8")
            self.assertEqual(shared.read_bytes(), downport.read_bytes())
            self.assertIsNone(self.validator.byte_identical_fallback(layout, self.props, relative, downport))


if __name__=='__main__':
    unittest.main(verbosity=2)
