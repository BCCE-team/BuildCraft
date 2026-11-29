"""Regression checks for the legacy Fabric render and lifecycle adapters.

Java probes execute the real serializer/render code against small recording stubs;
these are not Minecraft integration tests.
"""
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest
import sys

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
from source_layout import materialize_target


def method(source, signature):
    start = source.index(signature)
    opening = source.index('{', start)
    depth = 1
    end = opening + 1
    while depth:
        depth += (source[end] == '{') - (source[end] == '}')
        end += 1
    return source[start:end]


def java_probe(files, main):
    with tempfile.TemporaryDirectory() as work:
        work = Path(work)
        for name, body in files.items():
            target = work / name
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_text(body)
        subprocess.run(['javac', '--release', '17', '-d', str(work), *map(str, work.rglob('*.java'))], check=True, capture_output=True, text=True)
        return subprocess.check_output(['java', '-cp', str(work), main], text=True)


class Fabric1201StabilityTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        temp = tempfile.TemporaryDirectory(prefix='bc1201stability-')
        cls.addClassCleanup(temp.cleanup)
        cls.java = materialize_target('1.20.1-fabric', Path(temp.name) / 'effective') / 'src/main/java/buildcraft'

    def text(self, path):
        return (self.java / path).read_text()

    @unittest.skipUnless(shutil.which('javac') and shutil.which('java'), 'JDK unavailable')
    def test_compiled_laser_buffer(self):
        files = {
            'buildcraft/lib/client/render/laser/LaserCompiledBuffer.java': self.text('lib/client/render/laser/LaserCompiledBuffer.java'),
            'buildcraft/lib/client/render/laser/ILaserRenderer.java': 'package buildcraft.lib.client.render.laser; public interface ILaserRenderer { void vertex(float x,float y,float z,float u,float v,int light,float nx,float ny,float nz,float diffuse); }',
            'org/joml/Matrix4f.java': 'package org.joml; public class Matrix4f {}',
            'org/joml/Matrix3f.java': 'package org.joml; public class Matrix3f {}',
            'net/minecraft/client/renderer/texture/OverlayTexture.java': 'package net.minecraft.client.renderer.texture; public class OverlayTexture { public static final int NO_OVERLAY=655360; }',
            'it/unimi/dsi/fastutil/floats/FloatList.java': 'package it.unimi.dsi.fastutil.floats; public interface FloatList { boolean add(float f); float[] toFloatArray(); }',
            'it/unimi/dsi/fastutil/floats/FloatArrayList.java': 'package it.unimi.dsi.fastutil.floats; import java.util.*; public class FloatArrayList implements FloatList { ArrayList<Float> a=new ArrayList<>(); public boolean add(float f){return a.add(f);} public float[] toFloatArray(){float[] r=new float[a.size()];for(int i=0;i<r.length;i++)r[i]=a.get(i);return r;} }',
            'it/unimi/dsi/fastutil/ints/IntList.java': 'package it.unimi.dsi.fastutil.ints; public interface IntList { boolean add(int i); int[] toIntArray(); }',
            'it/unimi/dsi/fastutil/ints/IntArrayList.java': 'package it.unimi.dsi.fastutil.ints; import java.util.*; public class IntArrayList implements IntList { ArrayList<Integer> a=new ArrayList<>(); public boolean add(int f){return a.add(f);} public int[] toIntArray(){return a.stream().mapToInt(Integer::intValue).toArray();} }',
            'com/mojang/blaze3d/vertex/VertexConsumer.java': '''package com.mojang.blaze3d.vertex;
import org.joml.*;
public interface VertexConsumer {
 VertexConsumer vertex(Matrix4f p,float x,float y,float z); VertexConsumer color(int r,int g,int b,int a);
 VertexConsumer uv(float u,float v); VertexConsumer overlayCoords(int n); VertexConsumer uv2(int n);
 VertexConsumer normal(Matrix3f m,float x,float y,float z); void endVertex();
}''',
            'LaserProbe.java': '''import buildcraft.lib.client.render.laser.*;
import com.mojang.blaze3d.vertex.*; import org.joml.*;
public class LaserProbe implements VertexConsumer {
 int i, phase, assertions; final boolean diffuse;
 LaserProbe(boolean diffuse){this.diffuse=diffuse;}
 void check(boolean b){assertions++;if(!b)throw new AssertionError("vertex="+i+" phase="+phase);}
 void phase(int n){check(phase++==n);}
 public VertexConsumer vertex(Matrix4f p,float x,float y,float z){phase(0);check(x==i+.25f&&y==i+.5f&&z==-i-.75f);return this;}
 public VertexConsumer color(int r,int g,int b,int a){phase(1);int c=diffuse?(int)((i/8f)*255):255;check(r==c&&g==c&&b==c&&a==255);return this;}
 public VertexConsumer uv(float u,float v){phase(2);check(u==i/16f&&v==1-i/16f);return this;}
 public VertexConsumer overlayCoords(int n){phase(3);check(n==655360);return this;}
 public VertexConsumer uv2(int n){phase(4);check(n==(0x00F00000 | i*16));return this;}
 public VertexConsumer normal(Matrix3f m,float x,float y,float z){phase(5);check(x==0&&y==1&&z==0);return this;}
 public void endVertex(){phase(6);phase=0;i++;}
 public static void main(String[] args){int assertions=0;for(boolean d:new boolean[]{false,true}){var b=new LaserCompiledBuffer.Builder(d);for(int i=0;i<8;i++)b.vertex(i+.25f,i+.5f,-i-.75f,i/16f,1-i/16f,0x00F00000|i*16,0,1,0,i/8f);var p=new LaserProbe(d);b.build().render(new Matrix4f(),new Matrix3f(),p);p.check(p.i==8&&p.phase==0);assertions+=p.assertions;}System.out.println(assertions+" laser assertions");}
}'''
        }
        print(java_probe(files, 'LaserProbe').strip())

    @unittest.skipUnless(shutil.which('javac') and shutil.which('java'), 'JDK unavailable')
    def test_baked_vertex_colour_and_degenerate_normal(self):
        vertex = self.text('lib/client/model/MutableVertex.java')
        quad = self.text('lib/client/model/MutableQuad.java')
        methods = '\n'.join(method(vertex, s) for s in ('private void readBakedColour(', 'public MutableVertex colouri(int r,', 'public int colourABGR()'))
        diffuse = method(quad, 'public static float diffuseLight(float x,')
        source = '''public class MutableVertex {
 short colour_r,colour_g,colour_b,colour_a;
''' + methods + '\n' + diffuse + '''
 public static void main(String[] args){
  var v=new MutableVertex();
  int count=0;
  for(int r:new int[]{0,17,255})for(int g:new int[]{0,96,255})for(int b:new int[]{0,203,255})for(int a:new int[]{0,64,180,255}){
   int packed=r|(g<<8)|(b<<16)|(a<<24);v.readBakedColour(packed);
   if(v.colour_r!=r||v.colour_g!=g||v.colour_b!=b||v.colour_a!=a||v.colourABGR()!=packed)throw new AssertionError();count++;
  }
  if(diffuseLight(0,0,0)!=1||diffuseLight(0,1,0)!=1||diffuseLight(0,-1,0)!=0.5f||!Float.isFinite(diffuseLight(Float.NaN,0,0)))throw new AssertionError();
  System.out.println(count+" colour roundtrips + 4 lighting cases");
 }
}'''
        for sig in ('public void fromBakedBlock(', 'public void fromBakedItem('):
            self.assertIn('readBakedColour(data[offset + 3]);', method(vertex, sig))
        self.assertIn('overlay = from.overlay;', method(vertex, 'public MutableVertex copyFrom('))
        print(java_probe({'MutableVertex.java': source}, 'MutableVertex').strip())

    def test_unloaded_neighbours(self):
        cache = method(self.text('lib/cache/NeighbourTileCache.java'), 'private TileCacheRet getTile0(')
        self.assertIn('!world.hasChunkAt(offsetPos)', cache)
        self.assertIn('ChunkUtil.getChunk(world, offsetPos, false)', cache)
        self.assertIn('if (chunk == null)', cache)
        self.assertNotIn('getChunkAt(', cache)
        tile = self.text('lib/tile/TileBC_Neptune.java')
        for signature in ('public final BlockEntity getNeighbourTile(', 'public final BlockEntity getLocalTile('):
            self.assertIn('level == null || isRemoved() || !level.hasChunkAt(', method(tile, signature))

    def test_render_scope_and_lifecycle(self):
        pipe = self.text('transport/client/render/RenderPipeHolder.java')
        self.assertIn('renderPluggables(pipe, partialTicks,', pipe)
        self.assertNotIn('float conSize = 0', pipe)
        for sig in ('public void render(', 'void renderPlug(', 'void renderFlow(', 'void renderBehaviour('):
            body = method(pipe, sig)
            self.assertIn('matrix.pushPose();', body)
            self.assertIn('finally {\n', body)
            self.assertIn('matrix.popPose();', body.split('finally {')[1])
        flow = self.text('transport/client/render/PipeFlowRendererItems.java')
        self.assertIn('if (q == null) continue;', flow)
        preview = self.text('builders/client/render/BlueprintGuiRenderer.java')
        self.assertIn('graphics.flush();', preview)
        self.assertIn('graphics.disableScissor();', preview.rsplit('finally {',1)[1])
        self.assertIn('Lighting.setupFor3DItems();', preview.rsplit('finally {',1)[1])

    def test_fluid_render_inputs(self):
        fluid = self.text('lib/client/render/fluid/FluidRenderer.java')
        body = method(fluid, 'private static void renderFluidInteral(')
        self.assertIn('!Double.isFinite(cap)', body)
        self.assertIn('cap <= 0', body)
        self.assertIn('if (sprite == null) return;', body)
        gui = method(fluid, 'private static void drawFluidForGuiInteral(')
        self.assertLess(gui.index('startX == endX'), gui.index('bufferbuilder.begin('))
        tank = self.text('factory/client/render/RenderTank.java')
        self.assertIn('tile.isRemoved() || tile.getLevel() == null', tank)

    def test_old_connection_and_display_slot(self):
        net = self.text('lib/net/MessageManager.java')
        self.assertIn('client.getConnection() != handler', net)
        self.assertIn('return ItemStack.EMPTY;', method(self.text('lib/gui/slot/SlotDisplay.java'), 'public ItemStack remove('))

    def test_uv_rotation_and_lightmap_order(self):
        self.assertIn('quad.rotateTextureUp(rotation / 90);', self.text('lib/client/model/json/JsonQuad.java'))
        self.assertIn('bufferBuilder.uv2(lmap & 0xFFFF, (lmap >>> 16) & 0xFFFF);', self.text('lib/client/render/laser/LaserCompiledList.java'))


if __name__ == '__main__':
    unittest.main()
