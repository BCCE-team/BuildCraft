"""Compile the effective legacy Fabric fluid bridge with a recording NBT codec double.

The native codec and real Minecraft NBT types are also covered by the world-backed
fluidVariantRoundTripPreservesForgeNbt GameTest; this probe needs only a JDK.
"""
from pathlib import Path
import shutil
import sys
import unittest
import subprocess

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
from source_lookup import read_materialized_java
from java_fixture_support import run_java_probe

TARGET = '1.20.1-fabric'
SOURCES = [
    'buildcraft/lib/fluid/FuelApiBridge.java',
    'buildcraft/lib/fluid/FluidStack.java',
    'buildcraft/lib/fluid/FluidCompatRegistry.java',
    'buildcraft/lib/compat/FluidCompat.java',
    *('buildcraft/api/v2/fluid/' + name + '.java' for name in (
        'FluidAmount', 'FluidComponentPayload', 'FluidMatchContext',
        'FluidVariant', 'FluidVariantData', 'FluidVolume')),
    *('buildcraft/api/v2/persistence/' + name + '.java' for name in ('ApiCodec', 'CodecResult')),
]

STUBS = {
    'javax/annotation/Nullable.java': 'package javax.annotation; public @interface Nullable {}',
    'net/minecraft/resources/ResourceLocation.java': '''package net.minecraft.resources;
public record ResourceLocation(String id) {
 public ResourceLocation(String ns,String path){this(ns+":"+path);}
 public static ResourceLocation tryParse(String s){return s.contains(":")?new ResourceLocation(s):null;}
 public String getNamespace(){return id.split(":",2)[0];}
 public String getPath(){return id.split(":",2)[1];}
 public String toString(){return id;}
}''',
    'net/minecraft/core/Holder.java': 'package net.minecraft.core; public record Holder<T>(T value) {}',
    'net/minecraft/core/HolderLookup.java': 'package net.minecraft.core; public class HolderLookup { public interface Provider {} }',
    'net/minecraft/core/registries/Registries.java': 'package net.minecraft.core.registries; public class Registries { public static final Object FLUID=new Object(); }',
    'net/minecraft/tags/TagKey.java': '''package net.minecraft.tags;
import net.minecraft.resources.ResourceLocation;
public record TagKey<T>(ResourceLocation id) {public static <T> TagKey<T> create(Object registry,ResourceLocation id){return new TagKey<T>(id);}}''',
    'net/minecraft/world/level/material/Fluid.java': '''package net.minecraft.world.level.material;
import net.minecraft.tags.TagKey;
public class Fluid { public boolean is(TagKey<Fluid> t){return false;} }''',
    'net/minecraft/world/level/material/Fluids.java': '''package net.minecraft.world.level.material;
public class Fluids { public static final Fluid EMPTY=new Fluid(), WATER=new Fluid(), LAVA=new Fluid(); }''',
    'net/minecraft/core/registries/BuiltInRegistries.java': '''package net.minecraft.core.registries;
import java.util.*; import net.minecraft.resources.ResourceLocation; import net.minecraft.world.level.material.*;
public class BuiltInRegistries {
 public static final FluidRegistry FLUID=new FluidRegistry();
 public static final class FluidRegistry implements Iterable<Fluid> {
  private final Map<ResourceLocation,Fluid> entries=Map.of(new ResourceLocation("minecraft:empty"),Fluids.EMPTY,
      new ResourceLocation("minecraft:water"),Fluids.WATER,new ResourceLocation("minecraft:lava"),Fluids.LAVA);
  public ResourceLocation getKey(Fluid f){return entries.entrySet().stream().filter(e->e.getValue()==f).map(Map.Entry::getKey).findFirst().orElse(null);}
  public Optional<Fluid> getOptional(ResourceLocation id){return Optional.ofNullable(entries.get(id));}
  public Iterator<Fluid> iterator(){return entries.values().iterator();}
 }
}''',
    'net/minecraft/nbt/Tag.java': 'package net.minecraft.nbt; public interface Tag { int TAG_COMPOUND=10; }',
    'net/minecraft/nbt/CompoundTag.java': '''package net.minecraft.nbt;
import java.util.*; import java.io.*;
public class CompoundTag implements Tag {
 private final TreeMap<String,Object> entries=new TreeMap<>();
 public boolean isEmpty(){return entries.isEmpty();} public int size(){return entries.size();}
 public boolean contains(String k){return entries.containsKey(k);}
 public boolean contains(String k,int t){return t==TAG_COMPOUND&&entries.get(k) instanceof CompoundTag;}
 public void putString(String k,String v){entries.put(k,v);} public void putInt(String k,int v){entries.put(k,v);}
 public void put(String k,CompoundTag v){entries.put(k,v);}
 public String getString(String k){return entries.get(k) instanceof String s?s:"";}
 public int getInt(String k){return entries.get(k) instanceof Integer n?n:0;}
 public CompoundTag getCompound(String k){return entries.get(k) instanceof CompoundTag c?c:new CompoundTag();}
 public CompoundTag copy(){var c=new CompoundTag();entries.forEach((k,v)->c.entries.put(k,v instanceof CompoundTag t?t.copy():v));return c;}
 public boolean equals(Object o){return o instanceof CompoundTag c&&entries.equals(c.entries);}
 public int hashCode(){return entries.hashCode();}
 public void encode(DataOutput out)throws IOException{
  out.writeInt(entries.size());for(var e:entries.entrySet()){
   out.writeUTF(e.getKey());Object v=e.getValue();
   if(v instanceof String s){out.writeByte(1);out.writeUTF(s);}
   else if(v instanceof Integer i){out.writeByte(2);out.writeInt(i);}
   else if(v instanceof CompoundTag t){out.writeByte(3);t.encode(out);}
   else throw new IOException("unsupported fixture type");
  }
 }
 public static CompoundTag decode(DataInput in)throws IOException{
  var tag=new CompoundTag();int n=in.readInt();if(n<0||n>1000)throw new IOException("bad fixture count");
  for(int i=0;i<n;i++){String k=in.readUTF();switch(in.readByte()){
   case 1->tag.putString(k,in.readUTF());case 2->tag.putInt(k,in.readInt());case 3->tag.put(k,decode(in));
   default->throw new IOException("bad fixture tag");
  }}return tag;
 }
}''',
    'net/minecraft/network/chat/Component.java': 'package net.minecraft.network.chat; public class Component { public static Component empty(){return new Component();} }',
    'net/fabricmc/fabric/api/transfer/v1/fluid/FluidVariant.java': '''package net.fabricmc.fabric.api.transfer.v1.fluid;
import net.minecraft.world.level.material.Fluid; import net.minecraft.nbt.CompoundTag;
public record FluidVariant(Fluid fluid,CompoundTag tag){public static FluidVariant of(Fluid f,CompoundTag t){return new FluidVariant(f,t);}}''',
    'net/fabricmc/fabric/api/transfer/v1/fluid/FluidVariantAttributes.java': '''package net.fabricmc.fabric.api.transfer.v1.fluid;
import net.minecraft.network.chat.Component; public class FluidVariantAttributes {public static Component getName(FluidVariant v){return Component.empty();}}''',
    'buildcraft/lib/internal/data/NbtSquishConstants.java': 'package buildcraft.lib.internal.data; public class NbtSquishConstants {public static final int VANILLA=0;}',
    'buildcraft/lib/nbt/NbtSquisher.java': '''package buildcraft.lib.nbt;
import java.io.*; import net.minecraft.nbt.CompoundTag;
public class NbtSquisher {
 public static byte[] squish(CompoundTag t,int type){if(type!=0)throw new AssertionError("wrong format");try{
  var b=new ByteArrayOutputStream();var out=new DataOutputStream(b);t.encode(out);return b.toByteArray();
 }catch(IOException e){throw new AssertionError(e);}}
 public static CompoundTag expand(byte[] bytes)throws IOException{
  var in=new DataInputStream(new ByteArrayInputStream(bytes));var t=CompoundTag.decode(in);
  if(in.read()!=-1)throw new IOException("trailing bytes");return t;
 }
}''',
    'buildcraft/lib/fluid/FabricFluidProperties.java': '''package buildcraft.lib.fluid;
import net.minecraft.world.level.material.Fluid;public class FabricFluidProperties {public static Fluid family(Fluid f){return f;}}''',
    'buildcraft/lib/misc/FluidStackUtil.java': '''package buildcraft.lib.misc;
import buildcraft.lib.fluid.FluidStack; import buildcraft.lib.compat.FluidCompat;
import net.minecraft.nbt.CompoundTag; import net.minecraft.world.level.material.Fluid;
public class FluidStackUtil {
 public static FluidStack copyWithFluid(FluidStack s,Fluid f){return new FluidStack(f,s.getAmount(),s.getTag());}
 public static CompoundTag saveOptional(FluidStack s){return FluidCompat.saveOptional(s,null);}
 public static FluidStack parseOptional(CompoundTag t){return FluidCompat.parseOptional(null,t);}
}''',
}

PROBE = '''import buildcraft.api.v2.fluid.*;
import buildcraft.lib.fluid.*;
import buildcraft.lib.compat.FluidCompat;
import buildcraft.lib.nbt.NbtSquisher;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.material.Fluids;
public class LegacyFluidProbe {
 static final ResourceLocation RAW=new ResourceLocation("buildcraftlib:forge_fluid_nbt"),
  OLD=new ResourceLocation("buildcraftlib:neoforge_fluid_components"), WATER=new ResourceLocation("minecraft:water");
 static int assertions;
 static void check(boolean ok,String message){assertions++;if(!ok)throw new AssertionError(message);}
 static FluidVariant variant(ResourceLocation format,CompoundTag tag){return FluidVariant.of(WATER,FluidComponentPayload.of(format,NbtSquisher.squish(tag,0)));}
 public static void main(String[] args){
  var tag=new CompoundTag();tag.putString("variant","alpha");var nested=new CompoundTag();nested.putInt("charge",12345);tag.put("nested",nested);
  var stack=new FluidStack(Fluids.WATER,375,tag);var nativeTag=stack.writeToNBT(new CompoundTag());
  check(nativeTag.contains("Tag")&&!nativeTag.contains("components"),"legacy serialization shape");
  check(FluidCompat.parseOptional(null,nativeTag).equals(stack),"native NBT roundtrip");
  var volume=FuelApiBridge.volumeOf(stack);var v=volume.requireVariant();
  check(!v.components().isEmpty(),"Fabric FluidStack NBT flattened");
  check(v.equals(variant(RAW,tag)),"same format and bytes as legacy Forge");
  check(FuelApiBridge.stackOf(volume).equals(stack),"roundtrip registry/amount/nested NBT");
  check(FuelApiBridge.stackOfVariant(v,1000).equals(new FluidStack(Fluids.WATER,1000,tag)),"requested amount");
  check(FuelApiBridge.equivalentTo(stack,v),"equivalence");
  var changed=tag.copy();changed.getCompound("nested").putInt("charge",12346);
  check(!FuelApiBridge.equivalentTo(new FluidStack(Fluids.WATER,375,changed),v),"nested distinction");
  check(!FuelApiBridge.variantOf(new FluidStack(Fluids.WATER,375,changed)).equals(v),"distinct API variants");
  check(!FuelApiBridge.equivalentTo(new FluidStack(Fluids.WATER,375),v),"tagged and plain distinct");
  check(FuelApiBridge.variantOf(new FluidStack(Fluids.WATER,375)).components().isEmpty(),"plain fluid");
  check(FuelApiBridge.stackOf(FluidVolume.of(FluidVariant.of(WATER),375)).equals(new FluidStack(Fluids.WATER,375)),"plain roundtrip");
  var old=new CompoundTag();old.put("minecraft:custom_data",tag.copy());
  check(FuelApiBridge.stackOfVariant(variant(OLD,old),375).equals(stack),"previous custom_data representation");
  old.putString("bcce:unsupported","payload");
  check(FuelApiBridge.stackOfVariant(variant(OLD,old),375).isEmpty(),"mixed native components rejected");
  var wrong=new CompoundTag();wrong.putString("minecraft:custom_data","wrong type");
  check(FuelApiBridge.stackOfVariant(variant(OLD,wrong),375).isEmpty(),"wrong custom_data type rejected");
  check(FuelApiBridge.stackOfVariant(variant(new ResourceLocation("addon:foreign"),tag),375).isEmpty(),"foreign format rejected");
  check(FuelApiBridge.stackOfVariant(FluidVariant.of(WATER,FluidComponentPayload.of(RAW,new byte[]{127})),375).isEmpty(),"corrupt data rejected");
  check(FuelApiBridge.stackOfVariant(FluidVariant.of(new ResourceLocation("addon:missing"),v.components()),375).isEmpty(),"unknown fluid rejected");
  check(FuelApiBridge.volumeOf(FluidStack.EMPTY).isEmpty()&&FuelApiBridge.stackOf(FluidVolume.empty()).isEmpty(),"empty fluid");
  try{FuelApiBridge.stackOf(FluidVolume.of(v,(long)Integer.MAX_VALUE+1));throw new AssertionError("amount overflow accepted");}catch(ArithmeticException expected){assertions++;}
  byte[] bytes=v.components().copyCanonicalBytes();bytes[0]^=127;
  tag.getCompound("nested").putInt("charge",0);stack.setTag(tag);
  check(FuelApiBridge.stackOf(volume).getTag().getCompound("nested").getInt("charge")==12345,"payload ownership");
  System.out.println("Legacy Fabric fluid bridge: "+assertions+" assertions passed");
 }
}'''


class LegacyFabricFluidBridgeTests(unittest.TestCase):
    @unittest.skipUnless(shutil.which('javac') and shutil.which('java'), 'JDK unavailable')
    def test_native_nbt_is_preserved_in_api_variants(self):
        files = dict(STUBS)
        files.update({p: read_materialized_java(TARGET, 'src/main/java/' + p) for p in SOURCES})
        files['LegacyFluidProbe.java'] = PROBE
        try:
            output = run_java_probe(files, 'LegacyFluidProbe')
        except subprocess.CalledProcessError as e:
            self.fail(f'Legacy fluid bridge probe failed: {e}\n{e.stdout}\n{e.stderr}')
        self.assertIn('21 assertions passed', output)
        print(output.strip())


if __name__ == '__main__':
    unittest.main()
