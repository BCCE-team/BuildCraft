#!/usr/bin/env python3
"""1.20.1 Fabric engine geometry regression tests, with a recording vertex consumer.

The Java fixture compiles the actual two renderer sources against small API stubs.
It checks geometry, winding, texture sampling and pose lifetime; it is not a game test.
"""
import json
from pathlib import Path
import re
import shutil
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
from source_layout import materialize_target, resolve_effective_source
from source_config import load_properties, target_layout, target_ids
from java_fixture_support import run_java_probe as java_probe


class EngineRendering1201(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        tmp = tempfile.TemporaryDirectory(prefix='bc-engine-1201-')
        cls.addClassCleanup(tmp.cleanup)
        cls.tree = materialize_target('1.20.1-fabric', Path(tmp.name) / 'effective')
        cls.assets = cls.tree / 'src/main/resources/assets'
        cls.java = cls.tree / 'src/main/java'

    def model(self, name):
        ns, path = name.split(':', 1)
        return json.loads((self.assets / ns / 'models' / (path + '.json')).read_text())

    def source(self, path):
        return (self.java / path).read_text()

    def test_engine_block_model_variants_and_geometry(self):
        expected = {
            'wood': 'buildcraftcore:block/engine_redstone',
            'creative': 'buildcraftcore:block/engine_creative',
            'stone': 'buildcraftenergy:block/engine_stone',
            'iron': 'buildcraftenergy:block/engine_iron',
            'fe': 'buildcraftenergy:block/engine_fe',
        }
        variants = json.loads((self.assets / 'buildcraftcore/blockstates/engine.json').read_text())['variants']
        self.assertEqual(len(variants), 10)
        for kind, name in expected.items():
            for waterlogged in ('false', 'true'):
                self.assertEqual(variants[f'type={kind},waterlogged={waterlogged}']['model'], name)
            model = self.model(name)
            self.assertEqual(model['parent'], 'buildcraftlib:block/engine_base')
            for slot in ('back', 'side'):
                self.assertTrue(model['textures'][slot].endswith('/' + kind + '/' + slot))
        base = self.model('buildcraftlib:block/engine_base')
        self.assertEqual(base['textures']['particle'], '#back')
        self.assertEqual([(e['name'], e['from'], e['to']) for e in base['elements']],
                         [('base', [0, 0, 0], [16, 4, 16]), ('trunk', [4, 4, 4], [12, 16, 12])])
        self.assertEqual(self.model('buildcraftenergy:block/mj_dynamo')['parent'], 'buildcraftlib:block/engine_base')
        layers = self.source('buildcraft/fabric/FabricBlockTransparency.java')
        self.assertRegex(layers, r'putBlocks\(RenderType\.cutout\(\),[\s\S]*?BCCoreBlocks\.ENGINE_BC8\.get\(\), BCEnergyBlocks\.DYNAMO_MJ\.get\(\)')
        wrapper = self.source('buildcraft/fabric/FabricLegacyBakedModels.java')
        self.assertIn('rotate(Direction.UP, facing, 0.5F, 0.5F, 0.5F)', wrapper)
        self.assertIn('engine.getCurrentFacing()', wrapper)

    def test_all_animated_sprites_stitched(self):
        source = self.source('buildcraft/core/client/render/RenderEngine_BC8.java')
        sprites = re.findall(r'atlas\.getSprite\(new ResourceLocation\("([^"]+)"\)\)', source)
        self.assertEqual(len(sprites), 15)
        atlas = json.loads((self.assets / 'minecraft/atlases/blocks.json').read_text())
        resources = {entry.get('resource') for entry in atlas['sources']}
        for sprite in sprites:
            ns, path = sprite.split(':', 1)
            self.assertTrue((self.assets / ns / 'textures' / (path + '.png')).is_file(), sprite)
            self.assertIn(sprite, resources)

    def test_changes_are_target_local(self):
        props = load_properties()
        selected = ROOT / 'source-family-platforms/old/fabric'
        self.assertEqual([target for target in target_ids(props) if selected in target_layout(target, props).layers],
                         ['1.20.1-fabric'])
        layout = target_layout('1.20.1-fabric', props)
        for rel in ('src/main/java/buildcraft/core/client/render/RenderEngine_BC8.java',
                    'src/main/java/buildcraft/energy/client/render/RenderDynamoMJ.java'):
            self.assertEqual(resolve_effective_source(layout, props, rel), selected / rel)

        # All versions share the engine blockstate; only the legacy Fabric
        # renderer implementations belong in this platform layer.
        rel = 'src/main/resources/assets/buildcraftcore/blockstates/engine.json'
        self.assertFalse((selected / rel).exists(), 'redundant Fabric blockstate override')
        self.assertEqual(resolve_effective_source(layout, props, rel), layout.shared_root / rel)

    @unittest.skipUnless(shutil.which('javac') and shutil.which('java'), 'JDK required')
    def test_real_engine_renderers(self):
        files = {
            name: self.source(name) for name in ('buildcraft/core/client/render/RenderEngine_BC8.java',
                                                 'buildcraft/energy/client/render/RenderDynamoMJ.java')
        }
        files.update({
            'net/minecraft/resources/ResourceLocation.java': '''package net.minecraft.resources; public record ResourceLocation(String id) {}''',
            'net/minecraft/core/Direction.java': '''package net.minecraft.core; public enum Direction { DOWN,UP,NORTH,SOUTH,WEST,EAST }''',
            'net/minecraft/util/RandomSource.java': '''package net.minecraft.util; public class RandomSource {public static RandomSource create(long seed){return new RandomSource();}}''',
            'net/minecraft/client/renderer/texture/TextureAtlasSprite.java': '''package net.minecraft.client.renderer.texture;
import net.minecraft.resources.ResourceLocation;
public record TextureAtlasSprite(int index, ResourceLocation name) {
 public float getU(double u){return 32*index+(float)u;} public float getV(double v){return (float)v;}
 public Contents contents(){return new Contents(name);} public record Contents(ResourceLocation name){}
}''',
            'net/minecraft/client/renderer/texture/TextureAtlas.java': '''package net.minecraft.client.renderer.texture;
import java.util.*; import net.minecraft.resources.ResourceLocation;
public class TextureAtlas {public final Map<ResourceLocation,TextureAtlasSprite> sprites=new HashMap<>();
 public TextureAtlasSprite getSprite(ResourceLocation id){return sprites.computeIfAbsent(id,k->new TextureAtlasSprite(sprites.size(),k));}
 public String name(int index){return sprites.values().stream().filter(s->s.index()==index).findFirst().orElseThrow().name().id();}}''',
            'net/minecraft/client/renderer/block/model/BakedQuad.java': '''package net.minecraft.client.renderer.block.model;
import net.minecraft.client.renderer.texture.TextureAtlasSprite; public interface BakedQuad {TextureAtlasSprite getSprite();}''',
            'net/minecraft/client/resources/model/BakedModel.java': '''package net.minecraft.client.resources.model;
import java.util.*;import net.minecraft.core.Direction;import net.minecraft.util.RandomSource;import net.minecraft.client.renderer.block.model.BakedQuad;import net.minecraft.client.renderer.texture.TextureAtlasSprite;
public interface BakedModel {TextureAtlasSprite getParticleIcon();List<BakedQuad> getQuads(Object state,Direction face,RandomSource random);}''',
            'net/minecraft/world/inventory/InventoryMenu.java': '''package net.minecraft.world.inventory;import net.minecraft.resources.ResourceLocation;public class InventoryMenu {public static final ResourceLocation BLOCK_ATLAS=new ResourceLocation("blocks");}''',
            'net/minecraft/client/renderer/RenderType.java': '''package net.minecraft.client.renderer;import net.minecraft.resources.ResourceLocation;public record RenderType(ResourceLocation atlas){public static RenderType entityCutout(ResourceLocation atlas){return new RenderType(atlas);}}''',
            'net/minecraft/client/renderer/MultiBufferSource.java': '''package net.minecraft.client.renderer;import com.mojang.blaze3d.vertex.VertexConsumer;public interface MultiBufferSource {VertexConsumer getBuffer(RenderType type);}''',
            'net/minecraft/client/renderer/blockentity/BlockEntityRenderer.java': '''package net.minecraft.client.renderer.blockentity;import com.mojang.blaze3d.vertex.PoseStack;import net.minecraft.client.renderer.MultiBufferSource;
public interface BlockEntityRenderer<T> {void render(T tile,float partial,PoseStack pose,MultiBufferSource buffer,int light,int overlay);}''',
            'net/minecraft/client/renderer/blockentity/BlockEntityRendererProvider.java': '''package net.minecraft.client.renderer.blockentity;public interface BlockEntityRendererProvider {class Context {}}''',
            'buildcraft/lib/engine/TileEngineBase_BC8.java': '''package buildcraft.lib.engine;import net.minecraft.core.Direction;
public class TileEngineBase_BC8 {
 public enum EngineVisualType {REDSTONE,STONE,IRON,CREATIVE,FE,MJ_DYNAMO} public enum Stage {BLUE,GREEN,YELLOW,RED,OVERHEAT}
 public EngineVisualType type; public Stage stage; public Direction facing; public float progress; public Object level=new Object();public boolean removed;
 public EngineVisualType getVisualType(){return type;} public Stage getPowerStage(){return stage;} public Direction getCurrentFacing(){return facing;}
 public float getRenderProgress(float partial){return progress;}public boolean isRemoved(){return removed;}public Object getLevel(){return level;}
}''',
            'buildcraft/energy/tile/TileDynamoMJ.java': '''package buildcraft.energy.tile;import buildcraft.lib.engine.TileEngineBase_BC8;public class TileDynamoMJ extends TileEngineBase_BC8 {}''',
            'buildcraft/lib/client/render/ApiPresentationModels.java': '''package buildcraft.lib.client.render;import java.util.Optional;import buildcraft.lib.engine.TileEngineBase_BC8;import com.mojang.blaze3d.vertex.PoseStack;import net.minecraft.client.renderer.MultiBufferSource;
public class ApiPresentationModels {public static Optional<Object> hostFrame(TileEngineBase_BC8 tile,float partial){return Optional.empty();}public static boolean render(Object frame,PoseStack pose,MultiBufferSource buffer,int light,int overlay){return false;}}''',
            'com/mojang/math/Axis.java': '''package com.mojang.math;
public enum Axis {XP(0,1),XN(0,-1),YP(1,1),ZN(2,-1),ZP(2,1);final int index,sign;Axis(int index,int sign){this.index=index;this.sign=sign;}
 public double[][] rotationDegrees(float degrees){double a=Math.toRadians(degrees*sign),c=Math.cos(a),s=Math.sin(a);double[][] m={{1,0,0},{0,1,0},{0,0,1}};int i=(index+1)%3,j=(index+2)%3;m[i][i]=c;m[j][j]=c;m[i][j]=-s;m[j][i]=s;return m;}}''',
            'org/joml/Matrix3f.java': '''package org.joml;
public class Matrix3f {public double[][] a={{1,0,0},{0,1,0},{0,0,1}};
 public Matrix3f copy(){Matrix3f n=new Matrix3f();for(int i=0;i<3;i++)n.a[i]=a[i].clone();return n;}
 public void mul(double[][] b){double[][] n=new double[3][3];for(int i=0;i<3;i++)for(int j=0;j<3;j++)for(int k=0;k<3;k++)n[i][j]+=a[i][k]*b[k][j];a=n;}
 public double[] transform(double x,double y,double z){double[] v={x,y,z},r=new double[3];for(int i=0;i<3;i++)for(int j=0;j<3;j++)r[i]+=a[i][j]*v[j];return r;}}''',
            'org/joml/Matrix4f.java': '''package org.joml;
public class Matrix4f {public Matrix3f rotation=new Matrix3f();public double[] translation={0,0,0};
 public Matrix4f copy(){Matrix4f n=new Matrix4f();n.rotation=rotation.copy();n.translation=translation.clone();return n;}
 public double[] transform(double x,double y,double z){double[] r=rotation.transform(x,y,z);for(int i=0;i<3;i++)r[i]+=translation[i];return r;}
 public void translate(double x,double y,double z){double[] d=rotation.transform(x,y,z);for(int i=0;i<3;i++)translation[i]+=d[i];}
 public void mul(double[][] b){rotation.mul(b);}}''',
            'com/mojang/blaze3d/vertex/PoseStack.java': '''package com.mojang.blaze3d.vertex;import org.joml.*;import java.util.*;
public class PoseStack {public record Pose(Matrix4f pose,Matrix3f normal){}final Deque<Pose> stack=new ArrayDeque<>();public PoseStack(){stack.push(new Pose(new Matrix4f(),new Matrix3f()));}
 public Pose last(){return stack.peek();}public void pushPose(){stack.push(new Pose(last().pose.copy(),last().normal.copy()));}public void popPose(){stack.pop();}public int depth(){return stack.size();}
 public void translate(double x,double y,double z){last().pose.translate(x,y,z);}public void mulPose(double[][] rotation){last().pose.mul(rotation);last().normal.mul(rotation);}}''',
            'com/mojang/blaze3d/vertex/VertexConsumer.java': '''package com.mojang.blaze3d.vertex;import org.joml.*;
public interface VertexConsumer {VertexConsumer vertex(Matrix4f p,float x,float y,float z);VertexConsumer color(int r,int g,int b,int a);VertexConsumer uv(float u,float v);VertexConsumer overlayCoords(int n);VertexConsumer uv2(int n);VertexConsumer normal(Matrix3f m,float x,float y,float z);void endVertex();}''',
            'EngineRenderProbe.java': '''import java.util.*;
import buildcraft.core.client.render.RenderEngine_BC8;import buildcraft.energy.client.render.RenderDynamoMJ;import buildcraft.energy.tile.TileDynamoMJ;import buildcraft.lib.engine.TileEngineBase_BC8;
import buildcraft.lib.engine.TileEngineBase_BC8.*;import com.mojang.blaze3d.vertex.*;import net.minecraft.client.renderer.texture.*;import net.minecraft.core.Direction;import org.joml.*;
public class EngineRenderProbe implements VertexConsumer {
 static final int LIGHT=1234,OVERLAY=4321,FULL=15728880;static int assertions;static final double EPS=0.00005;
 static void ok(boolean b){assertions++;if(!b)throw new AssertionError("assertion "+assertions);}static void near(double a,double b){ok(Math.abs(a-b)<EPS);}
 static class V {double[] p,n;float u,v;int light;}
 List<V> vertices=new ArrayList<>(); V current;int phase;
 void phase(int n){ok(phase++==n);}
 public VertexConsumer vertex(Matrix4f p,float x,float y,float z){phase(0);current=new V();current.p=p.transform(x,y,z);return this;}
 public VertexConsumer color(int r,int g,int b,int a){phase(1);ok(r==255&&g==255&&b==255&&a==255);return this;}
 public VertexConsumer uv(float u,float v){phase(2);current.u=u;current.v=v;return this;}
 public VertexConsumer overlayCoords(int n){phase(3);ok(n==OVERLAY);return this;}
 public VertexConsumer uv2(int n){phase(4);current.light=n;return this;}
 public VertexConsumer normal(Matrix3f m,float x,float y,float z){phase(5);current.n=m.transform(x,y,z);return this;}
 public void endVertex(){phase(6);phase=0;vertices.add(current);}
 static double[] sub(double[] a,double[] b){return new double[]{a[0]-b[0],a[1]-b[1],a[2]-b[2]};}
 static double[] cross(double[] a,double[] b){return new double[]{a[1]*b[2]-a[2]*b[1],a[2]*b[0]-a[0]*b[2],a[0]*b[1]-a[1]*b[0]};}
 static double dot(double[] a,double[] b){return a[0]*b[0]+a[1]*b[1]+a[2]*b[2];}
 // Inverse of the fixed model's UP->facing transform, in 16-pixel model coordinates.
 static double[] local(Direction d,double[] p){double x=p[0]-.5,y=p[1]-.5,z=p[2]-.5;double[] r=switch(d){case UP->new double[]{x,y,z};case DOWN->new double[]{-x,-y,z};case EAST->new double[]{-y,x,z};case WEST->new double[]{y,-x,z};case NORTH->new double[]{x,-z,y};case SOUTH->new double[]{x,z,-y};};for(int i=0;i<3;i++)r[i]=r[i]*16+8;return r;}
 static double[] facing(Direction d){return switch(d){case UP->new double[]{0,1,0};case DOWN->new double[]{0,-1,0};case EAST->new double[]{1,0,0};case WEST->new double[]{-1,0,0};case NORTH->new double[]{0,0,-1};case SOUTH->new double[]{0,0,1};};}
 static String front(EngineVisualType t){return switch(t){case REDSTONE->"buildcraftcore:blocks/engine/wood/back";case CREATIVE->"buildcraftcore:blocks/engine/creative/back";case STONE->"buildcraftenergy:blocks/engine/stone/back";case IRON->"buildcraftenergy:blocks/engine/iron/back";case FE->"buildcraftenergy:blocks/engine/fe/back";case MJ_DYNAMO->"buildcraftenergy:blocks/mj_dynamo/front";};}
 static void inspect(TextureAtlas atlas,EngineRenderProbe p,TileEngineBase_BC8 tile){
  Direction d=tile.facing;float progress=tile.progress;double stroke=Float.isFinite(progress)?Math.min(7.995f,Math.max(0,progress*8)):0;
  boolean dynamo=tile.type==EngineVisualType.MJ_DYNAMO;int caps=0,sides=0,chamber=0,lights=0;double inset=dynamo?2:0;
  ok(p.vertices.size()%4==0&&p.phase==0);
  for(int j=0;j<p.vertices.size();j+=4){V a=p.vertices.get(j),b=p.vertices.get(j+1),c=p.vertices.get(j+2);double[] n=a.n;
   ok(dot(cross(sub(b.p,a.p),sub(c.p,a.p)),n)>0);near(dot(n,n),1);
   int index=(int)(a.u/32);String sprite=atlas.name(index);double minX=99,maxX=-99,minY=99,maxY=-99,minZ=99,maxZ=-99,minU=99,maxU=-99,minV=99,maxV=-99;
   for(int k=j;k<j+4;k++){V v=p.vertices.get(k);near(dot(v.n,n),1);ok((int)(v.u/32)==index);
    double[] xyz=local(d,v.p);for(double coord:xyz)ok(coord>=-EPS&&coord<=16+EPS);
    minX=Math.min(minX,xyz[0]);maxX=Math.max(maxX,xyz[0]);minY=Math.min(minY,xyz[1]);maxY=Math.max(maxY,xyz[1]);minZ=Math.min(minZ,xyz[2]);maxZ=Math.max(maxZ,xyz[2]);
    double u=v.u-index*32;minU=Math.min(minU,u);maxU=Math.max(maxU,u);minV=Math.min(minV,v.v);maxV=Math.max(maxV,v.v);
    ok(u>=0&&u<=16&&v.v>=0&&v.v<=16);ok(v.light==(sprite.endsWith("trunk_light")?FULL:LIGHT));
   }
   double axial=dot(n,facing(d));
   if(sprite.endsWith("trunk_light")){lights++;near(minY,8+stroke);near(maxY,14);near(minU,tile.stage.ordinal()*2);near(maxU,minU+2);near(minV,0);near(maxV,6-stroke);near(Math.abs(axial),0);}
   else if(sprite.endsWith("chamber_base")){chamber++;near(minY,4);near(maxY,4+stroke);near(minU,3);near(maxU,13);near(minV,0);near(maxV,stroke);near(Math.max(maxX-minX,maxZ-minZ),10);near(axial,0);}
   else if(Math.abs(axial)>.5){caps++;ok(sprite.equals(front(tile.type)));near(minY,axial>0?8+stroke:4+stroke);near(maxY,minY);near(minX,inset);near(maxX,16-inset);near(minZ,inset);near(maxZ,16-inset);near(minU,0);near(maxU,16-2*inset);near(minV,0);near(maxV,16-2*inset);}
   else{sides++;ok(sprite.equals(dynamo?front(tile.type):front(tile.type).replace("/back","/side")));near(minY,4+stroke);near(maxY,8+stroke);near(Math.max(maxX-minX,maxZ-minZ),16-2*inset);near(minU,0);near(maxU,16-2*inset);near(minV,dynamo?12:0);near(maxV,dynamo?16:4);near(axial,0);}
  }
  ok(caps==(stroke>0.0001?2:1));ok(sides==4);ok(chamber==(stroke>0.0001?4:0));ok(lights==(stroke<6?8:0));
 }
 public static void main(String[] args){TextureAtlas atlas=new TextureAtlas();RenderEngine_BC8.reloadAtlas(atlas);int cases=0;
  for(EngineVisualType type:EngineVisualType.values())for(Direction d:Direction.values())for(Stage stage:Stage.values())for(float progress:new float[]{-1,0,.125f,.5f,.75f,.99f,1,2,Float.NaN,Float.POSITIVE_INFINITY}){
   TileEngineBase_BC8 tile=type==EngineVisualType.MJ_DYNAMO?new TileDynamoMJ():new TileEngineBase_BC8();tile.type=type;tile.facing=d;tile.stage=stage;tile.progress=progress;
   EngineRenderProbe p=new EngineRenderProbe();PoseStack pose=new PoseStack();
   if(tile instanceof TileDynamoMJ dynamo)new RenderDynamoMJ(null).render(dynamo,.5f,pose,t->{ok(t.atlas().id().equals("blocks"));return p;},LIGHT,OVERLAY);
   else new RenderEngine_BC8(null).render(tile,.5f,pose,t->{ok(t.atlas().id().equals("blocks"));return p;},LIGHT,OVERLAY);
   ok(pose.depth()==1);for(double v:pose.last().pose().transform(0,0,0))near(v,0);inspect(atlas,p,tile);cases++;
  }
  TileEngineBase_BC8 tile=new TileEngineBase_BC8();tile.type=EngineVisualType.REDSTONE;tile.stage=Stage.BLUE;tile.facing=Direction.UP;
  PoseStack pose=new PoseStack();try{RenderEngine_BC8.renderAssembly(tile,0,pose,t->{throw new IllegalStateException("test");},LIGHT,OVERLAY);throw new AssertionError();}catch(IllegalStateException expected){ok(pose.depth()==1);}
  tile.removed=true;RenderEngine_BC8.renderAssembly(tile,0,pose,t->{throw new AssertionError("removed tile rendered");},LIGHT,OVERLAY);tile.removed=false;tile.level=null;RenderEngine_BC8.renderAssembly(tile,0,pose,t->{throw new AssertionError("detached tile rendered");},LIGHT,OVERLAY);
  System.out.println(cases+" engine/facing/stage/progress cases; "+assertions+" geometry and vertex assertions");
 }
}''',
        })
        print(java_probe(files, 'EngineRenderProbe').strip())


if __name__ == '__main__':
    unittest.main()
