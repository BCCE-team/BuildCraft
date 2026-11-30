/* Copyright (c) 2016 SpaceToad and the BuildCraft team
 * 
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not
 * distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package buildcraft.factory.gui;

import com.mojang.blaze3d.vertex.PoseStack;

import buildcraft.factory.container.ContainerChute;
import buildcraft.lib.gui.GuiBC8;
import buildcraft.lib.gui.GuiIcon;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import buildcraft.lib.gui.help.GuiHelpUtil;

public class GuiChute extends GuiBC8<ContainerChute> {
    //? if <1.21 {
    private static final ResourceLocation TEXTURE_BASE = new ResourceLocation("buildcraftfactory:textures/gui/chute.png");
    //?} else {
    /*?
    private static final ResourceLocation TEXTURE_BASE = ResourceLocation.parse("buildcraftfactory:textures/gui/chute.png");
    ?*/
    //?}
    private static final int SIZE_X = 176, SIZE_Y = 153;
    private static final GuiIcon ICON_GUI = new GuiIcon(TEXTURE_BASE, 0, 0, SIZE_X, SIZE_Y);

    public GuiChute(ContainerChute container, Inventory inv, Component title) {
        //? if <26 {
        super(container, inv, title);
        imageWidth = SIZE_X;
        imageHeight = SIZE_Y;
        //?} else {
        /*?
        super(container, inv, title, SIZE_X, SIZE_Y);
        ?*/
        //?}
        GuiHelpUtil.addSlots(mainGui, 62, 18, 3, 1, "buildcraft.help.chute.inventory.title", 0xFF_88_CC_88, "buildcraft.help.chute.inventory.desc");
        GuiHelpUtil.addSlot(mainGui, 80, 36, "buildcraft.help.chute.buffer.title", 0xFF_66_AA_FF, "buildcraft.help.chute.buffer.desc");
    }

    @Override
	protected void drawBackgroundLayer(PoseStack pose, int mouseX, int mouseY, float partialTicks) {
        //? if <1.20 {
        ICON_GUI.drawAt(pose, mainGui.rootElement);
        //?} else {
        /*?
        ICON_GUI.drawAt(getActiveGraphics(), mainGui.rootElement);
        ?*/
        //?}
    }
}
