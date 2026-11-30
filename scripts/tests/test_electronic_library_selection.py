#!/usr/bin/env python3
"""Regression checks for per-menu blueprint selection and targeted upload packets."""
import re
import subprocess
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
MENU = ROOT / "source-shared/src/main/java/buildcraft/builders/menu/ContainerElectronicLibrary.java"


def sources(name):
    return sorted(p for directory in ROOT.iterdir()
                  if directory.is_dir() and (directory.name.startswith("source-") or directory.name == "version-src")
                  for p in directory.rglob(name))


def method(source, signature):
    start = source.index(signature)
    end = source.index("{", start) + 1
    depth = 1
    while depth:
        depth += (source[end] == "{") - (source[end] == "}")
        end += 1
    return source[start:end]


class ElectronicLibrarySelectionTest(unittest.TestCase):
    def test_gui_uses_menu_selection_in_both_modes(self):
        guis = sources("GuiElectronicLibrary.java") + sources("GuiElectronicLibraryLegacy.java")
        self.assertGreaterEqual(len(guis), 9)
        for path in guis:
            with self.subTest(path=path):
                code = path.read_text(encoding="utf-8")
                self.assertNotIn("container.tile.selected", code)
                self.assertIn("container.getSelectedBlueprint()", code)
                self.assertIn("container.sendSelectedToServer(key)", code)
                self.assertIn("container.sendSelectedToServer(null)", code)

    def test_packets_keep_request_key_and_owner(self):
        tiles = sources("TileElectronicLibrary.java")
        self.assertGreaterEqual(len(tiles), 5)
        for path in tiles:
            with self.subTest(path=path):
                code = path.read_text(encoding="utf-8")
                self.assertIn("buffer.writeUUID(selectedBy)", code)
                self.assertIn("selectedBy = buffer.readBoolean() ? buffer.readUUID() : null", code)
                self.assertIn("Snapshot.Key requested = new Snapshot.Key(buffer)", code)
                self.assertIn("getClientSnapshot(requested)", code)
                self.assertIn("requested.writeToByteBuf(localBuffer)", code)
                self.assertNotIn("selected.writeToByteBuf(localBuffer)", code)
                self.assertIn("!playerId.equals(selectedBy) || selected == null || !selected.equals(key)", code)

    def test_actual_selection_methods_with_two_players(self):
        menu = MENU.read_text(encoding="utf-8")
        fields = menu[menu.index("    private Snapshot.Key selectedBlueprint;"):
                      menu.index("    public Snapshot.Key getSelectedBlueprint()")]
        getter = method(menu, "public Snapshot.Key getSelectedBlueprint()")
        setter = method(menu, "public void sendSelectedToServer(Snapshot.Key selected)")
        for tile in sources("TileElectronicLibrary.java"):
            own = method(tile.read_text(encoding="utf-8"), "public Snapshot.Key getSelectionFor(UUID playerId)")
            with self.subTest(tile=tile), tempfile.TemporaryDirectory() as tmp:
                code = """
import java.util.UUID;
import java.util.function.Consumer;
public class SelectionProbe {
    static class Snapshot {
        record Key(String name) { void writeToByteBuf(Buffer buffer) {} }
    }
    static class Buffer { void writeBoolean(boolean b) {} }
    record Player(UUID id) { UUID getUUID() { return id; } }
    static class Inventory { Player player; Inventory(UUID id) { player = new Player(id); } }
    static class Tile {
        Snapshot.Key selected;
        UUID selectedBy;
        OWNER
    }
    static class Menu {
        Tile tile;
        Inventory playerInventory;
        static final int ID_SELECTED=1;
        Menu(Tile t, UUID id) { tile=t; playerInventory=new Inventory(id); }
        void sendMessage(int id, Consumer<Buffer> action) { action.accept(new Buffer()); }
        FIELDS GETTER SETTER
    }
    static void check(boolean value) { if (!value) throw new AssertionError(); }
    public static void main(String[] args) {
        var a=UUID.randomUUID(); var b=UUID.randomUUID();
        var keyA=new Snapshot.Key("A"); var keyB=new Snapshot.Key("B");
        var tile=new Tile(); var ma=new Menu(tile,a); var mb=new Menu(tile,b);
        tile.selected=keyA; tile.selectedBy=a;
        check(ma.getSelectedBlueprint()==keyA);
        check(mb.getSelectedBlueprint()==null);
        mb.sendSelectedToServer(keyB); tile.selected=keyB; tile.selectedBy=b;
        check(ma.getSelectedBlueprint()==keyA && mb.getSelectedBlueprint()==keyB);
        ma.sendSelectedToServer(null);
        check(ma.getSelectedBlueprint()==null && mb.getSelectedBlueprint()==keyB);
        check(new Menu(tile,b).getSelectedBlueprint()==keyB);
        check(new Menu(tile,a).getSelectedBlueprint()==null);
        tile.selected=keyA; tile.selectedBy=a;
        check(ma.getSelectedBlueprint()==null); // explicit clear wins over a later sync
        check(mb.getSelectedBlueprint()==keyB);
    }
}
""".replace("OWNER", own).replace("FIELDS", fields).replace("GETTER", getter).replace("SETTER", setter)
                path = Path(tmp)/"SelectionProbe.java"
                path.write_text(code, encoding="utf-8")
                subprocess.run(["javac", "--release", "17", str(path)], check=True, capture_output=True, text=True)
                subprocess.run(["java", "-cp", tmp, "SelectionProbe"], check=True, capture_output=True, text=True)


if __name__ == "__main__":
    unittest.main()
