/*
 * Copyright (c) 2017 SpaceToad and the BuildCraft team
 * This Source Code Form is subject to the Mozilla Public License, v. 2.0.
 */

import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.regex.Pattern;
import javax.imageio.ImageIO;

/**
 * Recreates the original BuildCraft 7.99.14 AtlasSpriteFluid recoloring.
 * Run from the BCCE root: java scripts/GenerateChristmasTextures.java /path/to/BuildCraft-7.99.14
 */
public class GenerateChristmasTextures {
    private static final String[] HEATS = { "cool", "hot", "searing" };
    private static final String[] FLOW = { "still", "flow" };
    private static final Pattern PALETTE = Pattern.compile("\\\"([a-z_]+)\\\"\\s*,\\s*new Palette\\(0x([a-fA-F0-9]+),\\s*0x([a-fA-F0-9]+)\\)");

    private static int recolor(int rgb, int light, int dark, int alpha) {
        int result = alpha << 24;
        for (int shift = 0; shift < 24; shift += 8) {
            int data = (rgb >> shift) & 255;
            int lo = (dark >> shift) & 255;
            int hi = (light >> shift) & 255;
            result |= ((lo * (256 - data) + hi * data) / 256) << shift;
        }
        return result;
    }

    private static void write(BufferedImage image, Path target) throws Exception {
        Files.createDirectories(target.getParent());
        if (!ImageIO.write(image, "PNG", target.toFile())) throw new IllegalStateException("PNG encoder missing");
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 1) throw new IllegalArgumentException("Expected the original BuildCraft 7.99.14 source root");
        var upstream = Path.of(args[0], "buildcraft_resources/assets/buildcraftenergy/textures/blocks/fluids");
        var textures = Path.of("source-shared/src/main/resources/assets/buildcraftenergy/textures");
        var palettes = Files.readString(Path.of("source-shared/src/main/java/buildcraft/energy/event/ChristmasPetroleum.java"));
        var bucketMask = ImageIO.read(Path.of("source-family-platforms/26.X/fabric/src/main/resources/assets/"
            + "buildcraftenergy/textures/item/fluid_overlays/oil_cool.png").toFile());
        var matcher = PALETTE.matcher(palettes);
        int families = 0;
        while (matcher.find()) {
            String name = matcher.group(1);
            int light = Integer.parseInt(matcher.group(2), 16);
            int dark = Integer.parseInt(matcher.group(3), 16);
            for (int tier = 0; tier < HEATS.length; tier++) {
                for (String flow : FLOW) {
                    var sheet = upstream.resolve("heat_" + tier + "_" + flow + ".png");
                    var input = ImageIO.read(sheet.toFile());
                    var recolored = new BufferedImage(input.getWidth(), input.getHeight(), BufferedImage.TYPE_INT_ARGB);
                    for (int y = 0; y < input.getHeight(); y++) {
                        for (int x = 0; x < input.getWidth(); x++) {
                            // Almost opaque, but stays on the translucent fluid pass in 26.x
                            // so boat water masks also apply to chocolate.
                            recolored.setRGB(x, y, recolor(input.getRGB(x, y), light, dark, 254));
                        }
                    }
                    var output = textures.resolve("blocks/fluids/christmas/" + name + "/" + HEATS[tier] + "_" + flow + ".png");
                    write(recolored, output);
                    Files.copy(Path.of(sheet + ".mcmeta"), Path.of(output + ".mcmeta"), StandardCopyOption.REPLACE_EXISTING);
                    if (flow.equals("still")) {
                        var bucket = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
                        for (int y = 0; y < 16; y++) {
                            for (int x = 0; x < 16; x++) {
                                int alpha = bucketMask.getRGB(x, y) >>> 24;
                                if (alpha != 0) bucket.setRGB(x, y, recolor(input.getRGB(x, y), light, dark, alpha));
                            }
                        }
                        write(bucket, textures.resolve("item/fluid_overlays/christmas/" + name + "_" + HEATS[tier] + ".png"));
                    }
                }
            }
            families++;
        }
        if (families != 10) throw new IllegalStateException("Expected all ten original petroleum palettes; found " + families);
    }
}
