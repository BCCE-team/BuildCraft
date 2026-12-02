#!/usr/bin/env python3
"""Exercise the shared server-side implementations with small API-contract doubles.

The Java algorithms under test are the materialized production sources. These
fixtures are not a Minecraft/Gradle integration test.
"""
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
import unittest

from scripts.tests.shared_source_fixture import read_materialized_java
from source_config import load_properties, target_ids
from java_fixture_support import extract_java_member, run_java_probe

PRODUCTION = (
    'buildcraft/builders/snapshot/SnapshotFileOperations.java',
    'buildcraft/builders/item/SingleSchematicInventory.java',
    'buildcraft/robotics/internal/api2/RobotResourceAcquisition.java',
    *('buildcraft/api/v2/robot/' + name + '.java' for name in (
        'RobotResource', 'RobotResourceLease', 'RobotResourceAcquirer', 'RobotResourceType',
        'RobotEventDecision', 'RobotEventListener')),
)
STUBS = {
    'javax/annotation/Nullable.java': 'package javax.annotation; public @interface Nullable {}',
    'net/minecraft/core/BlockPos.java': 'package net.minecraft.core; public record BlockPos(int x,int y,int z) {}',
    'net/minecraft/core/component/DataComponents.java': 'package net.minecraft.core.component; public class DataComponents {public static final Object MAX_STACK_SIZE=new Object();}',
    'net/minecraft/resources/ResourceLocation.java': 'package net.minecraft.resources; public record ResourceLocation(String id) {public String toString(){return id;}}',
    'net/minecraft/world/level/Level.java': 'package net.minecraft.world.level; public class Level {}',
    'net/minecraft/world/InteractionResult.java': 'package net.minecraft.world; public enum InteractionResult { SUCCESS }',
    'net/minecraft/util/Prediction.java': 'package net.minecraft.util; public enum Prediction { SERVER_ONLY }',
    'net/minecraft/nbt/CompoundTag.java': '''package net.minecraft.nbt;
import java.util.*;
public class CompoundTag {
    public final Map<String,CompoundTag> tags=new HashMap<>();
    public void put(String key,CompoundTag value){tags.put(key,value);}
    public CompoundTag copy(){var result=new CompoundTag();result.tags.putAll(tags);return result;}
}''',
    'net/minecraft/world/item/ItemStack.java': '''package net.minecraft.world.item;
import net.minecraft.nbt.CompoundTag;
public class ItemStack {
    public final String item; public CompoundTag tag=new CompoundTag(); public int damage;
    private int count,max=64;
    public ItemStack(String item,int count){this.item=item;this.count=count;}
    public int getCount(){return count;} public int getMaxStackSize(){return max;}
    public void setCount(int v){count=v;} public void shrink(int n){count-=n;}
    public void setDamageValue(int v){damage=v;} public void set(Object key,int value){max=value;}
    public boolean isEmpty(){return count<=0;}
    public ItemStack copy(){var s=new ItemStack(item,count);s.tag=tag.copy();s.damage=damage;s.max=max;return s;}
}''',
    'net/minecraft/world/entity/player/Player.java': '''package net.minecraft.world.entity.player;
import java.util.*;import net.minecraft.world.item.ItemStack;import net.minecraft.util.Prediction;
public class Player {
    public boolean creative; public final Inventory inventory=new Inventory();
    public final List<ItemStack> dropped=new ArrayList<>();
    public boolean isCreative(){return creative;}
    public Inventory getInventory(){return inventory;}
    public void drop(ItemStack stack,boolean random){dropped.add(stack.copy());}
    public void drop(ItemStack stack,boolean random,Prediction prediction){drop(stack,random);}
    public static final class Inventory {
        public boolean accept=true; public final List<ItemStack> added=new ArrayList<>();
        public boolean add(ItemStack stack){if(accept)added.add(stack.copy());return accept;}
    }
}''',
    'buildcraft/lib/inventory/InventoryWrapper.java': '''package buildcraft.lib.inventory;
import java.util.function.Predicate;import net.minecraft.world.item.ItemStack;
public class InventoryWrapper {
    public int available,refundLimit=64,extracted,refunded;
    public InventoryWrapper(int available){this.available=available;}
    public ItemStack extract(Predicate<ItemStack> filter,int min,int max,boolean simulate){
        var result=new ItemStack("material",Math.min(max,available));
        if(result.getCount()<min||!filter.test(result))return new ItemStack("",0);
        if(!simulate){available-=result.getCount();extracted+=result.getCount();}return result;
    }
    public ItemStack insert(ItemStack stack,boolean all,boolean simulate){
        int accepted=Math.min(stack.getCount(),refundLimit);if(!simulate){available+=accepted;refunded+=accepted;}
        var left=stack.copy();left.shrink(accepted);return left;
    }
}''',
    'buildcraft/lib/misc/StackUtil.java': '''package buildcraft.lib.misc;import net.minecraft.world.item.ItemStack;
public class StackUtil {public static boolean canMerge(ItemStack a,ItemStack b){return a.item.equals(b.item);}}''',
    'buildcraft/lib/misc/NBTUtilBC.java': '''package buildcraft.lib.misc;import net.minecraft.world.item.ItemStack;import net.minecraft.nbt.CompoundTag;
public class NBTUtilBC {public static CompoundTag getItemData(ItemStack stack){return stack.tag;}}''',
    'buildcraft/lib/misc/ItemStackUtil.java': '''package buildcraft.lib.misc;import net.minecraft.world.item.ItemStack;import net.minecraft.nbt.CompoundTag;
public class ItemStackUtil {public static CompoundTag getCustomData(ItemStack stack){return stack.tag.copy();}
public static void setCustomData(ItemStack stack,CompoundTag tag){stack.tag=tag;}}''',
    'buildcraft/builders/item/ItemSchematicSingle.java': '''package buildcraft.builders.item;
public class ItemSchematicSingle {public static final int DAMAGE_USED=1;public static final String NBT_KEY="schematic";}''',
    'buildcraft/builders/internal/schematic/legacy/ISchematicBlock.java': '''package buildcraft.builders.internal.schematic.legacy;
import java.util.List;import net.minecraft.world.item.ItemStack;import net.minecraft.world.level.Level;import net.minecraft.core.BlockPos;
public interface ISchematicBlock {
    List<ItemStack> computeMissingDeferredRequiredItems(Level world,BlockPos pos);
    ItemStack insertDeferredItem(Level world,BlockPos pos,ItemStack stack,boolean simulate);
}''',
    'buildcraft/builders/snapshot/SchematicBlockManager.java': '''package buildcraft.builders.snapshot;
import buildcraft.builders.internal.schematic.legacy.ISchematicBlock;import net.minecraft.nbt.CompoundTag;
public class SchematicBlockManager {public static CompoundTag writeToNBT(ISchematicBlock value){return new CompoundTag();}}''',
    'buildcraft/builders/snapshot/Snapshot.java': '''package buildcraft.builders.snapshot;
import java.nio.charset.StandardCharsets;
public class Snapshot {
    public Key key;public final String content;
    public Snapshot(String content){this.content=content;computeKey();}
    public Snapshot copy(){return new Snapshot(content);}
    public void computeKey(){key=new Key(content.getBytes(StandardCharsets.UTF_8),null);}
    public static byte[] writeToNBT(Snapshot s){return s.content.getBytes(StandardCharsets.UTF_8);}
    public static Snapshot readFromNBT(byte[] data){if(data.length==0)throw new IllegalArgumentException("corrupt");return new Snapshot(new String(data,StandardCharsets.UTF_8));}
    public static class Key {
        public final byte[] hash;public final Header header;
        public Key(byte[] hash,Header header){this.hash=hash;this.header=header;}
        public Key(Key key,Header header){this(key.hash,header);}
        public String toString(){return java.util.HexFormat.of().formatHex(hash);}
    }
    public static class Header {public final Key key;public final String name;public Header(Key key,String name){this.key=key;this.name=name;}}
}''',
    'buildcraft/lib/nbt/NbtSquisher.java': '''package buildcraft.lib.nbt;import java.io.*;
public class NbtSquisher {
    public static boolean fail;
    public static void squishVanilla(byte[] data,OutputStream out)throws IOException{
        try(out){out.write(data);if(fail)throw new IOException("failed write");}
    }
    public static byte[] expand(InputStream in)throws IOException{return in.readAllBytes();}
}''',
    'buildcraft/api/v2/library/LibraryService.java': '''package buildcraft.api.v2.library;import java.util.Optional;
public interface LibraryService {Optional<Object> formatForFilename(String filename);Optional<Object> decode(String filename,byte[] data);}''',
    'buildcraft/builders/internal/schematic/api2/LibraryServiceImpl.java': '''package buildcraft.builders.internal.schematic.api2;
import buildcraft.builders.snapshot.Snapshot;
public class LibraryServiceImpl {public static final int MAX_FORMAT_BYTES=64;
public static Snapshot normalizedSnapshot(String filename,Object decoded){return new Snapshot((String)decoded);}}''',
    'buildcraft/api/v2/BuildCraftServices.java': 'package buildcraft.api.v2;public class BuildCraftServices {public static final Object LIBRARY=new Object();}',
    'buildcraft/api/v2/BuildCraftRegistries.java': 'package buildcraft.api.v2;public class BuildCraftRegistries {public static final Object ROBOT_EVENT_LISTENERS=new Object();}',
    'buildcraft/api/v2/BuildCraftApi.java': '''package buildcraft.api.v2;
import java.util.*;import buildcraft.api.v2.library.LibraryService;import buildcraft.api.v2.robot.RobotEventListener;
public class BuildCraftApi {
    public static LibraryService library;
    public static final List<Entry> listeners=new ArrayList<>();
    public static Runtime runtime(){return new Runtime();}
    public static class Runtime{public Optional<LibraryService> service(Object key){return Optional.ofNullable(library);}}
    public record Entry(String id,RobotEventListener value){}
    public record Registry(List<Entry> entries){}
    public static Registry registry(Object key){return new Registry(listeners);}
}''',
    'buildcraft/lib/internal/debug/BCLog.java': '''package buildcraft.lib.internal.debug;
public class BCLog {public static final Logger logger=new Logger();public static class Logger {
public int warnings;public void warn(String text){warnings++;}public void warn(String text,Throwable error){warnings++;}}}''',
    'buildcraft/api/v2/persistence/OpaqueData.java': 'package buildcraft.api.v2.persistence;public class OpaqueData {}',
    'buildcraft/api/v2/persistence/PersistentType.java': '''package buildcraft.api.v2.persistence;
import net.minecraft.resources.ResourceLocation;public record PersistentType<T,P>(ResourceLocation id) {}''',
    'buildcraft/api/v2/robot/RobotEventContext.java': 'package buildcraft.api.v2.robot; public class RobotEventContext {}',
    'buildcraft/builders/snapshot/SnapshotFileProbe.java': '''package buildcraft.builders.snapshot;
import java.io.*;import java.nio.file.*;import java.util.*;
import buildcraft.api.v2.BuildCraftApi;import buildcraft.api.v2.library.LibraryService;import buildcraft.lib.nbt.NbtSquisher;
public class SnapshotFileProbe {
    static void check(boolean value,String label){if(!value)throw new AssertionError(label);}
    public static void main(String[] args)throws Exception{
        check(SnapshotFileOperations.sanitizeFileName(null).equals("blueprint"),"default filename");
        check(SnapshotFileOperations.sanitizeFileName(" CON. ").equals("_CON"),"reserved Windows filename");
        check(SnapshotFileOperations.sanitizeFileName("a/b:c").equals("a_b_c"),"path separators");
        check(SnapshotFileOperations.sanitizeFileName("x".repeat(100)).length()==80,"name limit");
        var a=new Snapshot("first");var name=new Snapshot.Header(a.key,"Named");a.key=new Snapshot.Key(a.key,name);
        var copy=SnapshotFileOperations.validatedCopy(a);
        check(copy!=a&&copy.key.header==name,"copy keeps original header");
        a.key=new Snapshot.Key(a.key,new Snapshot.Header(new Snapshot("wrong").key,"Wrong"));
        check(SnapshotFileOperations.validatedCopy(a)==null,"wrong content key rejected");
        a.key=new Snapshot("foreign").key;
        check(SnapshotFileOperations.validatedCopy(a)==null,"original headerless key rejected");
        a.key=new Snapshot.Key(new byte[0],null);
        check(SnapshotFileOperations.validatedCopy(a)==null,"empty key rejected");
        a.key=new Snapshot.Key(new Snapshot("foreign").key,name);
        check(SnapshotFileOperations.validatedCopy(a)==null,"foreign outer key with genuine header rejected");
        Path directory=Files.createTempDirectory("snapshot-probe");
        try{
            File sub=directory.resolve("library").toFile();SnapshotFileOperations.ensureDirectory(sub);
            File file=new File(sub,"sample.bcnbt");SnapshotFileOperations.writeSnapshotFile(file,copy);
            check(SnapshotFileOperations.readSnapshotFile(file).content.equals("first"),"native round trip");
            NbtSquisher.fail=true;
            try{SnapshotFileOperations.writeSnapshotFile(file,new Snapshot("broken"));throw new AssertionError("expected failure");}
            catch(IllegalStateException expected){check(SnapshotFileOperations.readSnapshotFile(file).content.equals("first"),"failed write preserves old file");}
            finally{NbtSquisher.fail=false;}
            check(sub.list().length==1,"temporary file cleaned up");
            SnapshotFileOperations.writeSnapshotFile(file,new Snapshot("second"));
            check(SnapshotFileOperations.readSnapshotFile(file).content.equals("second"),"atomic replacement");
            File custom=new File(sub,"custom.test");Files.writeString(custom.toPath(),"custom content");
            check(SnapshotFileOperations.readSnapshotFile(custom)==null,"unregistered format rejected");
            BuildCraftApi.library=new LibraryService(){
                public Optional<Object> formatForFilename(String filename){return filename.endsWith(".test")?Optional.of(filename):Optional.empty();}
                public Optional<Object> decode(String filename,byte[] data){return Optional.of(new String(data));}
            };
            check(SnapshotFileOperations.snapshotFiles(sub).length==2,"native plus registered format");
            check(SnapshotFileOperations.readSnapshotFile(custom).content.equals("custom content"),"custom decode");
            Files.writeString(custom.toPath(),"x".repeat(65));check(SnapshotFileOperations.readSnapshotFile(custom)==null,"custom size limit");
            Files.write(file.toPath(),new byte[0]);check(SnapshotFileOperations.readSnapshotFile(file)==null,"bad native data rejected");
        }finally{try(var files=Files.walk(directory)){for(var p:files.sorted(Comparator.reverseOrder()).toList())Files.delete(p);}}
    }
}''',
    'buildcraft/builders/item/SingleSchematicProbe.java': '''package buildcraft.builders.item;
import java.util.*;import net.minecraft.world.item.ItemStack;import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;import net.minecraft.core.BlockPos;import buildcraft.builders.internal.schematic.legacy.ISchematicBlock;
import buildcraft.lib.inventory.InventoryWrapper;
public class SingleSchematicProbe {
    static void check(boolean value,String label){if(!value)throw new AssertionError(label);}
    static class Schematic implements ISchematicBlock {
        int needed,capacity,commitLimit,inserted,simulations;
        Schematic(int needed,int capacity,int commitLimit){this.needed=needed;this.capacity=capacity;this.commitLimit=commitLimit;}
        public List<ItemStack> computeMissingDeferredRequiredItems(Level w,BlockPos p){return List.of(new ItemStack("material",needed));}
        public ItemStack insertDeferredItem(Level w,BlockPos p,ItemStack stack,boolean simulate){
            int accepted=Math.min(stack.getCount(),Math.max(0,capacity-inserted));
            if(simulate)simulations++;else{accepted=Math.min(accepted,commitLimit);inserted+=accepted;}
            var rest=stack.copy();rest.shrink(accepted);return rest;
        }
    }
    static void restore(Schematic s,InventoryWrapper inventory,Player player){
        SingleSchematicInventory.fillDeferredInventory(s,new Level(),new BlockPos(0,0,0),inventory,PLAYER_OR_CREATIVE);
    }
    public static void main(String[] args){
        var player=new Player();var inv=new InventoryWrapper(20);var s=new Schematic(10,6,6);
        restore(s,inv,player);check(s.inserted==6&&inv.available==14,"capacity and conservation");
        s=new Schematic(5,5,0);inv=new InventoryWrapper(5);inv.refundLimit=2;restore(s,inv,player);
        check(s.inserted==0&&inv.refunded==2,"failed real insertion refunds as before");
        check(player.dropped.stream().mapToInt(ItemStack::getCount).sum()==EXPECTED_OVERFLOW_DROP,"preserve target-specific remainder behavior");
        player=new Player();player.creative=true;s=new Schematic(8,8,8);inv=new InventoryWrapper(0);restore(s,inv,player);
        check(s.inserted==8&&inv.extracted==0,"creative inventory restore does not extract");
        var blank=new ItemStack("schematic",4);player.inventory.accept=false;
        SingleSchematicInventory.recordSingleSchematic(blank,player,s);
        check(blank.getCount()==3&&!blank.tag.tags.containsKey("schematic"),"remaining blanks unchanged");
        var recorded=player.dropped.get(0);check(recorded.getCount()==1&&recorded.damage==1&&recorded.tag.tags.containsKey("schematic"),"recorded single item dropped when full");
        check(recorded.getMaxStackSize()==EXPECTED_STACK_LIMIT,"target stack limit unchanged");
        var single=new ItemStack("schematic",1);SingleSchematicInventory.recordSingleSchematic(single,player,s);
        check(single.damage==1&&single.tag.tags.containsKey("schematic")&&player.dropped.size()==1,"single item recorded in place");
    }
}''',
    'buildcraft/robotics/internal/api2/RobotAcquisitionProbe.java': '''package buildcraft.robotics.internal.api2;
import java.util.*;import net.minecraft.world.level.Level;import net.minecraft.resources.ResourceLocation;
import buildcraft.api.v2.*;import buildcraft.api.v2.robot.*;import buildcraft.api.v2.persistence.*;import buildcraft.lib.internal.debug.BCLog;
public class RobotAcquisitionProbe {
    static void check(boolean value,String label){if(!value)throw new AssertionError(label);}
    record Resource(ResourceLocation typeId) implements RobotResource {}
    static class Lease implements RobotResourceLease {
        final long robot,amount;final RobotResource resource;boolean active=true;int closes;
        Lease(long robot,long amount,RobotResource resource){this.robot=robot;this.amount=amount;this.resource=resource;}
        public long robotId(){return robot;}public long amount(){return amount;}public RobotResource resource(){return resource;}
        public boolean active(){return active;}public void close(){active=false;closes++;}
    }
    public static void main(String[] args){
        var id=new ResourceLocation("resource");var r=new Resource(id);var level=new Level();
        var persistence=new PersistentType<Resource,OpaqueData>(id);var lease=new Lease(9,2,r);
        int[] requests={0};var type=new RobotResourceType<>(id,Resource.class,persistence,(w,robot,resource,amount)->{requests[0]++;return Optional.of(lease);});
        check(RobotResourceAcquisition.acquireRegistered(type,level,9,r,0).isEmpty()&&requests[0]==0,"reject invalid quantity before acquisition");
        check(RobotResourceAcquisition.acquireRegistered(type,level,9,r,3).orElseThrow()==lease&&lease.closes==0,"valid lease retained");
        check(RobotResourceAcquisition.acquireRegistered(type,level,10,r,3).isEmpty()&&lease.closes==1,"wrong owner closed");
        var excessive=new Lease(9,4,r);var tooMuch=new RobotResourceType<>(id,Resource.class,persistence,(w,robot,resource,amount)->Optional.of(excessive));
        check(RobotResourceAcquisition.acquireRegistered(tooMuch,level,9,r,3).isEmpty()&&excessive.closes==1,"oversized lease closed");
        var bad=new RobotResourceType<>(id,Resource.class,persistence,(w,robot,resource,amount)->{throw new IllegalStateException("addon");});
        check(RobotResourceAcquisition.acquireRegistered(bad,level,9,r,3).isEmpty(),"broken addon isolated");
        var order=new ArrayList<String>();
        BuildCraftApi.listeners.add(new BuildCraftApi.Entry("z",c->{order.add("z");return RobotEventDecision.ALLOW;}));
        BuildCraftApi.listeners.add(new BuildCraftApi.Entry("d",c->{order.add("d");return RobotEventDecision.DENY;}));
        BuildCraftApi.listeners.add(new BuildCraftApi.Entry("b",c->{order.add("b");throw new IllegalStateException("listener");}));
        BuildCraftApi.listeners.add(new BuildCraftApi.Entry("a",c->{order.add("a");return RobotEventDecision.ALLOW;}));
        check(RobotResourceAcquisition.evaluateEvent(new RobotEventContext())==RobotEventDecision.DENY,"deny is terminal");
        check(order.equals(List.of("a","b","d")),"sorted listener order and exception isolation");
        check(BCLog.logger.warnings==2,"original error logging paths");
    }
}''',
}

class SharedSchematicAndRobotOperations(unittest.TestCase):
    @unittest.skipUnless(shutil.which('javac') and shutil.which('java'), 'JDK required')
    def test_legacy_fabric_written_single_schematic_stack_limit(self):
        target = '1.20.1-fabric'
        schematic = read_materialized_java(target, 'src/main/java/buildcraft/builders/item/ItemSchematicSingle.java')
        mixin = read_materialized_java(target, 'src/main/java/buildcraft/fabric/mixin/LegacyItemStackLimitMixin.java')
        probe = r'''import java.util.*;
@interface Nonnull {}
class Tag { static final int TAG_COMPOUND = 10; }
class CompoundTag {
    final Map<String,Integer> tags = new HashMap<>();
    boolean contains(String key, int type) { return Objects.equals(tags.get(key), type); }
    void remove(String key) { tags.remove(key); }
    boolean isEmpty() { return tags.isEmpty(); }
}
class Item {}
class ItemSnapshot extends Item { int getMaxStackSize(ItemStack stack) { return stack.damage == 0 ? 16 : 1; } }
class ItemMapLocation extends Item { int getMaxStackSize(ItemStack stack) { return stack.damage == 0 ? 16 : 1; } }
class ItemRedstoneBoard extends Item { int getMaxStackSize(ItemStack stack) { return 1; } }
class ItemSchematicSingle extends Item {
    /* CONSTANTS */
    /* SCHEMATIC_METHODS */
}
class CallbackInfoReturnable<T> {
    T value;
    CallbackInfoReturnable(T value) { this.value = value; }
    T getReturnValue() { return value; }
    void setReturnValue(T value) { this.value = value; }
}
// After Mixin weaving, the injected method executes on the ItemStack itself.
class ItemStack {
    final Item item;
    int damage;
    CompoundTag tag;
    ItemStack(Item item) { this.item = item; }
    Item getItem() { return item; }
    int getDamageValue() { return damage; }
    void setDamageValue(int damage) { this.damage = damage; }
    CompoundTag getTag() { return tag; }
    void setTag(CompoundTag tag) { this.tag = tag; }
    /* MIXIN_METHOD */
    int effectiveLimit(int vanilla) {
        var callback = new CallbackInfoReturnable<Integer>(vanilla);
        bcce$limitWrittenItems(callback);
        return callback.getReturnValue();
    }
}
public class LegacySchematicStackLimitProbe {
    static int assertions;
    static void check(boolean ok, String label) {
        assertions++;
        if (!ok) throw new AssertionError(label);
    }
    public static void main(String[] args) {
        var stack = new ItemStack(new ItemSchematicSingle());
        check(stack.effectiveLimit(16) == 16, "blank item");
        check(stack.effectiveLimit(8) == 8, "do not raise a lower limit");
        stack.damage = ItemSchematicSingle.DAMAGE_USED;
        check(stack.effectiveLimit(16) == 1, "legacy damage-only schematic");
        stack.damage = ItemSchematicSingle.DAMAGE_CLEAN;
        stack.tag = new CompoundTag();
        stack.tag.tags.put(ItemSchematicSingle.NBT_KEY, Tag.TAG_COMPOUND);
        check(stack.effectiveLimit(16) == 1, "payload-only schematic");
        stack.tag.tags.put("unrelated", 1);
        ItemSchematicSingle.clear(stack);
        check(stack.effectiveLimit(16) == 16 && stack.tag.tags.containsKey("unrelated"), "clear restores capacity and preserves other NBT");
        stack.tag.tags.put(ItemSchematicSingle.NBT_KEY, 1);
        check(stack.effectiveLimit(16) == 16, "wrong payload type is not a recorded schematic");
        stack.tag.tags.clear();
        stack.tag.tags.put(ItemSchematicSingle.NBT_KEY, Tag.TAG_COMPOUND);
        stack.damage = ItemSchematicSingle.DAMAGE_USED;
        ItemSchematicSingle.clear(stack);
        check(stack.tag == null && stack.effectiveLimit(16) == 16, "clear removes empty tag and resets damage");
        for (Item item : List.of(new ItemSnapshot(), new ItemMapLocation())) {
            var other = new ItemStack(item);
            check(other.effectiveLimit(16) == 16, "other blank item");
            other.damage = 1;
            check(other.effectiveLimit(16) == 1, "other recorded item");
        }
        check(new ItemStack(new ItemRedstoneBoard()).effectiveLimit(16) == 1, "board limit unchanged");
        check(new ItemStack(new Item()).effectiveLimit(64) == 64, "unrelated item unchanged");
        System.out.println("Legacy Fabric schematic stack limit: " + assertions + " assertions PASS");
    }
}
'''
        constants = '\n'.join(re.findall(r'public static final (?:int|String) (?:DAMAGE_CLEAN|DAMAGE_USED|NBT_KEY)\s*=\s*[^;]+;', schematic))
        self.assertEqual(3, constants.count(';'))
        methods = '\n'.join(extract_java_member(schematic, signature) for signature in (
            'public static boolean isUsed(', 'private static boolean hasSchematicData(', 'public static void clear('))
        probe = probe.replace('/* CONSTANTS */', constants).replace('/* SCHEMATIC_METHODS */', methods)
        probe = probe.replace('/* MIXIN_METHOD */', extract_java_member(mixin, 'private void bcce$limitWrittenItems('))
        self.assertIn('13 assertions PASS', run_java_probe({'LegacySchematicStackLimitProbe.java': probe}, 'LegacySchematicStackLimitProbe'))

    @unittest.skipUnless(shutil.which('javac') and shutil.which('java'), 'JDK required')
    def test_snapshot_schematic_and_robot_operations(self):
        for target in target_ids(load_properties()):
            with self.subTest(target=target), tempfile.TemporaryDirectory(prefix='bc-shared-server-') as tmp:
                root=Path(tmp); sources=dict(STUBS)
                legacy=target.startswith(('1.19','1.20'))
                probe='buildcraft/builders/item/SingleSchematicProbe.java'
                sources[probe]=sources[probe].replace('PLAYER_OR_CREATIVE','player.isCreative()' if legacy else 'player').replace('EXPECTED_OVERFLOW_DROP','0' if legacy else '3').replace('EXPECTED_STACK_LIMIT','64' if legacy else '1')
                sources.update({path:read_materialized_java(target,'src/main/java/'+path) for path in PRODUCTION})
                # Compile the actual call-site expression as well as the helper.
                # This catches stale method references after moving private methods.
                store = 'buildcraft/builders/snapshot/GlobalSavedDataSnapshots.java'
                source = read_materialized_java(target, 'src/main/java/'+store)
                sort = re.search(r'result\.sort\(Comparator[\s\S]*?\);', source)
                self.assertIsNotNone(sort)
                sources[store] = ("package buildcraft.builders.snapshot; import java.util.*; "
                                  "public class GlobalSavedDataSnapshots { public static void main(String[] args) { "
                                  "var first=new Snapshot.Key(new byte[]{1},new Snapshot.Header(null,\"alpha\")); "
                                  "var second=new Snapshot.Key(new byte[]{2},new Snapshot.Header(null,\"ALPHA\")); "
                                  "var blank=new Snapshot.Key(new byte[]{3},new Snapshot.Header(null,\" \")); "
                                  "var last=new Snapshot.Key(new byte[]{4},new Snapshot.Header(null,\"Zulu\")); "
                                  "List<Snapshot.Key> result=new ArrayList<>(List.of(last,second,first,blank)); "
                                  +sort.group(0)+
                                  "if(!result.equals(List.of(blank,first,second,last))) "
                                  "throw new AssertionError(\"snapshot name sort and hash tie-break changed\"); }}")
                # 26.X renames ResourceLocation to Identifier. Follow the actual API type.
                if 'net.minecraft.resources.Identifier' in sources['buildcraft/api/v2/robot/RobotResource.java']:
                    sources['net/minecraft/resources/Identifier.java']=sources.pop('net/minecraft/resources/ResourceLocation.java').replace('ResourceLocation','Identifier')
                    for relative in ('buildcraft/api/v2/persistence/PersistentType.java','buildcraft/robotics/internal/api2/RobotAcquisitionProbe.java'):
                        sources[relative]=sources[relative].replace('ResourceLocation','Identifier')
                paths=[]
                for relative,source in sources.items():
                    path=root/relative;path.parent.mkdir(parents=True,exist_ok=True)
                    path.write_text(source,encoding='utf-8');paths.append(str(path))
                compiled=subprocess.run(['javac','--release','17','-d',str(root/'classes'),*paths],capture_output=True,text=True,timeout=40)
                self.assertEqual(compiled.returncode,0,compiled.stderr)
                for main in ('buildcraft.builders.snapshot.SnapshotFileProbe','buildcraft.builders.snapshot.GlobalSavedDataSnapshots','buildcraft.builders.item.SingleSchematicProbe','buildcraft.robotics.internal.api2.RobotAcquisitionProbe'):
                    ran=subprocess.run(['java','-cp',str(root/'classes'),main],capture_output=True,text=True,timeout=20)
                    self.assertEqual(ran.returncode,0,ran.stdout+ran.stderr)

if __name__ == '__main__':
    unittest.main()
