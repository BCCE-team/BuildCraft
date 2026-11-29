"""Exercise the actual old Fabric screen-bounds adapter and atlas mapping.

API doubles test local behavior, not Minecraft network or GPU integration.
"""
from pathlib import Path
import subprocess
import tempfile


def run_java(sources, main):
    with tempfile.TemporaryDirectory(prefix='bc1201-gui-') as tmp:
        root = Path(tmp)
        files = []
        for name, body in sources.items():
            p = root / name
            p.parent.mkdir(parents=True, exist_ok=True)
            p.write_text(body, encoding='utf-8')
            files.append(str(p))
        result = subprocess.run(['javac', '--release', '17', '-d', str(root), *files], capture_output=True, text=True, timeout=40)
        if result.returncode:
            raise AssertionError(result.stderr)
        result = subprocess.run(['java', '-cp', str(root), main], capture_output=True, text=True, timeout=25)
        if result.returncode:
            raise AssertionError(result.stdout + result.stderr)
        print(result.stdout.strip())


def exercise_screen_bounds(java):
    method = (java / 'buildcraft/lib/gui/BuildCraftGui.java').read_text()
    method = method[method.index('    public static IGuiArea createWindowedArea('):]
    method = method[:method.index('\n    }') + len('\n    }')]
    stubs = {
        'net/minecraft/network/chat/Component.java': 'package net.minecraft.network.chat; public class Component {}',
        'net/minecraft/world/entity/player/Inventory.java': 'package net.minecraft.world.entity.player; public class Inventory {}',
        'net/minecraft/world/inventory/AbstractContainerMenu.java': 'package net.minecraft.world.inventory; public class AbstractContainerMenu {}',
        'net/minecraft/client/gui/screens/inventory/AbstractContainerScreen.java': '''package net.minecraft.client.gui.screens.inventory;
        import net.minecraft.network.chat.Component; import net.minecraft.world.entity.player.Inventory; import net.minecraft.world.inventory.AbstractContainerMenu;
        public abstract class AbstractContainerScreen<T extends AbstractContainerMenu> {
          // Access widened in the real target by buildcraft.accesswidener.
          public int leftPos=0,topPos=0,imageWidth=176,imageHeight=166;
          protected AbstractContainerScreen(T menu, Inventory inv, Component title){}
        }''',
        'ScreenProbe.java': '''import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
        import net.minecraft.world.inventory.AbstractContainerMenu;
        import buildcraft.lib.compat.minecraft.gui.BCContainerScreen;
        import java.util.function.IntSupplier;
        public class ScreenProbe {
          record IGuiArea(IntSupplier x,IntSupplier y,IntSupplier w,IntSupplier h) {
            static IGuiArea create(IntSupplier x,IntSupplier y,IntSupplier w,IntSupplier h){return new IGuiArea(x,y,w,h);}
          }
          // These screens do not inherit BCContainerScreen (like GuiBC8 and ScreenReplacer).
          static class NativeScreen extends AbstractContainerScreen<AbstractContainerMenu> {NativeScreen(){super(null,null,null);}}
          static class WrapperScreen extends BCContainerScreen<AbstractContainerMenu> {WrapperScreen(){super(null,null,null);}}
          static int checks;
          static void verify(AbstractContainerScreen<?> screen){
            IGuiArea area=createWindowedArea(screen);
            check(area,0,0,176,166);
            screen.leftPos=8;screen.topPos=9;screen.imageWidth=240;screen.imageHeight=190;
            check(area,8,9,240,190);
          }
          static void check(IGuiArea a,int x,int y,int w,int h){
            if(a.x().getAsInt()!=x||a.y().getAsInt()!=y||a.w().getAsInt()!=w||a.h().getAsInt()!=h)throw new AssertionError("incorrect screen bounds");checks+=4;
          }
          public static void main(String[] args){verify(new NativeScreen());verify(new WrapperScreen());System.out.println("Legacy GUI bounds: "+checks+" Java assertions PASS");}
        ''' + method + '\n}',
    }
    path = 'buildcraft/lib/compat/minecraft/gui/BCContainerScreen.java'
    stubs[path] = (java / path).read_text()
    run_java(stubs, 'ScreenProbe')


def exercise_fluid_uv(code):
    enum = code[code.index('    private enum TexMap {'):code.index('    public static class TankSize {')]
    run_java({'FluidProbe.java': '''public class FluidProbe {
    static boolean invertU,invertV;
    static final Sprite sprite=new Sprite();static final Vertex vertex=new Vertex();
    static class Sprite {float getU(double x){return (float)(0.25+x/64);} float getV(double y){return (float)(0.5+y/64);}}
    static class Vertex{float u,v;void texf(float u,float v){this.u=u;this.v=v;}}
    static int checks;
    static void check(TexMap map,double x,double y,double z,double u,double v){map.apply(x,y,z);if(Math.abs(vertex.u-u)>1e-6||Math.abs(vertex.v-v)>1e-6)throw new AssertionError(map+" "+vertex.u+","+vertex.v);checks++;}
    public static void main(String[] args){
      check(TexMap.XY,0,0,0,.25,.5);check(TexMap.XY,1,1,0,.5,.75);
      check(TexMap.XZ,.5,.75,1,.375,.75);check(TexMap.ZY,0,.25,.75,.4375,.5625);
      invertU=true;invertV=true;check(TexMap.XY,.25,.75,0,.4375,.5625);
      System.out.println("Legacy fluid atlas: "+checks+" Java assertions PASS");
    }
''' + enum + '}\n'}, 'FluidProbe')
