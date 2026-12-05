package buildcraft.lib.gui;

import java.util.ArrayList;
import java.util.List;

import buildcraft.lib.gui.ledger.Ledger_Neptune;
import buildcraft.lib.gui.statement.GuiElementStatementSource;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.util.Mth;

/** Live logical screen-space bounds for JEI; independent of the optional JEI API. */
public final class GuiJeiExclusions {
    // One 18px ingredient cell plus JEI's usual 6px margins on both sides.
    private static final int MIN_FREE_SIDEBAR_WIDTH = 30;

    private GuiJeiExclusions() {}

    public static List<Rect2i> collect(BuildCraftGui gui) {
        int screenWidth = gui.gui.width;
        int screenHeight = gui.gui.height;
        if (screenWidth <= 0 || screenHeight <= 0) return List.of();

        List<Rect2i> areas = new ArrayList<>();
        IMenuElement menu = gui.currentMenu;
        for (IGuiElement element : gui.shownElements) {
            if (element != menu && (element instanceof Ledger_Neptune || element instanceof GuiElementStatementSource<?>)) {
                addArea(areas, element, gui, screenWidth, screenHeight);
            }
        }
        // Statement variant/parameter popups are not part of shownElements.
        if (menu != null) {
            addArea(areas, menu, gui, screenWidth, screenHeight);
        }
        return areas;
    }

    private static void addArea(List<Rect2i> areas, IGuiElement element, BuildCraftGui gui, int screenWidth, int screenHeight) {
        double width = element.getWidth();
        double height = element.getHeight();
        // The statement dragger advertises a zero-size area. Do not turn it into an exclusion.
        if (!(width > 0 && height > 0) || !Double.isFinite(width) || !Double.isFinite(height)) return;
        double left = element.getX();
        double top = element.getY();
        double right = left + width;
        double bottom = top + height;
        if (!Double.isFinite(left) || !Double.isFinite(top) || !Double.isFinite(right) || !Double.isFinite(bottom)) return;

        // The GUI coordinates are already scaled logical pixels, exactly as JEI expects.
        // Clip to the actual Screen size, rather than passing negative/off-screen coordinates.
        int x = Mth.floor(Math.max(0, Math.min(screenWidth, left - 1)));
        int y = Mth.floor(Math.max(0, Math.min(screenHeight, top - 1)));
        int endX = Mth.ceil(Math.max(0, Math.min(screenWidth, right + 1)));
        int endY = Mth.ceil(Math.max(0, Math.min(screenHeight, bottom + 1)));
        if (endX <= x || endY <= y) return;

        // On narrow layouts there may not be room for even one ingredient column beyond a
        // statement palette. Reserve its occupied rows all the way to that screen edge.
        // Leave the rows above/below the palette, and wider layouts, available to JEI.
        if (element instanceof GuiElementStatementSource<?>) {
            double guiLeft = gui.rootElement.getX();
            double guiRight = guiLeft + gui.rootElement.getWidth();
            if (right <= guiLeft + 1 && x < MIN_FREE_SIDEBAR_WIDTH) {
                x = 0;
            } else if (left >= guiRight - 1 && screenWidth - endX < MIN_FREE_SIDEBAR_WIDTH) {
                endX = screenWidth;
            }
        }
        areas.add(new Rect2i(x, y, endX - x, endY - y));
    }
}
