#!/usr/bin/env python3
"""Exercise the shared inverted gas mesh and its effective loader registrations.

The Java fixture uses minimal rendering API doubles, not downloaded Minecraft jars.
"""
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from source_config import target_ids
from source_lookup import read_materialized_java, resolve_target_source
from minecraft_compat_fixture import parse_sources

BASE = 'src/main/java/'
RENDER = 'buildcraft/lib/client/render/fluid/'
STUBS = {
    'net/minecraft/core/Direction.java': '''package net.minecraft.core;
public enum Direction { DOWN(0,-1,0), UP(0,1,0), NORTH(0,0,-1), SOUTH(0,0,1), WEST(-1,0,0), EAST(1,0,0);
 public enum Axis { X,Y,Z; public boolean isVertical(){return this==Y;} }
 final int x,y,z; Direction(int x,int y,int z){this.x=x;this.y=y;this.z=z;}
 public int getStepX(){return x;} public int getStepY(){return y;} public int getStepZ(){return z;}
 public Axis getAxis(){return x!=0?Axis.X:y!=0?Axis.Y:Axis.Z;}
 public Direction getOpposite(){return values()[ordinal()^1];} }''',
    'net/minecraft/core/BlockPos.java': '''package net.minecraft.core;
public record BlockPos(int x,int y,int z){public int getX(){return x;}public int getY(){return y;}public int getZ(){return z;}
 public BlockPos relative(Direction d){return new BlockPos(x+d.getStepX(),y+d.getStepY(),z+d.getStepZ());}
 public BlockPos north(){return relative(Direction.NORTH);} public BlockPos south(){return relative(Direction.SOUTH);}
 public BlockPos east(){return relative(Direction.EAST);} public BlockPos west(){return relative(Direction.WEST);}
 public BlockPos above(){return relative(Direction.UP);} public BlockPos below(){return relative(Direction.DOWN);} }''',
    'net/minecraft/world/level/material/Fluid.java': '''package net.minecraft.world.level.material;
public record Fluid(int family){public boolean isSame(Fluid other){return family==other.family;}}''',
    'net/minecraft/world/level/material/FluidState.java': '''package net.minecraft.world.level.material;
public record FluidState(Fluid type,float height){public Fluid getType(){return type;} public float getOwnHeight(){return height;}}''',
    'net/minecraft/world/level/LightLayer.java': 'package net.minecraft.world.level; public enum LightLayer { SKY, BLOCK }',
    'net/minecraft/world/phys/shapes/VoxelShape.java': '''package net.minecraft.world.phys.shapes;
public record VoxelShape(double lower,double upper){public boolean isEmpty(){return lower>=upper;}}''',
    'net/minecraft/world/phys/shapes/BooleanOp.java': 'package net.minecraft.world.phys.shapes; public enum BooleanOp { ONLY_FIRST }',
    'net/minecraft/world/phys/shapes/Shapes.java': '''package net.minecraft.world.phys.shapes;
public class Shapes {static final VoxelShape FULL=new VoxelShape(0,1);public static VoxelShape block(){return FULL;}
 public static VoxelShape box(double x,double y,double z,double X,double Y,double Z){return new VoxelShape(y,Y);}
 public static boolean joinIsNotEmpty(VoxelShape a,VoxelShape b,BooleanOp op){return a.lower()<b.lower()||a.upper()>b.upper();}}''',
    'net/minecraft/world/level/block/state/BlockState.java': '''package net.minecraft.world.level.block.state;
import net.minecraft.core.*;import net.minecraft.world.level.*;import net.minecraft.world.phys.shapes.*;
public record BlockState(VoxelShape shape){public boolean isSolid(){return !shape.isEmpty();}public boolean canOcclude(){return isSolid();}
 public BlockState getMaterial(){return this;}public VoxelShape getFaceOcclusionShape(Direction d){return shape;}
 public VoxelShape getFaceOcclusionShape(BlockAndTintGetter l,BlockPos p,Direction d){return shape;} }''',
    'net/minecraft/world/level/BlockAndTintGetter.java': '''package net.minecraft.world.level;
import net.minecraft.core.*;import net.minecraft.world.level.block.state.*;import net.minecraft.world.level.material.*;
public interface BlockAndTintGetter {FluidState getFluidState(BlockPos p);BlockState getBlockState(BlockPos p);
 default int getBrightness(LightLayer l,BlockPos p){return 15;}default float getShade(Direction d,boolean shade){return 1;}}''',
    'net/minecraft/client/renderer/block/BlockAndTintGetter.java': '''package net.minecraft.client.renderer.block;
import net.minecraft.core.Direction;
public interface BlockAndTintGetter extends net.minecraft.world.level.BlockAndTintGetter {
 default Lighting cardinalLighting(){return new Lighting();} class Lighting{public float byFace(Direction d){return 1;}}}''',
    'net/minecraft/client/renderer/texture/TextureAtlasSprite.java': '''package net.minecraft.client.renderer.texture;
public class TextureAtlasSprite {public float getU0(){return 0;}public float getU1(){return 1;}
 public float getV0(){return 0;}public float getV1(){return 1;}}''',
    'com/mojang/blaze3d/vertex/VertexConsumer.java': '''package com.mojang.blaze3d.vertex;
import java.util.*;
public class VertexConsumer { public record V(float x,float y,float z,float nx,float ny,float nz,float u,float v){}
 public List<V> vertices=new ArrayList<>();float x,y,z,u,v;
 public VertexConsumer addVertex(float x,float y,float z){this.x=x;this.y=y;this.z=z;return this;}
 public VertexConsumer setColor(int r,int g,int b,int a){return this;}public VertexConsumer setUv(float u,float v){this.u=u;this.v=v;return this;}
 public VertexConsumer setLight(int light){return this;}public VertexConsumer setNormal(float nx,float ny,float nz){vertices.add(new V(x,y,z,nx,ny,nz,u,v));return this;}
 public VertexConsumer vertex(float x,float y,float z){return addVertex(x,y,z);}public VertexConsumer color(int r,int g,int b,int a){return setColor(r,g,b,a);}
 public VertexConsumer uv(float u,float v){return setUv(u,v);}public VertexConsumer uv2(int l){return setLight(l);}
 public VertexConsumer normal(float x,float y,float z){return setNormal(x,y,z);}public void endVertex(){} }''',
    'net/minecraft/client/renderer/block/FluidRenderer.java': '''package net.minecraft.client.renderer.block;
import com.mojang.blaze3d.vertex.VertexConsumer;public class FluidRenderer {public interface Output {VertexConsumer getBuilder(int layer);} }''',
    'net/minecraft/client/Minecraft.java': '''package net.minecraft.client;
import net.minecraft.world.level.material.FluidState;import net.minecraft.client.renderer.texture.TextureAtlasSprite;
public class Minecraft {public static Minecraft getInstance(){return new Minecraft();}public Minecraft getModelManager(){return this;}
 public Minecraft getFluidStateModelSet(){return this;}public Minecraft get(FluidState s){return this;}
 public int layer(){return 0;}public Minecraft stillMaterial(){return this;}public Minecraft flowingMaterial(){return this;}
 public TextureAtlasSprite sprite(){return new TextureAtlasSprite();}}''',
}
PROBE = r'''package buildcraft.lib.client.render.fluid;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.world.level.material.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.phys.shapes.*;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexConsumer.V;
public final class GasMeshProbe {
 static final Fluid GAS=new Fluid(1), EMPTY=new Fluid(0), SOURCE=new Fluid(1);
 static final BlockPos P=new BlockPos(0,0,0);
 static final TextureAtlasSprite SPRITE=new TextureAtlasSprite();
 static class World implements BlockAndTintGetter {
  Map<BlockPos,FluidState> gas=new HashMap<>();Map<BlockPos,BlockState> blocks=new HashMap<>();
  public FluidState getFluidState(BlockPos p){return gas.getOrDefault(p,new FluidState(EMPTY,0));}
  public BlockState getBlockState(BlockPos p){return blocks.getOrDefault(p,new BlockState(new VoxelShape(0,0)));}
  void put(BlockPos p,float depth){gas.put(p,new FluidState(GAS,depth));}
  List<V> mesh(BlockPos p){var sink=new VertexConsumer();RisingGasRenderer.render(this,p,sink,getFluidState(p),SPRITE,SPRITE,0xffffffff);return sink.vertices;}
 }
 static int checks;
 static void ok(boolean b,String why){checks++;if(!b)throw new AssertionError(why);}
 static void eq(float a,float b,String why){ok(Math.abs(a-b)<0.00001F,why+": "+a+" != "+b);}
 static List<V> free(List<V> vs){return vs.subList(0,4);}
 static void winding(List<V> vs){
  ok(vs.size()%4==0,"quad count");
  for(int i=0;i<vs.size();i+=4){V a=vs.get(i),b=vs.get(i+1),c=vs.get(i+2);
   float ux=b.x()-a.x(),uy=b.y()-a.y(),uz=b.z()-a.z(),vx=c.x()-a.x(),vy=c.y()-a.y(),vz=c.z()-a.z();
   ok((uy*vz-uz*vy)*a.nx()+(uz*vx-ux*vz)*a.ny()+(ux*vy-uy*vx)*a.nz()>=-0.000001,"outward winding");
  }
 }
 public static void main(String[] args){
  // Vanilla's weighted smoothing, now measuring from the ceiling.
  eq(GasSurfaceGeometry.cornerDepth(8f/9,0,0,0),80f/108,"isolated source corner");
  eq(GasSurfaceGeometry.cornerDepth(.5f,-1,-1,0),.5f,"solid neighbors excluded");
  eq(GasSurfaceGeometry.cornerDepth(.3f,1,0,0),1,"full cardinal neighbor");
  eq(GasSurfaceGeometry.cornerDepth(.3f,.2f,0,1),1,"full diagonal through gas");
  eq(GasSurfaceGeometry.cornerDepth(.3f,0,0,1),.1f,"isolated diagonal ignored");
  World w=new World();w.put(P,.5f);var a=w.mesh(P);winding(a);
  for(V v:free(a)){eq(v.y(),1-.5f/3+.001f,"isolated shallow gas hangs from ceiling");eq(v.ny(),-1,"free face points down");}
  eq(a.stream().map(V::y).max(Float::compare).orElseThrow(),.999f,"top cap at ceiling");
  // A column rising from a source must be completely filled above it, without a gap.
  w.put(P.above(),.8f);var lower=w.mesh(P);var upper=w.mesh(P.above());winding(lower);winding(upper);
  eq(lower.stream().map(V::y).max(Float::compare).orElseThrow(),1,"no inset at upper join");
  eq(upper.stream().map(V::y).min(Float::compare).orElseThrow(),1,"no inset at lower join");
  ok(upper.size()==36,"no buried lower face, only cap and four double-sided sides");
  // Source and flowing cells are one family; slope corners match along their shared edge.
  w=new World();w.gas.put(P,new FluidState(SOURCE,8f/9));w.put(P.east(),.2f);
  var left=w.mesh(P);var right=w.mesh(P.east());winding(left);winding(right);
  eq(free(left).get(1).y(),free(right).get(0).y(),"north shared corner");
  eq(free(left).get(2).y(),free(right).get(3).y(),"south shared corner");
  ok(free(left).get(0).y()<free(right).get(1).y(),"lower density rises toward ceiling");
  ok(left.size()==36&&right.size()==36,"no internal horizontal face");
  // A solid ceiling hides the cap, and a bottom slab does not hide a shallow gas side.
  w=new World();w.put(P,.2f);w.blocks.put(P.above(),new BlockState(Shapes.block()));
  w.blocks.put(P.east(),new BlockState(new VoxelShape(0,.5)));var slab=w.mesh(P);winding(slab);
  ok(slab.size()==40,"cap culled, lower slab does not occlude gas side");
  w.blocks.put(P.east(),new BlockState(new VoxelShape(.5,1)));var topSlab=w.mesh(P);
  ok(topSlab.size()==32,"upper slab occludes gas side");
  System.out.println(checks+" gas mesh assertions passed");
 }
}
'''

class RisingGasRenderingTests(unittest.TestCase):
    def test_selected_loader_hooks(self):
        with tempfile.TemporaryDirectory(prefix='bc-gas-syntax-') as tmp:
            root = Path(tmp)
            for target in target_ids():
                with self.subTest(target=target):
                    if target.endswith('-forge'):
                        hook = 'buildcraft/lib/mixin/RisingGasLiquidRendererMixin.java'
                        config = resolve_target_source(target, 'src/main/resources/buildcraft.shard-drops.mixins.json')
                        self.assertIn('RisingGasLiquidRendererMixin', config.read_text())
                    elif target.endswith('-fabric'):
                        hook = 'buildcraft/energy/client/FabricEnergyFluidRendering.java'
                    elif target == '1.21.1-neoforge':
                        hook = 'buildcraft/energy/fluid/BCFluidType.java'
                    else:
                        hook = 'buildcraft/energy/BCEnergyClientProxy.java'
                    for logical in (hook, RENDER+'RisingGasRenderer.java', RENDER+'GasSurfaceGeometry.java'):
                        text = read_materialized_java(target, BASE+logical)
                        path = root / target / logical
                        path.parent.mkdir(parents=True, exist_ok=True)
                        path.write_text(text)
                        if logical == hook:
                            self.assertIn('RisingGasRenderer.render', text)
                            self.assertIn('isLighterThanAir()', text) if not target.endswith('-fabric') else self.assertIn('isLighterThanAir(still)', text)
            self.assertIn('0 errors', parse_sources([root]))

    def test_mesh_in_each_render_api_generation(self):
        for target in ('1.19.2-forge', '1.20.1-fabric', '1.21.1-neoforge', '1.21.11-fabric', '26.3-neoforge'):
            with self.subTest(target=target), tempfile.TemporaryDirectory(prefix='bc-gas-mesh-') as tmp:
                root = Path(tmp)
                sources = dict(STUBS)
                for name in ('RisingGasRenderer.java','GasSurfaceGeometry.java'):
                    sources[RENDER+name] = read_materialized_java(target, BASE+RENDER+name)
                sources[RENDER+'GasMeshProbe.java'] = PROBE
                for relative, text in sources.items():
                    path = root / relative
                    path.parent.mkdir(parents=True, exist_ok=True)
                    path.write_text(text)
                compiled = subprocess.run(['javac','--release','17','-d',str(root), *map(str,root.rglob('*.java'))], capture_output=True,text=True)
                self.assertEqual(compiled.returncode,0,compiled.stderr)
                tested = subprocess.run(['java','-cp',str(root),'buildcraft.lib.client.render.fluid.GasMeshProbe'], capture_output=True,text=True)
                self.assertEqual(tested.returncode,0,tested.stderr)
                self.assertIn('gas mesh assertions passed', tested.stdout)

if __name__ == '__main__':
    unittest.main()
