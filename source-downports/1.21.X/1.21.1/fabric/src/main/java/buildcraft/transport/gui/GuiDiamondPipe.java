/*
 * Copyright (c) 2017 SpaceToad and the BuildCraft team
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not
 * distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/
 */

package buildcraft.transport.gui;

import com.mojang.blaze3d.vertex.PoseStack;

import buildcraft.lib.BCLibConfig;
import buildcraft.lib.gui.GuiBC8;
import buildcraft.lib.gui.GuiIcon;
import buildcraft.transport.container.ContainerDiamondPipe;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import buildcraft.lib.compat.neoforge263.items.IItemHandler;
import buildcraft.lib.gui.help.GuiHelpUtil;

public class GuiDiamondPipe extends GuiBC8<ContainerDiamondPipe> {
    private static final ResourceLocation TEXTURE = ResourceLocation.parse("buildcrafttransport:textures/gui/filter.png");
    private static final ResourceLocation TEXTURE_CB = ResourceLocation.parse("buildcrafttransport:textures/gui/filter_cb.png");
    private static final int SIZE_X = 175, SIZE_Y = 225;
    private static final GuiIcon ICON_GUI = new GuiIcon(TEXTURE, 0, 0, SIZE_X, SIZE_Y);
    private static final GuiIcon ICON_GUI_CB = new GuiIcon(TEXTURE_CB, 0, 0, SIZE_X, SIZE_Y);

    Inventory playerInventory;
    IItemHandler filterInventory;

    public GuiDiamondPipe(ContainerDiamondPipe container, Inventory inv, Component title) {
        super(container, inv, title);
        this.playerInventory = inv;
        this.filterInventory = container.filters;
        imageWidth = SIZE_X;
        imageHeight = SIZE_Y;
        GuiHelpUtil.addSlots(mainGui, 8, 18, 9, 6, "buildcraft.help.pipe.diamond.filters.title", 0xFF_66_AA_FF, "buildcraft.help.pipe.diamond.filters.desc");
    }

    @Override
    protected void drawForegroundLayer(PoseStack pose, int mouseX, int mouseY) {
        GuiGraphics guiGraphics = getActiveGraphics();
        Component string = Component.translatable("gui.pipes.emerald.title");
        double titleX = mainGui.rootElement.getX() + 8;
        double titleY = mainGui.rootElement.getY() + 6;
        guiGraphics.drawString(font, string, (int) titleX, (int) titleY, 0x404040, false);

        double invY = mainGui.rootElement.getY() + imageHeight - 97;
        guiGraphics.drawString(font, Component.translatable("gui.inventory"), (int) titleX, (int) invY, 0x404040, false);
    }

    @Override
    protected void drawBackgroundLayer(PoseStack pose, int mouseX, int mouseY, float partialTicks) {
        GuiGraphics guiGraphics = getActiveGraphics();
        if (BCLibConfig.colourBlindMode) {
            ICON_GUI_CB.drawAt(guiGraphics, mainGui.rootElement);
        } else {
            ICON_GUI.drawAt(guiGraphics, mainGui.rootElement);
        }
    }
}
