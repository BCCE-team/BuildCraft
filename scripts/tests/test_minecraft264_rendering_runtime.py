"""26.4.1 native UV decoding and required Fabric fog injection regressions.

The Java probe exercises the actual generated decoding expressions against a
minimal UVPair fixture modeling the two documented packing layouts. It does
not substitute for a Minecraft client or Mixin application test.
"""
from pathlib import Path
import json
import re
import shutil
import subprocess
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
from source_config import load_properties, target_layout
from source_layout import resolve_effective_source, materialize_source_file

JAVA = 'src/main/java/buildcraft/'
IMPORTERS = ('silicon/client/model/plug/PlugBakerFacade.java',
             'lib/client/model/ModelHolderStatic.java')
FOG = 'fabric/mixin/FluidFogMixin.java'


class RenderingRuntime264Tests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory(prefix='bcce-264-render-')
        self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name)
        self.props = load_properties()

    def materialized(self, target, rel):
        layout = target_layout(target, self.props)
        source = resolve_effective_source(layout, self.props, rel)
        self.assertIsNotNone(source, (target, rel))
        dest = self.root / target / rel
        materialize_source_file(layout, self.props, rel, source, dest)
        return dest.read_text(encoding='utf-8')

    def uv_expression(self, target, name):
        source = self.materialized(target, JAVA + name)
        calls = re.findall(r'long packedUv = (?:quad|source)\.packedUV\(i\);\s*(vertex\.texf\(.*?\);)', source, re.S)
        self.assertEqual(len(calls), 1, (target, name))
        return calls[0]

    def test_native_importers_decode_uv_through_the_game_api(self):
        for loader in ('fabric', 'neoforge'):
            for name in IMPORTERS:
                with self.subTest(loader=loader, name=name):
                    new = self.uv_expression('26.4.1-' + loader, name)
                    self.assertIn('UVPair.unpackU(packedUv)', new)
                    self.assertIn('UVPair.unpackV(packedUv)', new)
                    self.assertNotIn('Float.intBitsToFloat', new)
                    old = self.uv_expression('26.3-' + loader, name)
                    self.assertIn('Float.intBitsToFloat((int) (packedUv >>> 32))', old)
                    self.assertIn('Float.intBitsToFloat((int) packedUv)', old)

    @unittest.skipUnless(shutil.which('javac') and shutil.which('java'), 'JDK required')
    def test_actual_uv_expressions_preserve_asymmetric_atlas_coordinates(self):
        # Both U and V are unequal, and their atlas intervals do not overlap.
        # The old decoder on a 26.4.1 quad would sample an unrelated sprite.
        fixture = self.root / 'net/minecraft/client/model/geom/builders/UVPair.java'
        fixture.parent.mkdir(parents=True)
        fixture.write_text('''package net.minecraft.client.model.geom.builders;
public final class UVPair {
    public static long pack(float u, float v) {
        return ((long) Float.floatToRawIntBits(v) << 32)
            | (Float.floatToRawIntBits(u) & 0xffffffffL);
    }
    public static float unpackU(long uv) { return Float.intBitsToFloat((int) uv); }
    public static float unpackV(long uv) { return Float.intBitsToFloat((int) (uv >>> 32)); }
}
''', encoding='utf-8')
        methods, tests = [], []
        for version in ('26.3', '26.4.1'):
            for loader in ('fabric', 'neoforge'):
                for name in IMPORTERS:
                    expr = self.uv_expression(version + '-' + loader, name)
                    method = 'decode' + str(len(methods))
                    methods.append(f'static void {method}(Vertex vertex, long packedUv) {{ {expr} }}')
                    tests.append(f'check(Probe::{method}, {str(version == "26.4.1").lower()});')
        program = '''import net.minecraft.client.model.geom.builders.UVPair;
public class Probe {
    static class Vertex {
        float u, v;
        void texf(float u, float v) { this.u = u; this.v = v; }
    }
    interface Decode { void apply(Vertex vertex, long packed); }
    static int checks;
    static void check(Decode decode, boolean newLayout) {
        for (float u : new float[] { .125f, .15625f, .1875f }) {
            for (float v : new float[] { .625f, .65625f, .6875f }) {
                long packed = newLayout ? UVPair.pack(u, v)
                    : ((long) Float.floatToRawIntBits(u) << 32)
                      | (Float.floatToRawIntBits(v) & 0xffffffffL);
                Vertex vertex = new Vertex();
                decode.apply(vertex, packed);
                if (vertex.u != u || vertex.v != v) throw new AssertionError("UV swapped");
                if (UVPair.unpackU(UVPair.pack(vertex.u, vertex.v)) != u
                    || UVPair.unpackV(UVPair.pack(vertex.u, vertex.v)) != v) {
                    throw new AssertionError("UV round trip");
                }
                checks++;
            }
        }
    }
''' + '\n'.join(methods) + '''
    public static void main(String[] args) {
''' + '\n'.join(tests) + '''
        System.out.println("PASS " + checks + " native UV checks");
    }
}
'''
        probe = self.root / 'Probe.java'
        probe.write_text(program, encoding='utf-8')
        result = subprocess.run(['javac', '-d', str(self.root), str(fixture), str(probe)],
                                capture_output=True, text=True, timeout=30)
        self.assertEqual(result.returncode, 0, result.stderr)
        result = subprocess.run(['java', '-cp', str(self.root), 'Probe'],
                                capture_output=True, text=True, timeout=30)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn('PASS 72 native UV checks', result.stdout)
        print(result.stdout.strip())

    def test_required_fog_callback_matches_264_descriptor(self):
        old = self.materialized('26.3-fabric', JAVA + FOG)
        new = self.materialized('26.4.1-fabric', JAVA + FOG)
        old_signature = 'ClientLevel level, CallbackInfoReturnable<FogData> result)'
        new_signature = 'ClientLevel level, boolean shouldCreateBossFog, CallbackInfoReturnable<FogData> result)'
        self.assertEqual(old.count(old_signature), 1)
        self.assertEqual(new.count(new_signature), 1)
        self.assertEqual(new.replace(new_signature, old_signature), old)
        self.assertIn('@Inject(method = "setupFog", at = @At("RETURN"))', new)
        self.assertIn('fog.environmentalEnd = BCFluidFog.distance', new)
        self.assertNotIn('require = 0', new)
        config = json.loads(self.materialized('26.4.1-fabric', 'src/main/resources/buildcraft.fabric263.mixins.json'))
        self.assertIn('FluidFogMixin', config['client'])
        self.assertEqual(config['injectors']['defaultRequire'], 1)


if __name__ == '__main__':
    unittest.main()
