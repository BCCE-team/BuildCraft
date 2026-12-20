/*
 * Copyright (c) 2017 SpaceToad and the BuildCraft team
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not
 * distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/
 */

package buildcraft.lib.gui.help;

import java.util.List;

import buildcraft.lib.gui.BuildCraftGui;
import buildcraft.lib.gui.IGuiElement;
import buildcraft.lib.gui.elem.GuiElementContainerHelp;
import buildcraft.lib.gui.elem.GuiElementText;
import buildcraft.lib.gui.pos.IGuiArea;
import buildcraft.lib.misc.LocaleUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;

/** Defines some information used when displaying help text about a specific {@link IGuiElement}. If you want to display
 * help at a particular position, but the target is not an {@link IGuiElement} then you should use
 * {@link DummyHelpElement}. */
public class ElementHelpInfo {
    private static final int HELP_WRAP_WIDTH = 150;

    public final String title;
    public final int colour;
    public final String[] localeKeys;
    public final boolean preTranslated;

    public ElementHelpInfo(String title, int colour, String... localeKeys) {
        this(title, colour, false, localeKeys);
    }

    public ElementHelpInfo(String title, int colour, boolean preTranslated, String... localeKeys) {
        this.title = title;
        this.colour = colour;
        this.localeKeys = localeKeys;
        this.preTranslated = preTranslated;
    }

    public static ElementHelpInfo preTranslated(String title, int colour, String... lines) {
        return new ElementHelpInfo(title, colour, true, lines);
    }
    public final HelpPosition target(IGuiArea target) {
        return new HelpPosition(this, target);
    }
    public Component getLocalizedTitle() {
        return Component.literal(resolve(title));
    }

    /**
     * Stable description of the currently rendered help text. Dynamic help providers
     * may create a new ElementHelpInfo each frame; the help ledger uses this value
     * to refresh the selected page only when its visible content actually changes.
     */
    public String contentSignature() {
        StringBuilder builder = new StringBuilder(title).append('\0').append(preTranslated);
        for (String line : localeKeys) {
            builder.append('\0').append(line);
        }
        return builder.toString();
    }
    public void addGuiElements(GuiElementContainerHelp container) {
        addGuiElements(container, HELP_WRAP_WIDTH);
    }

    /** Wrap to the width actually available beside the open help ledger. */
    public void addGuiElements(GuiElementContainerHelp container, int wrapWidth) {
        addGuiElements(container, wrapWidth, null, 0);
    }

    /** Lay out the heading and description together so additional heading lines reserve space. */
    public void addGuiElements(GuiElementContainerHelp container, int wrapWidth, Component heading, int headingColour) {
        BuildCraftGui gui = container.gui;
        Font font = Minecraft.getInstance().font;
        int width = Math.max(10, wrapWidth);
        int y = 20;
        if (heading != null) {
            y = Math.max(y, addHeading(container, width, heading, headingColour) + 7);
        }
        for (String key : localeKeys) {
            if (key == null) {
                y += font.lineHeight + 5;
                continue;
            }

            String localized = resolve(key);
            for (String rawLine : localized.split("\\n", -1)) {
                if (rawLine.isEmpty()) {
                    y += font.lineHeight + 5;
                    continue;
                }
                for (String line : wrap(rawLine, font, width)) {
                    GuiElementText elemText = new GuiElementText(gui, container.offset(0, y), Component.literal(line), 0);
                    container.add(elemText);
                    y += elemText.getHeight() + 5;
                }
            }
        }
    }
    /** Draw the heading on its own for the open ledger before any control is selected. */
    public static int addHeading(GuiElementContainerHelp container, int wrapWidth, Component heading, int colour) {
        Font font = Minecraft.getInstance().font;
        int y = 3;
        for (String paragraph : heading.getString().split("\\n", -1)) {
            for (String line : wrap(paragraph, font, Math.max(10, wrapWidth))) {
                GuiElementText text = new GuiElementText(container.gui, container.offset(0, y), Component.literal(line), colour);
                text.setDropShadow(true);
                container.add(text);
                y += font.lineHeight + 1;
            }
        }
        return y;
    }

    private String resolve(String keyOrText) {
        if (keyOrText == null) {
            return "";
        }
        if (preTranslated) {
            return keyOrText;
        }
        String localized = LocaleUtil.localize(keyOrText);
        if (!localized.equals(keyOrText)) {
            return localized;
        }
        // Plain English/Russian strings are valid help text too. Only prettify obvious missing translation keys.
        if (looksLikeTranslationKey(keyOrText)) {
            return humanizeMissingKey(keyOrText);
        }
        return keyOrText;
    }

    private static boolean looksLikeTranslationKey(String value) {
        return value.indexOf('.') >= 0 && value.indexOf(' ') < 0;
    }

    private static String humanizeMissingKey(String key) {
        int idx = key.lastIndexOf('.');
        String tail = idx >= 0 ? key.substring(idx + 1) : key;
        if (tail.isEmpty()) {
            return key;
        }
        tail = tail.replace('_', ' ').replace('-', ' ');
        return Character.toUpperCase(tail.charAt(0)) + tail.substring(1);
    }

    private static List<String> wrap(String line, Font font, int width) {
        java.util.ArrayList<String> out = new java.util.ArrayList<>();
        String remaining = line;
        while (font.width(remaining) > width) {
            String prefix = font.plainSubstrByWidth(remaining, width);
            int split = prefix.lastIndexOf(' ');
            if (split > 0) {
                prefix = prefix.substring(0, split);
            }
            if (prefix.isEmpty()) {
                prefix = remaining.substring(0, remaining.offsetByCodePoints(0, 1));
            }
            out.add(prefix);
            remaining = remaining.substring(prefix.length()).stripLeading();
        }
        out.add(remaining);
        return out;
    }

    /** Stores an {@link ElementHelpInfo} information, as well as the target area which the help element relates to. */
    public static final class HelpPosition {
        public final ElementHelpInfo info;
        public final IGuiArea target;

        private HelpPosition(ElementHelpInfo info, IGuiArea target) {
            this.info = info;
            this.target = target;
        }
    }
}
