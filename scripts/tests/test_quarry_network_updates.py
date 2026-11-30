#!/usr/bin/env python3
"""Exercise quarry broadcast deduplication and the unchanged legacy wire layout."""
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


HARNESS = r'''import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.*;
import java.util.function.Function;

class BlockPos {
    int x;
    BlockPos(int x) { this.x = x; }
    static final BlockPos ZERO = new BlockPos(0);
    BlockPos immutable() { return new BlockPos(x); }
    public boolean equals(Object other) { return other instanceof BlockPos p && p.x == x; }
    public int hashCode() { return x; }
}
record Vec3(double x, double y, double z) { static final Vec3 ZERO = new Vec3(0,0,0); }
class Box {
    BlockPos min, max;
    BlockPos min() { return min; }
    BlockPos max() { return max; }
    void writeData(FriendlyByteBuf b) {
        b.writeBoolean(min != null && max != null);
        if (min != null && max != null) { b.writeBlockPos(min); b.writeBlockPos(max); }
    }
    void readData(FriendlyByteBuf b) {
        if (b.readBoolean()) { min = b.readBlockPos(); max = b.readBlockPos(); }
        else { min = null; max = null; }
    }
}
class FriendlyByteBuf {
    ByteBuffer b = ByteBuffer.allocate(1024);
    void writeBoolean(boolean v) { b.put((byte)(v ? 1 : 0)); }
    boolean readBoolean() { return b.get() != 0; }
    void writeByte(int v) { b.put((byte)v); }
    byte readByte() { return b.get(); }
    void writeLong(long v) { b.putLong(v); }
    long readLong() { return b.getLong(); }
    void writeBlockPos(BlockPos p) { b.putLong(p.x); }
    BlockPos readBlockPos() { return new BlockPos((int)b.getLong()); }
    int readerIndex() { return b.position(); }
    void skipBytes(int count) { b.position(b.position()+count); }
    byte[] bytes() { return Arrays.copyOf(b.array(), b.position()); }
    FriendlyByteBuf() {}
    FriendlyByteBuf(byte[] data) { b = ByteBuffer.wrap(data); }
}
class MessageUtil {
    static void writeVec3(FriendlyByteBuf b, Vec3 p) { b.b.putDouble(p.x()).putDouble(p.y()).putDouble(p.z()); }
    static Vec3 readVec3(FriendlyByteBuf b) { return new Vec3(b.b.getDouble(),b.b.getDouble(),b.b.getDouble()); }
}
enum BCNetworkSide { CLIENT, SERVER }
class BCPacketContext {}
class ImmutableList { static <T> List<T> of() { return List.of(); } }
class Level { boolean isClientSide; boolean isClientSide() { return isClientSide; } }
class BaseTile {
    void writePayload(int id,FriendlyByteBuf b,BCNetworkSide side) { b.writeByte(77); }
    void readPayload(int id,FriendlyByteBuf b,BCNetworkSide side,BCPacketContext ctx) throws IOException {
        if (b.readByte()!=77) throw new IOException("base payload");
    }
}
public class TileQuarry extends BaseTile {
    static final int NET_RENDER_DATA=1;
    static int decodes, allocations;
    Level level=new Level();
    boolean removed, frameCleanupStarted, paused, redstoneEnabled=true;
    int broadcasts, serverTicks;
    byte[] lastPacket;
    final Box frameBox=new Box(), miningBox=new Box();
    Vec3 drillPos, clientDrillPos, prevClientDrillPos, collisionDrillPos;
    List<Object> collisionBoxes=List.of();
    Runnable work=()->{};
    boolean isRemoved() { return removed; }
    boolean isPhysicsOperationPaused() { return paused || removed || level==null; }
    void clearQuarryCollisionBlocks() {}
    void updateServer() { serverTicks++; if (!redstoneEnabled) return; work.run(); }
    void sendNetworkUpdate(int id) { broadcasts++; lastPacket=packet(); }
    byte[] packet() {
        FriendlyByteBuf b=new FriendlyByteBuf(); writePayload(NET_RENDER_DATA,b,BCNetworkSide.SERVER); return b.bytes();
    }
    byte[] legacyPacket() {
        FriendlyByteBuf b=new FriendlyByteBuf(); super.writePayload(NET_RENDER_DATA,b,BCNetworkSide.SERVER);
        frameBox.writeData(b); miningBox.writeData(b);
        b.writeBoolean(drillPos!=null); if(drillPos!=null)MessageUtil.writeVec3(b,drillPos);
        b.writeBoolean(currentTask!=null);
        if(currentTask!=null) {
            b.writeByte(Arrays.stream(EnumTaskType.values()).filter(t->t.clazz==currentTask.getClass()).findFirst().orElseThrow().ordinal());
            currentTask.toBytes(b); currentTask.toBytes(b);
        }
        return b.bytes();
    }
    void receive(byte[] data) throws IOException {
        FriendlyByteBuf b=new FriendlyByteBuf(data);
        readPayload(NET_RENDER_DATA,b,BCNetworkSide.CLIENT,new BCPacketContext());
        check(b.b.remaining()==0,"entire legacy payload consumed");
    }
    /*FIELDS*/
    /*METHODS*/
    private abstract class Task {
        long power, clientPower, prevClientPower;
        Task() { allocations++; }
        /*BASE_TASK*/
    }
    public class TaskBreakBlock extends Task {
        public BlockPos breakPos=BlockPos.ZERO;
        /*BREAK*/
    }
    public class TaskAddFrame extends Task {
        public BlockPos framePos=BlockPos.ZERO;
        /*ADD*/
    }
    private class TaskMoveDrill extends Task {
        public Vec3 from=Vec3.ZERO, to=Vec3.ZERO;
        /*MOVE*/
    }
    static void check(boolean value,String name) { if(!value)throw new AssertionError(name); }
    void expectPacket(int count,String what) {
        check(broadcasts==count,what+": "+broadcasts);
        check(Arrays.equals(lastPacket,legacyPacket()),"legacy wire bytes preserved");
    }
    public static void main(String[] args) throws Exception {
        var server=new TileQuarry(); var client=new TileQuarry(); client.level.isClientSide=true;
        server.frameBox.min=new BlockPos(1); server.frameBox.max=new BlockPos(10);
        server.miningBox.min=new BlockPos(2); server.miningBox.max=new BlockPos(9);
        server.update(); server.expectPacket(1,"initial sync");
        for(int i=0;i<100;i++)server.update(); server.expectPacket(1,"idle quarry");
        var task=server.new TaskBreakBlock(); task.breakPos=new BlockPos(6); server.currentTask=task;
        server.update(); server.expectPacket(2,"new task");
        for(int i=0;i<200;i++)server.update(); server.expectPacket(2,"unpowered task");
        int a=allocations, d=decodes; client.receive(server.lastPacket);
        check(allocations-a==1&&decodes-d==1,"one decode and allocation for first task");
        var old=client.currentTask; old.clientPower=11; old.prevClientPower=8;
        task.power=25;
        // A per-player chunk/GUI snapshot must not consume the next broadcast.
        check(Arrays.equals(server.packet(),server.legacyPacket()),"snapshot layout");
        server.update(); server.expectPacket(3,"progress");
        a=allocations;d=decodes;client.receive(server.lastPacket);
        check(allocations-a==1&&decodes-d==1,"one decode for repeated task");
        check(client.currentTask==old&&old.power==25&&old.clientPower==11&&old.prevClientPower==8,"interpolation retained");
        var equal=server.new TaskBreakBlock(); equal.breakPos=new BlockPos(6); equal.power=25;server.currentTask=equal;
        server.update();server.expectPacket(3,"semantically identical task");
        equal.breakPos.x=7;server.update();server.expectPacket(4,"mutable target invalidated");
        client.receive(server.lastPacket);check(client.currentTask!=old,"different target replaces task");
        var move=server.new TaskMoveDrill(); move.from=new Vec3(1,2,3);move.to=new Vec3(4,5,6);server.currentTask=move;
        server.drillPos=move.from;server.update();server.expectPacket(5,"moving task");
        client.receive(server.lastPacket);check(client.currentTask instanceof TileQuarry.TaskMoveDrill,"move packet");
        server.drillPos=new Vec3(2,3,4);server.update();server.expectPacket(6,"drill movement");
        move.to=new Vec3(7,8,9);server.update();server.expectPacket(7,"move destination");
        var add=server.new TaskAddFrame();add.framePos=new BlockPos(8);server.currentTask=add;server.drillPos=null;
        server.update();server.expectPacket(8,"frame task");client.receive(server.lastPacket);
        check(client.currentTask instanceof TileQuarry.TaskAddFrame&&client.drillPos==null,"frame packet");
        server.redstoneEnabled=false;server.currentTask=null;
        server.update();server.expectPacket(9,"clear completed task despite early return");
        client.receive(server.lastPacket);check(client.currentTask==null,"client cleared");
        server.frameBox.min.x=0;server.update();server.expectPacket(10,"changed bounds");
        server.frameBox.min=server.frameBox.max=null;server.miningBox.min=server.miningBox.max=null;
        server.update();server.expectPacket(11,"reset geometry");
        for(int i=0;i<200;i++)server.update();server.expectPacket(11,"no repeated clear");
        client.update();check(client.broadcasts==0&&client.serverTicks==0,"client does not broadcast");
        server.removed=true;server.currentTask=task;server.update();check(server.broadcasts==11,"removed quarry");
    }
}
'''


class QuarryNetworkUpdatesTest(unittest.TestCase):
    def test_render_comparison_import(self):
        # The Java harness imports java.util.*; check the real class separately
        # so the fixture cannot hide a missing import in production.
        for target in target_ids():
            with self.subTest(target=target):
                source = read_materialized_java(target, 'src/main/java/buildcraft/builders/tile/TileQuarry.java')
                if 'Objects.equals(' in source:
                    self.assertRegex(source, r'(?m)^import java\.util\.(?:Objects|\*);$')

    def test_selected_production_methods(self):
        if not shutil.which('javac') or not shutil.which('java'):
            self.skipTest('JDK required')
        variants = {}
        for target in target_ids():
            source = read_materialized_java(target, 'src/main/java/buildcraft/builders/tile/TileQuarry.java')
            self.assertNotIn('sendUpdate = true;', source, target)
            self.assertEqual(source.count('sendNetworkUpdate(NET_RENDER_DATA);'), 1, target)
            self.assertIn('updateServer();\n        sendRenderUpdateIfChanged();', source, target)
            fields = source[source.index('    public Task currentTask = null;'):source.index('    /** Battery energy withdrawn')]
            methods = '\n'.join(member(source, sig) for sig in (
                'public void update()', 'private void sendRenderUpdateIfChanged()',
                'private static BlockPos immutableRenderPos(', 'public void writePayload(', 'public void readPayload(',
                'private static byte taskTypeId(', 'private enum EnumTaskType {'))
            methods += '\nprivate static final EnumTaskType[] TASK_TYPES = EnumTaskType.values();'
            base = member(source, 'private abstract class Task {')
            base_task = '\n'.join(member(base, sig) for sig in ('void toBytes(', 'void fromBytes(', 'void clientTick()'))
            base_task = base_task.replace('power = buffer.readLong();', 'decodes++; power = buffer.readLong();')
            replacements = {'/*FIELDS*/':fields, '/*METHODS*/':methods,'/*BASE_TASK*/':base_task}
            for marker, task in (('/*BREAK*/','public class TaskBreakBlock'), ('/*ADD*/','public class TaskAddFrame'), ('/*MOVE*/','private class TaskMoveDrill')):
                code=member(source,task)
                replacements[marker]='\n'.join(member(code,sig) for sig in ('void toBytes(', 'void fromBytes(', 'public boolean equals('))
            java = HARNESS
            for marker, value in replacements.items():
                java=java.replace(marker,value)
            variants.setdefault(java,[]).append(target)
        for java,targets in variants.items():
            with self.subTest(targets=targets),tempfile.TemporaryDirectory() as tmp:
                path=Path(tmp)/'TileQuarry.java';path.write_text(java,encoding='utf-8')
                for command in (['javac','--release','17',str(path)],['java','-cp',tmp,'TileQuarry']):
                    result=subprocess.run(command,capture_output=True,text=True,timeout=30)
                    self.assertEqual(result.returncode,0,result.stdout+result.stderr)
        print(f'Validated {len(variants)} source variants across {len(target_ids())} targets')


if __name__ == '__main__':
    unittest.main()
