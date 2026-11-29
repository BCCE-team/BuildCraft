#!/usr/bin/env python3
"""Exercise the selected cache and spout code against small Java platform doubles."""
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from source_config import target_ids
from source_lookup import read_materialized_java


def member(source, signature):
    start = source.index(signature)
    opening = source.index('{', start)
    end, depth = opening + 1, 1
    while depth:
        depth += (source[end] == '{') - (source[end] == '}')
        end += 1
    return source[start:end]


HARNESS = r'''import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

public class OilWorldgenProbe {
    // The doubles exercise key equality, atomic loading and the production placement methods.
    // Guava eviction and the actual Minecraft terrain sampler are not emulated.
    record CacheLoader<K,V>(Function<K,V> load) {
        static <K,V> CacheLoader<K,V> from(Function<K,V> f) { return new CacheLoader<>(f); }
    }
    static class CacheBuilder {
        static CacheBuilder newBuilder() { return new CacheBuilder(); }
        CacheBuilder maximumSize(long size) { check(size == 8192, "cache bound"); return this; }
        CacheBuilder expireAfterAccess(long time, TimeUnit unit) {
            check(time == 20 && unit == TimeUnit.SECONDS, "cache expiry"); return this;
        }
        <K,V> LoadingCache<K,V> build(CacheLoader<K,V> loader) { return new LoadingCache<>(loader); }
    }
    static class LoadingCache<K,V> {
        final ConcurrentMap<K,V> data = new ConcurrentHashMap<>();
        final CacheLoader<K,V> loader;
        LoadingCache(CacheLoader<K,V> loader) { this.loader = loader; }
        V getUnchecked(K key) { return data.computeIfAbsent(key, loader.load()); }
        void invalidateAll() { data.clear(); }
    }
    record OilFeatureConfiguration(int kind) {}
    interface WorldGenLevel {
        ServerLevel getLevel();
        int getHeight(Heightmap.Types type, int x, int z);
        default BlockState getBlockState(BlockPos pos) { return new BlockState(); }
    }
    record Region(ServerLevel level, int surface) implements WorldGenLevel {
        public ServerLevel getLevel() { return level; }
        public int getHeight(Heightmap.Types type, int x, int z) { return surface; }
    }
    static class ServerLevel implements WorldGenLevel {
        final long seed;
        ServerLevel(long seed) { this.seed = seed; }
        public ServerLevel getLevel() { return this; }
        public int getHeight(Heightmap.Types type, int x, int z) { throw new AssertionError("placement must use its region"); }
    }
    record BlockPos(int x, int y, int z) {
        int getX() { return x; } int getY() { return y; } int getZ() { return z; }
        BlockPos below() { return offset(0,-1,0); }
        BlockPos offset(int dx,int dy,int dz) { return new BlockPos(x+dx,y+dy,z+dz); }
    }
    record Box(BlockPos min, BlockPos max) {
        Box getIntersect(Box other) { return this; }
    }
    enum Axis { Y }
    enum ReplaceType { ALWAYS }
    static class VecUtil {
        static BlockPos replaceValue(BlockPos p, Axis a, int y) { return new BlockPos(p.x,y,p.z); }
    }
    static class Heightmap { enum Types { WORLD_SURFACE } }
    static class BlockState {
        boolean isAir() { return false; }
        boolean blocksMotion() { return true; }
        boolean isSolid() { return true; }
        BlockState getMaterial() { return this; }
    }
    static class Fluids { static final Object EMPTY = new Object(); }
    static class BlockUtil { static Object getFluidWithoutFlowing(BlockState s) { return Fluids.EMPTY; } }
    static abstract class OilStructure {
        final Box box; final ReplaceType replaceType;
        OilStructure(Box box, ReplaceType replaceType) { this.box=box; this.replaceType=replaceType; }
        /*GENERATE*/
        protected abstract void generateWithin(WorldGenLevel world, Box intersect);
        protected abstract int countOilBlocks();
        /*SPOUT*/
    }
    static class Geometry extends OilStructure {
        final int count;
        Geometry(BlockPos p,int count) { super(new Box(p,p), ReplaceType.ALWAYS); this.count=count; }
        protected void generateWithin(WorldGenLevel world,Box intersect) {}
        protected int countOilBlocks() { return count; }
    }
    static class OilGenerator {
        static final AtomicInteger loads = new AtomicInteger();
        static OilStructure.Spout cachedTemplate;
        /*CACHE*/
        // Only the geometry calculation is stubbed. All cache and copy methods are extracted unchanged.
        private static List<OilStructure> getStructures(WorldGenLevel world,int cx,int cz,boolean log,OilFeatureConfiguration settings) {
            check(world instanceof ServerLevel, "cache loader used region");
            loads.incrementAndGet();
            if (settings.kind == 0) return List.of();
            var p = new BlockPos(cx*16+8,20,cz*16+8);
            var geometry = new Geometry(p,5);
            if (settings.kind == 1) return new ArrayList<>(List.of(geometry));
            cachedTemplate = new OilStructure.Spout(p,ReplaceType.ALWAYS,1,3,200);
            return new ArrayList<>(List.of(geometry,cachedTemplate));
        }
        static OilStructure createTube(BlockPos p,int length,int radius,Axis axis) {
            return new Geometry(p,(length+1)*(radius+1));
        }
    }
    static void check(boolean value,String message) { if (!value) throw new AssertionError(message); }
    static void immutable(List<OilStructure> list) {
        try { list.clear(); throw new AssertionError("mutable cache result"); }
        catch(UnsupportedOperationException expected) {}
    }
    public static void main(String[] args) throws Exception {
        var level = new ServerLevel(1234); var other = new ServerLevel(1234);
        var r1 = new Region(level,60); var r2 = new Region(level,100);
        var empty = new OilFeatureConfiguration(0);
        for (int x=-5;x<=5;x++) for(int z=-5;z<=5;z++) OilGenerator.getStructures(r1,x,z,empty);
        check(OilGenerator.loads.get()==121,"first 11x11 window");
        for (int x=-4;x<=6;x++) for(int z=-5;z<=5;z++) OilGenerator.getStructures(r2,x,z,new OilFeatureConfiguration(0));
        check(OilGenerator.loads.get()==132,"neighbouring region shares 110 entries");
        OilGenerator.getStructures(new Region(other,60),0,0,empty);
        check(OilGenerator.loads.get()==133,"different level with same seed must miss");
        var geometry = new OilFeatureConfiguration(1);
        var list = OilGenerator.getStructures(r1,-2,3,geometry);
        check(list==OilGenerator.getStructures(r2,-2,3,geometry),"immutable geometry list reused");
        check(OilGenerator.loads.get()==134,"configuration isolated"); immutable(list);
        var settings = new OilFeatureConfiguration(2);
        var a = OilGenerator.getStructures(r1,-2,3,settings);
        var b = OilGenerator.getStructures(r2,-2,3,settings);
        check(OilGenerator.loads.get()==135 && a.get(0)==b.get(0),"static geometry reused with spout");
        immutable(a); immutable(b);
        var s1=(OilStructure.Spout)a.get(1); var s2=(OilStructure.Spout)b.get(1);
        check(s1!=s2 && s1!=OilGenerator.cachedTemplate && s2!=OilGenerator.cachedTemplate,"spout state not shared");
        check(s1.start.equals(s2.start)&&s1.radius==s2.radius&&s1.height==s2.height&&s1.box.equals(s2.box)&&s1.box!=s2.box,"spout geometry preserved");
        s1.generate(r1,s1.box); int count=s1.countOilBlocks();
        s2.generate(r2,s2.box);
        check(count!=s2.countOilBlocks()&&s1.countOilBlocks()==count,"independent region-specific counts");
        var pool=Executors.newFixedThreadPool(4);
        try {
            var futures=new ArrayList<Future<OilStructure.Spout>>();
            for(int i=0;i<32;i++) { final int h=i;
                futures.add(pool.submit(()->{
                    var region=new Region(level,60+h);
                    var spout=(OilStructure.Spout)OilGenerator.getStructures(region,-2,3,settings).get(1);
                    spout.generate(region,spout.box); return spout;
                }));
            }
            var unique=Collections.newSetFromMap(new IdentityHashMap<OilStructure.Spout,Boolean>());
            for(int i=0;i<futures.size();i++) {
                var spout=futures.get(i).get();
                check(unique.add(spout)&&spout.countOilBlocks()==count+2*i,"parallel placement isolation");
            }
        } finally { pool.shutdownNow(); }
        check(OilGenerator.loads.get()==135,"no regeneration under concurrent cache access");
        try { OilGenerator.cachedTemplate.countOilBlocks(); throw new AssertionError("template was generated"); }
        catch(IllegalStateException expected) {}
        OilGenerator.clearCache(); OilGenerator.getStructures(r1,0,0,empty);
        check(OilGenerator.loads.get()==136,"configuration reload clears cached entries");
    }
}
'''


class OilWorldgenCacheTest(unittest.TestCase):
    def test_selected_cache_and_spout(self):
        if not shutil.which('javac') or not shutil.which('java'):
            self.skipTest('JDK required')
        variants = {}
        for target in target_ids():
            base = 'src/main/java/buildcraft/energy/generation/features/'
            generator = read_materialized_java(target, base+'OilGenerator.java')
            structure = read_materialized_java(target, base+'OilStructure.java')
            feature = read_materialized_java(target, base+'OilGenFeature.java')
            self.assertIn('OilGenerator.getStructures(world,', feature, target)
            self.assertIn('getUncachedNoiseBiome(', generator, target)
            self.assertIn('new CacheKey(world.getLevel(), cx, cz, settings)', generator, target)
            start = generator.index('    private record CacheKey(')
            end = generator.index('    /*this will not use the cache', start)
            cache = generator[start:end]
            spout = member(structure, 'public static class Spout extends OilStructure')
            generate = member(structure, 'public final void generate(WorldGenLevel world, Box within)')
            source = HARNESS.replace('/*CACHE*/', cache).replace('/*SPOUT*/', spout).replace('/*GENERATE*/', generate)
            variants.setdefault(source, []).append(target)
        for source, targets in variants.items():
            with self.subTest(targets=targets), tempfile.TemporaryDirectory() as tmp:
                path = Path(tmp)/'OilWorldgenProbe.java'
                path.write_text(source, encoding='utf-8')
                for args in (['javac','--release','17',str(path)], ['java','-cp',tmp,'OilWorldgenProbe']):
                    result = subprocess.run(args,capture_output=True,text=True,timeout=30)
                    self.assertEqual(result.returncode,0,result.stdout+result.stderr)
        print(f'Validated {len(variants)} selected source variants across {len(target_ids())} targets')


if __name__ == '__main__':
    unittest.main()
