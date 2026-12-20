#!/usr/bin/env python3
"""Cross-target brush/facade resolver, world-data and network compatibility regressions."""
from __future__ import annotations

from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
from source_config import load_properties, target_layout
from source_layout import resolve_effective_source, _materialize_text_file

TARGETS = (
    '1.19.2-forge', '1.20.1-forge', '1.21.1-neoforge',
    '1.21.11-neoforge', '26.1.2-neoforge', '26.2-neoforge', '26.3-neoforge',
)


def effective(target: str, path: str) -> str:
    props = load_properties()
    layout = target_layout(target, props)
    logical = 'src/main/java/buildcraft/' + path + '.java'
    source = resolve_effective_source(layout, props, logical)
    if source is None:
        raise AssertionError(f'{target}: {path}: no effective source')
    with tempfile.TemporaryDirectory(prefix='bc-paint-source-') as td:
        out = Path(td) / 'Source.java'
        _materialize_text_file(source, out, logical_relative=logical,
                               minecraft=target.split('-')[0], family=layout.family,
                               platform=layout.platform, preprocess=True)
        return out.read_text(encoding='utf-8')


class PaintbrushAllTargetsTest(unittest.TestCase):
    def test_scraper_registration_and_blank_stack_limit_on_every_target(self):
        props = load_properties()
        for target in props["targets"].split(","):
            with self.subTest(target=target):
                items = effective(target, "core/BCCoreItems")
                blank = next(line for line in items.splitlines() if ' PAINT_BRUSH =' in line and '"paintbrush/clean"' in line)
                scraper = next(line for line in items.splitlines() if ' SCRAPER =' in line and '"scraper"' in line)
                self.assertIn(".stacksTo(1)", blank)
                self.assertIn(", null, true)", scraper)
                self.assertIn(".durability(250)", scraper)
                self.assertIn('"buildcraftcore:scraper"', effective(target, "lib/CreativeTabManager"))

    @unittest.skipUnless(shutil.which("javac") and shutil.which("java"), "JDK needed")
    def test_scraper_and_blank_brush_use_real_selected_methods(self):
        props = load_properties()
        checked = set()
        for target in props["targets"].split(","):
            with self.subTest(target=target):
                src = effective(target, "core/item/ItemPaintbrush_BC8")
                # Extract the selected production methods; use a stub world and paint service.
                signature = src.index("public InteractionResult useOn(UseOnContext ctx)")
                beyond_use = src.index("\n    }", signature) + len("\n    }")
                code = src[signature:beyond_use]
                signature = src.index("public boolean tryBrush(")
                code += "\n" + src[signature:src.rindex("}")]
                if "public static boolean shouldOverrideBlockUse" in src:
                    priority_signature = src.index("public static boolean shouldOverrideBlockUse")
                    priority_end = src.index("\n    }", priority_signature) + len("\n    }")
                    code += "\n" + src[priority_signature:priority_end]
                    priority = """
        check(!Brush.shouldOverrideBlockUse(new ItemStack(blank), level, pos), "blank blocks interaction");
        check(Brush.shouldOverrideBlockUse(new ItemStack(scraper), level, pos), "scraper doesn't reach pipe");
        level.state = new BlockState(new SignBlock());
        check(!Brush.shouldOverrideBlockUse(new ItemStack(scraper), level, pos), "scraper blocks a sign");
        check(Brush.shouldOverrideBlockUse(new ItemStack(dyed), level, pos), "dyed brush loses sign priority");
"""
                else:
                    # Legacy Forge uses the same decision directly in its event handler.
                    signature = src.index("public static void onRightClickBlock")
                    code += "\n" + src[signature:src.index("\n    }", signature) + len("\n    }")]
                    priority = """
        var click = new PlayerInteractEvent.RightClickBlock(new ItemStack(blank), level);
        Brush.onRightClickBlock(click);
        check(click.block == null && click.item == null, "blank blocks interaction");
        click = new PlayerInteractEvent.RightClickBlock(new ItemStack(scraper), level);
        Brush.onRightClickBlock(click);
        check(click.block == Event.Result.DENY && click.item == Event.Result.ALLOW, "scraper doesn't reach pipe");
        level.state = new BlockState(new SignBlock());
        click = new PlayerInteractEvent.RightClickBlock(new ItemStack(scraper), level);
        Brush.onRightClickBlock(click);
        check(click.block == null, "scraper blocks a sign");
        click = new PlayerInteractEvent.RightClickBlock(new ItemStack(dyed), level);
        Brush.onRightClickBlock(click);
        check(click.block == Event.Result.DENY && click.item == Event.Result.ALLOW, "dyed brush loses sign priority");
"""
                code = code.replace("ItemPaintbrush_BC8", "Brush")
                if code in checked:
                    continue
                checked.add(code)
                fixture = """import java.util.function.Consumer;
public class Main {
    enum DyeColor { RED }
    enum InteractionResult { PASS, SUCCESS, FAIL }
    enum InteractionHand { MAIN_HAND, OFF_HAND }
    enum EquipmentSlot { MAINHAND, OFFHAND }
    static class BlockPos {}
    static class Vec3 {}
    static class Direction {}
    static class CompoundTag {}
    static class BedBlock {}
    static class ShulkerBoxBlock {}
    static class BannerBlock {}
    static class WallBannerBlock {}
    static class SignBlock {}
    static class SignBlockEntity {}
    interface ICustomPaintHandler {}
    static class Pipe implements ICustomPaintHandler {}
    record BlockState(Object getBlock) {}
    static class Level {
        boolean client;
        BlockState state = new BlockState(new Pipe());
        boolean isClientSide() { return client; }
        BlockState getBlockState(BlockPos p) { return state; }
        Object getBlockEntity(BlockPos p) { return state.getBlock() instanceof SignBlock ? new SignBlockEntity() : null; }
    }
    static class ItemStack {
        Object item;
        int damage;
        ItemStack(Object item) { this.item = item; }
        Object getItem() { return item; }
        int getDamageValue() { return damage; }
        boolean isEmpty() { return item instanceof Brush brush && damage >= (brush.scraper ? 250 : 64); }
        CompoundTag getTag() { return null; }
        void setTag(CompoundTag t) {}
        void hurtAndBreak(int amount, Player p, EquipmentSlot slot) { damage += amount; }
        void hurtAndBreak(int amount, Player p, Consumer<Player> broken) { damage += amount; }
    }
    static class Player {
        static int replacements;
        Inventory inventoryMenu = new Inventory();
        void broadcastBreakEvent(InteractionHand h) {}
        void broadcastBreakEvent(EquipmentSlot slot) {}
        void setItemInHand(InteractionHand h, ItemStack s) { replacements++; }
    }
    static class Inventory { void broadcastChanges() {} }
    record UseOnContext(Level getLevel, ItemStack getItemInHand) {
        Player getPlayer() { return new Player(); }
        BlockPos getClickedPos() { return new BlockPos(); }
        InteractionHand getHand() { return InteractionHand.MAIN_HAND; }
        Vec3 getClickLocation() { return new Vec3(); }
        Direction getClickedFace() { return new Direction(); }
    }
    static class Event { enum Result { DENY, ALLOW } }
    static class PlayerInteractEvent {
        static class RightClickBlock {
            ItemStack stack; Level level; Event.Result block, item;
            RightClickBlock(ItemStack stack, Level level) { this.stack=stack; this.level=level; }
            ItemStack getItemStack() { return stack; }
            Level getLevel() { return level; }
            BlockPos getPos() { return new BlockPos(); }
            void setUseBlock(Event.Result r) { block=r; }
            void setUseItem(Event.Result r) { item=r; }
        }
    }
    static class ItemStackUtil {
        static CompoundTag getCustomDataOrNull(ItemStack s) { return null; }
        static void setCustomData(ItemStack s, CompoundTag t) {}
    }
    static class BCCoreItems { static Holder PAINT_BRUSH = new Holder(); }
    static class Holder { ItemStack get() { return new ItemStack(null); } }
    static class SoundUtil {
        static int sounds;
        static void playChangeColour(Level w, BlockPos p, DyeColor c) { sounds++; }
    }
    static class BlockInteractionRuntime {
        static int calls;
        static DyeColor last;
        static InteractionResult result = InteractionResult.SUCCESS;
        static InteractionResult paint(Level w, BlockPos p, BlockState s, Vec3 point, Direction side, DyeColor c, Player a) {
            calls++; last=c; return result;
        }
    }
    static class Brush {
        private DyeColor type;
        private boolean scraper;
        Brush(DyeColor t, boolean s) { type=t; scraper=s; }
        InteractionResult paintSignText(Level w, BlockPos p, Player a) { return InteractionResult.PASS; }
""" + code + """
    }
    static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
    public static void main(String[] args) {
        var blank = new Brush(null, false);
        var scraper = new Brush(null, true);
        var dyed = new Brush(DyeColor.RED, false);
        var level = new Level();
        var pos = new BlockPos();
        check(blank.useOn(new UseOnContext(level, new ItemStack(blank))) == InteractionResult.PASS, "blank used");
        check(!blank.tryBrush(new ItemStack(blank), level, pos, level.state, new Vec3(), new Direction(), null), "blank painted");
        check(BlockInteractionRuntime.calls == 0 && SoundUtil.sounds == 0, "blank touched world");
        var tool = new ItemStack(scraper);
        level.client = true;
        check(scraper.useOn(new UseOnContext(level, tool)) == InteractionResult.SUCCESS, "scraper failed prediction");
        check(BlockInteractionRuntime.calls == 0 && tool.damage == 0, "client modified world or stack");
        level.client = false;
        check(scraper.useOn(new UseOnContext(level, tool)) == InteractionResult.SUCCESS, "scraper couldn't clear");
        check(BlockInteractionRuntime.calls == 1 && BlockInteractionRuntime.last == null, "scraper sent color");
        check(tool.damage == 1 && SoundUtil.sounds == 1, "scraper did not lose exactly one durability");
        BlockInteractionRuntime.result = InteractionResult.PASS;
        check(scraper.useOn(new UseOnContext(level, tool)) == InteractionResult.FAIL, "no-op succeeded");
        check(tool.damage == 1 && SoundUtil.sounds == 1, "no-op wore out the tool or played a sound");
        BlockInteractionRuntime.result = InteractionResult.SUCCESS;
        for (int use = 2; use <= 250; use++) {
            check(scraper.useOn(new UseOnContext(level, tool)) == InteractionResult.SUCCESS, "scraper failed on use " + use);
            check(tool.isEmpty() == (use == 250), "wrong scraper break point at use " + use);
        }
        check(Player.replacements == 0, "broken scraper generated a replacement");
        var brush = new ItemStack(dyed);
        check(dyed.useOn(new UseOnContext(level, brush)) == InteractionResult.SUCCESS, "dyed brush failed");
        check(BlockInteractionRuntime.last == DyeColor.RED && brush.damage == 1, "colored brush regression");
        brush.damage = 63;
        check(dyed.useOn(new UseOnContext(level, brush)) == InteractionResult.SUCCESS, "last colored use failed");
        check(brush.isEmpty() && Player.replacements == 1, "colored brush did not become blank");
""" + priority + """
    }
}
"""
                with tempfile.TemporaryDirectory(prefix="bc-scraper-") as temp:
                    source = Path(temp) / "Main.java"
                    source.write_text(fixture, encoding="utf-8")
                    compiled = subprocess.run(["javac", str(source)], capture_output=True, text=True)
                    self.assertEqual(compiled.returncode, 0, compiled.stderr)
                    ran = subprocess.run(["java", "-cp", temp, "Main"], capture_output=True, text=True)
                    self.assertEqual(ran.returncode, 0, ran.stderr)

    def test_materialized_paint_handlers_and_bed_pair_are_present_in_all_seven(self):
        for target in TARGETS:
            with self.subTest(target=target):
                src = effective(target, 'lib/internal/block/CustomPaintHelper')
                for required in (
                    'BlockState recoloredState(', 'if (target == null || target == Blocks.AIR',
                    'result.hasProperty(property)', 'RECOLOR_MAP.put(BedBlock.class, "_bed")',
                    'recolorBed(world, pos, original, colored, paint)',
                    'partner.getValue(BedBlock.PART) == part',
                    'world.setBlock(partnerPos, coloredPartner, 2 | 16 | 32)',
                    'previous.saveWithFullMetadata(', 'reverted != null',
                    'replacement.setChanged();', 'world.sendBlockUpdated(pos, original, colored, 3);',
                    'world.isClientSide()',
                ):
                    self.assertIn(required, src, (target, required))
                self.assertNotIn('new ResourceLocation(paint.getName() + type)', src)
                self.assertNotIn('//?', src)
                if target.startswith(('26.', '1.21.11')):
                    self.assertIn('TagValueInput.create(', src)
                    self.assertIn('.map(net.minecraft.core.Holder.Reference::value).orElse(Blocks.AIR)', src)
                else:
                    self.assertNotIn('TagValueInput.create(', src)

    def test_brush_is_server_authoritative_and_only_consumes_durability_after_success(self):
        for target in TARGETS:
            with self.subTest(target=target):
                src = effective(target, 'core/item/ItemPaintbrush_BC8')
                self.assertIn('if (level.isClientSide()) return InteractionResult.SUCCESS;', src)
                self.assertIn('if (result != InteractionResult.SUCCESS)', src)
                self.assertIn('SoundUtil.playChangeColour(level, pos, type);', src)
                self.assertLess(src.index('if (level.isClientSide())'), src.index('stack.hurtAndBreak('))
                self.assertLess(src.index('if (result != InteractionResult.SUCCESS)'), src.index('stack.hurtAndBreak('))
                self.assertIn('ctx.getItemInHand()', src)

    def test_interaction_priority_prevents_bed_sleep_and_shulker_open(self):
        for target in TARGETS:
            with self.subTest(target=target):
                src = effective(target, 'core/item/ItemPaintbrush_BC8')
                core = effective(target, 'core/BCCore')
                if target.endswith('neoforge'):
                    # The family source owns the vanilla-only decision, while the
                    # native NeoForge adapter owns the event and TriState API.
                    self.assertIn('public static boolean shouldOverrideBlockUse(ItemStack brushStack, Level level, BlockPos pos)', src)
                    self.assertIn('brushStack.getItem() instanceof ItemPaintbrush_BC8 brush', src)
                    self.assertNotIn('net.neoforged', src)
                    self.assertNotIn('PlayerInteractEvent', src)
                    self.assertIn('NeoForge.EVENT_BUS.addListener(this::onPaintbrushRightClickBlock)', core)
                    self.assertIn('private void onPaintbrushRightClickBlock(PlayerInteractEvent.RightClickBlock event)', core)
                    self.assertIn('ItemPaintbrush_BC8.shouldOverrideBlockUse(event.getItemStack(), event.getLevel(), event.getPos())', core)
                    self.assertIn('event.setUseBlock(TriState.FALSE)', core)
                    self.assertIn('event.setUseItem(TriState.TRUE)', core)
                    if target == '1.21.1-neoforge':
                        self.assertIn('net.neoforged.neoforge.common.util.TriState;', core)
                    else:
                        self.assertIn('net.minecraft.util.TriState;', core)
                else:
                    self.assertIn('public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event)', src)
                    self.assertIn('event.getItemStack().getItem() instanceof ItemPaintbrush_BC8 brush', src)
                    self.assertIn('event.setUseBlock(Event.Result.DENY)', src)
                    self.assertIn('event.setUseItem(Event.Result.ALLOW)', src)
                    self.assertIn('MinecraftForge.EVENT_BUS.addListener(ItemPaintbrush_BC8::onRightClickBlock)', core)
                self.assertIn('brush.type == null', src)
                for block in ('BedBlock', 'ShulkerBoxBlock', 'BannerBlock', 'WallBannerBlock'):
                    self.assertIn('instanceof ' + block, src)
                self.assertNotIn('//?', src)

    @unittest.skipUnless(shutil.which('javac') and shutil.which('java'), 'JDK needed')
    def test_neoforge_click_bridge_compiles_and_only_overrides_paintable_targets(self):
        # Compile the actual method selected by each native API generation,
        # rather than only looking for method signatures in source text.
        for target in ('1.21.1-neoforge', '1.21.11-neoforge', '26.3-neoforge'):
            with self.subTest(target=target):
                src = effective(target, 'core/BCCore')
                start = src.index('    private void onPaintbrushRightClickBlock(')
                end = src.index('    private void registerCapabilities(', start)
                actual = src[start:end]
                code = '''public class Main {
  enum TriState { TRUE, FALSE, DEFAULT }
  static class ItemStack {}
  static class BlockPos {}
  static class Level {}
  static class ItemPaintbrush_BC8 {
    static boolean isPaintable;
    static boolean shouldOverrideBlockUse(ItemStack stack, Level level, BlockPos pos) {
      return isPaintable;
    }
  }
  static class PlayerInteractEvent {
    static class RightClickBlock {
      TriState block = TriState.DEFAULT, item = TriState.DEFAULT;
      ItemStack getItemStack() { return new ItemStack(); }
      Level getLevel() { return new Level(); }
      BlockPos getPos() { return new BlockPos(); }
      void setUseBlock(TriState state) { block = state; }
      void setUseItem(TriState state) { item = state; }
    }
  }
  static class BCCore {
''' + actual + '''
  }
  public static void main(String[] args) {
    BCCore core = new BCCore();
    PlayerInteractEvent.RightClickBlock e = new PlayerInteractEvent.RightClickBlock();
    core.onPaintbrushRightClickBlock(e);
    if (e.block != TriState.DEFAULT || e.item != TriState.DEFAULT) throw new AssertionError("changed unrelated click");
    ItemPaintbrush_BC8.isPaintable = true;
    core.onPaintbrushRightClickBlock(e);
    if (e.block != TriState.FALSE || e.item != TriState.TRUE) throw new AssertionError("failed to override useBlock/useItem");
  }
}
'''
                with tempfile.TemporaryDirectory(prefix='bc-click-bridge-') as td:
                    (Path(td) / 'Main.java').write_text(code, encoding='utf-8')
                    subprocess.run(['javac', 'Main.java'], cwd=td, check=True,
                                   capture_output=True, text=True)
                    subprocess.run(['java', 'Main'], cwd=td, check=True,
                                   capture_output=True, text=True)

    def test_facades_change_actual_material_and_sync_full_state(self):
        for target in TARGETS:
            with self.subTest(target=target):
                src = effective(target, 'silicon/plug/PluggableFacade')
                self.assertIn('CustomPaintHelper.recoloredState(', src)
                self.assertIn('FacadeStateManager.validFacadeStates.get(newMaterial)', src)
                self.assertIn('states = new FacadeInstance(', src)
                self.assertIn('states.writeToBuffer(buffer);', src)
                self.assertIn('states = FacadeInstance.readFromBuffer(buffer);', src)
                self.assertIn('isSideSolid = states.areAllStatesSolid(this.side);', src)
                sync=src[src.index('public void readSyncState('):src.index('// Networking')]
                self.assertIn('isSideSolid = states.areAllStatesSolid(this.side);', sync)
                self.assertNotIn('enableStainedGlassPhases()', src)
                holder = effective(target, 'transport/block/BlockPipeHolder')
                self.assertIn('PipeMessageReceiver.PLUGGABLES[', holder)
                self.assertIn('tile.setChanged();', holder)
                if not target.startswith('1.19.2'):
                    self.assertIn('getFacadeSideAt(tile, pos, hitPos, hitSide)', holder)
                    self.assertIn('.bounds().inflate(1.0E-4).contains(localHit)', holder)

    @unittest.skipUnless(shutil.which('javac') and shutil.which('java'), 'JDK needed')
    def test_real_java_resolver_for_dyed_variants_and_compatible_properties(self):
        src = effective('1.21.1-neoforge', 'lib/internal/block/CustomPaintHelper')
        start = src.index('    @Nullable\n    public static BlockState recoloredState(')
        end = src.index('    /** Recolor world blocks', start)
        actual = src[start:end]
        fixture = '''import java.util.*;
public class PaintResolverProbe {
    @interface Nullable {}
    enum DyeColor { WHITE, RED, BLUE, LIGHT_BLUE;
        String getName() { return name().toLowerCase(Locale.ROOT); }
    }
    static class Property<T extends Comparable<T>> {
        final String name;
        Property(String name) { this.name = name; }
    }
    static final Property<String> FACING = new Property<>("facing");
    static final Property<String> PART = new Property<>("part");
    static final Property<Boolean> OCCUPIED = new Property<>("occupied");
    static final Property<Integer> ROTATION = new Property<>("rotation");
    static class Block {
        final String id;
        final Map<Property<?>, Comparable<?>> defaults = new HashMap<>();
        Block(String id) { this.id = id; }
        <T extends Comparable<T>> Block with(Property<T> p, T v) { defaults.put(p, v); return this; }
        BlockState defaultBlockState() { return new BlockState(this, defaults); }
    }
    static class BlockState {
        final Block block;
        final Map<Property<?>, Comparable<?>> values;
        BlockState(Block block, Map<Property<?>, Comparable<?>> values) {
            this.block = block; this.values = new HashMap<>(values);
        }
        Block getBlock() { return block; }
        Set<Property<?>> getProperties() { return values.keySet(); }
        boolean hasProperty(Property<?> p) { return values.containsKey(p); }
        @SuppressWarnings("unchecked")
        <T extends Comparable<T>> T getValue(Property<T> p) { return (T) values.get(p); }
        BlockState setValue(Property<?> p, Comparable<?> v) {
            var map = new HashMap<>(values); map.put(p, v);
            return new BlockState(block, map);
        }
    }
    static class ResourceLocation {
        final String ns, path;
        ResourceLocation(String ns, String path) { this.ns=ns;this.path=path; }
        String getNamespace() { return ns; }
        String getPath() { return path; }
        static ResourceLocation fromNamespaceAndPath(String ns, String path) {
            return new ResourceLocation(ns, path);
        }
    }
    static class Blocks { static final Block AIR = new Block("minecraft:air"); }
    static class Registry {
        final Map<String,Block> data = new HashMap<>();
        void add(Block b) { data.put(b.id, b); }
        ResourceLocation getKey(Block b) {
            String[] parts = b.id.split(":", 2);
            return new ResourceLocation(parts[0], parts[1]);
        }
        Block get(ResourceLocation id) { return data.get(id.ns + ":" + id.path); }
    }
    static class BuiltInRegistries { static final Registry BLOCK = new Registry(); }
    static final Map<Class<? extends Block>,String> RECOLOR_MAP = new HashMap<>();
''' + actual + '''
    static void assertTrue(boolean value, String caseName) {
        if (!value) throw new AssertionError(caseName);
    }
    static Block add(String id, Object... properties) {
        Block b = new Block(id);
        for (int i=0; i < properties.length; i+=2) {
            @SuppressWarnings("unchecked")
            Property prop = (Property) properties[i];
            b.with(prop, (Comparable) properties[i+1]);
        }
        BuiltInRegistries.BLOCK.add(b);
        return b;
    }
    public static void main(String[] args) {
        Block whiteWool = add("minecraft:white_wool");
        Block redWool = add("minecraft:red_wool");
        assertTrue(recoloredState(whiteWool.defaultBlockState(), DyeColor.RED).getBlock() == redWool, "wool");
        assertTrue(recoloredState(redWool.defaultBlockState(), DyeColor.RED) == null, "same color no-op");
        Block blueConcrete = add("minecraft:blue_concrete");
        assertTrue(recoloredState(blueConcrete.defaultBlockState(), DyeColor.RED) == null, "missing variant never air");
        Block glass = add("minecraft:glass");
        Block blueGlass = add("minecraft:blue_stained_glass");
        assertTrue(recoloredState(glass.defaultBlockState(), DyeColor.BLUE).getBlock() == blueGlass, "clear to stained");
        assertTrue(recoloredState(blueGlass.defaultBlockState(), null).getBlock() == glass, "clean brush clears glass");
        Block whiteBed = add("minecraft:white_bed", FACING, "west", PART, "foot", OCCUPIED, true);
        Block redBed = add("minecraft:red_bed", FACING, "north", PART, "head", OCCUPIED, false);
        BlockState b = recoloredState(whiteBed.defaultBlockState(), DyeColor.RED);
        assertTrue(b.getBlock() == redBed && b.getValue(FACING).equals("west")
                    && b.getValue(PART).equals("foot") && b.getValue(OCCUPIED), "bed properties");
        Block whiteBanner = add("minecraft:white_banner", ROTATION, 11);
        Block redBanner = add("minecraft:red_banner", ROTATION, 0);
        assertTrue(recoloredState(whiteBanner.defaultBlockState(), DyeColor.RED).getValue(ROTATION)==11, "banner rotation");
        Block plainShulker = add("minecraft:shulker_box", FACING, "east");
        Block redShulker = add("minecraft:red_shulker_box", FACING, "north");
        assertTrue(recoloredState(plainShulker.defaultBlockState(), DyeColor.RED).getValue(FACING).equals("east"), "shulker facing");
        Block modBlue = add("mod:blue_crystal");
        Block modRed = add("mod:red_crystal");
        assertTrue(recoloredState(modBlue.defaultBlockState(), DyeColor.RED).getBlock()==modRed, "mod namespace");
        System.out.println("9 Java recoloring behaviors passed");
    }
}
'''
        with tempfile.TemporaryDirectory(prefix='bc-paint-java-') as td:
            path = Path(td)
            (path / 'PaintResolverProbe.java').write_text(fixture)
            compile_result = subprocess.run(['javac', '-encoding', 'UTF-8', 'PaintResolverProbe.java'],
                                            cwd=path, capture_output=True, text=True, timeout=30)
            self.assertEqual(compile_result.returncode, 0, compile_result.stderr)
            run = subprocess.run(['java', 'PaintResolverProbe'], cwd=path, capture_output=True,
                                 text=True, timeout=30)
            self.assertEqual(run.returncode, 0, run.stderr)
            self.assertIn('9 Java recoloring behaviors passed', run.stdout)


if __name__ == '__main__':
    unittest.main()
