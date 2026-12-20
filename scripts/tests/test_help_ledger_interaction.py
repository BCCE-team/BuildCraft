"""Drive the 26.X help ledger and its actual loader-specific base through hover/click/tick."""
from pathlib import Path
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
JAVA = ROOT / "source-shared/src/main/java"
FAMILY = ROOT / "source-families/26.X/src/main/java"
FABRIC = ROOT / "source-family-platforms/26.X/fabric/src/main/java"
LEDGER = "buildcraft/lib/gui/ledger"
FIXTURES = {
    "javax/annotation/Nullable.java": """
package javax.annotation;
public @interface Nullable {}
""",
    "net/minecraft/client/Minecraft.java": """
package net.minecraft.client;
public class Minecraft {
    public final net.minecraft.client.gui.Font font=new net.minecraft.client.gui.Font();
    public static Minecraft getInstance(){return new Minecraft();}
    public Minecraft getWindow(){return this;}
    public int getGuiScaledWidth(){return 320;}
    public int getGuiScaledHeight(){return 240;}
}
""",
    "net/minecraft/client/gui/Font.java": """
package net.minecraft.client.gui;
public class Font {
    public final int lineHeight=9;
    public int width(String text){return text.codePointCount(0,text.length())*6;}
    public String plainSubstrByWidth(String text,int width){
        return text.substring(0,text.offsetByCodePoints(0,Math.min(width/6,text.codePointCount(0,text.length()))));
    }
}
""",
    "buildcraft/lib/misc/LocaleUtil.java": """
package buildcraft.lib.misc;
public class LocaleUtil { public static String localize(String key){return key;} }
""",
    "net/minecraft/client/gui/GuiGraphicsExtractor.java": """
package net.minecraft.client.gui;
public class GuiGraphicsExtractor {
    public void enableScissor(int a,int b,int c,int d){}
    public void disableScissor(){}
}
""",
    "net/minecraft/network/chat/Component.java": """
package net.minecraft.network.chat;
public record Component(String name) {
    public static Component translatable(String key, Object... args){
        return new Component(key.equals("gui.ledger.help.selected") ? "Help: " + ((Component)args[0]).name() : key.equals("gui.ledger.help") ? "Help" : key);
    }
    public static Component literal(String text){return new Component(text);}
    public String getString(){return name;}
}
""",
    "net/minecraft/resources/Identifier.java": """
package net.minecraft.resources;
public record Identifier(String name) {
    public static Identifier parse(String name){return new Identifier(name);}
}
""",
    "net/minecraft/util/Mth.java": """
package net.minecraft.util;
public class Mth {
    public static double clamp(double n,double a,double b){return Math.max(a, Math.min(n,b));}
}
""",
    "buildcraft/lib/internal/core/render/ISprite.java": """
package buildcraft.lib.internal.core.render;
public interface ISprite {}
""",
    "buildcraft/lib/BCLibSprites.java": """
package buildcraft.lib;
import buildcraft.lib.internal.core.render.ISprite;
public class BCLibSprites {
    public static final ISprite LEDGER_LEFT=null, LEDGER_RIGHT=null, HELP_SPLIT=null, HELP=null, WARNING_MINOR=null;
}
""",
    "buildcraft/lib/client/sprite/SpriteNineSliced.java": """
package buildcraft.lib.client.sprite;
import buildcraft.lib.gui.pos.IGuiArea;
import buildcraft.lib.internal.core.render.ISprite;
import net.minecraft.client.gui.GuiGraphicsExtractor;
public class SpriteNineSliced {
    public static int outlines;
    public SpriteNineSliced(ISprite sprite, int... bounds){}
    public void draw(GuiGraphicsExtractor gfx, IGuiArea rect, int colour){outlines++;}
    public void draw(GuiGraphicsExtractor gfx, double x,double y,double w,double h,int colour){}
}
""",
    "buildcraft/lib/misc/GuiUtil.java": """
package buildcraft.lib.misc;
import buildcraft.lib.client.sprite.SpriteNineSliced;
import buildcraft.lib.internal.core.render.ISprite;
public class GuiUtil {
    public static ISprite subRelative(ISprite sprite, int... bounds){return sprite;}
    public static SpriteNineSliced slice(ISprite sprite, int... bounds){return new SpriteNineSliced(sprite, bounds);}
}
""",
    "buildcraft/lib/expression/api/IVariableNode.java": """
package buildcraft.lib.expression.api;
public interface IVariableNode {
    interface IVariableNodeBoolean { boolean evaluate(); void set(boolean value); }
}
""",
    "buildcraft/lib/expression/api/IConstantNode.java": """
package buildcraft.lib.expression.api;
public interface IConstantNode extends IExpressionNode {}
""",
    "buildcraft/lib/gui/config/GuiConfigManager.java": """
package buildcraft.lib.gui.config;
import buildcraft.lib.expression.api.IVariableNode.IVariableNodeBoolean;
import net.minecraft.resources.Identifier;
public class GuiConfigManager {
    public static final IVariableNodeBoolean setting = new IVariableNodeBoolean() {
        private boolean value;
        public boolean evaluate(){return value;}
        public void set(boolean value){this.value=value;}
    };
    public static IVariableNodeBoolean getOrAddBoolean(Identifier id, String key, boolean def){return setting;}
}
""",
    "buildcraft/lib/gui/BuildCraftGui.java": """
package buildcraft.lib.gui;
import buildcraft.lib.gui.pos.*;
import java.util.*;
public class BuildCraftGui {
    public double left, right=220, mouseX, mouseY;
    public IGuiPosition lowerLeftLedgerPos = IGuiPosition.create(() -> left, () -> 40);
    public IGuiPosition lowerRightLedgerPos = IGuiPosition.create(() -> right, () -> 40);
    public final IGuiPosition mouse=IGuiPosition.create(() -> mouseX, () -> mouseY);
    public final List<IGuiElement> shownElements = new ArrayList<>();
    public float getLastPartialTicks(){return 1;}
}
""",
    "buildcraft/lib/gui/IGuiElement.java": """
package buildcraft.lib.gui;
import buildcraft.lib.gui.pos.IGuiArea;
import buildcraft.lib.gui.elem.ToolTip;
import buildcraft.lib.gui.help.ElementHelpInfo.HelpPosition;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import java.util.*;
public interface IGuiElement extends IGuiArea {
    default void drawBackground(GuiGraphicsExtractor g,float dt){}
    default void drawForeground(GuiGraphicsExtractor g,float dt){}
    default void addHelpElements(List<HelpPosition> values){}
    default void addToolTips(List<ToolTip> values){}
}
""",
    "buildcraft/lib/gui/IContainingElement.java": """
package buildcraft.lib.gui;
public interface IContainingElement extends IGuiElement {}
""",
    "buildcraft/lib/gui/IInteractionElement.java": """
package buildcraft.lib.gui;
public interface IInteractionElement extends IGuiElement {
    void onMouseClicked(int b);
    void onMouseDragged(int b,double x,double y);
    void onMouseReleased(int b);
}
""",
    "buildcraft/lib/gui/ISimpleDrawable.java": """
package buildcraft.lib.gui;
import net.minecraft.client.gui.GuiGraphicsExtractor;
public interface ISimpleDrawable {void draw(GuiGraphicsExtractor g,double x,double y);}
""",
    "buildcraft/lib/gui/GuiIcon.java": """
package buildcraft.lib.gui;
import buildcraft.lib.internal.core.render.ISprite;
import net.minecraft.client.gui.GuiGraphicsExtractor;
public class GuiIcon {
    public static void draw(GuiGraphicsExtractor g,ISprite s,double x,double y,double x2,double y2){}
}
""",
    "buildcraft/lib/gui/elem/GuiElementDrawable.java": """
package buildcraft.lib.gui.elem;
import buildcraft.lib.gui.*;
import buildcraft.lib.gui.pos.IGuiArea;
public record GuiElementDrawable(BuildCraftGui gui, IGuiArea rect, ISimpleDrawable fn, boolean state)
    implements IGuiElement {
    public double getX(){return rect.getX();}
    public double getY(){return rect.getY();}
    public double getWidth(){return rect.getWidth();}
    public double getHeight(){return rect.getHeight();}
}
""",
    "buildcraft/lib/gui/elem/GuiElementText.java": """
package buildcraft.lib.gui.elem;
import buildcraft.lib.gui.*;
import buildcraft.lib.gui.pos.IGuiPosition;
import net.minecraft.network.chat.Component;
import java.util.function.*;
public record GuiElementText(BuildCraftGui gui, IGuiPosition pos, Supplier<Component> txt, IntSupplier colour)
    implements IGuiElement {
    public GuiElementText(BuildCraftGui gui, IGuiPosition pos, Component text, int colour){
        this(gui,pos,()->text,()->colour);
    }
    public void setDropShadow(boolean state){}
    public double getX(){return pos.getX();}
    public double getY(){return pos.getY();}
    public double getWidth(){return new net.minecraft.client.gui.Font().width(txt.get().getString());}
    public double getHeight(){return 9;}
}
""",
    "buildcraft/lib/gui/elem/GuiElementContainerHelp.java": """
package buildcraft.lib.gui.elem;
import buildcraft.lib.gui.*;
import buildcraft.lib.gui.pos.IGuiPosition;
public final class GuiElementContainerHelp implements IGuiElement {
    public static GuiElementContainerHelp last;
    public final BuildCraftGui gui;
    private final IGuiPosition pos;
    public final java.util.List<GuiElementText> elements=new java.util.ArrayList<>();
    public GuiElementContainerHelp(BuildCraftGui gui, IGuiPosition pos){this.gui=gui;this.pos=pos;last=this;}
    public void add(IGuiElement element){elements.add((GuiElementText)element);}
    public double getX(){return pos.getX();}
    public double getY(){return pos.getY();}
    public double getWidth(){return elements.stream().mapToDouble(line->line.getEndX()-getX()).max().orElse(0);}
    public double getHeight(){return elements.stream().mapToDouble(line->line.getEndY()-getY()).max().orElse(0);}
}
""",
    "buildcraft/lib/gui/elem/ToolTip.java": """
package buildcraft.lib.gui.elem;
import net.minecraft.network.chat.Component;
public record ToolTip(Component title) {}
""",
    f"{LEDGER}/HelpLedgerProbe.java": """
package buildcraft.lib.gui.ledger;
import buildcraft.lib.client.sprite.SpriteNineSliced;
import buildcraft.lib.gui.*;
import buildcraft.lib.gui.config.GuiConfigManager;
import buildcraft.lib.gui.elem.ToolTip;
import buildcraft.lib.gui.elem.GuiElementContainerHelp;
import buildcraft.lib.gui.help.ElementHelpInfo;
import buildcraft.lib.gui.help.ElementHelpInfo.HelpPosition;
import buildcraft.lib.gui.pos.GuiRectangle;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import java.util.*;

public class HelpLedgerProbe {
    static int checks;
    static final GuiGraphicsExtractor gfx = new GuiGraphicsExtractor();
    static void expect(boolean b, String m){checks++; if(!b)throw new AssertionError(m);}
    static void settle(LedgerHelp tab){for(int i=0;i<100;i++)tab.tick();}
    static void mouse(BuildCraftGui gui,double x,double y){gui.mouseX=x;gui.mouseY=y;}
    static void render(LedgerHelp tab){tab.drawBackground(gfx,1); tab.drawForeground(gfx,1);}
    static void checkCompact(LedgerHelp tab,String phase){
        expect(tab.getWidth()==Ledger_Neptune.CLOSED_WIDTH, phase+" width "+tab.getWidth());
        expect(tab.getHeight()==Ledger_Neptune.CLOSED_HEIGHT, phase+" height "+tab.getHeight());
        expect(!tab.shouldDrawOpen(),phase+" should not draw a description");
    }
    static void checkIdle(LedgerHelp tab, String phase){
        expect(tab.getWidth()>Ledger_Neptune.CLOSED_WIDTH, phase+" did not open to the title");
        expect(tab.getHeight()==Ledger_Neptune.CLOSED_HEIGHT, phase+" left empty vertical space");
        var page=(GuiElementContainerHelp)tab.getChildElements().get(0);
        expect(page.elements.size()==1 && page.elements.get(0).txt().get().name().equals("Help"), phase+" missing idle title");
    }
    static IGuiElement element(String title, String text, GuiRectangle area){
        return new IGuiElement() {
            public double getX(){return area.getX();}
            public double getY(){return area.getY();}
            public double getWidth(){return area.getWidth();}
            public double getHeight(){return area.getHeight();}
            public void addHelpElements(List<HelpPosition> p){
                p.add(ElementHelpInfo.preTranslated(title,0,text).target(this));
            }
        };
    }
    static int verifyWords(GuiElementContainerHelp page,String title,String body,int width){
        var headings=new StringBuilder(); var description=new StringBuilder();
        int headingCount=0; double lastHeadingBottom=0, firstBodyTop=Double.POSITIVE_INFINITY;
        for(var line:page.elements){
            expect(line.getWidth()<=width,"line wider than available text area");
            if(line.colour().getAsInt()!=0){
                headings.append(line.txt().get().name());
                lastHeadingBottom=line.getEndY();
                headingCount++;
            } else {
                description.append(line.txt().get().name());
                firstBodyTop=Math.min(firstBodyTop,line.getY());
            }
        }
        expect(headings.toString().replace(" ","").equals(title.replace(" ","")),"title text missing or duplicated");
        expect(description.toString().replace(" ","").equals(body.replace(" ","")),"description changed");
        expect(firstBodyTop>lastHeadingBottom,"description overlaps title");
        return headingCount;
    }

    public static void main(String[] args) {
        var gui=new BuildCraftGui();
        var tab=new LedgerHelp(gui,false);
        gui.shownElements.add(tab);
        var large=element("large","Large target help",new GuiRectangle(143,45,65,75));
        var small=element("Robot work-area map for МногострочныйЗаголовок","Small target details",new GuiRectangle(165,65,14,16));
        gui.shownElements.add(large);
        gui.shownElements.add(small);
        gui.left=140; // Screen geometry was unavailable when the tab was constructed.
        mouse(gui,168,70);
        render(tab);
        expect(SpriteNineSliced.outlines==0,"closed mode highlighted controls");
        checkCompact(tab,"closed");

        mouse(gui,130,48);
        tab.onMouseClicked(0);
        tab.tick();
        double firstStep=tab.getWidth();
        expect(firstStep>22,"open animation did not start");
        settle(tab);
        expect(tab.getWidth()>firstStep,"opening snapped to the final size");
        render(tab);
        expect(SpriteNineSliced.outlines==2,"compact inspection mode did not outline controls");
        checkIdle(tab,"inspecting blank area");
        var tips=new ArrayList<ToolTip>();
        tab.addToolTips(tips);
        expect(tips.size()==1 && tips.get(0).title().name().equals("gui.ledger.help.hint"),"idle hint missing");

        mouse(gui,168,70);
        render(tab);
        settle(tab);
        var normalPage=GuiElementContainerHelp.last;
        verifyWords(normalPage,"Help: Robot work-area map for МногострочныйЗаголовок","Small target details",106);
        expect(tab.getWidth()>22 && tab.getHeight()>24,"selected contents did not expand");
        mouse(gui,120,110);
        render(tab);
        settle(tab);
        expect(tab.shouldDrawOpen(),"details did not remain open for reading away from control");

        gui.left=90;
        settle(tab);
        var narrowPage=GuiElementContainerHelp.last;
        expect(narrowPage!=normalPage,"selected help was not reflowed at resized GUI width");
        expect(verifyWords(narrowPage,"Help: Robot work-area map for МногострочныйЗаголовок",
                           "Small target details",56)>verifyWords(normalPage,"Help: Robot work-area map for МногострочныйЗаголовок",
                                                                  "Small target details",106),"narrow heading did not wrap more");
        gui.shownElements.remove(small);
        settle(tab);
        checkIdle(tab,"selected control disappeared");

        mouse(gui,171,80);
        render(tab);
        settle(tab);
        verifyWords(GuiElementContainerHelp.last,"Help: large","Large target help",56);
        mouse(gui,tab.getX()+3,tab.getY()+3);
        tab.onMouseClicked(0);
        tab.tick();
        expect(tab.shouldDrawOpen(),"closing snapped instead of shrinking");
        settle(tab);
        checkCompact(tab,"turned off");
        mouse(gui,tab.getX()+3,tab.getY()+3);
        tab.onMouseClicked(0);
        settle(tab);
        checkIdle(tab,"reopened after clearing the previous page");

        GuiConfigManager.setting.set(true);
        var otherGui=new BuildCraftGui();
        var persisted=new LedgerHelp(otherGui,false);
        otherGui.left=140;
        settle(persisted);
        checkIdle(persisted,"persisted open state");

        var wideGui=new BuildCraftGui();
        var wide=new LedgerHelp(wideGui,true);
        wideGui.right=25;
        String body="A sufficiently long help message for the wide screen";
        wideGui.shownElements.add(element("Wide",body,new GuiRectangle(10,65,14,16)));
        mouse(wideGui,13,70);
        render(wide);
        settle(wide);
        var widePage=GuiElementContainerHelp.last;
        verifyWords(widePage,"Help: Wide",body,261);
        expect(widePage.elements.size()==3,"long description still uses a fixed 150 px cap or lost text");
        expect(wide.getWidth()>150,"wide ledger did not size to its natural content");
        wideGui.right=220;
        render(wide);
        expect(wide.getX()+wide.interpWidth<=318,"shrinking the viewport let the ledger overflow one frame");
        settle(wide);
        expect(wide.getWidth()<=98,"right ledger exceeds the available screen width");
        System.out.println(checks);
    }
}
""",
}


class HelpLedgerInteractionTest(unittest.TestCase):
    def test_idle_versus_selected_with_both_26x_render_layers(self):
        actual = [
            FAMILY / LEDGER / "LedgerHelp.java",
            JAVA / LEDGER / "HelpLedgerLayout.java",
            JAVA / "buildcraft/lib/gui/help/ElementHelpInfo.java",
            JAVA / "buildcraft/lib/expression/api/IExpressionNode.java",
            JAVA / "buildcraft/lib/expression/node/value/NodeConstantDouble.java",
            *sorted((JAVA / "buildcraft/lib/gui/pos").glob("*.java")),
        ]
        for loader, layer in (("NeoForge", FAMILY), ("Fabric", FABRIC)):
            with self.subTest(loader=loader), tempfile.TemporaryDirectory() as temp:
                root = Path(temp)
                for name, body in FIXTURES.items():
                    path = root / name
                    path.parent.mkdir(parents=True, exist_ok=True)
                    path.write_text(body, encoding="utf-8")
                cmd = ["javac", "--release", "17", "-d", temp,
                       *map(str, actual), str(layer / LEDGER / "Ledger_Neptune.java"),
                       *map(str, (root / f for f in FIXTURES))]
                result = subprocess.run(cmd, capture_output=True, text=True)
                self.assertEqual(0, result.returncode, result.stderr)
                result = subprocess.run(["java", "-cp", temp, "buildcraft.lib.gui.ledger.HelpLedgerProbe"],
                                        capture_output=True, text=True)
                self.assertEqual(0, result.returncode, result.stderr)
                self.assertGreaterEqual(int(result.stdout), 15)


if __name__ == "__main__":
    unittest.main()
