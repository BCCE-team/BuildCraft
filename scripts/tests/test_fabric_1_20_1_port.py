"""Static source-port gates; no substitute for dependency resolution or GameTests."""
from pathlib import Path
import json
import re
import sys
import tempfile
import unittest
import shutil
ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
from source_layout import materialize_target
from minecraft_compat_fixture import parse_sources
from lens_render_fixture import execute_target
from fabric_1_20_1_gui_fixture import exercise_screen_bounds, exercise_fluid_uv

class Fabric1201PortTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        temp = tempfile.TemporaryDirectory(prefix='bc1201fabric-')
        cls.addClassCleanup(temp.cleanup)
        cls.tree = materialize_target('1.20.1-fabric', Path(temp.name) / 'effective')
        cls.java = cls.tree / 'src/main/java'
        cls.res = cls.tree / 'src/main/resources'

    def test_java_17_syntax(self):
        if not (shutil.which('javac') and shutil.which('java')):
            self.skipTest('JDK unavailable')
        result = parse_sources([self.tree / 'src' / name / 'java' for name in ('main', 'test', 'gametest')], release=17)
        print(result, flush=True)
        self.assertEqual(result.count('0 errors (parse only)'), 3)

    def test_loader_metadata_and_mixins(self):
        mod = json.loads((self.res / 'fabric.mod.json').read_text())
        self.assertEqual(mod['depends']['minecraft'], '1.20.1')
        self.assertEqual(mod['depends']['java'], '>=17')
        self.assertEqual(mod['name'], 'BuildCraft Community Edition')
        self.assertEqual(json.loads((self.res / 'pack.mcmeta').read_text())['pack']['pack_format'], 15)
        for config in mod['mixins']:
            data = json.loads((self.res / config).read_text())
            self.assertEqual(data['compatibilityLevel'], 'JAVA_17')
            for name in data['mixins'] + data['client']:
                self.assertTrue((self.java / Path(*data['package'].split('.')) / (name + '.java')).is_file(), name)
        self.assertIn('playerLoadedChunk', (self.java / 'buildcraft/fabric/mixin/PlayerChunkSenderMixin.java').read_text())

    def test_no_direct_forge_imports(self):
        for p in self.java.rglob('*.java'):
            self.assertIsNone(re.search(r'^import (?:static )?net\.(?:minecraftforge|neoforged)\.', p.read_text(), re.M), p)

    def test_bucket_textures_and_models(self):
        models = self.res / 'assets/buildcraftenergy/models/item'
        buckets = [p for p in models.glob('*/*_bucket.json') if p.parent.name != 'fluid_overlays']
        self.assertEqual(len(buckets), 30)
        gases = 0
        for p in buckets:
            model = json.loads(p.read_text())
            self.assertEqual(model['textures']['layer0'], 'minecraft:item/bucket')
            loc = model['textures']['layer1'].split(':', 1)[1]
            self.assertTrue((self.res / 'assets/buildcraftenergy/textures' / (loc + '.png')).is_file(), p)
            if model['parent'].endswith('/gas_bucket'):
                gases += 1
        self.assertEqual(gases, 10)
        self.assertTrue((models/'fluid_overlays/gas_bucket.json').is_file())

    def test_legacy_recipe_resources(self):
        count=0
        for p in self.res.glob('data/*/recipes/**/*.json'):
            text = p.read_text()
            data = json.loads(text)
            self.assertNotIn('"forge:nbt"', text, p)
            self.assertNotEqual(data.get('type'), 'forge:conditional', p)
            if data.get('type') == 'buildcraftlib:nbt_shaped': count += 1
        self.assertGreater(count, 0)

    def test_native_wire_and_converter_contracts(self):
        net = (self.java/'buildcraft/lib/net/MessageManager.java').read_text()
        self.assertIn('FriendlyByteBuf', net)
        self.assertNotIn('PayloadTypeRegistry', net)
        self.assertIn('ServerPlayNetworking.registerGlobalReceiver', net)
        self.assertIn('getMjPerTick()', (self.java/'buildcraft/energy/tile/TileEngineFE.java').read_text())
        self.assertIn('getFeGenerationRate()', (self.java/'buildcraft/energy/tile/TileDynamoMJ.java').read_text())

    def text(self, path):
        return (self.java / ('buildcraft/' + path)).read_text()

    def test_old_interaction_and_capability_signatures(self):
        blocks = ['builders/block/' + name for name in (
            'BlockFiller', 'BlockBuilder', 'BlockArchitectTable', 'BlockElectronicLibrary', 'BlockReplacer')]
        blocks += ['factory/block/BlockAutoWorkbenchItems', 'transport/block/BlockFilteredBuffer', 'transport/block/BlockPipeHolder']
        for path in blocks:
            text = self.text(path + '.java')
            self.assertNotIn('ItemInteractionResult', text, path)
            self.assertRegex(text, r'public InteractionResult use\(BlockState state, Level world, BlockPos pos, Player player,\s*InteractionHand hand, BlockHitResult')
        self.assertIn('return activatePipe(state, world, pos, player, hand, hit);', self.text('transport/block/BlockPipeHolder.java'))
        for path in ['core/statements/TriggerMachine', 'core/statements/ActionMachineControl', 'core/statements/CoreActionProvider', 'transport/pipe/behaviour/PipeBehaviourWoodPower']:
            self.assertIn('CapUtil.getCapability(', self.text(path + '.java'))
        self.assertIn('lib.internal.capabilities.IBCCapabilityProvider', self.text('transport/internal/pipe/IPipe.java'))

    def test_legacy_nbt_and_saved_data(self):
        for path in ['builders/snapshot/BuildersPlacementSnapshot', 'builders/snapshot/SchematicBlockDefault', 'transport/pipe/SchematicBlockPipe', 'transport/stripes/PipePlacementSnapshot', 'transport/stripes/PipeExtensionManager']:
            text = self.text(path + '.java')
            self.assertNotRegex(text, r'saveWithFullMetadata\([^)]*registryAccess')
            self.assertNotIn('loadWithComponents(', text)
        self.assertIn('new NbtAccounter(MAX_UNCOMPRESSED_SNAPSHOT_BYTES)', self.text('builders/snapshot/MessageSnapshotResponse.java'))
        self.assertIn('computeIfAbsent(TicketData::new, TicketData::new,', self.text('lib/platform/chunk/PlatformChunkTickets.java'))
        self.assertIn('computeIfAbsent(Pending::new, Pending::new,', self.text('builders/tile/QuarryFrameCleanup.java'))
        self.assertIn('matchesPlacedEntity(Entity entity, BlockPos basePos', self.text('builders/snapshot/SchematicEntityDefault.java'))

    def test_legacy_model_bake_and_alpha(self):
        self.assertIn('event.register(modelLocation)', self.text('lib/client/model/ModelHolderStatic.java'))
        self.assertIn('Map<net.minecraft.resources.ResourceLocation,', self.text('fabric/FabricModelLifecycle263.java'))
        material = self.text('lib/client/render/material/LegacyMaterialAlpha.java')
        self.assertIn('Codec.unit(new AlphaSpriteSource())', material)
        self.assertIn('() -> loadAlphaSprite', material)
        self.assertIn('flushWorldLasers()', self.text('core/client/CoreWorldGeometry.java'))
        self.assertEqual(self.text('core/block/BlockEngine_BC8.java').count('ItemStack getCloneItemStack('), 1)

    def test_legacy_lens_opacity(self):
        print(execute_target('1.20.1-fabric', self.java / 'buildcraft/silicon/client/model/plug/PlugBakerLens.java', modern=False))

    def test_legacy_fluid_atlas_uv(self):
        exercise_fluid_uv(self.text('lib/client/render/fluid/FluidRenderer.java'))

    def test_legacy_screen_bounds(self):
        exercise_screen_bounds(self.java)
        aw = (self.res / 'buildcraft.accesswidener').read_text()
        for field in ('leftPos', 'topPos', 'imageWidth', 'imageHeight'):
            self.assertIn('accessible field net/minecraft/client/gui/screens/inventory/AbstractContainerScreen ' + field + ' I', aw)

    def test_legacy_blueprint_preview_component(self):
        for item, condition in [('ItemSnapshot', 'getHeader(stack) == null'), ('ItemSchematicSingle', '!isValidUsed(stack)')]:
            code = self.text('builders/item/' + item + '.java')
            self.assertIn('getTooltipImage(ItemStack stack)', code)
            self.assertIn(condition, code)
            self.assertIn('Optional.of(new BlueprintTooltipData(stack))', code)
        self.assertIn('TooltipComponentCallback.EVENT.register', self.text('builders/client/FabricBuildersClient.java'))
        tooltip = self.text('builders/client/tooltip/BlueprintClientTooltip.java')
        self.assertIn('ClientSnapshots.INSTANCE.getSnapshot(header.key)', tooltip)
        self.assertIn('SingleSchematicPreviewCache.previewFor(stack)', tooltip)
        self.assertIn('BlueprintRenderer.renderSnapshot(graphics, snapshot', tooltip)

    def test_legacy_jei_and_jade_contracts(self):
        jade = self.text('compat/jade/BuildCraftJadePlugin.java')
        self.assertEqual(jade.count('getGroups(ServerPlayer player, ServerLevel world, Object target, boolean showDetails)'), 4)
        self.assertEqual(jade.count('IServerExtensionProvider<Object, '), 4)
        self.assertIn('preserveBuildCraftTitleColours(ITooltip tooltip, Accessor<?> accessor)', jade)
        jei = self.text('compat/jei/BuildCraftJeiPlugin.java')
        self.assertIn('addCategoryExtension(PipeRecipe.class, PipeCraftingCategoryExtension::new)', jei)
        self.assertIn('new JeiFluidIngredient(fluid.getFluid(), droplets, fluid.getTag())', jei)
        self.assertIn('addTooltipCallback((recipeSlotView, tooltip) -> sanitizeFluidTooltip(tooltip))', jei)

    def test_transport_prediction_state(self):
        flow = self.text('transport/pipe/flow/PipeFlowItems.java')
        item = self.text('transport/pipe/flow/TravellingItem.java')
        for field in ('clientBoundaryPrediction','clientCenterPrediction','clientCenterPredictionSide','clientStackId','clientSuccessorLinked'):
            self.assertRegex(item, r'(?:boolean|int|Direction) ' + field + r'\b')
            self.assertIn(field, flow)
        self.assertIn('new TravellingItem(itemTag, tickNow)', flow)
        self.assertIn('item.writeToNbt(tickNow)', flow)
        self.assertIn('stack.save(new net.minecraft.nbt.CompoundTag())', item)

    def test_nbt_stack_limits_and_quarry_enchanting(self):
        config = json.loads((self.res / 'buildcraft.fabric263.mixins.json').read_text())
        for name in ('LegacyItemStackLimitMixin', 'QuarryEnchantingMixin', 'QuarryAnvilMixin'):
            self.assertIn(name, config['mixins'])
        limits = self.text('fabric/mixin/LegacyItemStackLimitMixin.java')
        for name in ('ItemSnapshot', 'ItemMapLocation', 'ItemRedstoneBoard'):
            self.assertIn('instanceof ' + name, limits)
        self.assertIn('used ? 1 : 16', self.text('builders/item/ItemSnapshot.java'))
        self.assertIn('getCount() == other.baseStack.getCount()', self.text('lib/misc/ItemStackKey.java'))
        self.assertIn('ItemStack.isSameItemSameTags', self.text('lib/misc/ItemStackKey.java'))
        self.assertIn('getAvailableEnchantmentResults', self.text('fabric/mixin/QuarryEnchantingMixin.java'))
        self.assertIn('quarry.canApplyAtEnchantingTable(stack, enchantment)', self.text('fabric/mixin/QuarryAnvilMixin.java'))

    def test_robot_old_data_and_combat(self):
        robot = self.text('robotics/entity/EntityRobot.java')
        self.assertIn('defineSynchedData()', robot)
        self.assertNotIn('SynchedEntityData.Builder', robot)
        self.assertIn('entityData.define(ROBOT_ENERGY, 0)', robot)
        self.assertIn('ContainerHelper.saveAllItems(tag, inventory)', robot)
        self.assertIn('ContainerHelper.loadAllItems(tag, inventory)', robot)
        self.assertIn('EnchantmentHelper.getDamageBonus', robot)
        self.assertIn('itemInUse.hurtEnemy(living, fakePlayer)', robot)

    def test_legacy_display_container_accepts_handler_interface(self):
        display = self.text('silicon/compat/SiliconDisplayContainer263.java')
        menu = self.text('silicon/container/ContainerAdvancedCraftingTable.java')
        self.assertIn('SiliconDisplayContainer263(IItemHandler display)', display)
        self.assertIn('this(display.getSlots(), display::getStackInSlot)', display)
        self.assertIn('IItemHandler clientResult', menu)
        self.assertIn('new SiliconDisplayContainer263(clientResult)', menu)
        self.assertIn('boolean mayPickup(Player player) { return false; }', display)
        self.assertIn('boolean mayPlace(ItemStack stack) { return false; }', display)

    def test_legacy_biome_codec_error_consumers(self):
        text = self.text('lib/misc/JsonUtil.java')
        callbacks = re.findall(r'\.getOrThrow\(false, s -> \{(.*?)\}\);', text, re.S)
        self.assertEqual(len(callbacks), 2)
        for callback in callbacks:
            self.assertIn('BCLog.logger.debug(', callback)
            self.assertNotRegex(callback, r'\breturn\b')

if __name__ == '__main__': unittest.main()
