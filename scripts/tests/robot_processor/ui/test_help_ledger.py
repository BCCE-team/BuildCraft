"""Robot Control Panel help ledger registration, state and hitbox regression tests."""
import json
from pathlib import Path
import subprocess
import tempfile
import unittest

from scripts.source_config import load_properties, target_ids
from scripts.tests.robot_processor.ui.test_map_and_help import source_for

ROOT = Path(__file__).resolve().parents[4]
JAVA = ROOT / 'source-shared/src/main/java'
PREFIX = 'gui.buildcraftrobotics.robot_processor.help.'


class RobotHelpLedgerTests(unittest.TestCase):
    def test_registration_is_persistent_on_every_target(self):
        for target in target_ids(load_properties()):
            with self.subTest(target=target):
                screen = source_for(target, 'gui/GuiRobotProcessor.java')
                self.assertEqual(screen.count('RobotProcessorHelp.register(mainGui, menu,'), 1)
                self.assertIn('RobotProcessorHelp.register(mainGui, menu, () -> stationMode, () -> renaming,',
                              screen.split('public void init()', 1)[0])
                self.assertIn('() -> font.width(fitText(title.getString(), 202))', screen)
                self.assertIn('mainGui.disableElementTooltips();', screen)
                self.assertNotIn('protected boolean shouldAddHelpLedger()', screen)
                self.assertRegex(screen, r'\} else \{\s*// Let Minecraft[^\n]*\n\s*'
                                 r'super\.(?:renderTooltip|extractTooltip)\((?:graphics|pose), mouseX, mouseY\);')
                self.assertIn('ItemStack cargoItem = hoveredCargoItem(mouseX, mouseY);', screen)
                self.assertIn('if (!cargoItem.isEmpty()) {', screen)
                self.assertRegex(screen, r'renderTooltip\([^;]*cargoItem, mouseX, mouseY\);')
                self.assertIn('processorMenu.getCargoRobotId() != selectedRobotId', screen)
                self.assertIn('int index = cargoOffset + row;', screen)
                self.assertIn('index < 0 || index >= entries.size()', screen)
                self.assertIn('return entry.isFluid() ? ItemStack.EMPTY : entry.stack();', screen)
                self.assertIn('if (!detail.isEmpty()) {', screen)
                self.assertNotIn('RobotProcessorUiText.help(', screen)
                self.assertNotIn('renderCargoTooltip', screen)
                zone = source_for(target, 'gui/GuiZonePlanner.java')
                self.assertIn('return new DummyHelpElement(area, help, this::processorControlsEnabled);', zone)
                self.assertIn('buildcraftrobotics.help.robot_processor.layers.desc', zone)
                key = 'map.drag' if target.startswith('26.') else 'map.desc'
                self.assertIn('buildcraftrobotics.help.robot_processor.' + key, zone)
                self.assertIn('if (!processorMode)', zone.split('private void addHelpElements()', 1)[1])
                self.assertEqual(zone.split('private void addHelpElements()', 1)[1].split('private DummyHelpElement', 1)[0].count('expand(processorMode ? 1 : 2)'), 2)
                helper = source_for(target, 'gui/RobotProcessorHelp.java')
                self.assertIn('new DummyHelpElement(', helper)

    def test_help_menu_methods_exist_in_effective_sources(self):
        # The help probe uses a lightweight menu stub. Check the actual menu as
        # well, so replacing it in an unrelated patch cannot break compilation
        # while the isolated GUI probe still passes.
        for target in target_ids(load_properties()):
            with self.subTest(target=target):
                menu = source_for(target, 'container/ContainerRobotProcessor.java')
                self.assertIn('public boolean hasLinkedRobots() { return !snapshots.isEmpty(); }', menu)
                self.assertIn('public boolean hasLinkedStations() { return !stationSnapshots.isEmpty(); }', menu)

    def test_active_help_changes_without_re_registration(self):
        # Compile the actual helper, DummyHelpElement, expression and geometry classes.
        # Only Minecraft-dependent GUI/menu types are replaced by small client-state stubs.
        fixtures = {
            'buildcraft/lib/expression/api/IConstantNode.java': '''package buildcraft.lib.expression.api;
public interface IConstantNode extends IExpressionNode {}''',
            'buildcraft/lib/gui/IGuiElement.java': '''package buildcraft.lib.gui;
import java.util.List;
import buildcraft.lib.gui.pos.IGuiArea;
import buildcraft.lib.gui.help.ElementHelpInfo.HelpPosition;
public interface IGuiElement extends IGuiArea { void addHelpElements(List<HelpPosition> entries); }''',
            'buildcraft/lib/gui/help/ElementHelpInfo.java': '''package buildcraft.lib.gui.help;
import buildcraft.lib.gui.pos.IGuiArea;
public class ElementHelpInfo {
 public final String title; public final String[] localeKeys;
 public ElementHelpInfo(String title, int colour, String... keys) { this.title=title; localeKeys=keys; }
 public record HelpPosition(ElementHelpInfo info, IGuiArea target) {}
 public HelpPosition target(IGuiArea area) {return new HelpPosition(this, area);}
}''',
            'buildcraft/lib/gui/BuildCraftGui.java': '''package buildcraft.lib.gui;
import java.util.*;
import buildcraft.lib.gui.pos.*;
public class BuildCraftGui {
 public final List<IGuiElement> shownElements = new ArrayList<>();
 public int left=30, top=40;
 public final IGuiPosition rootElement=new PositionCallable(() -> left, () -> top);
}''',
            'buildcraft/robotics/container/ContainerRobotProcessor.java': '''package buildcraft.robotics.container;
public class ContainerRobotProcessor {
 public static final int HDD_X=229,HDD_Y=22;
 public boolean online, robots, stations;
 public boolean processorOnline(){return online;}
 public boolean hasLinkedRobots(){return robots;}
 public boolean hasLinkedStations(){return stations;}
}''',
            'buildcraft/robotics/gui/HelpProbe.java': '''package buildcraft.robotics.gui;
import java.util.*;
import buildcraft.lib.gui.BuildCraftGui;
import buildcraft.lib.gui.help.ElementHelpInfo.HelpPosition;
import buildcraft.lib.gui.pos.IGuiArea;
import buildcraft.lib.gui.pos.GuiRectangle;
import buildcraft.robotics.container.ContainerRobotProcessor;
public class HelpProbe {
 static final String PREFIX="gui.buildcraftrobotics.robot_processor.help.";
 static boolean stations, renaming;
 static int titleWidth=102;
 static void check(boolean b,String why){if(!b)throw new AssertionError(why);}
 static List<HelpPosition> active(BuildCraftGui gui){
  var entries=new ArrayList<HelpPosition>();
  gui.shownElements.forEach(e->e.addHelpElements(entries));return entries;
 }
 static String hover(BuildCraftGui gui,int x,int y){
  return active(gui).stream().filter(e->e.target().contains(gui.left+x,gui.top+y))
   .min(Comparator.comparingDouble(e->e.target().getWidth()*e.target().getHeight()))
   .map(e->e.info().title.substring(PREFIX.length()).replace(".title", "")).orElse("");
 }
 static void expect(BuildCraftGui g,int x,int y,String key){
  check(hover(g,x,y).equals(key),x+","+y+" expected "+key+" got "+hover(g,x,y));
 }
 static boolean intersects(IGuiArea a,IGuiArea b){
  return a.getX()<b.getEndX() && b.getX()<a.getEndX()
   && a.getY()<b.getEndY() && b.getY()<a.getEndY();
 }
 static void noOverlap(BuildCraftGui g,boolean online){
  var entries=active(g);var rects=new ArrayList<IGuiArea>();
  entries.forEach(e->rects.add(e.target()));
  // Inherited map, palette, tools and history buttons use the same atlas.
  if(online){
   rects.add(new GuiRectangle(103,21,108,108).offset(g.rootElement));
   rects.add(new GuiRectangle(245,194,72,72).offset(g.rootElement));
   for(int x:new int[]{246,264,282,300}) rects.add(new GuiRectangle(x,177,16,16).offset(g.rootElement));
   for(int x:new int[]{246,264,300}) rects.add(new GuiRectangle(x,158,16,16).offset(g.rootElement));
  }
  for(int i=0;i<rects.size();i++){
   var a=rects.get(i);
   check(a.getX()>=g.left && a.getY()>=g.top && a.getEndX()<=g.left+331 && a.getEndY()<=g.top+272,"outside panel: "+a.rectangleToString());
   for(int j=i+1;j<rects.size();j++) check(!intersects(a,rects.get(j)),"overlap: "+a.rectangleToString()+" / "+rects.get(j).rectangleToString());
  }
 }
 static void expectText(BuildCraftGui g,int x,int y,int width,int height,String key){
  for(int px=x;px<x+width;px++) for(int py=y;py<y+height;py++) expect(g,px,py,key);
 }
 public static void main(String[] args){
  var g=new BuildCraftGui();var m=new ContainerRobotProcessor();
  RobotProcessorHelp.register(g,m,()->stations,()->renaming,()->titleWidth);
  int count=g.shownElements.size();
  for(var e:g.shownElements){
   var d=(buildcraft.lib.gui.help.DummyHelpElement)e;
   System.out.println(d.help.title);for(String k:d.help.localeKeys)System.out.println(k);
   check(e.getX()>=g.left && e.getY()>=g.top && e.getEndX()<=g.left+331 && e.getEndY()<=g.top+272,"hitbox outside panel");
  }
  expect(g,150,8,"setup");expect(g,235,28,"disk");expect(g,323,200,"power_buffer");
  expect(g,250,47,"offline");expect(g,12,10,"");expect(g,220,80,"");
  m.online=true;expect(g,250,47,"power_rate");expect(g,12,10,"mode_stations");
  expect(g,30,10,"rename_robot");expect(g,12,30,"robot_list");expect(g,89,30,"status_colors");
  expect(g,95,30,"list_scroll");expect(g,240,60,"queue_limit");expect(g,240,98,"queue_limit");expect(g,222,80,"queue_minus");
  expect(g,242,80,"queue_plus");expect(g,250,120,"scan");expect(g,220,140,"");
  expect(g,12,150,"robot_list");expect(g,180,200,"cargo");expect(g,238,200,"cargo_scroll");
  m.robots=true;expect(g,220,140,"recall");expect(g,220,160,"unlink_robot");
  expect(g,12,150,"robot_info");expect(g,80,150,"robot_state");expect(g,80,180,"queue");
  // All rendered glyph rows are inside their respective rectangle, including
  // the former clipped robot name and the top of the scan progress label.
  for(int y:new int[]{134,144,154,164}) expectText(g,45,y,162,9,"robot_state");
  expectText(g,45,176,162,9,"queue");
  expectText(g,215,44,102,9,"power_rate");
  expectText(g,215,56,102,9,"queue_limit");
  expectText(g,215,94,102,9,"queue_limit");
  expectText(g,215,108,102,9,"scan");
  expectText(g,215,119,102,9,"scan");
  expectText(g,215,130,101,4,"scan");
  renaming=true;expect(g,80,157,"rename_editor");expect(g,80,180,"");
  renaming=false;stations=true;expect(g,12,10,"mode_robots");expect(g,30,10,"rename_station");
  expect(g,12,30,"station_list");expect(g,220,140,"");expect(g,220,160,"");expect(g,180,200,"");
  m.stations=true;expect(g,220,160,"unlink_station");expect(g,80,150,"station_info");
  g.left=77;g.top=16;expect(g,220,160,"unlink_station");expect(g,235,28,"disk");
  m.online=false;expect(g,220,160,"");expect(g,250,47,"offline");expect(g,323,200,"power_buffer");
  // Exhaustively check visibility combinations, title lengths and moved GUI roots.
  for(int flags=0;flags<32;flags++){
   m.online=(flags&1)!=0;stations=(flags&2)!=0;renaming=(flags&4)!=0;
   m.robots=(flags&8)!=0;m.stations=(flags&16)!=0;
   for(int w:new int[]{40,101,102,202}){
    titleWidth=w;noOverlap(g,m.online);
    expect(g,157-w/2,6,"setup");expect(g,157-w/2+w-1,14,"setup");
   }
  }
  check(g.shownElements.size()==count,"re-registered after state change");
 }
}''',
        }
        actual = [JAVA / p for p in (
            'buildcraft/robotics/gui/RobotProcessorHelp.java',
            'buildcraft/robotics/gui/RobotProcessorPowerGauge.java',
            'buildcraft/lib/expression/api/IExpressionNode.java',
            'buildcraft/lib/expression/node/value/NodeConstantBoolean.java',
            'buildcraft/lib/expression/node/value/NodeConstantDouble.java',
            'buildcraft/lib/gui/help/DummyHelpElement.java',
        )] + list((JAVA / 'buildcraft/lib/gui/pos').glob('*.java'))
        with tempfile.TemporaryDirectory() as tmp:
            base = Path(tmp)
            for path, content in fixtures.items():
                p = base / path
                p.parent.mkdir(parents=True, exist_ok=True)
                p.write_text(content, encoding='utf-8')
            subprocess.run(['javac', '--release', '17', '-d', tmp,
                            *map(str, actual), *[str(base / p) for p in fixtures]], check=True)
            result = subprocess.run(['java', '-cp', tmp, 'buildcraft.robotics.gui.HelpProbe'],
                                    check=True, capture_output=True, text=True)
        lang = json.loads((ROOT / 'source-shared/src/main/resources/assets/buildcraft/lang/en_us.json').read_text(encoding='utf-8'))
        for key in result.stdout.splitlines():
            self.assertTrue(key.startswith(PREFIX), key)
            self.assertTrue(lang.get(key), key)


if __name__ == '__main__':
    unittest.main()
