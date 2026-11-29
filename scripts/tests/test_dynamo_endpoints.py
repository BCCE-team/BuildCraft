"""Exercise the selected engine/dynamo methods against Java test doubles on all targets.

This validates routing, sided ports, FE push and geometry without launching Minecraft.
"""
from pathlib import Path
import sys
import unittest
import tempfile
import subprocess
import shutil

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
from source_config import load_properties
from source_lookup import read_materialized_java
from dynamo_rotation_fixture import extract_method

BASE = 'src/main/java/buildcraft/'


def methods(text, *signatures):
    return '\n'.join(extract_method(text, signature) for signature in signatures)


COMMON = r'''
import java.util.*;
enum Direction {
 DOWN(0,-1,0,Axis.Y), UP(0,1,0,Axis.Y), NORTH(0,0,-1,Axis.Z), SOUTH(0,0,1,Axis.Z), WEST(-1,0,0,Axis.X), EAST(1,0,0,Axis.X);
 enum Axis { X,Y,Z }
 final int x,y,z; final Axis axis;
 Direction(int x,int y,int z,Axis axis){this.x=x;this.y=y;this.z=z;this.axis=axis;}
 Direction getOpposite(){return values()[ordinal()^1];} Axis getAxis(){return axis;}
}
record BlockPos(int x,int y,int z){BlockPos relative(Direction d){return new BlockPos(x+d.x,y+d.y,z+d.z);}}
class BlockState {}
class BlockEntity {BlockPos pos;boolean removed;BlockPos getBlockPos(){return pos;}boolean isRemoved(){return removed;}}
record Side(BlockPos pos,Direction face){}
class Level {
 Map<BlockPos,BlockEntity> blocks=new HashMap<>();Map<Side,EnergyStorage> fe=new HashMap<>();Set<BlockPos> unloaded=new HashSet<>();
 BlockEntity getBlockEntity(BlockPos pos){return blocks.get(pos);}boolean hasChunkAt(BlockPos pos){return !unloaded.contains(pos);}
}
enum OperationMode {SIMULATE,EXECUTE}
record MjAmount(long microMj){static MjAmount ofMicro(long n){return new MjAmount(n);}}
record MjTransferResult(MjAmount transferred){}
class MjPort {
 long stored;boolean accepts=true;
 boolean canInsert(){return accepts;}
 MjTransferResult insert(MjAmount offered,OperationMode mode){long n=accepts?Math.min(1000-stored,offered.microMj()):0;if(mode==OperationMode.EXECUTE)stored+=n;return new MjTransferResult(MjAmount.ofMicro(n));}
}
enum MjPortRole {REDSTONE_RECEIVER}
record MjPortDescriptor(boolean redstone){boolean has(MjPortRole role){return redstone;}}
record MjConnectionContext(Level level,BlockPos position,Direction side,MjPortDescriptor local,MjPortDescriptor remote){}
class EnergyService {
 Optional<MjPort> port(Level level,BlockPos pos,Direction side){return level.hasChunkAt(pos)&&level.getBlockEntity(pos) instanceof TileEngineBase_BC8 engine?engine.mjPort(side):Optional.empty();}
 Optional<MjPortDescriptor> descriptor(Level level,BlockPos pos,Direction side){return level.getBlockEntity(pos) instanceof TileEngineBase_BC8 engine?engine.mjPortDescriptor(side):Optional.empty();}
 boolean canConnect(MjConnectionContext context){return true;}
}
class BuildCraftServices {static final Object ENERGY=new Object();}
class BuildCraftApi {static final EnergyService energy=new EnergyService();static EnergyService service(Object key){return energy;}}
class EnergyStorage {
 int stored;boolean receives=true;
 boolean canReceive(){return receives;}
 int receiveEnergy(int n,boolean simulate){int accepted=receives?Math.min(n,10000-stored):0;if(!simulate)stored+=accepted;return accepted;}
}
class PlatformStorage {static EnergyStorage energy(Level l,BlockPos p,Direction d){return l.fe.get(new Side(p,d));}}
class CapUtil {static EnergyStorage getEnergyStorage(Level l,BlockPos p,Direction d){return PlatformStorage.energy(l,p,d);}}
class StorageAdapters {static EnergyStorage fromNativeEnergy(EnergyStorage s){return s;}}
class ExternalEnergyPort {}
class Journal {void record(){}}
class Pipe {static final Pipe EMPTY=new Pipe();boolean marked;void markForUpdate(){marked=true;}}
class TilePipeHolder extends BlockEntity {Pipe pipe=new Pipe();Pipe getPipe(){return pipe;}}
class TileEngineBase_BC8 extends BlockEntity {
 Level level;BlockPos worldPosition;Direction currentDirection=Direction.EAST;long power=100;
 TileEngineBase_BC8(Level l,BlockPos p){level=l;worldPosition=pos=p;l.blocks.put(p,this);}
 int getMaxChainLength(){return 2;} long maxPowerExtracted(){return 100;}
 long extractPower(long min,long max,boolean execute){long n=Math.min(power,max);if(n<min)return 0;if(execute)power-=n;return n;}
 interface ITileBuffer {BlockEntity getTile();}
 ITileBuffer getTileBuffer(Direction d){return ()->level.getBlockEntity(worldPosition.relative(d));}
 public Optional<MjPort> mjPort(Direction d){return Optional.empty();}
 public Optional<MjPortDescriptor> mjPortDescriptor(Direction d){return Optional.of(new MjPortDescriptor(false));}
 public Optional<ExternalEnergyPort> externalEnergyPort(Direction d){return Optional.empty();}
 Direction getCurrentFacing(){return currentDirection;}
 boolean pulsed(Direction d){return isPulsedPowerReceiver(d);}
'''

TAIL = r'''
class BlockDynamoMJ {
%s
}
public class DynamoEndpointsProbe {
 static int checks;
 static void require(boolean value,String label){checks++;if(!value)throw new AssertionError(label);}
 public static void main(String[] args){
  BlockPos origin=new BlockPos(0,0,0);
  for(Direction source:Direction.values())for(Direction output:Direction.values()){
   Level l=new Level();TileEngineBase_BC8 engine=new TileEngineBase_BC8(l,origin);engine.currentDirection=source;
   TileDynamoMJ dynamo=new TileDynamoMJ(l,origin.relative(source));dynamo.currentDirection=output;
   boolean allowed=source.getOpposite()!=output;
   require((engine.getPortToPower(source)==dynamo.mjReceiver)==allowed,"direct MJ input");
   require(!engine.pulsed(source),"dynamo is not a redstone pulse receiver");
   engine.sendPower();require(dynamo.mjReceiver.stored==(allowed?100:0),"direct MJ transfer");
   require(engine.power==(allowed?0:100),"conservation");
   require(dynamo.getPortToPower(output)==null,"no MJ on FE output");
   for(Direction face:Direction.values()){
    require(dynamo.mjPort(face).isPresent()==(face!=output),"sided MJ");
    require(dynamo.externalEnergyPort(face).isPresent()==(face==output),"sided FE");
    float length=new BlockDynamoMJ().getExtension(l,dynamo.pos,face,new BlockState());
    require(length==(face.getAxis()==output.getAxis()?0f:.25f),"pipe extension");
   }
   EnergyStorage sink=new EnergyStorage();l.fe.put(new Side(dynamo.pos.relative(output),output.getOpposite()),sink);
   dynamo.currentFe=90;require(dynamo.isFacingReceiver(output),"positional FE target");
   dynamo.sendPower();require(sink.stored==90&&dynamo.currentFe==0,"FE transfer");
   sink.receives=false;require(!dynamo.isFacingReceiver(output),"extract-only is not an FE receiver");
   sink.receives=true;l.unloaded.add(dynamo.pos.relative(output));require(!dynamo.isFacingReceiver(output),"unloaded FE target");
  }
  Level l=new Level();TileEngineBase_BC8 a=new TileEngineBase_BC8(l,origin);
  TileEngineBase_BC8 b=new TileEngineBase_BC8(l,origin.relative(Direction.EAST));
  TileDynamoMJ d=new TileDynamoMJ(l,b.pos.relative(Direction.EAST));d.currentDirection=Direction.UP;
  require(a.getPortToPower(Direction.EAST)==d.mjReceiver,"same-engine chain ends at dynamo");
  b.currentDirection=Direction.NORTH;require(a.getPortToPower(Direction.EAST)==null,"misaligned chain refused");
  for(Direction face:Direction.values()){
   TilePipeHolder pipe=new TilePipeHolder();pipe.pos=d.pos.relative(face);l.blocks.put(pipe.pos,pipe);
  }
  d.onEnergyDirectionChanged();
  for(Direction face:Direction.values())require(((TilePipeHolder)l.getBlockEntity(d.pos.relative(face))).pipe.marked,"rotation refreshes all pipes");
  System.out.println(checks+" assertions PASS");
 }
}
'''


@unittest.skipUnless(shutil.which('javac') and shutil.which('java'), 'JDK required')
class DynamoEndpoints(unittest.TestCase):
    def test_selected_targets(self):
        variants = {}
        for target in load_properties()['targets'].split(','):
            with self.subTest(target=target):
                engine = read_materialized_java(target, BASE + 'lib/engine/TileEngineBase_BC8.java')
                dynamo = read_materialized_java(target, BASE + 'energy/tile/TileDynamoMJ.java')
                block = read_materialized_java(target, BASE + 'energy/block/BlockDynamoMJ.java')
                # Guard the real native FE/MJ dispatch as well as the public API ports.
                self.assertIn('if (isMjCapability(capability))', dynamo)
                self.assertIn('if (capability == CapUtil.CAP_FE)', dynamo)
                self.assertIn('side != null && side == currentDirection ? caps.getCapability(capability, side)', dynamo)
                self.assertIn('ICustomPipeConnection', block)
                self.assertEqual(engine.count('onEnergyDirectionChanged();'), 2)
                if target.endswith('-forge'):
                    self.assertIn('registerEnergyCapabilities();', methods(dynamo, 'protected void onEnergyDirectionChanged()'))
                pulse = ('private boolean isPulsedPowerReceiver(' if 'private boolean isPulsedPowerReceiver(' in engine
                         else 'protected boolean isPulsedPowerReceiver(')
                em = methods(engine, 'protected boolean isMjChainLink()', pulse, 'public MjPort getPortToPower(',
                             'protected long getPowerToExtract(', 'protected void sendPower()')
                dm = methods(dynamo, 'protected boolean isMjChainLink()', 'protected void onEnergyDirectionChanged()',
                             'protected boolean isFacingReceiver(', 'public Optional<MjPort> mjPort(',
                             'public Optional<ExternalEnergyPort> externalEnergyPort(',
                             'private EnergyStorage getFeReceiver(BlockEntity tile,', 'private EnergyStorage getFeReceiver(BlockPos pos,',
                             'private EnergyStorage getFeReceiver(Direction side)', 'protected void sendPower()')
                dm = dm.replace('buildcraft.transport.tile.TilePipeHolder', 'TilePipeHolder').replace('buildcraft.transport.pipe.Pipe', 'Pipe')
                bm = methods(block, 'public float getExtension(')
                source = COMMON + em + '\n}\n' + '''class TileDynamoMJ extends TileEngineBase_BC8 {
 MjPort mjReceiver=new MjPort(); ExternalEnergyPort api2FeOutputPort=new ExternalEnergyPort();
 int currentFe;Journal feJournal=new Journal(), transferJournal=new Journal();TileDynamoMJ(Level l,BlockPos p){super(l,p);}
 int getMaxChainLength(){return 3;}void markEnergyStateDirty(){}void registerEnergyCapabilities(){}
''' + dm + '\n}\n' + (TAIL % bm)
                variants.setdefault(source, []).append(target)
        for source, targets in variants.items():
            with self.subTest(targets=targets), tempfile.TemporaryDirectory() as td:
                path = Path(td)/'DynamoEndpointsProbe.java'
                path.write_text(source)
                result = subprocess.run(['javac','--release','17',str(path)],capture_output=True,text=True,timeout=30)
                self.assertEqual(result.returncode,0,result.stderr)
                result = subprocess.run(['java','-cp',td,'DynamoEndpointsProbe'],capture_output=True,text=True,timeout=15)
                self.assertEqual(result.returncode,0,result.stderr)
                print(', '.join(targets)+': '+result.stdout.strip(),flush=True)


if __name__ == '__main__': unittest.main()
