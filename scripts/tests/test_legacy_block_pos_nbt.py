#!/usr/bin/env python3
"""Exercise the shared legacy coordinate reader against both NBT access contracts."""
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
from source_lookup import read_materialized_java

LOGICAL = 'src/main/java/buildcraft/lib/nbt/LegacyBlockPosNbt.java'
STUBS = {
    'net/minecraft/core/BlockPos.java': '''package net.minecraft.core;
public record BlockPos(int x, int y, int z) {}''',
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


class LegacyBlockPosNbtTests(unittest.TestCase):
    @unittest.skipUnless(shutil.which('javac') and shutil.which('java'), 'JDK required')
    def test_legacy_and_modern_coordinate_decoding(self):
        for target, modern in [('1.19.2-forge', False), ('1.21.1-fabric', False),
                               ('1.21.11-neoforge', True), ('26.3-fabric', True)]:
            with self.subTest(target=target), tempfile.TemporaryDirectory(prefix='bc-legacy-pos-') as tmp:
                root = Path(tmp)
                sources = dict(STUBS)
                sources['net/minecraft/nbt/CompoundTag.java'] = COMPOUND % (MODERN if modern else LEGACY)
                if modern:
                    sources['buildcraft/lib/compat/NbtCompat.java'] = COMPAT
                sources['buildcraft/lib/nbt/LegacyBlockPosNbt.java'] = read_materialized_java(target, LOGICAL)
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


if __name__ == '__main__':
    unittest.main()
