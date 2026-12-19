#!/usr/bin/env python3
"""Compile the shared NBT coordinate reader and its callers for each target."""
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
from source_config import load_properties, target_ids
from source_lookup import read_materialized_java, resolve_target_source

LOGICAL = 'src/main/java/buildcraft/lib/nbt/LegacyBlockPosNbt.java'
STUBS = {
    'net/minecraft/core/BlockPos.java': '''package net.minecraft.core;
public record BlockPos(int x, int y, int z) {
    public static final BlockPos ZERO = new BlockPos(0, 0, 0);
    public int getX() { return x; }
    public int getY() { return y; }
    public int getZ() { return z; }
}''',
    'net/minecraft/nbt/Tag.java': '''package net.minecraft.nbt;
public interface Tag { int TAG_ANY_NUMERIC = 99; }''',
    'net/minecraft/nbt/IntArrayTag.java': '''package net.minecraft.nbt;
public record IntArrayTag(int[] values) implements Tag {
    public int[] getAsIntArray() { return values; }
}''',
    'net/minecraft/nbt/NumericTag.java': '''package net.minecraft.nbt;
public record NumericTag(Number value) implements Tag {}''',
    'net/minecraft/nbt/StringTag.java': '''package net.minecraft.nbt;
public record StringTag(String value) implements Tag {}''',
    'fixture/Probe.java': '''package fixture;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import buildcraft.lib.nbt.LegacyBlockPosNbt;
public final class Probe {
    static void expect(Tag tag, BlockPos pos) {
        if (!LegacyBlockPosNbt.tryReadBlockPos(tag).equals(Optional.ofNullable(pos)))
            throw new AssertionError("Unexpected position for " + tag);
    }
    static CompoundTag coords(String x, String y, String z) {
        CompoundTag c = new CompoundTag();
        c.put(x, new NumericTag(-7)); c.put(y, new NumericTag(25L)); c.put(z, new NumericTag((short) 4));
        return c;
    }
    public static void main(String[] args) {
        BlockPos expected = new BlockPos(-7, 25, 4);
        expect(new IntArrayTag(new int[]{-7, 25, 4}), expected);
        expect(new IntArrayTag(new int[]{1, 2}), null);
        expect(new IntArrayTag(new int[]{1, 2, 3, 4}), null);
        expect(coords("X", "Y", "Z"), expected);
        expect(coords("x", "y", "z"), expected);
        expect(coords("i", "j", "k"), expected);
        CompoundTag nested = new CompoundTag(); nested.put("pos", coords("i", "j", "k"));
        expect(nested, expected);
        CompoundTag priority = coords("X", "Y", "Z");
        priority.put("x", new NumericTag(8)); priority.put("y", new NumericTag(9)); priority.put("z", new NumericTag(10));
        priority.put("pos", new IntArrayTag(new int[]{11, 12, 13}));
        expect(priority, expected);
        priority.put("Z", new StringTag("4")); expect(priority, new BlockPos(8, 9, 10));
        priority.put("z", new StringTag("10")); expect(priority, new BlockPos(11, 12, 13));
        CompoundTag incomplete = coords("X", "Y", "Z"); incomplete.put("Z", new StringTag("4"));
        expect(incomplete, null); expect(new CompoundTag(), null); expect(null, null); expect(new StringTag("pos"), null);
    }
}''',
}
COMPOUND = '''package net.minecraft.nbt;
import java.util.*;
public final class CompoundTag implements Tag {
    private final Map<String, Tag> data = new HashMap<>();
    public void put(String key, Tag tag) { data.put(key, tag); }
    public void putInt(String key, int value) { put(key, new NumericTag(value)); }
    public Tag get(String key) { return data.get(key); }
    public boolean contains(String key) { return data.containsKey(key); }
    %s
}'''
LEGACY = '''public boolean contains(String key, int type) { return type == 99 && get(key) instanceof NumericTag; }
    public int getInt(String key) { return get(key) instanceof NumericTag n ? n.value().intValue() : 0; }'''
MODERN = '''public Optional<Integer> getInt(String key) {
        return get(key) instanceof NumericTag n ? Optional.of(n.value().intValue()) : Optional.empty();
    }'''
COMPAT = '''package buildcraft.lib.compat;
import net.minecraft.nbt.*;
public final class NbtCompat {
    public static boolean contains(CompoundTag tag, String key, int type) {
        return type == 99 && tag.get(key) instanceof NumericTag;
    }
    public static int getInt(CompoundTag tag, String key) { return tag.getInt(key).orElse(0); }
}'''


BUILDERS = 'buildcraft/builders/BuildersNbtUtil.java'
ROBOTICS = 'buildcraft/robotics/RoboticsNbtUtil.java'
CALLER_STUBS = {
    'net/minecraft/core/HolderLookup.java': '''package net.minecraft.core;
public interface HolderLookup { interface Provider {} }''',
    'net/minecraft/nbt/ListTag.java': '''package net.minecraft.nbt;
public final class ListTag extends java.util.ArrayList<Tag> implements Tag {}''',
    'fixture/CallersProbe.java': '''package fixture;
import java.util.List;
import java.util.stream.Stream;
import buildcraft.builders.BuildersNbtUtil;
import buildcraft.robotics.RoboticsNbtUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
public final class CallersProbe {
    public static void main(String[] args) {
        BlockPos first = new BlockPos(-7, 25, 4), second = new BlockPos(1, 2, -3);
        ListTag encoded = BuildersNbtUtil.writeBlockPosList(Stream.of(first, second, first));
        if (encoded.size() != 3 || !BuildersNbtUtil.readBlockPosList(encoded).toList().equals(List.of(first, second, first)))
            throw new AssertionError("Coordinate list round trip/order");
        if (args[0].equals("compound") && !(encoded.get(0) instanceof CompoundTag))
            throw new AssertionError("Old coordinate format changed");
        if (args[0].equals("array") && !(encoded.get(0) instanceof IntArrayTag))
            throw new AssertionError("Array coordinate format changed");
        CompoundTag parent = new CompoundTag();
        parent.put("pos", encoded.get(0));
        if (!BuildersNbtUtil.readBlockPos(parent, "pos").equals(first)
            || !RoboticsNbtUtil.readBlockPos(parent, "pos").equals(first))
            throw new AssertionError("Caller position round trip");
        CompoundTag nested = new CompoundTag();
        nested.put("pos", Probe.coords("i", "j", "k"));
        for (Tag legacy : List.of(Probe.coords("X", "Y", "Z"), Probe.coords("x", "y", "z"),
                Probe.coords("i", "j", "k"), nested, new IntArrayTag(new int[]{-7, 25, 4}))) {
            parent.put("pos", legacy);
            if (!BuildersNbtUtil.readBlockPos(parent, "pos").equals(first)
                || !RoboticsNbtUtil.readBlockPos(parent, "pos").equals(first))
                throw new AssertionError("Legacy fallback: " + legacy);
            ListTag legacyList = new ListTag();
            legacyList.add(legacy);
            if (!BuildersNbtUtil.readBlockPosList(legacyList).toList().equals(List.of(first)))
                throw new AssertionError("Legacy position list: " + legacy);
        }
        ListTag malformed = new ListTag();
        malformed.add(new CompoundTag());
        malformed.add(Probe.coords("X", "Y", "Z"));
        if (!BuildersNbtUtil.readBlockPosList(malformed).toList().equals(List.of(first)))
            throw new AssertionError("Malformed list entry should be skipped");
        parent.put("pos", new StringTag("invalid"));
        if (!BuildersNbtUtil.readBlockPos(parent, "pos").equals(BlockPos.ZERO)
            || !RoboticsNbtUtil.readBlockPos(parent, "pos").equals(BlockPos.ZERO))
            throw new AssertionError("Invalid coordinates");
        if (BuildersNbtUtil.readBlockPosList(new StringTag("invalid")).count() != 0)
            throw new AssertionError("Invalid list");
    }
}''',
}


def caller_sources(target, modern):
    sources = dict(CALLER_STUBS)
    for path in (BUILDERS, ROBOTICS):
        sources[path] = read_materialized_java(target, 'src/main/java/' + path)
    fluid = ('buildcraft.lib.fluid' if target.endswith('-fabric')
             else 'net.neoforged.neoforge.fluids')
    sources[fluid.replace('.', '/') + '/FluidStack.java'] = (
        'package ' + fluid + '; public final class FluidStack {}')
    registry_type = 'HolderGetter' if target.startswith(('26.4-', '26.4.1-')) else 'HolderLookup'
    if registry_type == 'HolderGetter':
        sources['net/minecraft/core/HolderGetter.java'] = (
            'package net.minecraft.core; public interface HolderGetter { interface Provider {} }')
    sources['buildcraft/lib/misc/FluidStackUtil.java'] = (
        'package buildcraft.lib.misc; import ' + fluid + '.FluidStack; '
        f'import net.minecraft.core.{registry_type}; import net.minecraft.nbt.CompoundTag; '
        'public final class FluidStackUtil { public static FluidStack parseOptional('
        f'{registry_type}.Provider registries, CompoundTag tag) {{ return new FluidStack(); }} }}')
    if not modern:
        # Pre-1.21 writes a compound, 1.21.1 writes an int array. The native
        # 1.21.1 read returns Optional; the 1.20.1 caller uses the legacy reader.
        old = target.startswith('1.20.')
        writer = ("public static CompoundTag writeBlockPos(BlockPos p) { CompoundTag t = new CompoundTag();"
                  " t.putInt(\"X\", p.getX()); t.putInt(\"Y\", p.getY()); t.putInt(\"Z\", p.getZ()); return t; }"
                  if old else
                  'public static IntArrayTag writeBlockPos(BlockPos p) { return new IntArrayTag(new int[]{p.getX(),p.getY(),p.getZ()}); }')
        reader = ('' if old else
                  'public static java.util.Optional<BlockPos> readBlockPos(CompoundTag parent, String key) {'
                  ' if (parent.get(key) instanceof IntArrayTag a && a.getAsIntArray().length == 3) {'
                  ' int[] p = a.getAsIntArray(); return java.util.Optional.of(new BlockPos(p[0],p[1],p[2])); }'
                  ' return java.util.Optional.empty(); }')
        sources['net/minecraft/nbt/NbtUtils.java'] = (
            'package net.minecraft.nbt; import net.minecraft.core.BlockPos; '
            'public final class NbtUtils {' + writer + reader + '}')
    else:
        # Use the actual target's writer implementation, not a fixture that
        # silently accepts a method missing from the production facade.
        compat_path = 'buildcraft/lib/compat/NbtCompat.java'
        compat = read_materialized_java(target, 'src/main/java/' + compat_path)
        writer = re.search(r'public static IntArrayTag writeBlockPos\(BlockPos pos\)\s*\{.*?;\s*\}', compat, re.S)
        if writer is None:
            raise AssertionError(f'{target}: NbtCompat.writeBlockPos missing')
        sources[compat_path] = COMPAT.replace('import net.minecraft.nbt.*;',
            'import net.minecraft.nbt.*; import net.minecraft.core.BlockPos;').rsplit('}', 1)[0] + writer.group(0) + '\n}'
    return sources


class LegacyBlockPosNbtTests(unittest.TestCase):
    @unittest.skipUnless(shutil.which('javac') and shutil.which('java'), 'JDK required')
    def test_legacy_and_modern_coordinate_decoding(self):
        for target in target_ids(load_properties()):
            modern = not target.startswith(('1.19.', '1.20.', '1.21.1-'))
            with self.subTest(target=target), tempfile.TemporaryDirectory(prefix='bc-legacy-pos-') as tmp:
                root = Path(tmp)
                sources = dict(STUBS)
                sources['net/minecraft/nbt/CompoundTag.java'] = COMPOUND % (MODERN if modern else LEGACY)
                if modern:
                    sources['buildcraft/lib/compat/NbtCompat.java'] = COMPAT
                sources['buildcraft/lib/nbt/LegacyBlockPosNbt.java'] = read_materialized_java(target, LOGICAL)
                # Old Forge uses separate NBT call sites and has no BuildersNbtUtil.
                callers = not (target.endswith('-forge') and target.startswith(('1.19.', '1.20.')))
                self.assertEqual(callers, resolve_target_source(target, 'src/main/java/' + BUILDERS).is_file())
                if callers:
                    sources.update(caller_sources(target, modern))
                paths = []
                for name, text in sources.items():
                    path = root / name
                    path.parent.mkdir(parents=True, exist_ok=True)
                    path.write_text(text, encoding='utf-8')
                    paths.append(str(path))
                compiled = subprocess.run(['javac', '--release', '17', '-d', str(root / 'classes'), *paths],
                                          capture_output=True, text=True, timeout=30)
                self.assertEqual(compiled.returncode, 0, compiled.stderr)
                run = subprocess.run(['java', '-cp', str(root / 'classes'), 'fixture.Probe'],
                                     capture_output=True, text=True, timeout=15)
                self.assertEqual(run.returncode, 0, run.stderr)
                if callers:
                    run = subprocess.run(['java', '-cp', str(root / 'classes'), 'fixture.CallersProbe',
                                          'compound' if target.startswith('1.20.') else 'array'],
                                         capture_output=True, text=True, timeout=15)
                    self.assertEqual(run.returncode, 0, run.stderr)


if __name__ == '__main__':
    unittest.main()
