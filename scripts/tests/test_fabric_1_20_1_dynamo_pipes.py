"""Execute real legacy Fabric endpoint, rotation, conversion and pipe topology methods.

Minecraft and the capability registry are represented by small Java test doubles;
these probes are not in-game or dependency-backed compilation tests.
"""
from pathlib import Path
import shutil
import unittest
import sys
sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from java_fixture_support import extract_java_member as method, run_java_probe as java_probe

ROOT = Path(__file__).resolve().parents[2]
JAVA = ROOT / 'source-family-platforms/old/fabric/src/main/java/buildcraft'

def text(path):
    return (JAVA / path).read_text()

COMMON = '''import java.util.*;
enum Direction {
 DOWN(0,-1,0), UP(0,1,0), NORTH(0,0,-1), SOUTH(0,0,1), WEST(-1,0,0), EAST(1,0,0);
 final int x,y,z; Direction(int x,int y,int z){this.x=x;this.y=y;this.z=z;}
 Direction getOpposite(){return values()[ordinal()^1];}
 static class Plane {static final Direction[] HORIZONTAL={NORTH,SOUTH,WEST,EAST};}
}
record BlockPos(int x,int y,int z) {
 BlockPos relative(Direction d){return new BlockPos(x+d.x,y+d.y,z+d.z);}
 int getX(){return x;} int getZ(){return z;}
}
class Block {}
class BlockState {Block getBlock(){return new Block();}}
class BlockEntity {boolean removed; BlockPos pos; boolean isRemoved(){return removed;} BlockPos getBlockPos(){return pos;}}
class Level {
 boolean client, powered=true; long time; int lookups;
 Map<BlockPos,BlockEntity> tiles=new HashMap<>(); Set<BlockPos> unloaded=new HashSet<>();
 List<BlockPos> notified=new ArrayList<>();
 boolean isClientSide(){return client;} boolean hasChunkAt(BlockPos p){return !unloaded.contains(p);}
 BlockEntity getBlockEntity(BlockPos p){if(!hasChunkAt(p))throw new AssertionError("chunk loaded");lookups++;return tiles.get(p);}
 BlockState getBlockState(BlockPos p){if(!hasChunkAt(p))throw new AssertionError("chunk loaded");return new BlockState();}
 boolean hasNeighborSignal(BlockPos p){return powered;}
 long getGameTime(){return time;}
 void neighborChanged(BlockPos p,Block block,BlockPos from){if(from==null||!hasChunkAt(p))throw new AssertionError("bad notification");notified.add(p);}
 void put(BlockPos p,BlockEntity t){t.pos=p;tiles.put(p,t);}
}
'''

@unittest.skipUnless(shutil.which('javac') and shutil.which('java'), 'Java 17 required')
class DynamoAndPipe1201(unittest.TestCase):
    def test_real_dynamo_receiver_rotation_conversion(self):
        engine = text('lib/engine/TileEngineBase_BC8.java')
        dynamo = text('energy/tile/TileDynamoMJ.java')
        cap = text('lib/misc/CapUtil.java')
        fe = text('transport/pipe/flow/PipeFlowForgeEnergy.java')
        source = COMMON + '''
@interface Nullable {}
enum InteractionResult { SUCCESS,FAIL }
class LivingEntity {} class ItemStack {}
class OrderedEnumMap<T extends Enum<T>> { T[] v; OrderedEnumMap(T[] v){this.v=v;} T next(T t){return v[t==null?0:(t.ordinal()+1)%v.length];}}
class VanillaRotationHandlers { static final OrderedEnumMap<Direction> ROTATE_FACING=new OrderedEnumMap<>(Direction.values()); }
interface EnergyStorage {int receiveEnergy(int n,boolean simulate); boolean canReceive();}
interface IEnergyStorage extends EnergyStorage {int extractEnergy(int n,boolean simulate);int getEnergyStored();int getMaxEnergyStored();boolean canExtract();}
class StorageAdapters {static IEnergyStorage toNativeEnergy(EnergyStorage s){return (IEnergyStorage)s;}static EnergyStorage fromNativeEnergy(IEnergyStorage s){return s;}}
class PlatformStorage { static EnergyStorage nativeReceiver; static BlockPos nativePos; static Direction nativeSide;
 static EnergyStorage energy(Level l,BlockPos p,Direction d){return l.hasChunkAt(p)&&p.equals(nativePos)&&d==nativeSide?nativeReceiver:null;}}
class TransferJournal { static boolean active(){return false;}}
class BlockCapability<T,C>{}
interface IBCCapabilityProvider {<T> T getCapability(BlockCapability<T,Direction> cap,Direction side);}
class CapUtil {
 static final BlockCapability<IEnergyStorage,Direction> CAP_FE=new BlockCapability<>();
''' + method(cap, 'public static IEnergyStorage getEnergyStorage(') + '\n' + method(cap, 'private static <T> T owned(') + '''
}
class Section {int accepted;int receiveEnergy(int n,boolean simulate){if(!simulate)accepted+=n;return n;}int getEnergyStored(){return accepted;}int getMaxEnergyStored(){return 10000;}}
class PipeFlowForgeEnergy {boolean isReceiver=true, disabled;EnumMap<Direction,Section> sections=new EnumMap<>(Direction.class);
 PipeFlowForgeEnergy(){for(Direction d:Direction.values())sections.put(d,new Section());}
 void ensureConfigured(){}
''' + method(fe, 'public IEnergyStorage resourceHandler(') + '''
}
class WoodenPipe extends BlockEntity implements IBCCapabilityProvider {
 PipeFlowForgeEnergy flow=new PipeFlowForgeEnergy(); Direction blocked;
 @SuppressWarnings("unchecked") public <T> T getCapability(BlockCapability<T,Direction> cap,Direction side){return cap==CapUtil.CAP_FE&&side!=blocked?(T)flow.resourceHandler(side):null;}
}
class TileBase extends BlockEntity {Level level;BlockPos worldPosition;void onLoad(){}void onPlacedBy(LivingEntity p,ItemStack s){}}
class TileEngineBase_BC8 extends TileBase {
 Direction currentDirection=Direction.UP;boolean manuallySelectedDirection,isRedstonePowered;int updates,dirty,redrawn;
 static final int NET_RENDER_DATA=1;BlockState getBlockState(){return new BlockState();}
 void sendNetworkUpdate(int id){updates++;}void redrawBlock(){redrawn++;}void markChunkDirty(){dirty++;}void capturePersistedState(){}
 boolean isFacingReceiver(Direction d){return false;} long getPowerToExtract(boolean extract){return 0;}
 void onEnergyDirectionChanged(){}
''' + '\n'.join(method(engine, sig) for sig in (
 'public InteractionResult attemptRotation()', 'public InteractionResult attemptManualRotation()',
 'private InteractionResult attemptRotation(boolean manual)', 'public void preferDirectionOnPlacement(',
 'public void rotateIfInvalid()', 'public void onPlacedBy(', 'protected final void notifyLoadedEngineNeighbours(',
 'protected boolean canStartPistonStroke(')) + '''
}
class BuildCraftServices {static final Object ENERGY=new Object();}
class BuildCraftApi { static long ratio=10; static BuildCraftApi service(Object o){return new BuildCraftApi();}BuildCraftApi conversion(){return this;}long microMjPerFe(){return ratio;} }
class Battery {long stored;long getStored(){return stored;}boolean extractPower(long n){if(n>stored)return false;stored-=n;return true;}}
class TileDynamoMJ extends TileEngineBase_BC8 {
 static final int MAX_FE=10000;static final double HEAT_RATE=.06;int currentFe,rate=80;long currentOutput;double heat=20;
 Battery mjBattery=new Battery();int getFeGenerationRate(){return rate;}long maxPowerExtracted(){return rate;}
 int getMaxChainLength(){return 3;}void markEnergyStateDirty(){dirty++;}
 TileDynamoMJ(Level l,BlockPos p){level=l;worldPosition=p;l.put(p,this);}
''' + '\n'.join(method(dynamo, sig) for sig in (
 'public void onLoad(', 'protected boolean isFacingReceiver(',
 'private EnergyStorage getFeReceiver(BlockEntity tile,', 'private EnergyStorage getFeReceiver(BlockPos pos,',
 'private EnergyStorage getFeReceiver(Direction side)', 'protected long getPowerToExtract(',
 'protected void sendPower(', 'private int convertibleFe(', 'protected boolean canStartPistonStroke(',
 'protected void burn(')) + '''
}
public class DynamoProbe {
 static int assertions;
 static void check(boolean b){assertions++;if(!b)throw new AssertionError("case "+assertions);}
 public static void main(String[] args){
  BlockPos origin=new BlockPos(0,64,0);
  for(Direction d:Direction.values())for(boolean pipeFirst:new boolean[]{true,false}){
   Level l=new Level(); WoodenPipe pipe=new WoodenPipe();BlockPos target=origin.relative(d);
   if(pipeFirst)l.put(target,pipe);
   TileDynamoMJ dynamo=new TileDynamoMJ(l,origin);dynamo.onPlacedBy(null,null);
   if(!pipeFirst){l.put(target,pipe);dynamo.rotateIfInvalid();}
   check(dynamo.currentDirection==d);check(l.notified.contains(target));check(dynamo.isFacingReceiver(d));
   check(dynamo.isRedstonePowered);
   dynamo.mjBattery.stored=400;check(dynamo.canStartPistonStroke());check(dynamo.currentFe==0);
   dynamo.burn();check(dynamo.currentFe==40&&dynamo.mjBattery.stored==0);check(dynamo.canStartPistonStroke());
   dynamo.sendPower();check(dynamo.currentFe==0&&pipe.flow.sections.get(d.getOpposite()).accepted==40);
   check(!dynamo.canStartPistonStroke());
   pipe.blocked=d.getOpposite();check(!dynamo.isFacingReceiver(d));pipe.blocked=null;
   l.unloaded.add(target);check(!dynamo.isFacingReceiver(d));l.unloaded.clear();check(dynamo.isFacingReceiver(d));
   dynamo.attemptManualRotation();Direction manual=dynamo.currentDirection;dynamo.onLoad();check(dynamo.currentDirection==manual);
  }
  Level l=new Level();TileDynamoMJ a=new TileDynamoMJ(l,origin);a.onPlacedBy(null,null);
  a.mjBattery.stored=100;check(a.canStartPistonStroke());a.burn();check(a.currentFe==10);
  a.currentFe=10000;a.mjBattery.stored=100;check(!a.canStartPistonStroke());
  a.currentFe=0;a.isRedstonePowered=false;check(!a.canStartPistonStroke());
  a.isRedstonePowered=true;a.mjBattery.stored=9;check(!a.canStartPistonStroke());
  a.mjBattery.stored=100;a.rate=0;check(!a.canStartPistonStroke());a.rate=80;
  BuildCraftApi.ratio=0;check(!a.canStartPistonStroke());BuildCraftApi.ratio=10;
  // Native position-based receiver, with no block entity, and native priority over compatibility.
  WoodenPipe nativePipe=new WoodenPipe();PlatformStorage.nativePos=origin.relative(Direction.SOUTH);PlatformStorage.nativeSide=Direction.NORTH;
  PlatformStorage.nativeReceiver=nativePipe.flow.resourceHandler(Direction.NORTH);
  a.rotateIfInvalid();check(a.currentDirection==Direction.SOUTH);a.currentFe=11;a.sendPower();check(nativePipe.flow.sections.get(Direction.NORTH).accepted==11);
  WoodenPipe local=new WoodenPipe();l.put(PlatformStorage.nativePos,local);a.currentFe=4;a.sendPower();check(nativePipe.flow.sections.get(Direction.NORTH).accepted==15&&local.flow.sections.get(Direction.NORTH).accepted==0);
  PlatformStorage.nativeReceiver=null;PlatformStorage.nativePos=null;
  // Prefer the clicked receiver when more than one valid output face exists.
  Level multi=new Level();multi.put(origin.relative(Direction.UP),new WoodenPipe());multi.put(origin.relative(Direction.WEST),new WoodenPipe());
  TileDynamoMJ choice=new TileDynamoMJ(multi,origin);choice.onPlacedBy(null,null);check(choice.currentDirection==Direction.UP);
  choice.preferDirectionOnPlacement(Direction.WEST);check(choice.currentDirection==Direction.WEST);
  choice.preferDirectionOnPlacement(Direction.DOWN);check(choice.currentDirection==Direction.WEST);
  check(multi.notified.contains(origin.relative(Direction.UP))&&multi.notified.contains(origin.relative(Direction.WEST)));
  Level restored=new Level();TileDynamoMJ loaded=new TileDynamoMJ(restored,origin);restored.put(origin.relative(Direction.NORTH),new WoodenPipe());
  loaded.onLoad();check(loaded.currentDirection==Direction.NORTH);check(restored.notified.contains(origin.relative(Direction.NORTH)));
  // Chains have a fixed limit, use a matching orientation and never load unavailable chunks.
  Level chain=new Level();TileDynamoMJ first=new TileDynamoMJ(chain,origin);BlockPos p=origin;
  for(int i=0;i<3;i++){p=p.relative(Direction.EAST);TileDynamoMJ next=new TileDynamoMJ(chain,p);next.currentDirection=Direction.EAST;}
  BlockPos endpoint=p.relative(Direction.EAST);chain.put(endpoint,new WoodenPipe());check(first.isFacingReceiver(Direction.EAST));
  chain.put(endpoint,new TileDynamoMJ(chain,endpoint));check(!first.isFacingReceiver(Direction.EAST));
  System.out.println(assertions+" dynamo endpoint, rotation, transfer and animation checks");
 }
}'''
        print(java_probe({'DynamoProbe.java': source}, 'DynamoProbe').strip())

    def test_actual_pipe_topology_updates(self):
        pipe = text('transport/pipe/Pipe.java')
        holder = text('transport/tile/TilePipeHolder.java')
        source = COMMON + '''
enum ConnectedType {PIPE,TILE} enum PipeMessageReceiver {BEHAVIOUR}
enum PipeEndpointKind {NONE,PIPE,BLOCK} enum PipeConnectionDecision {PASS,ALLOW,DENY}
record PipeConnectionChange(Direction face,PipeEndpointKind oldKind,PipeEndpointKind newKind){}
record PipeEventConnectionChange(TilePipeHolder holder,Direction face){}
class PipePluggable {static final PipePluggable EMPTY=new PipePluggable(false);boolean blocking;PipePluggable(boolean b){blocking=b;}boolean isBlocking(){return blocking;}}
interface IPipe {PipeBehaviour getBehaviour();TilePipeHolder getHolder();void markForUpdate();}
class PipeBehaviour {boolean force;boolean shouldForceConnection(Direction d,Level l,BlockPos p,BlockEntity t){return force;}boolean canConnect(Direction d,Level l,BlockPos p,BlockEntity t){return true;}void onTick(){}}
class PipeFlow {boolean force;boolean shouldForceConnection(Direction d,Level l,BlockPos p,BlockEntity t){return force;}boolean canConnect(Direction d,Level l,BlockPos p,BlockEntity t){return t instanceof Machine;}void onTick(){}}
class ApiPipeFlow extends PipeFlow{}
class Machine extends BlockEntity{}
class PipeExternalEndpoint{}
class PipeEndpointRuntime {static Optional<PipeExternalEndpoint> find(Level l,Pipe p,Direction d){return Optional.empty();}static boolean canConnect(PipeExternalEndpoint e,Pipe p,Direction d){return false;}static float extension(PipeExternalEndpoint e){return 0;}}
class ICustomPipeConnection {float getExtension(Level l,BlockPos p,Direction d,BlockState s){return 0;}}
class DefaultPipeConnection {static final ICustomPipeConnection INSTANCE=new ICustomPipeConnection();}
class PipeConnectionAPI {static ICustomPipeConnection getCustomConnection(Block b){return null;}}
class ApiRuntime {void connectionsChanged(PipeConnectionChange c){}void tick(){}}
class PipeResourceRuntime {static void tick(Pipe p){}}
class TilePipeHolder extends BlockEntity {
 static final Direction[] CACHED_DIRECTIONS=Direction.values();
 Level level;BlockPos worldPosition;Pipe pipe=Pipe.EMPTY;Map<Direction,PipePluggable> plugs=new EnumMap<>(Direction.class);int packets,redraws,events;
 TilePipeHolder(Level l,BlockPos p){level=l;worldPosition=p;l.put(p,this);}
 Level getPipeWorld(){return level;}BlockPos getPipePos(){return worldPosition;}BlockState getBlockState(){return new BlockState();}
 Pipe getPipe(){return pipe;}PipePluggable getPluggable(Direction d){return plugs.getOrDefault(d,PipePluggable.EMPTY);}
 IPipe getNeighbourPipe(Direction d){BlockPos target=worldPosition.relative(d);if(!level.hasChunkAt(target))return Pipe.EMPTY;
  BlockEntity t=level.getBlockEntity(target);return t instanceof TilePipeHolder h&&!h.isRemoved()&&!h.getPluggable(d.getOpposite()).isBlocking()?h.pipe:Pipe.EMPTY;}
 boolean hasEventHandlers(Class<?> type){return true;}
 void fireEvent(PipeEventConnectionChange e){events++;}void scheduleRenderUpdate(){redraws++;}void scheduleNetworkUpdate(PipeMessageReceiver p){packets++;}
 void markPipeTopologyDirty(){if(pipe!=Pipe.EMPTY)pipe.markForUpdate();}
''' + method(holder, 'public void markAdjacentPipesForUpdate(') + '\n' + method(holder, 'private void notifyLoadedNeighbours(') + '''
}
class Pipe implements IPipe {
 static final Pipe EMPTY=new Pipe(null);static final float DEFAULT_CONNECTION_DISTANCE=.25F;static final int CONNECTION_RECHECK_TICKS=40;
 final TilePipeHolder holder;final PipeBehaviour behaviour=new PipeBehaviour();final PipeFlow flow=new PipeFlow();final ApiRuntime apiRuntime=new ApiRuntime();
 final EnumMap<Direction,Float> connected=new EnumMap<>(Direction.class);final EnumMap<Direction,ConnectedType> types=new EnumMap<>(Direction.class);
 static final Direction[] CACHED_DIRECTIONS=Direction.values();
 boolean updateMarked=true,compatible=true,connectionSyncPending=true;int lastNeighbourChunkMask=-1;
 Pipe(TilePipeHolder h){holder=h;if(h!=null)h.pipe=this;}
 public PipeBehaviour getBehaviour(){return behaviour;}public TilePipeHolder getHolder(){return holder;}
 PipeConnectionDecision apiConnectionDecision(Direction d,BlockState s){return PipeConnectionDecision.PASS;}
 boolean canConnectToPipeApiAware(Direction d,IPipe p,BlockState s){return compatible&&((Pipe)p).compatible;}
''' + '\n'.join(method(pipe, sig) for sig in ('public void onTick()', 'private boolean neighbourChunksChanged(', 'private boolean needsConnectionRecheck(', 'private void updateConnections()', 'public void markForUpdate()')) + '''
}
public class TopologyProbe {
 static int checks;static void check(boolean v){checks++;if(!v)throw new AssertionError("case "+checks);}
 public static void main(String[] args){
  for(Direction d:Direction.values()){
   Level l=new Level();BlockPos p=new BlockPos(d==Direction.WEST?0:15,64,d==Direction.NORTH?0:15);BlockPos q=p.relative(d);
   TilePipeHolder a=new TilePipeHolder(l,p), b=new TilePipeHolder(l,q);Pipe pa=new Pipe(a),pb=new Pipe(b);
   pa.onTick();pb.onTick();check(pa.types.get(d)==ConnectedType.PIPE&&pb.types.get(d.getOpposite())==ConnectedType.PIPE);
   // A blocked pipe cannot fall through as a forced machine connection.
   pa.flow.force=true;b.plugs.put(d.getOpposite(),new PipePluggable(true));b.markAdjacentPipesForUpdate();
   pa.onTick();pb.markForUpdate();pb.onTick();check(!pa.types.containsKey(d)&&!pb.types.containsKey(d.getOpposite()));
   b.plugs.clear();b.markAdjacentPipesForUpdate();pb.markForUpdate();pa.onTick();pb.onTick();check(pa.types.get(d)==ConnectedType.PIPE&&pb.types.get(d.getOpposite())==ConnectedType.PIPE);
   pb.compatible=false;b.markAdjacentPipesForUpdate();pa.onTick();check(!pa.types.containsKey(d));pb.compatible=true;
   // A physically present but not yet initialized holder is never an ordinary endpoint.
   b.pipe=Pipe.EMPTY;pa.markForUpdate();pa.onTick();check(!pa.types.containsKey(d));b.pipe=pb;
   pa.flow.force=false;
   // Silent storage/topology change is recovered by the staggered fallback scan.
   l.time=Math.floorMod(-p.hashCode(),40);pa.onTick();check(pa.types.get(d)==ConnectedType.PIPE);
   pa.onTick();pb.onTick();pa.onTick();int packets=a.packets,redraws=a.redraws;
   pa.onTick();check(packets==a.packets&&redraws==a.redraws);
   // Chunk borders change independently of block notifications.
   if(d.y==0){l.unloaded.add(q);l.time++;pa.onTick();check(!pa.types.containsKey(d));l.unloaded.clear();l.time++;pa.onTick();check(pa.types.get(d)==ConnectedType.PIPE);}
   packets=a.packets;redraws=a.redraws;
   pa.markForUpdate();pa.onTick();check(a.packets==packets&&a.redraws==redraws);
   // Normal machine endpoint still works, and its removal disconnects the pipe.
   l.put(q,new Machine());pa.markForUpdate();pa.onTick();check(pa.types.get(d)==ConnectedType.TILE);
   l.tiles.remove(q);pa.markForUpdate();pa.onTick();check(!pa.types.containsKey(d));
   // Client must never perform the server topology scan.
   l.client=true;int lookups=l.lookups;pa.markForUpdate();pa.onTick();check(l.lookups==lookups);
  }
  System.out.println(checks+" two-sided topology, blocked plug, notification, chunk and sync checks");
 }
}'''
        print(java_probe({'TopologyProbe.java': source}, 'TopologyProbe').strip())

    def test_placement_load_and_render_paths(self):
        engine = text('lib/engine/TileEngineBase_BC8.java')
        dynamo = text('energy/tile/TileDynamoMJ.java')
        holder = text('transport/tile/TilePipeHolder.java')
        registry = text('energy/BCEnergyBlocks.java')
        self.assertIn('dynamo.preferDirectionOnPlacement(preferred);', registry)
        self.assertIn('notifyLoadedEngineNeighbours();', method(engine, 'public void onPlacedBy('))
        self.assertIn('notifyLoadedEngineNeighbours();', method(dynamo, 'public void onLoad('))
        self.assertIn('notifyLoadedNeighbours();', method(holder, 'public void onLoad('))
        self.assertIn('markAdjacentPipesForUpdate();', method(holder, 'public void onChunkUnloaded('))
        self.assertIn('if (canStartPistonStroke())', method(engine, 'public void update()'))
        self.assertIn('setPumping(true);', method(engine, 'public void update()'))
        self.assertIn('pipe.getConnectedType(face) == IPipe.ConnectedType.PIPE', text('transport/pipe/behaviour/PipeBehaviourWoodPower.java'))
        transit = method(text('transport/pipe/flow/PipeFlowItems.java'), 'private void onItemReachEnd(')
        self.assertLess(transit.index('!world.hasChunkAt('), transit.index('PipeEventItem.ReachEnd'))
        self.assertIn('scheduleTravellingItem(item);', transit.split('PipeEventItem.ReachEnd',1)[0])

if __name__ == '__main__':
    unittest.main()
