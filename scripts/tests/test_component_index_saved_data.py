#!/usr/bin/env python3
"""Compile the actual typed component index and SavedData migration with minimal platform stubs."""
from __future__ import annotations

import shutil
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
from source_config import load_properties, target_layout
from source_layout import resolve_effective_source

JAVA = 'src/main/java/'
INDEX = 'buildcraft/transport/api2/PipeComponentIndex.java'
RUNTIME = 'buildcraft/transport/api2/PipeComponentRuntime.java'
PIPE = 'buildcraft/transport/pipe/Pipe.java'
SAVED_DATA = 'buildcraft/lib/compat/SavedDataCompat.java'
STUBS = {
    'buildcraft/api/v2/pipe/PipeComponent.java': '''package buildcraft.api.v2.pipe;
public interface PipeComponent {}''',
    'net/minecraft/resources/Identifier.java': '''package net.minecraft.resources;
public record Identifier(String namespace, String path) {
    public String getNamespace() { return namespace; }
    public String getPath() { return path; }
}''',
    'net/minecraft/resources/ResourceKey.java': '''package net.minecraft.resources;
public record ResourceKey<T>(Identifier identifier) {}''',
    'net/minecraft/world/level/Level.java': '''package net.minecraft.world.level;
import net.minecraft.resources.*;
public class Level {
    public static final ResourceKey<Level> OVERWORLD = new ResourceKey<>(new Identifier("minecraft", "overworld"));
    public static final ResourceKey<Level> NETHER = new ResourceKey<>(new Identifier("minecraft", "the_nether"));
    public static final ResourceKey<Level> END = new ResourceKey<>(new Identifier("minecraft", "the_end"));
}''',
    'net/minecraft/world/level/storage/LevelResource.java': '''package net.minecraft.world.level.storage;
public enum LevelResource { ROOT }''',
    'net/minecraft/world/level/saveddata/SavedDataType.java': '''package net.minecraft.world.level.saveddata;
import net.minecraft.resources.Identifier;
public record SavedDataType<T>(Identifier id) {}''',
    'net/minecraft/server/level/ServerLevel.java': '''package net.minecraft.server.level;
import java.nio.file.Path;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelResource;
public class ServerLevel extends Level {
    public int pathLookups;
    private final Path root;
    private final ResourceKey<Level> dimension;
    public ServerLevel(Path root, ResourceKey<Level> dimension) { this.root=root; this.dimension=dimension; }
    public ServerLevel getServer() { return this; }
    public Path getWorldPath(LevelResource r) { pathLookups++; return root; }
    public ResourceKey<Level> dimension() { return dimension; }
}''',
    'buildcraft/lib/internal/debug/BCLog.java': '''package buildcraft.lib.internal.debug;
public class BCLog {
    public static final Log logger=new Log();
    public static class Log {
        public int warnings;
        public void info(String s,Object... args) {}
        public void warn(String s,Object... args) { warnings++; }
    }
}''',
}
MAIN = '''package buildcraft.transport.api2;
import java.nio.file.*;
import java.util.*;
import buildcraft.api.v2.pipe.PipeComponent;
import buildcraft.lib.compat.SavedDataCompat;
import buildcraft.lib.internal.debug.BCLog;
import net.minecraft.resources.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedDataType;
public class CacheFixture {
    interface A extends PipeComponent {}
    interface B extends PipeComponent {}
    static class Both implements A,B {}
    static class AOnly implements A {}
    static class Other implements PipeComponent {}
    static void check(boolean b,String m) { if(!b) throw new AssertionError(m); }
    static void write(Path p,String value) throws Exception { Files.createDirectories(p.getParent()); Files.writeString(p,value); }
    public static void main(String[] args) throws Exception {
        var first = new Both(); var last = new AOnly(); var components = new ArrayList<PipeComponent>(List.of(first,new Other(),last));
        var index = PipeComponentIndex.of(components); components.clear();
        check(index.ofType(A.class).equals(List.of(first,last)),"order or snapshot changed");
        check(index.ofType(B.class).equals(List.of(first)),"multiple roles not indexed");
        check(index.ofType(A.class)==index.ofType(A.class),"typed list recreated");
        check(index.ofType(RunnableComponent.class).isEmpty(),"unexpected component");
        check(index.ofType(RunnableComponent.class)==index.ofType(RunnableComponent.class),"empty list not cached");
        try { index.ofType(A.class).clear(); throw new AssertionError("mutable cache"); }
        catch(UnsupportedOperationException expected) {}
        check(PipeComponentIndex.of(List.of())==PipeComponentIndex.of(List.of()),"empty index allocated");
        Path root=Path.of(args[0]);
        var overworld=new ServerLevel(root,Level.OVERWORLD);
        var nether=new ServerLevel(root,Level.NETHER);
        var type=new SavedDataType<>(new Identifier("buildcraft","registry"));
        Path old=root.resolve("data/legacy.dat"), current=root.resolve("data/buildcraft/registry.dat");
        write(old,"old"); SavedDataCompat.migrateLegacyFlatFile(overworld,type,"legacy");
        check(!Files.exists(old)&&Files.readString(current).equals("old"),"legacy migration failed");
        for(int i=0;i<10000;i++) SavedDataCompat.migrateLegacyFlatFile(overworld,type,"legacy");
        check(overworld.pathLookups==1,"warm migration touched world path");
        var missing=new SavedDataType<>(new Identifier("buildcraft","missing"));
        SavedDataCompat.migrateLegacyFlatFile(overworld,missing,"missing");
        SavedDataCompat.migrateLegacyFlatFile(overworld,missing,"missing");
        check(overworld.pathLookups==2,"missing file lookup repeated");
        Path other=root.resolve("DIM-1/data/legacy.dat");write(other,"nether");
        SavedDataCompat.migrateLegacyFlatFile(nether,type,"legacy");
        check(Files.readString(root.resolve("DIM-1/data/buildcraft/registry.dat")).equals("nether"),"dimension cache crossed worlds");
        write(old,"legacy must survive");
        var reopened=new ServerLevel(root,Level.OVERWORLD);
        SavedDataCompat.migrateLegacyFlatFile(reopened,type,"legacy");
        check(Files.readString(current).equals("old")&&Files.exists(old),"existing new-format data overwritten");
        check(reopened.pathLookups==1,"new level skipped check");
        var bad=new SavedDataType<>(new Identifier("blocked","registry"));
        write(root.resolve("data/blocked"),"not a directory");write(root.resolve("data/failing.dat"),"preserve");
        SavedDataCompat.migrateLegacyFlatFile(overworld,bad,"failing");
        SavedDataCompat.migrateLegacyFlatFile(overworld,bad,"failing");
        check(BCLog.logger.warnings==1&&Files.exists(root.resolve("data/failing.dat")),"failed migration retried or deleted data");
    }
    interface RunnableComponent extends PipeComponent {}
}
'''


class ComponentIndexAndSavedDataTest(unittest.TestCase):
    def test_selected_sources(self):
        props = load_properties()
        for target in props['targets'].split(','):
            with self.subTest(target=target):
                layout = target_layout(target, props)
                for name in (INDEX, RUNTIME, PIPE):
                    src = resolve_effective_source(layout, props, JAVA + name)
                    self.assertIsNotNone(src, name)
                    code = src.read_text()
                    if name != INDEX:
                        self.assertIn('componentsOfType(Class<T> type)', code)
                    if name == PIPE:
                        self.assertNotIn('apiComponents.stream()', code)
                if layout.family == '26.X':
                    src = resolve_effective_source(layout, props, JAVA + SAVED_DATA)
                    self.assertIsNotNone(src)
                    self.assertIn('new WeakHashMap<>()', src.read_text())

    def test_index_and_migration(self):
        if not shutil.which('javac') or not shutil.which('java'):
            self.skipTest('JDK required')
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            sources = []
            for name, contents in {**STUBS, 'buildcraft/transport/api2/CacheFixture.java': MAIN}.items():
                p = root / name
                p.parent.mkdir(parents=True, exist_ok=True)
                p.write_text(contents)
                sources.append(str(p))
            sources += [str(ROOT / 'source-shared' / JAVA / INDEX),
                        str(ROOT / 'source-families/26.X' / JAVA / SAVED_DATA)]
            subprocess.run(['javac', '--release', '17', '-d', str(root/'classes'), *sources], check=True,
                           capture_output=True, text=True)
            subprocess.run(['java', '-cp', str(root/'classes'), 'buildcraft.transport.api2.CacheFixture', str(root/'world')],
                           check=True, capture_output=True, text=True)


if __name__ == '__main__':
    unittest.main()
