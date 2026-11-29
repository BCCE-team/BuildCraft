"""Compile the effective snapshot access helper with Minecraft contract doubles."""
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest
from scripts.tests.shared_source_fixture import read_materialized_java
from source_config import load_properties, target_ids

ACCESS = 'buildcraft/builders/snapshot/SnapshotFetchAccess.java'
STUBS = {
    'buildcraft/builders/snapshot/Snapshot.java': '''package buildcraft.builders.snapshot;
import java.util.UUID;
public class Snapshot {
    public Key key;
    public Snapshot(Key key){this.key=key;}
    public record Dummy(){}
    public static class Key {
        public byte[] hash; public Header header;
        public Key(int h){hash=new byte[]{(byte)h};}
    }
    public static class Header {
        public Key key; public UUID owner;
        public Header(Key k,UUID id){key=k;owner=id;}
    }
}''',
    'buildcraft/builders/snapshot/SnapshotFileOperations.java': '''package buildcraft.builders.snapshot;
public class SnapshotFileOperations {
    static boolean sameContentKey(Snapshot.Key a,Snapshot.Key b){return a!=null&&b!=null&&java.util.Arrays.equals(a.hash,b.hash);}
}''',
    'net/minecraft/world/item/ItemStack.java': '''package net.minecraft.world.item;
import buildcraft.builders.snapshot.Snapshot;
public class ItemStack {
    public Snapshot.Header header; public boolean malformed,empty;
    public ItemStack(Snapshot.Header header){this.header=header;}
    public boolean isEmpty(){return empty;}
}''',
    'buildcraft/builders/item/ItemSnapshot.java': '''package buildcraft.builders.item;
import buildcraft.builders.snapshot.Snapshot;import net.minecraft.world.item.ItemStack;
public class ItemSnapshot {
    public static Snapshot.Header getHeader(ItemStack stack){if(stack.malformed)throw new IllegalArgumentException();return stack.header;}
}''',
    'net/minecraft/world/inventory/Slot.java': '''package net.minecraft.world.inventory;
import net.minecraft.world.item.ItemStack;import net.minecraft.server.level.ServerPlayer;
public class Slot {
    public ItemStack stack;public boolean pickup;
    public Slot(ItemStack s,boolean p){stack=s;pickup=p;}
    public ItemStack getItem(){return stack;}
    public boolean mayPickup(ServerPlayer player){return pickup;}
}''',
    'net/minecraft/world/inventory/AbstractContainerMenu.java': '''package net.minecraft.world.inventory;
import java.util.*;import net.minecraft.world.item.ItemStack;import net.minecraft.server.level.ServerPlayer;
public class AbstractContainerMenu {
    public boolean valid=true;public ItemStack carried;public List<Slot> slots=new ArrayList<>();
    public boolean stillValid(ServerPlayer p){return valid;}
    public ItemStack getCarried(){return carried;}
}''',
    'net/minecraft/server/permissions/Permissions.java': '''package net.minecraft.server.permissions;
public class Permissions {public static final Object COMMANDS_GAMEMASTER=new Object();}''',
    'net/minecraft/server/level/ServerPlayer.java': '''package net.minecraft.server.level;
import java.util.*;import net.minecraft.world.inventory.AbstractContainerMenu;import net.minecraft.world.item.ItemStack;
public class ServerPlayer {
    public final UUID id=UUID.randomUUID();public boolean op;
    public final Inventory inventory=new Inventory();public AbstractContainerMenu containerMenu=new AbstractContainerMenu();
    public UUID getUUID(){return id;}
    public boolean hasPermissions(int level){return op&&level==2;}
    public ServerPlayer permissions(){return this;}
    public boolean hasPermission(Object permission){return op;}
    public Inventory getInventory(){return inventory;}
    public static class Inventory {
        public List<ItemStack> stacks=new ArrayList<>();
        public int getContainerSize(){return stacks.size();}
        public ItemStack getItem(int i){return stacks.get(i);}
    }
}''',
    'buildcraft/builders/snapshot/AccessProbe.java': '''package buildcraft.builders.snapshot;
import java.util.*;import net.minecraft.server.level.ServerPlayer;import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
public class AccessProbe {
    static void check(boolean value,String msg){if(!value)throw new AssertionError(msg);}
    public static void main(String[] args){
        ServerPlayer owner=new ServerPlayer(),other=new ServerPlayer();
        Snapshot.Key hash=new Snapshot.Key(17),different=new Snapshot.Key(18);
        Snapshot snapshot=new Snapshot(hash);
        hash.header=new Snapshot.Header(new Snapshot.Key(17),owner.id);
        check(SnapshotFetchAccess.canFetch(owner,snapshot),"owner allowed");
        check(!SnapshotFetchAccess.canFetch(other,snapshot),"stranger refused");
        other.op=true;check(SnapshotFetchAccess.canFetch(other,snapshot),"operator allowed");other.op=false;
        ItemStack wrong=new ItemStack(new Snapshot.Header(different,other.id));
        other.inventory.stacks.add(wrong);
        check(!SnapshotFetchAccess.canFetch(other,snapshot),"wrong item hash refused");
        ItemStack correct=new ItemStack(new Snapshot.Header(new Snapshot.Key(17),owner.id));
        ItemStack malformed=new ItemStack(null);malformed.malformed=true;
        other.inventory.stacks.add(malformed);other.inventory.stacks.add(correct);
        check(SnapshotFetchAccess.canFetch(other,snapshot),"holder allowed despite malformed adjacent item");
        other.inventory.stacks.clear();other.containerMenu.carried=correct;
        check(SnapshotFetchAccess.canFetch(other,snapshot),"cursor allowed");
        other.containerMenu.valid=false;
        check(!SnapshotFetchAccess.canFetch(other,snapshot),"stale menu refused");
        other.containerMenu.valid=true;other.containerMenu.carried=null;
        other.containerMenu.slots.add(new Slot(correct,false));
        check(!SnapshotFetchAccess.canFetch(other,snapshot),"ghost slot refused");
        other.containerMenu.slots.add(new Slot(correct,true));
        check(SnapshotFetchAccess.canFetch(other,snapshot),"real menu slot allowed");
        other.containerMenu.slots.clear();
        hash.header=null;
        check(!SnapshotFetchAccess.canFetch(owner,snapshot),"headerless content does not grant owner access");
        other.inventory.stacks.add(correct);
        check(SnapshotFetchAccess.canFetch(other,snapshot),"headerless content accessible to holder");
        other.inventory.stacks.clear();hash.header=new Snapshot.Header(different,other.id);
        check(!SnapshotFetchAccess.canFetch(other,snapshot),"invalid stored header refused");
        check(!SnapshotFetchAccess.canFetch(other,null),"missing snapshot refused");
        check(!SnapshotFetchAccess.canFetch(null,snapshot),"missing sender refused");
    }
}''',
}

class SnapshotAccessTest(unittest.TestCase):
    @unittest.skipUnless(shutil.which('javac') and shutil.which('java'), 'JDK required')
    def test_effective_access_and_protected_entrypoints(self):
        compiled_sources = set()
        for target in target_ids(load_properties()):
            with self.subTest(target=target):
                path = 'src/main/java/buildcraft/builders/'
                request = read_materialized_java(target, path + 'snapshot/MessageSnapshotRequest.java')
                library = read_materialized_java(target, path + 'tile/TileElectronicLibrary.java')
                menu = read_materialized_java(target, path + 'menu/ContainerElectronicLibrary.java')
                self.assertLess(request.index('SnapshotFetchAccess.canFetch'), request.index('new MessageSnapshotResponse(transientSnapshot)'))
                self.assertIn('SnapshotFetchAccess.canFetch(requester, cached)', library)
                self.assertIn('sendNetworkUpdate(NET_UP, requester);', library)
                self.assertNotIn('sendNetworkGuiUpdate(NET_UP);', library)
                self.assertIn('!playerId.equals(selectedBy)', library)
                self.assertIn('SnapshotFileOperations.validatedCopy(snapshot);', library)
                self.assertNotIn('snapshot.computeKey();', library)
                self.assertIn('tile.selectForUpload(ctx.getSender(), selected)', menu)
                source = read_materialized_java(target, 'src/main/java/' + ACCESS)
                if source in compiled_sources:
                    continue
                compiled_sources.add(source)
                with tempfile.TemporaryDirectory(prefix='bcce-snapshot-access-') as tmp:
                    root = Path(tmp)
                    sources = []
                    for relative, content in {**STUBS, ACCESS: source}.items():
                        file = root / relative
                        file.parent.mkdir(parents=True, exist_ok=True)
                        file.write_text(content, encoding='utf-8')
                        sources.append(str(file))
                    result = subprocess.run(['javac', '--release', '17', '-d', str(root/'classes'), *sources], capture_output=True, text=True, timeout=30)
                    self.assertEqual(result.returncode, 0, result.stderr)
                    result = subprocess.run(['java', '-cp', str(root/'classes'), 'buildcraft.builders.snapshot.AccessProbe'], capture_output=True, text=True, timeout=10)
                    self.assertEqual(result.returncode, 0, result.stdout+result.stderr)
