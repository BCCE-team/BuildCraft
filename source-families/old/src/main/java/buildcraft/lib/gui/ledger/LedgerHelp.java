/*
 * Copyright (c) 2017 SpaceToad and the BuildCraft team
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not
 * distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/
 */

package buildcraft.lib.gui.ledger;

import java.util.ArrayList;
import java.util.List;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
//? if >=1.20 {
/*?
import net.minecraft.client.gui.GuiGraphics;
?*/
//?}

import buildcraft.lib.internal.core.render.ISprite;
import buildcraft.lib.BCLibSprites;
import buildcraft.lib.client.sprite.SpriteNineSliced;
import buildcraft.lib.expression.api.IVariableNode.IVariableNodeBoolean;
import buildcraft.lib.gui.BuildCraftGui;
import buildcraft.lib.gui.GuiIcon;
import buildcraft.lib.gui.IGuiElement;
import buildcraft.lib.gui.config.GuiConfigManager;
import buildcraft.lib.gui.elem.GuiElementContainerHelp;
import buildcraft.lib.gui.elem.ToolTip;
import buildcraft.lib.gui.help.ElementHelpInfo;
import buildcraft.lib.gui.help.ElementHelpInfo.HelpPosition;
import buildcraft.lib.gui.pos.IGuiArea;
import buildcraft.lib.misc.GuiUtil;
import buildcraft.lib.misc.RenderUtil;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

public class LedgerHelp extends Ledger_Neptune {

    private static final SpriteNineSliced[][] SPRITE_HELP_SPLIT = new SpriteNineSliced[2][2];

    static {
        SPRITE_HELP_SPLIT[0][0] =
            GuiUtil.slice(GuiUtil.subRelative(BCLibSprites.HELP_SPLIT, 0, 0, 8, 8, 16), 2, 2, 6, 6, 8);
        SPRITE_HELP_SPLIT[0][1] =
            GuiUtil.slice(GuiUtil.subRelative(BCLibSprites.HELP_SPLIT, 0, 8, 8, 8, 16), 2, 2, 6, 6, 8);
        SPRITE_HELP_SPLIT[1][0] =
            GuiUtil.slice(GuiUtil.subRelative(BCLibSprites.HELP_SPLIT, 8, 0, 8, 8, 16), 2, 2, 6, 6, 8);
        SPRITE_HELP_SPLIT[1][1] =
            GuiUtil.slice(GuiUtil.subRelative(BCLibSprites.HELP_SPLIT, 8, 8, 8, 8, 16), 2, 2, 6, 6, 8);
    }

    @Override
    protected boolean fitToScreen() {
        return true;
    }

    private final IVariableNodeBoolean inspectionEnabled;
    private HelpPosition selected = null;
    private GuiElementContainerHelp page;
    private int pageTextWidth;
    private boolean foundAny = false;

    public LedgerHelp(BuildCraftGui gui, boolean expandPositive) {
        super(gui, 0xFF_CC_99_FF, expandPositive);
        // A newly constructed screen does not have a usable anchor yet.
        setPage(null, Integer.MAX_VALUE);

        ResourceLocation id = new ResourceLocation("buildcraftlib:base");
        inspectionEnabled = GuiConfigManager.getOrAddBoolean(id, "ledger.help.is_open", false);
        setOpenProperty(inspectionEnabled);
    }

    @Override
    public void tick() {
        super.tick();
        if (!inspectionEnabled.evaluate()) {
            // Keep the last page visible while the tab animates shut.
            if (selected != null && !shouldDrawOpen()) {
                setPage(null, availableHelpTextWidth());
            }
            return;
        }

        int width = availableHelpTextWidth();
        List<HelpPosition> positions = collectHelpPositions();
        foundAny = !positions.isEmpty();
        HelpPosition replacement = selected == null ? null
            : positions.stream().filter(this::sameTargetAsSelected).findFirst().orElse(null);
        boolean changedPage = replacement == null ? selected != null : !sameContent(replacement, selected);
        if (width != pageTextWidth || changedPage) {
            setPage(replacement, width);
        } else {
            // Retain the current provider instance without rebuilding unchanged rows.
            selected = replacement;
        }
    }

    @Override
    //? if <1.20 {
    protected void drawIcon(PoseStack pose, double x, double y) {
    //?} else {
    /*?
    protected void drawIcon(GuiGraphics guiGraphics, double x, double y) {
    ?*/
    //?}
        foundAny = !collectHelpPositions().isEmpty();
        ISprite sprite = foundAny ? BCLibSprites.HELP : BCLibSprites.WARNING_MINOR;
        //? if <1.20 {
        GuiIcon.draw(pose, sprite, x, y, x + 16, y + 16);
        //?} else {
        /*?
        GuiIcon.draw(guiGraphics, sprite, x, y, x + 16, y + 16);
        ?*/
        //?}
    }

    @Override
    //? if <1.20 {
    public void drawForeground(PoseStack pose, float partialTicks) {
        super.drawForeground(pose, partialTicks);
    //?} else {
    /*?
    public void drawForeground(GuiGraphics guiGraphics, float partialTicks) {
        PoseStack pose = guiGraphics.pose();
        super.drawForeground(guiGraphics, partialTicks);
    ?*/
    //?}
        RenderSystem.enableBlend();
        if (!inspectionEnabled.evaluate()) {
            return;
        }

        List<HelpPosition> positions = collectHelpPositions();
        foundAny = !positions.isEmpty();

        // Small controls take precedence over enclosing panels. This matters in JSON GUIs where
        // the Filler's pattern area surrounds separate invert/excavate parameter buttons.
        HelpPosition hovered = null;
        double smallest = Double.POSITIVE_INFINITY;
        for (HelpPosition info : positions) {
            if (info.target.contains(gui.mouse)) {
                double area = info.target.getWidth() * info.target.getHeight();
                if (area < smallest) {
                    smallest = area;
                    hovered = info;
                }
            }
        }
        if (hovered != null && (!sameTarget(hovered, selected) || !sameContent(hovered, selected))) {
            setPage(hovered, availableHelpTextWidth());
        }

        for (HelpPosition info : positions) {
            IGuiArea rect = info.target;
            boolean isHovered = rect.contains(gui.mouse);
            boolean isSelected = sameTarget(info, selected);
            SpriteNineSliced split = SPRITE_HELP_SPLIT[isHovered ? 1 : 0][isSelected ? 1 : 0];
            RenderUtil.setGLColorFromInt(info.info.colour);
            split.draw(pose, rect);
        }
        RenderSystem.setShaderColor(1, 1, 1, 1);
    }

    private List<HelpPosition> collectHelpPositions() {
        List<HelpPosition> positions = new ArrayList<>();
        for (IGuiElement element : gui.shownElements) {
            if (element != this) {
                element.addHelpElements(positions);
            }
        }
        return positions;
    }

    private void setPage(HelpPosition info, int textWidth) {
        selected = info;
        pageTextWidth = textWidth;
        page = new GuiElementContainerHelp(gui, positionLedgerInnerStart);
        if (info == null) {
            title = Component.translatable("gui.ledger.help");
            ElementHelpInfo.addHeading(page, textWidth, title, getTitleColour());
        } else {
            title = Component.translatable("gui.ledger.help.selected", info.info.getLocalizedTitle());
            info.info.addGuiElements(page, textWidth, title, getTitleColour());
        }
        openElements.clear();
        openElements.add(page);
        calculateMaxSize();
    }

    @Override
    public void calculateMaxSize() {
        // Measure the page locally, independent of the screen anchor and the animation.
        double left = (expandPositive ? 2 : LEDGER_GAP) + 16 + LEDGER_GAP;
        maxWidth = page == null ? CLOSED_WIDTH
            : Math.max(CLOSED_WIDTH, left + page.getWidth() + LEDGER_GAP * 2);
        maxHeight = page == null ? CLOSED_HEIGHT
            : Math.max(CLOSED_HEIGHT, page.getHeight() + LEDGER_GAP * 3);
    }

    @Override
    public void addToolTips(List<ToolTip> tooltips) {
        if (inspectionEnabled.evaluate() && selected == null && contains(gui.mouse)) {
            tooltips.add(new ToolTip(Component.translatable("gui.ledger.help.hint")));
        } else {
            super.addToolTips(tooltips);
        }
    }

    private boolean sameTargetAsSelected(HelpPosition other) {
        return sameTarget(other, selected);
    }

    private static boolean sameTarget(HelpPosition a, HelpPosition b) {
        return a != null && b != null &&
            a.info.title.equals(b.info.title) &&
            a.target.getX() == b.target.getX() &&
            a.target.getY() == b.target.getY() &&
            a.target.getWidth() == b.target.getWidth() &&
            a.target.getHeight() == b.target.getHeight();
    }

    private static boolean sameContent(HelpPosition a, HelpPosition b) {
        return sameTarget(a, b) && a.info.contentSignature().equals(b.info.contentSignature());
    }
}
