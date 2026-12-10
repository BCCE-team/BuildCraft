"""26.4 compiler-driven API migration (both loaders, forward only)."""
from __future__ import annotations

import re


def migrate_compile_calls(text: str, *, relative: str, platform: str) -> str:
    # Vanilla 26.4 removed Mth.clamp in favor of java.lang.Math.clamp.
    text = text.replace('Mth.clamp(', 'Math.clamp(')
    text = text.replace('com.mojang.renderpearl.api.vertex.VertexFormat', 'com.mojang.blaze3d.vertex.VertexFormat')
    text = re.sub(r'new KeyEvent\((\w+,\s*\w+,\s*(?:\w+|0))\)', r'new KeyEvent(\1, false)', text)
    text = text.replace('.isHoveredOrFocused()', '.isHighlighted()')
    # Only the vanilla edit fields use AbstractWidget.visible; BC's own widgets
    # have a distinct visibility contract and must not be rewritten.
    text = re.sub(r'\b(searchBox|nameField|renameField)\.visible\s*=\s*(true|false)\s*;', r'\1.setVisible(\2);', text)
    text = re.sub(r'\b(searchBox|nameField|renameField)\.visible\b', r'\1.isVisible()', text)
    text = re.sub(r'\b(nameField|searchBox|renameField)\.extractWidgetRenderState\((getActiveGraphics\(\)|\w+)\s*,\s*\w+\s*,\s*\w+\s*,\s*(?:0|\w+)\)', r'\1.extractWidgetRenderState(\2)', text)
    # New persistence callbacks provide only HolderGetter.Provider. Keep that
    # context rather than casting to a lookup or falling back to another world.
    if 'HolderLookup.Provider' in text:
        text = text.replace('HolderLookup.Provider', 'HolderGetter.Provider')
        if 'import net.minecraft.core.HolderLookup;' in text:
            text = text.replace('import net.minecraft.core.HolderLookup;', 'import net.minecraft.core.HolderLookup;\nimport net.minecraft.core.HolderGetter;')
    text = text.replace('buffer.registryAccess()', 'buffer.registries()') if relative.endswith('/MessageGuideRecipeDisplays.java') else text
    text = text.replace('buffer.registries());', 'buffer.registries(), buffer.ids());') if relative.endswith('/MessageGuideRecipeDisplays.java') else text
    if relative.endswith('/FakeWorld.java'):
        text = re.sub(r'\n\s*true,\s*\n\s*BiomeManager\.obfuscateSeed\(0\),', '', text)
        text = text.replace('import net.minecraft.world.level.biome.BiomeManager;\n', '')
    text = text.replace('getUncachedNoiseBiome(', 'getUncachedBiome(')
    # 26.4's uncached biome coordinates are block coordinates, not quart coordinates.
    if relative.endswith('/OilGenerator.java'):
        text = re.sub(r'QuartPos\.fromBlock\(([^()]*)\)', r'\1', text) if 'getUncachedBiome(' in text else text
    if relative.endswith('/OilStructure.java'):
        text = re.sub(r'ServerLevel level = world\.getLevel\(\);\s*return level\.getChunkSource\(\)\.getGenerator\(\)\.getBaseHeight\(\s*x,\s*z,\s*Heightmap\.Types\.WORLD_SURFACE_WG,\s*level,\s*level\.getChunkSource\(\)\.randomState\(\)\s*\) - 1;', 'if (!world.hasChunk(x >> 4, z >> 4)) return Integer.MIN_VALUE;\n        return world.getHeight(Heightmap.Types.WORLD_SURFACE_WG, x, z) - 1;', text)
        text = text.replace('int maxSurfaceY = spotSurfaceY + MAX_SURFACE_RISE_ABOVE_SPOT;', 'if (spotSurfaceY == Integer.MIN_VALUE) return;\n            int maxSurfaceY = spotSurfaceY + MAX_SURFACE_RISE_ABOVE_SPOT;')
    if relative.endswith('/SingleSpriteSet.java'):
        text = text.replace('    public TextureAtlasSprite first()', '    @Override public int size() { return 1; }\n\n    public TextureAtlasSprite first()')
    if relative.endswith('/RenderTickListener.java'):
        text = text.replace('displayer.addLine(line);', 'displayer.addToGroup(net.minecraft.client.gui.components.debug.DebugGroups.MISC, line);')
    # Use state-based fluid tag tests; do not broaden them to any fluid.
    text = re.sub(r'\b(fluid|tested)\.is\((?=tag\b|(?:net\.minecraft\.tags\.)?TagKey\.create\()', r'\1.defaultFluidState().is(', text)
    if relative.endswith('/BCFluid.java'):
        text = text.replace('canPlaceLiquid(null, p_75973_, p_75974_, p_75975_, p_75976_)', 'canPlaceLiquid(null, p_75973_, p_75974_, p_75975_, p_75976_.defaultFluidState())')
    if relative.endswith('/BuildCraftJeiPlugin.java'):
        text = text.replace('sanitizeJeiText(text.getString())', 'sanitizeJeiText(text.getString(Integer.MAX_VALUE))')
    if relative.endswith('/BlockUtil.java'):
        text = text.replace('Block.getDrops(state, world, pos, world.getBlockEntity(pos))', 'Block.getDrops(state, world, pos, world.getBlockEntity(pos), null, net.minecraft.world.item.ItemStack.EMPTY)')
    if relative.endswith('/ElementTypeDrawnStack.java'):
        text = text.replace('GsonHelper.getAsItem(json.json, "id").value()', 'net.minecraft.core.registries.BuiltInRegistries.ITEM.getOptional(net.minecraft.resources.Identifier.parse(GsonHelper.getAsString(json.json, "id"))).orElseThrow(() -> new com.google.gson.JsonSyntaxException("Unknown item: " + GsonHelper.getAsString(json.json, "id")))')
    if relative.endswith('/PipeRecipe.java'):
        text = text.replace('return stainedGlass.getColor();', '''for (DyeColor dye : DyeColor.values()) {
                var reference = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getValue(
                    net.minecraft.resources.Identifier.withDefaultNamespace(dye.getName() + "_stained_glass"));
                if (reference instanceof StainedGlassBlock vanilla && vanilla.getColor() == stainedGlass.getColor()) return dye;
            }
            return null;''')
    # Preserve the old BC text/palette colours (server-safe, unlike sign renderer).
    text = re.sub(r'(DyeColor\.byId\([^()]*\)|\bcolour)\.getTextColor\(\)', r'buildcraft.lib.compat.minecraft.BCColor264.textColor(\1)', text)
    if relative.endswith('/GuiSpriteRender2612.java'):
        text = text.replace('texture.getTextureView()', 'texture.textureView()').replace('texture.getSampler()', 'texture.sampler()')
    # GuiBC8 custom tooltips are drawn after vanilla slots; ContainerScreenBase
    # must draw its own component tips explicitly now the vanilla hook is gone.
    if relative.endswith('/GuiBC8.java'):
        text = re.sub(r'    protected void extractTooltip\(GuiGraphicsExtractor guiGraphics, int mouseX, int mouseY\) \{.*?\n    \}\n', '''    /** Extra BuildCraft tooltips; native slot tooltips are now handled by SlotWidget. */
    protected void extractTooltip(GuiGraphicsExtractor guiGraphics, int mouseX, int mouseY) {
    }
''', text, flags=re.S)
        text = text.replace('            mainGui.drawTooltips(guiGraphics);', '''            if (mainGui.currentMenu == null || !mainGui.currentMenu.shouldFullyOverride()) {
                extractTooltip(guiGraphics, mouseX, mouseY);
            }
            mainGui.drawTooltips(guiGraphics);''')
        text = text.replace('super.extractContents(guiGraphics);', '''if (mainGui.currentMenu != null && mainGui.currentMenu.shouldFullyOverride()) {
            guiGraphics.extractWithoutMouse(() -> super.extractContents(guiGraphics));
        } else {
            super.extractContents(guiGraphics);
        }''')
    if relative.endswith('/ContainerScreenBase.java'):
        text = text.replace('    @Override\n    protected void extractTooltip(', '    protected void extractTooltip(')
        text = text.replace('        super.extractTooltip(guiGraphics, x, y);\n', '')
        # Invoke AFTER component drawing, not in the old vanilla tooltip hook.
        text = re.sub(r'(    public void extractRenderState\(GuiGraphicsExtractor guiGraphics\) \{.*?)(\n    \}\n)', r'\1\n        BCGraphics.nextLayer(guiGraphics);\n        extractTooltip(guiGraphics, mouseX, mouseY);\2', text, count=1, flags=re.S)
        if 'extractTooltip(guiGraphics, mouseX, mouseY);' not in text:
            text = text.replace('    public void extractContents(GuiGraphicsExtractor guiGraphics)', """    @Override
    public void extractRenderState(GuiGraphicsExtractor guiGraphics) {
        super.extractRenderState(guiGraphics);
        int mouseX = guiGraphics.mouseX();
        int mouseY = guiGraphics.mouseY();
        BCGraphics.nextLayer(guiGraphics);
        extractTooltip(guiGraphics, mouseX, mouseY);
    }

    public void extractContents(GuiGraphicsExtractor guiGraphics)""", 1)
    return text


def migrate_sounds_and_textures(text: str, *, relative: str, platform: str) -> str:
    if relative.endswith('/BlockWaterGel.java'):
        text = text.replace('import net.minecraft.world.level.block.SoundType;', 'import net.minecraft.world.level.block.sounds.BlockSoundSet;\nimport net.minecraft.world.level.block.sounds.BlockSoundSets;')
        text = text.replace('import net.neoforged.neoforge.common.util.DeferredSoundType;\n', '')
        text = text.replace('import net.minecraft.sounds.SoundEvents;\n', '')
        text = text.replace('public final SoundType soundType;', 'public final net.minecraft.resources.ResourceKey<BlockSoundSet> soundType;')
        text = re.sub(r'this\.soundType = new (?:Deferred)?SoundType\(//.*?\n\s*\);', '''this.soundType = net.minecraft.resources.ResourceKey.create(
                net.minecraft.core.registries.Registries.BLOCK_SOUND_SET,
                net.minecraft.resources.Identifier.fromNamespaceAndPath("buildcraftfactory", "water_gel/" + modelName));''', text, flags=re.S)
        text = text.replace('.sound(SoundType.SLIME_BLOCK)', '.sound(BlockSoundSets.SLIME_BLOCK)')
        text = re.sub(r'public SoundType getSoundType\(BlockState state, LevelReader level, BlockPos pos,\s*@Nullable Entity entity\) \{\s*return state\.getValue\(PROP_STAGE\)\.soundType;\s*\}', '''@Override
    protected java.util.Optional<net.minecraft.resources.ResourceKey<BlockSoundSet>> getSounds(BlockState state) {
        return java.util.Optional.of(state.getValue(PROP_STAGE).soundType);
    }''', text)
    if relative.endswith('/SoundUtil.java'):
        text = text.replace('import net.minecraft.world.level.block.SoundType;', 'import net.minecraft.world.level.block.sounds.BlockSoundSet;\nimport net.minecraft.world.level.block.sounds.BlockSoundSets;')
        text = text.replace('SoundType soundType = state.getSoundType();', 'BlockSoundSet soundType = state.getSounds(world);')
        text = text.replace('SoundType soundType = state.getBlock().getSoundType(state, world, pos, null);', 'BlockSoundSet soundType = state.getSounds(world, pos, null);')
        text = text.replace('SoundType soundType = SoundType.SLIME_BLOCK;', 'BlockSoundSet soundType = world.registryAccess().getOrThrow(BlockSoundSets.SLIME_BLOCK).value();')
        text = text.replace('soundType.getVolume()', 'soundType.volume()').replace('soundType.getPitch()', 'soundType.pitch()')
        for kind in ('Place', 'Break'):
            text = text.replace(f'world.playSound(null, pos, soundType.get{kind}Sound(), SoundSource.BLOCKS, volume, pitch);', f'soundType.{kind.lower()}Sound().ifPresent(sound -> world.playSound(null, pos, sound, SoundSource.BLOCKS, volume, pitch));')
    if 'import net.minecraft.client.renderer.texture.DynamicTexture;' in text:
        text = text.replace('import net.minecraft.client.renderer.texture.DynamicTexture;', 'import buildcraft.lib.compat.minecraft.render.BCDynamicTexture264;')
        text = re.sub(r'\bDynamicTexture\b', 'BCDynamicTexture264', text)
        text = text.replace('new BCDynamicTexture264("buildcraft_dynamic", width, height, clear)', 'new BCDynamicTexture264(width, height, clear)')
        text = text.replace('minecraft.getTextureManager().register(TEXTURE_MAP, mapTexture);', 'mapTexture.register(minecraft.getTextureManager(), TEXTURE_MAP);')
        text = text.replace('Minecraft.getInstance().getTextureManager().register(location, texture);', 'texture.register(Minecraft.getInstance().getTextureManager(), location);')
        text = text.replace('Minecraft.getInstance().getTextureManager().release(preview.location);', 'preview.texture.close();')
        text = re.sub(r'if \(minecraft != null\) \{\s*minecraft\.getTextureManager\(\)\.release\(TEXTURE_MAP\);\s*\} else \{\s*mapTexture\.close\(\);\s*\}', 'mapTexture.close();', text)
    return text
