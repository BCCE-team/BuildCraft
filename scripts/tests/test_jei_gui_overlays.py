#!/usr/bin/env python3
"""JEI exclusion and statement palette regressions (isolated Java, no Minecraft runtime)."""
from pathlib import Path
import subprocess
import tempfile
import unittest
import re

ROOT = Path(__file__).resolve().parents[2]
JAVA = 'src/main/java/buildcraft/'
HELPER = ROOT / ('source-shared/' + JAVA + 'lib/gui/GuiJeiExclusions.java')
OVERLAY_PLUGIN = ROOT / ('source-shared/' + JAVA + 'compat/jei/BuildCraftJeiOverlayPlugin.java')
PLUGIN_LAYERS = (
    'version-src/1.19.2-forge', 'version-src/1.20.1-forge',
    'source-family-platforms/old/fabric',
    'source-downports/1.21.X/1.21.1/fabric', 'source-downports/1.21.X/1.21.1/neoforge',
    'source-family-platforms/1.21.X/fabric', 'source-family-platforms/1.21.X/neoforge',
    'source-downports/26.X/26.1.2/fabric', 'source-downports/26.X/26.1.2/neoforge',
    'source-downports/26.X/26.2/fabric', 'source-downports/26.X/26.2/neoforge',
    'source-family-platforms/26.X/fabric', 'source-family-platforms/26.X/neoforge',
)
PALETTE_LAYERS = ('source-shared', 'source-families/26.X', 'source-families/1.21.X', 'version-src/1.19.2-forge')
INPUT_LAYERS = (
    'source-families/26.X', 'source-families/1.21.X', 'version-src/1.20.1-forge',
    'version-src/1.19.2-forge', 'source-family-platforms/old/fabric',
    'source-family-platforms/1.21.X/fabric', 'source-downports/1.21.X/1.21.1/family',
    'source-downports/1.21.X/1.21.1/fabric', 'source-downports/26.X/26.1.2/neoforge',
)


def run_java(sources, main):
    with tempfile.TemporaryDirectory(prefix='bc-jei-overlay-') as tmp:
        tmp = Path(tmp)
        files = []
        for name, code in sources.items():
            p = tmp / name
            p.parent.mkdir(parents=True, exist_ok=True)
            p.write_text(code, encoding='utf-8')
            files.append(str(p))
        subprocess.run(['javac', '--release', '17', '-d', str(tmp / 'classes'), *files], check=True, timeout=40)
        subprocess.run(['java', '-cp', str(tmp / 'classes'), main], check=True, timeout=40)


class JeiGuiOverlayTests(unittest.TestCase):
    def test_all_jei_layers_use_live_exclusions(self):
        for layer in PLUGIN_LAYERS:
            with self.subTest(layer=layer):
                text = (ROOT / (layer + '/' + JAVA + 'compat/jei/BuildCraftJeiPlugin.java')).read_text(encoding='utf-8')
                self.assertIn('return GuiJeiExclusions.collect(screen.mainGui);', text)

    def test_live_exclusions_java(self):
        sources = {
            'buildcraft/lib/gui/GuiJeiExclusions.java': HELPER.read_text(encoding='utf-8'),
            'buildcraft/lib/gui/IGuiElement.java': '''package buildcraft.lib.gui;
                public interface IGuiElement { double getX(); double getY(); double getWidth(); double getHeight(); }''',
            'buildcraft/lib/gui/IMenuElement.java': '''package buildcraft.lib.gui;
                public interface IMenuElement extends IGuiElement {}''',
            'buildcraft/lib/gui/BuildCraftGui.java': '''package buildcraft.lib.gui;
                import java.util.*; import net.minecraft.client.gui.screens.Screen;
                public class BuildCraftGui {
                    public final List<IGuiElement> shownElements = new ArrayList<>(); public IMenuElement currentMenu;
                    public Screen gui = new Screen(400, 260);
                    public Bounds rootElement = new Bounds(112, 20, 176, 150);
                }''',
            'net/minecraft/client/gui/screens/Screen.java': '''package net.minecraft.client.gui.screens;
                public class Screen { public int width,height; public Screen(int w,int h){width=w;height=h;} }''',
            'buildcraft/lib/gui/Bounds.java': '''package buildcraft.lib.gui;
                public class Bounds implements IGuiElement {
                    public double x,y,w,h;
                    public Bounds(double x,double y,double w,double h){this.x=x;this.y=y;this.w=w;this.h=h;}
                    public double getX(){return x;} public double getY(){return y;}
                    public double getWidth(){return w;} public double getHeight(){return h;}
                }''',
            'buildcraft/lib/gui/ledger/Ledger_Neptune.java': '''package buildcraft.lib.gui.ledger;
                import buildcraft.lib.gui.Bounds; public class Ledger_Neptune extends Bounds {
                    public Ledger_Neptune(double x,double y,double w,double h){super(x,y,w,h);}
                }''',
            'buildcraft/lib/gui/statement/GuiElementStatementSource.java': '''package buildcraft.lib.gui.statement;
                import buildcraft.lib.gui.Bounds; public class GuiElementStatementSource<S> extends Bounds {
                    public GuiElementStatementSource(double x,double y,double w,double h){super(x,y,w,h);}
                }''',
            'net/minecraft/client/renderer/Rect2i.java': '''package net.minecraft.client.renderer;
                public record Rect2i(int x,int y,int width,int height) {
                    public int getX(){return x;} public int getY(){return y;}
                    public int getWidth(){return width;} public int getHeight(){return height;}
                }''',
            'net/minecraft/util/Mth.java': '''package net.minecraft.util; public class Mth {
                public static int floor(double v){return (int)Math.floor(v);} public static int ceil(double v){return (int)Math.ceil(v);}
                }''',
            'ExclusionsProbe.java': '''import java.util.*; import buildcraft.lib.gui.*;
                import buildcraft.lib.gui.ledger.*; import buildcraft.lib.gui.statement.*;
                import net.minecraft.client.renderer.Rect2i;
                public class ExclusionsProbe {
                    static class Popup extends Bounds implements IMenuElement { Popup(double x,double y,double w,double h){super(x,y,w,h);} }
                    static void expect(Object got,Object expected){if(!got.equals(expected)) throw new AssertionError(got+" != "+expected);}
                    public static void main(String[] args){
                        var gui = new BuildCraftGui();
                        var left = new GuiElementStatementSource<>(40,30,72,90);
                        var right = new GuiElementStatementSource<>(288,30,54,36);
                        var ledger = new Ledger_Neptune(289.5,10.5,22,18);
                        var empty = new GuiElementStatementSource<>(0,0,0,4);
                        var drag = new Popup(0,0,0,0);
                        gui.shownElements.addAll(List.of(left,right,ledger,empty,drag,new Bounds(80,40,16,16)));
                        var expected = List.of(new Rect2i(39,29,74,92), new Rect2i(287,29,56,38), new Rect2i(288,9,25,21));
                        expect(GuiJeiExclusions.collect(gui),expected);
                        gui.currentMenu = new Popup(270.25,44.5,98,98);
                        var withPopup = new ArrayList<>(expected); withPopup.add(new Rect2i(269,43,101,101));
                        expect(GuiJeiExclusions.collect(gui),withPopup);
                        gui.currentMenu = drag; expect(GuiJeiExclusions.collect(gui),expected);
                        gui.currentMenu = null; expect(GuiJeiExclusions.collect(gui),expected);
                        left.x = 64; right.x=312; ledger.x=313.5; ledger.w=50;
                        expect(GuiJeiExclusions.collect(gui),List.of(new Rect2i(63,29,74,92),new Rect2i(311,29,56,38),new Rect2i(312,9,53,21)));
                        left.w = 0; right.h = 0; ledger.w = Double.NaN;
                        expect(GuiJeiExclusions.collect(gui),List.of());
                        gui.currentMenu = new Popup(-5.5,0,18,18);
                        expect(GuiJeiExclusions.collect(gui),List.of(new Rect2i(0,0,14,19)));
                        gui.currentMenu = new Popup(401, 20, 18, 18);
                        expect(GuiJeiExclusions.collect(gui),List.of());
                        gui.currentMenu = new Popup(395,255,18,18);
                        expect(GuiJeiExclusions.collect(gui),List.of(new Rect2i(394,254,6,6)));
                        gui.currentMenu = null; gui.shownElements.clear();
                        expect(GuiJeiExclusions.collect(gui),List.of());
                        // Screenshot geometry in logical pixels: 1499 x 886 at scale 4.
                        gui.gui.width=375; gui.gui.height=222;
                        gui.rootElement = new Bounds(101,27,176,188);
                        gui.shownElements.addAll(List.of(new GuiElementStatementSource<>(29,61,72,90),
                            new GuiElementStatementSource<>(277,61,72,72)));
                        expect(GuiJeiExclusions.collect(gui),List.of(new Rect2i(0,60,102,92),new Rect2i(276,60,99,74)));
                        // At scale 3 there is usable room beyond both palettes; do not reserve it.
                        gui.gui.width=500; gui.gui.height=296; gui.rootElement=new Bounds(162,54,176,188);
                        gui.shownElements.clear(); gui.shownElements.addAll(List.of(new GuiElementStatementSource<>(90,88,72,90),
                            new GuiElementStatementSource<>(338,88,72,72)));
                        expect(GuiJeiExclusions.collect(gui),List.of(new Rect2i(89,87,74,92),new Rect2i(337,87,74,74)));
                        gui.gui.width=0; expect(GuiJeiExclusions.collect(gui),List.of());
                        System.out.println("PASS: live exclusions, both palettes, modal popup, close, resize, clipping and scale 3/4 layouts");
                    }
                }''',
        }
        run_java(sources, 'ExclusionsProbe')
        sources.update({
            'buildcraft/compat/jei/BuildCraftJeiOverlayPlugin.java': OVERLAY_PLUGIN.read_text(encoding='utf-8'),
            'buildcraft/lib/gui/GuiBC8.java': """package buildcraft.lib.gui;
                import net.minecraft.client.gui.screens.Screen;
                public class GuiBC8<T> extends Screen {
                    public final BuildCraftGui mainGui = new BuildCraftGui();
                    public GuiBC8(int w,int h){super(w,h); mainGui.gui=this;}
                }""",
            'buildcraft/lib/client/gui/ClientGuiModeNavigation.java': """package buildcraft.lib.client.gui;
                import net.minecraft.client.gui.screens.Screen;
                public class ClientGuiModeNavigation {public static Screen screen; public static Screen currentScreen(){return screen;}}""",
            'buildcraft/lib/internal/debug/BCLog.java': """package buildcraft.lib.internal.debug;
                public class BCLog { public static int events; public static void explicitEvent(String m,Object... a){events++;} }""",
            'mezz/jei/api/IModPlugin.java': """package mezz.jei.api;
                import net.minecraft.resources.ResourceLocation;
                import mezz.jei.api.registration.IGuiHandlerRegistration;
                public interface IModPlugin {ResourceLocation getPluginUid(); default void registerGuiHandlers(IGuiHandlerRegistration r){}}""",
            'mezz/jei/api/JeiPlugin.java': """package mezz.jei.api; public @interface JeiPlugin {}""",
            'mezz/jei/api/gui/handlers/IGlobalGuiHandler.java': """package mezz.jei.api.gui.handlers;
                import java.util.*; import net.minecraft.client.renderer.Rect2i;
                public interface IGlobalGuiHandler {default Collection<Rect2i> getGuiExtraAreas(){return List.of();}}""",
            'mezz/jei/api/registration/IGuiHandlerRegistration.java': """package mezz.jei.api.registration;
                import mezz.jei.api.gui.handlers.IGlobalGuiHandler;
                public interface IGuiHandlerRegistration {void addGlobalGuiHandler(IGlobalGuiHandler h);}""",
            'net/minecraft/resources/ResourceLocation.java': """package net.minecraft.resources;
                public record ResourceLocation(String id) {public static ResourceLocation tryParse(String s){return new ResourceLocation(s);}}""",
            'OverlayPluginProbe.java': """import java.util.*; import buildcraft.compat.jei.*; import buildcraft.lib.gui.*;
                import buildcraft.lib.client.gui.ClientGuiModeNavigation; import buildcraft.lib.internal.debug.BCLog;
                import buildcraft.lib.gui.statement.*; import net.minecraft.client.gui.screens.Screen;
                import net.minecraft.client.renderer.Rect2i; import mezz.jei.api.gui.handlers.IGlobalGuiHandler;
                public class OverlayPluginProbe {
                    static IGlobalGuiHandler callback;
                    static void expect(Object got,Object expected){if(!got.equals(expected)) throw new AssertionError(got+" != "+expected);}
                    public static void main(String[] args){
                        var plugin=new BuildCraftJeiOverlayPlugin();
                        expect(plugin.getPluginUid().id(),"buildcraftlib:jei_gui_overlays");
                        plugin.registerGuiHandlers(h -> callback=h);
                        if(callback==null) throw new AssertionError("independent registration missing");
                        expect(callback.getGuiExtraAreas(),List.of());
                        var gate=new GuiBC8<>(375,222);
                        gate.mainGui.rootElement=new Bounds(101,27,176,188);
                        gate.mainGui.shownElements.add(new GuiElementStatementSource<>(277,61,72,72));
                        ClientGuiModeNavigation.screen=gate;
                        var blocked=List.of(new Rect2i(276,60,99,74));
                        expect(callback.getGuiExtraAreas(),blocked);
                        expect(callback.getGuiExtraAreas(),blocked);
                        expect(BCLog.events,2);
                        ClientGuiModeNavigation.screen=new Screen(375,222);
                        expect(callback.getGuiExtraAreas(),List.of());
                        ClientGuiModeNavigation.screen=null;
                        expect(callback.getGuiExtraAreas(),List.of());
                        ClientGuiModeNavigation.screen=gate;
                        gate.mainGui.shownElements.clear();
                        expect(callback.getGuiExtraAreas(),List.of());
                        System.out.println("PASS: independent JEI callback, correct active screen, no stale exclusions or per-frame logging");
                    }
                }""",
        })
        run_java(sources, 'OverlayPluginProbe')
        # The repository's modern compatibility transform renames ResourceLocation to Identifier.
        modern = {name.replace('ResourceLocation.java','Identifier.java'): code.replace('ResourceLocation','Identifier')
                  for name,code in sources.items()}
        run_java(modern, 'OverlayPluginProbe')

    def test_independent_plugin_fabric_entrypoints(self):
        for layer in PLUGIN_LAYERS:
            if not layer.endswith('/fabric'):
                continue
            metadata = (ROOT / layer / 'src/main/resources/fabric.mod.json').read_text(encoding='utf-8')
            self.assertRegex(metadata, r'"jei_mod_plugin"\s*:\s*\[\s*"buildcraft.compat.jei.BuildCraftJeiPlugin",\s*"buildcraft.compat.jei.BuildCraftJeiOverlayPlugin"\s*\]')
        self.assertIn('@JeiPlugin', OVERLAY_PLUGIN.read_text(encoding='utf-8'))

    def test_palette_slots_match_bounds_java(self):
        # Compile the actual slot iteration from each source layer, against simple doubles.
        methods = []
        for layer in PALETTE_LAYERS:
            text = (ROOT / (layer + '/' + JAVA + 'lib/gui/statement/GuiElementStatementSource.java')).read_text(encoding='utf-8')
            match = re.search(r'    private void iterateSlots\(ISlotIter<S> iter\) \{.*?\n    \}', text, re.S)
            self.assertIsNotNone(match, layer)
            methods.append(match.group())
        self.assertEqual(len(set(methods)), 1, 'source families must use identical slot iteration')
        run_java({'PaletteProbe.java': '''import java.util.*;
            public class PaletteProbe<S> {
                record GuiRectangle(double x,double y,double w,double h) {}
                record StatementGroup<S>(List<S> values) { List<S> getValues(){return values;} }
                record Context<S>(List<StatementGroup<S>> groups) { List<StatementGroup<S>> getAllPossible(){return groups;} }
                interface ISlotIter<S> {void iterate(S slot, GuiRectangle area);}
                final Context<S> ctx; final boolean left;
                PaletteProbe(boolean left,Context<S> ctx){this.left=left;this.ctx=ctx;}
                double getWidth(){int n=0; for(var g:ctx.groups) n=Math.max(n,g.values.size()); return Math.min(4,n)*18;}
                double getHeight(){int n=0; for(var g:ctx.groups) n+=(g.values.size()+3)/4; return n*18+4;}
                double getX(){return left ? 150-getWidth() : 326;} double getY(){return 20;}
            ''' + methods[0] + '''
                static void check(boolean b){if(!b)throw new AssertionError();}
                public static void main(String[] args){
                    int checks=0;
                    for(boolean left: new boolean[]{true,false}) for(int a=0;a<15;a++) for(int b=0;b<15;b++){
                        var g1 = new StatementGroup<>(java.util.stream.IntStream.range(0,a).boxed().toList());
                        var g2 = new StatementGroup<>(java.util.stream.IntStream.range(a,a+b).boxed().toList());
                        var p=new PaletteProbe<Integer>(left,new Context<>(List.of(g1,g2)));
                        var slots=new ArrayList<GuiRectangle>(); p.iterateSlots((s,r)->slots.add(r));
                        check(slots.size()==a+b);
                        check(new HashSet<>(slots).size()==slots.size());
                        for(var r:slots){check(r.x>=p.getX() && r.x+r.w<=p.getX()+p.getWidth());
                            check(r.y>=p.getY() && r.y+r.h<=p.getY()+p.getHeight());}
                        if(!slots.isEmpty())check(slots.get(0).x==(left?132:326));
                        checks++;
                    }
                    System.out.println("PASS: "+checks+" palette layouts including empty, narrow and multi-row groups");
                }
            }'''}, 'PaletteProbe')

    def test_statement_input_priority(self):
        for layer in INPUT_LAYERS:
            with self.subTest(layer=layer):
                text = (ROOT / (layer + '/' + JAVA + 'lib/gui/GuiBC8.java')).read_text(encoding='utf-8')
                self.assertIn('GuiElementStatementSource.class::isInstance', text)
                self.assertIn('GuiElementStatement.class::isInstance', text)
                self.assertIn('mainGui.currentMenu != null || hitsStatementParameter || hitsStatementSource', text)
                self.assertRegex(text, r'if \(mainGui.currentMenu != null\) \{\s+mainGui.onMouseDragged\([^\n]+\);\s+return true;')
                self.assertRegex(text, r'if \(mainGui.currentMenu != null\) \{\s+mainGui.onMouseReleased\([^\n]+\);\s+return true;')


if __name__ == '__main__':
    unittest.main()
