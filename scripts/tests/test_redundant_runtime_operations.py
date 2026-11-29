#!/usr/bin/env python3
"""Test rolling sums, cached profile accessors and selected direction loops."""
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from source_config import target_ids
from source_lookup import read_materialized_java, resolve_target_source

ROOT = Path(__file__).resolve().parents[2]
JAVA = 'src/main/java/'

PROBE = r'''import java.util.*;
import java.lang.reflect.Field;
import buildcraft.lib.misc.data.AverageInt;
import buildcraft.lib.compat.GameProfileCompat;
import com.mojang.authlib.GameProfile;

public class RuntimeProbe {
    static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
    public static class Modern extends GameProfile {
        UUID uuid = new UUID(0, 1); String value = "first";
        public UUID id() { return uuid; }
        public String name() { return value; }
        public UUID getId() { throw new AssertionError("legacy accessor preferred"); }
        public String getName() { throw new AssertionError("legacy accessor preferred"); }
    }
    public static class Legacy extends GameProfile {
        public UUID getId() { return new UUID(1, 2); }
        public String getName() { return "legacy"; }
    }
    public static class Fallback extends Legacy {
        boolean failing = true;
        public UUID id() { if (failing) throw new IllegalStateException(); return new UUID(2, 3); }
        public String name() { if (failing) throw new IllegalStateException(); return "primary"; }
    }
    public static class NullPrimary extends Legacy {
        public UUID id() { return null; }
        public String name() { return null; }
    }
    static void profiles() {
        var modern = new Modern(); var legacy = new Legacy(); var fallback = new Fallback();
        var absent = new GameProfile(); var nullable = new NullPrimary();
        for (int i=0; i<10000; i++) {
            modern.uuid = new UUID(3,i); modern.value = "name"+i;
            check(GameProfileCompat.id(modern).equals(modern.uuid), "profile value was cached");
            check(GameProfileCompat.name(modern).equals(modern.value), "modern name");
            check(GameProfileCompat.id(legacy).equals(new UUID(1,2)), "legacy id");
            check("legacy".equals(GameProfileCompat.name(legacy)), "legacy name");
            fallback.failing = (i&1)==0;
            check(GameProfileCompat.id(fallback).equals(fallback.failing?new UUID(1,2):new UUID(2,3)), "invocation fallback");
            check(GameProfileCompat.name(fallback).equals(fallback.failing?"legacy":"primary"), "name fallback");
            check(GameProfileCompat.id(absent)==null && GameProfileCompat.name(absent)==null, "missing methods");
            check(GameProfileCompat.id(nullable)==null && GameProfileCompat.name(nullable)==null, "null primary must not fall through");
        }
        check(GameProfileCompat.id(null)==null && GameProfileCompat.name(null)==null, "null profile");
    }
    static void averages() throws Exception {
        var random = new Random(9182);
        Field storage = AverageInt.class.getDeclaredField("data"); storage.setAccessible(true);
        for (int size : new int[]{1,2,10,37,128}) {
            var actual = new AverageInt(size); int[] expected = new int[size];
            Object originalStorage = storage.get(actual);
            int pos = 0, pending = 0;
            for (int i=0; i<100000; i++) {
                int value = random.nextInt(4)==0 ? 0 : random.nextInt();
                switch(random.nextInt(20)) {
                    case 0 -> { actual.clear(); Arrays.fill(expected,0); pos=0; pending=0; }
                    case 1,2,3,4 -> { actual.push(value); pending+=value; }
                    case 5,6,7,8 -> { actual.tick(); pos=(pos+1)%size; expected[pos]=pending; pending=0; }
                    default -> { actual.tick(value); pos=(pos+1)%size; expected[pos]=pending+value; pending=0; }
                }
                int sum = 0; boolean empty = pending==0;
                for (int sample:expected) { sum+=sample; empty&=sample==0; }
                check(actual.getAverage()==(double)sum/size, "rolling int sum, including overflow");
                check(actual.isEmpty()==empty, "pending/window occupancy");
                check(storage.get(actual)==originalStorage, "ring allocated again");
            }
            actual.clear(); actual.clear();
            check(actual.isEmpty()&&actual.getAverage()==0, "clear idempotence");
        }
        var empty = new AverageInt(0);
        check(Double.isNaN(empty.getAverage()), "zero-size legacy behavior");
        try { empty.tick(); throw new AssertionError("zero-size tick should fail"); }
        catch(ArithmeticException expected) {}
    }
    public static void main(String[] args) throws Exception { profiles(); averages(); }
}
'''


class RedundantRuntimeOperationsTest(unittest.TestCase):
    def test_selected_direction_caches(self):
        for target in target_ids():
            for name in ('transport/pipe/Pipe.java', 'transport/tile/TilePipeHolder.java'):
                with self.subTest(target=target, name=name):
                    source = read_materialized_java(target, JAVA+'buildcraft/'+name)
                    declaration = 'private static final Direction[] CACHED_DIRECTIONS = Direction.values();'
                    self.assertIn(declaration, source)
                    # No clone or mutable array escape in the converted hot paths.
                    import re
                    rest = source.replace(declaration, '')
                    self.assertNotRegex(rest, r'for\s*\(\s*Direction\s+\w+\s*:\s*Direction\.values\(\)')
                    self.assertNotRegex(rest, r'Direction\.values\(\)(?:\[|\.length)')
                    rest = re.sub(r'(for\s*\(\s*Direction\s+\w+\s*:\s*)CACHED_DIRECTIONS(\s*\))', r'\1DIRECTIONS\2', rest)
                    rest = re.sub(r'CACHED_DIRECTIONS(?=\[|\.length)', 'DIRECTIONS', rest)
                    self.assertNotIn('CACHED_DIRECTIONS', rest)

    def test_profile_and_rolling_average(self):
        if not shutil.which('javac') or not shutil.which('java'):
            self.skipTest('JDK required')
        profiles = sorted(ROOT.glob('source-*/**/buildcraft/lib/compat/GameProfileCompat.java'))
        variants = {}
        for source in profiles:
            variants.setdefault(source.read_text(), source)
        self.assertTrue(variants)
        for source in variants.values():
            with self.subTest(source=source.relative_to(ROOT)), tempfile.TemporaryDirectory() as tmp:
                path = Path(tmp)
                game = path/'com/mojang/authlib/GameProfile.java'
                game.parent.mkdir(parents=True)
                game.write_text('package com.mojang.authlib; public class GameProfile {}')
                probe = path/'RuntimeProbe.java'; probe.write_text(PROBE)
                avg = ROOT/'source-shared'/JAVA/'buildcraft/lib/misc/data/AverageInt.java'
                args = ['javac','--release','17','-d',tmp,str(game),str(probe),str(avg),str(source)]
                for command in (args,['java','-cp',tmp,'RuntimeProbe']):
                    result = subprocess.run(command,capture_output=True,text=True,timeout=30)
                    self.assertEqual(result.returncode,0,result.stdout+result.stderr)


if __name__ == '__main__':
    unittest.main()
